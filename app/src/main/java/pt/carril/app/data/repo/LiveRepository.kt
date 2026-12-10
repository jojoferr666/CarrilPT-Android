package pt.carril.app.data.repo

import pt.carril.app.data.rail.RailGraph
import pt.carril.app.data.rail.LatLon
import pt.carril.app.data.remote.LtTrain
import pt.carril.app.data.remote.FertagusApi
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableSharedFlow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.collectLatest
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import kotlinx.coroutines.withTimeoutOrNull
import kotlinx.serialization.Serializable
import kotlinx.serialization.builtins.ListSerializer
import pt.carril.app.data.local.LocalStore
import pt.carril.app.data.local.SettingsStore
import pt.carril.app.data.local.UnitSighting
import pt.carril.app.data.model.LiveStation
import pt.carril.app.data.model.LiveStats
import pt.carril.app.data.model.LiveVehicle
import pt.carril.app.data.model.StationIds
import pt.carril.app.data.model.VehicleStatus
import pt.carril.app.data.remote.ComboiosLiveApi
import kotlinx.coroutines.async
import kotlinx.coroutines.coroutineScope
import pt.carril.app.data.remote.userMessage
import pt.carril.app.util.AppJson
import pt.carril.app.util.TimeUtils
import java.io.File

data class LiveState(
    val vehicles: List<LiveVehicle> = emptyList(),
    val stats: LiveStats? = null,
    val updatedAt: Long? = null,
    val error: String? = null,
    val loading: Boolean = true,
) {
    val running: List<LiveVehicle> get() = vehicles.filter { it.status.isRunning && it.hasPosition }
    val cancelled: List<LiveVehicle> get() = vehicles.filter { it.status == VehicleStatus.CANCELLED }
}

/** Estatísticas calculadas a partir da lista de comboios (as mesmas que se veem no mapa). */
fun computeStats(vehicles: List<LiveVehicle>): LiveStats {
    val running = vehicles.filter { it.status.isRunning && it.hasPosition }
    val delays = running.mapNotNull { it.delaySeconds }.map { it.coerceAtLeast(0) }
    val speeds = running.mapNotNull { it.speedKmh }.filter { it > 0 }
    return LiveStats(
        cancelled = vehicles.count { it.status == VehicleStatus.CANCELLED },
        running = running.size,
        avgSpeed = speeds.takeIf { it.isNotEmpty() }?.average(),
        avgDelaySeconds = delays.takeIf { it.isNotEmpty() }?.average(),
        maxDelaySeconds = vehicles.mapNotNull { it.delaySeconds }.maxOrNull(),
        maxRunningDelaySeconds = delays.maxOrNull(),
        trainsWithOccupancy = running.count { it.occupancy != null },
    )
}

@Serializable
private data class CachedStation(
    val code: String,
    val name: String,
    val lat: Double? = null,
    val lon: Double? = null,
    val railways: List<String> = emptyList(),
)

/**
 * Posições em tempo real. O polling só corre enquanto há ecrãs a observar [state],
 * o que poupa bateria e dados quando a app está em segundo plano.
 */
