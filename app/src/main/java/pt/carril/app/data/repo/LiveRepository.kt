package pt.carril.app.data.repo

import pt.carril.app.data.rail.LatLon
import pt.carril.app.data.remote.LtTrain
import pt.carril.app.data.remote.LiveTagusApi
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
    private val liveTagus = LiveTagusApi()
    private val _ftTrains = MutableStateFlow<Map<Int, LtTrain>>(emptyMap())
    /** Comboios Fertagus do LiveTagus (horas previstas por estação), por número. */
    val ftTrains: StateFlow<Map<Int, LtTrain>> = _ftTrains.asStateFlow()

    /**
     * Posições em tempo real: CP pelo comboios.live; Fertagus pelo LiveTagus (não pelo comboios.live).
     * O feed GTFS-RT da CP fica só para a recolha no Supabase.
     */
    private suspend fun fetchVehicles(includeFertagus: Boolean): List<LiveVehicle> = coroutineScope {
        val cp = async { api.vehicles(false) }
        val ft = if (includeFertagus) async { runCatching { liveTagus.snapshot() }.getOrNull() } else null
        val cpList = cp.await()
        val snap = ft?.await()
        if (snap == null) return@coroutineScope cpList
        _ftTrains.value = snap.first.associateBy { it.number }
        ensureStations()
        fun point(code: String): LatLon? = station(code)?.let { st ->
            if (st.latitude != null && st.longitude != null) LatLon(st.latitude, st.longitude) else null
        }
        val ftList = LiveTagusApi.toVehicles(snap.first, snap.second, ::point).map { v ->
            v.copy(
                origin = v.origin?.let { o -> o.copy(name = stationName(o.code) ?: o.name) },
                destination = v.destination?.let { d -> d.copy(name = stationName(d.code) ?: d.name) },
            )
        }
        // Só os que estão de facto a circular (o LiveTagus lista o dia inteiro).
        cpList.filter { !it.agencyId.equals("FT", true) } + ftList.filter { it.status.isRunning }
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
