package pt.carril.app.data.repo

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
import pt.carril.app.data.model.VehicleStatus
import pt.carril.app.data.remote.ComboiosLiveApi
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

    private val stationsCache = File(cacheDir, "stations.json")
    private val recordedSightings = HashSet<String>()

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

    fun stationName(code: String?): String? = code?.let { stationsByCode.value[it]?.name }

    private suspend fun pollLoop() {
        var cycle = 0
        while (currentCoroutineContext().isActive) {
            val s = settings.settings.first()
            fetchOnce(s.includeFertagus, withStats = cycle % 3 == 0)
            cycle++
            withTimeoutOrNull(s.refreshSeconds * 1_000L) { refreshTrigger.first() }
        }
    }

    private suspend fun fetchOnce(includeFertagus: Boolean, withStats: Boolean) {
        try {
            val vehicles = api.vehicles(includeFertagus)
            val stats = if (withStats || _state.value.stats == null) {
                runCatching { api.stats() }.getOrNull() ?: _state.value.stats
            } else _state.value.stats
            _state.update {
                it.copy(vehicles = vehicles, stats = stats, updatedAt = System.currentTimeMillis(), error = null, loading = false)
            }
            recordUnits(vehicles)
            if (_stations.value.isEmpty()) scope.launch { loadStations() }
        } catch (e: CancellationException) {
            throw e
        } catch (e: Throwable) {
            _state.update { it.copy(error = e.userMessage(), loading = false) }
        }
    }

    private suspend fun recordUnits(vehicles: List<LiveVehicle>) {
        val today = TimeUtils.today().format(TimeUtils.isoDate)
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
                    )
                }
            }
            .filter { recordedSightings.add("${it.unit}|${it.trainNumber}|${it.date}") }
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