class LiveRepository(
    private val api: ComboiosLiveApi,
    val timetable: TimetableRepository,
    private val local: LocalStore,
    private val settings: SettingsStore,
    cacheDir: File,
    private val scope: CoroutineScope,
) {
    private val _state = MutableStateFlow(LiveState())
    val state: StateFlow<LiveState> = _state.asStateFlow()

    private val refreshTrigger = MutableSharedFlow<Unit>(extraBufferCapacity = 1)

    private val _stations = MutableStateFlow<List<LiveStation>>(emptyList())
    val stations: StateFlow<List<LiveStation>> = _stations.asStateFlow()
    val stationsByCode: StateFlow<Map<String, LiveStation>> =
        _stations.map { list -> list.associateBy { it.code } }.stateIn(scope, SharingStarted.Eagerly, emptyMap())
    val stationsByNode: StateFlow<Map<Long, LiveStation>> =
        _stations.map { list -> list.mapNotNull { s -> s.ipNodeId?.let { it to s } }.toMap() }
            .stateIn(scope, SharingStarted.Eagerly, emptyMap())

    /** Estação pelo código CP ("94-31039") ou NodeID da IP, tolerante a zeros à esquerda. */
    fun station(code: String?): LiveStation? {
        if (code == null) return null
        stationsByCode.value[code]?.let { return it }
        val node = StationIds.codeToNodeId(code) ?: return null
        return stationsByNode.value[node]
    }

    fun station(nodeId: Long?): LiveStation? = nodeId?.let { stationsByNode.value[it] }

    private val stationsCache = File(cacheDir, "stations.json")
    @Volatile private var lastRecord = 0L

    init {
        scope.launch {
            _state.subscriptionCount
                .map { it > 0 }
                .distinctUntilChanged()
                .collectLatest { active ->
                    if (active) {
                        pollLoop()
                    } else {
                        // pequena margem para rotações de ecrã
                        delay(1_000)
                    }
                }
        }
        scope.launch { loadStations() }
    }

    fun refresh() {
        refreshTrigger.tryEmit(Unit)
    }

    fun vehicle(trainNumber: Int): Flow<LiveVehicle?> =
        state.map { s -> s.vehicles.firstOrNull { it.trainNumber == trainNumber && it.status != VehicleStatus.COMPLETED } }
            .distinctUntilChanged()

    fun stationName(code: String?): String? = station(code)?.name

    private suspend fun pollLoop() {
        var cycle = 0
        while (currentCoroutineContext().isActive) {
            val s = settings.settings.first()
            fetchOnce(s.includeFertagus, withStats = cycle % 3 == 0)
            cycle++
            withTimeoutOrNull(s.refreshSeconds * 1_000L) { refreshTrigger.first() }
        }
    }

    /** Posições em tempo real: comboios.live (o feed GTFS-RT fica só para a recolha no Supabase). */
    private val fertagus = FertagusApi(timetable)
    private val _ftTrains = MutableStateFlow<Map<Int, LtTrain>>(emptyMap())
    /** Comboios da Fertagus (horas previstas por estação, recolhidas na IP), por número. */
    val ftTrains: StateFlow<Map<Int, LtTrain>> = _ftTrains.asStateFlow()

    /**
     * Posições em tempo real: CP pelo comboios.live; Fertagus pela IP, através do Supabase (não pelo comboios.live).
     * O feed GTFS-RT da CP fica só para a recolha no Supabase.
     */
    private suspend fun fetchVehicles(includeFertagus: Boolean): List<LiveVehicle> = coroutineScope {
        val cp = async { api.vehicles(false) }
        val ft = if (includeFertagus) async { runCatching { fertagus.snapshot() }.getOrNull() } else null
        val cpList = cp.await()
        val snap = ft?.await()
        if (snap == null) return@coroutineScope withHeadings(cpList)
        _ftTrains.value = snap.first.associateBy { it.number }
        ensureStations()
        fun point(code: String): LatLon? = station(code)?.let { st ->
            if (st.latitude != null && st.longitude != null) LatLon(st.latitude, st.longitude) else null
        }
        val ftList = FertagusApi.toVehicles(snap.first, snap.second, ::point, along = ::alongTrack).map { v ->
            v.copy(
                origin = v.origin?.let { o -> o.copy(name = stationName(o.code) ?: o.name) },
                destination = v.destination?.let { d -> d.copy(name = stationName(d.code) ?: d.name) },
            )
        }
        // Só os que estão de facto a circular.
        withHeadings(cpList.filter { !it.agencyId.equals("FT", true) } + ftList.filter { it.status.isRunning })
    }

    /**
     * Nome da próxima paragem de um comboio em tempo real, sem pedir o horário completo:
     * Fertagus pelos nós recolhidos na IP; CP pelas paragens do GTFS (Supabase), a seguir à última estação.
     */
    suspend fun nextStopName(v: LiveVehicle): String? {
        if (v.agencyId.equals("FT", true)) {
            val t = _ftTrains.value[v.trainNumber] ?: return null
            val n = t.nodes.firstOrNull { !it.passed } ?: return null
            return n.code?.let { stationName(it) } ?: n.name.ifBlank { null }
        }
        val day = TimeUtils.parseRunDate(v.runDate) ?: TimeUtils.today()
        val stops = runCatching { timetable.trip(v.trainNumber, day) }.getOrNull()?.stops ?: return null
        if (stops.isEmpty()) return null
        val last = v.lastStation ?: return stops.getOrNull(1)?.name
        val i = stops.indexOfFirst { StationIds.same(it.code, last) }
        if (i < 0) return null
        return stops.getOrNull(i + 1)?.let { stationName(it.code) ?: it.name }
    }

    /** Rede ferroviária (OSM) para pôr a posição estimada em cima da via; ligada no AppContainer. */
    var railGraph: () -> pt.carril.app.data.rail.RailGraph? = { null }
    private val trackCache = HashMap<String, List<LatLon>>()

    /** Ponto a [f] do caminho pela via entre [a] e [b] (guardado por par de estações); null se não houver rede. */
    private fun alongTrack(a: LatLon, b: LatLon, f: Double): LatLon? {
        val g = railGraph() ?: return null
        val line = synchronized(trackCache) {
            trackCache.getOrPut("${a.lat},${a.lon}|${b.lat},${b.lon}") {
                val i = g.nearest(a, 500.0)
                val j = g.nearest(b, 500.0)
                val p = if (i != null && j != null) g.path(i, j, maxExpanded = 50_000) else null
                val pts = p?.map { LatLon(g.lat[it], g.lon[it]) }.orEmpty()
                val len = pts.zipWithNext { x, y -> RailGraph.distance(x.lat, x.lon, y.lat, y.lon) }.sum()
                // Desvio grande demais (via errada ou rede incompleta): fica a linha reta.
                if (pts.size < 2 || len > 3 * RailGraph.distance(a.lat, a.lon, b.lat, b.lon) + 500) emptyList() else pts
            }
        }
        return if (line.size < 2) null else pt.carril.app.data.repo.FreightEstimator.pointAt(line, f)
    }

    /** Última posição e direção conhecidas de cada comboio, para calcular a direção quando a fonte não a dá. */
    private val lastFix = HashMap<String, Triple<Double, Double, Double?>>()

    /**
     * Direção para a seta do mapa. O comboios.live só a envia para alguns comboios e o /mapa do
     * a Fertagus é estimada: quando falta, calcula-se a partir do movimento entre duas
     * atualizações (GPS real). Parado numa estação fica sem direção (ponto).
     */
    private fun withHeadings(vehicles: List<LiveVehicle>): List<LiveVehicle> = synchronized(lastFix) {
        val seen = HashSet<String>()
        val out = vehicles.map { v ->
            val la = v.latitude
            val lo = v.longitude
            if (la == null || lo == null) return@map v
            seen += v.key
            val prev = lastFix[v.key]
            val moved = prev?.let { RailGraph.distance(it.first, it.second, la, lo) } ?: 0.0
            val stopped = v.status == VehicleStatus.AT_STATION || v.status == VehicleStatus.AT_ORIGIN
            // Direção do movimento real tem prioridade sobre a estimada entre estações.
            val fromMove = if (prev != null && moved > 25) bearingOf(prev.first, prev.second, la, lo) else null
            val heading = when {
                stopped && v.bearing == null -> null
                fromMove != null && (v.bearing == null || v.agencyId.equals("FT", true)) -> fromMove
                v.bearing != null -> v.bearing
                else -> prev?.third // ainda não se mexeu desde a última atualização: mantém a anterior
            }
            // Guarda o ponto só quando se mexeu, para a próxima comparação ter distância suficiente.
            if (prev == null || moved > 25) lastFix[v.key] = Triple(la, lo, heading) else lastFix[v.key] = prev.copy(third = heading)
            if (heading == v.bearing) v else v.copy(bearing = heading)
        }
        lastFix.keys.retainAll(seen)
        out
    }

    private fun bearingOf(lat1: Double, lon1: Double, lat2: Double, lon2: Double): Double {
        val p1 = Math.toRadians(lat1)
        val p2 = Math.toRadians(lat2)
        val dl = Math.toRadians(lon2 - lon1)
        val y = kotlin.math.sin(dl) * kotlin.math.cos(p2)
        val x = kotlin.math.cos(p1) * kotlin.math.sin(p2) - kotlin.math.sin(p1) * kotlin.math.cos(p2) * kotlin.math.cos(dl)
        return (Math.toDegrees(kotlin.math.atan2(y, x)) + 360) % 360
    }

    private suspend fun fetchOnce(includeFertagus: Boolean, withStats: Boolean) {
        try {
            val vehicles = fetchVehicles(includeFertagus)
            if (withStats) scope.launch { runCatching { timetable.refreshCancelled() } }
            val stats = computeStats(vehicles)
            _state.update {
                it.copy(vehicles = vehicles, stats = stats, updatedAt = System.currentTimeMillis(), error = null, loading = false)
            }
            if (System.currentTimeMillis() - lastRecord > 60_000) {
                lastRecord = System.currentTimeMillis()
                recordUnits(vehicles)
            }
            if (_stations.value.isEmpty()) scope.launch { loadStations() }
        } catch (e: CancellationException) {
            throw e
        } catch (e: Throwable) {
            _state.update { it.copy(error = e.userMessage(), loading = false) }
        }
    }

    /** Pedido único (sem polling), usado pelos widgets, pelo serviço de seguimento e pelo trabalho em segundo plano. */
    suspend fun fetchNow(includeFertagus: Boolean = settings.current.includeFertagus): List<LiveVehicle> {
        val vehicles = fetchVehicles(includeFertagus)
        _state.update {
            it.copy(vehicles = vehicles, stats = computeStats(vehicles), updatedAt = System.currentTimeMillis(), error = null, loading = false)
        }
        recordUnits(vehicles)
        return vehicles
    }

    suspend fun ensureStations(): List<LiveStation> {
        if (_stations.value.isEmpty()) loadStations()
        return _stations.value
    }

    private suspend fun recordUnits(vehicles: List<LiveVehicle>) {
        val today = TimeUtils.today().format(TimeUtils.isoDate)
        val now = System.currentTimeMillis()
        val new = vehicles
            .filter { it.units.isNotEmpty() && it.status != VehicleStatus.CANCELLED && it.status != VehicleStatus.NOT_STARTED }
            .flatMap { v ->
                v.units.map { u ->
                    UnitSighting(
                        unit = LocalStore.normalizeUnit(u),
                        trainNumber = v.trainNumber,
                        date = v.runDate ?: today,
                        service = v.service?.name,
                        origin = v.origin?.name,
                        destination = v.destination?.name,
                        seenAt = now,
                        lastSeenAt = now,
                        agencyId = v.agencyId,
                        // Hora de partida do serviço (horário de hoje), para ordenar o histórico da unidade.
                        dep = timetable.today.value[v.trainNumber]?.takeIf { (v.runDate ?: today) == today }?.departure?.take(5),
                    )
                }
            }
        local.recordSightings(new)
    }

    private suspend fun loadStations() {
        if (_stations.value.isNotEmpty()) return
        val cached = withContext(Dispatchers.IO) {
            runCatching {
                if (stationsCache.exists()) {
                    AppJson.decodeFromString(ListSerializer(CachedStation.serializer()), stationsCache.readText())
                } else null
            }.getOrNull()
        }
        if (!cached.isNullOrEmpty()) {
            _stations.value = cached.map { LiveStation(it.code, it.name, it.lat, it.lon, it.railways) }
        }
        val fresh = runCatching { api.stations() }.getOrNull()
        if (!fresh.isNullOrEmpty()) {
            _stations.value = fresh.sortedBy { it.name }
            withContext(Dispatchers.IO) {
                runCatching {
                    stationsCache.writeText(
                        AppJson.encodeToString(
                            ListSerializer(CachedStation.serializer()),
                            fresh.map { CachedStation(it.code, it.name, it.latitude, it.longitude, it.railways) },
                        )
                    )
                }
            }
        }
    }
}
