package pt.carril.app.data.repo

import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import pt.carril.app.data.model.IpStation
import pt.carril.app.data.model.LiveArrival
import pt.carril.app.data.model.StationBoard
import pt.carril.app.data.model.StationIds
import pt.carril.app.data.model.TrainSchedule
import pt.carril.app.data.model.TrainStatusHome
import pt.carril.app.data.remote.ComboiosLiveApi
import pt.carril.app.data.remote.InfraestruturasApi
import pt.carril.app.data.remote.TrainStatusWeb
import pt.carril.app.data.remote.userMessage
import java.text.Normalizer
import java.time.LocalDate
import java.time.LocalDateTime

sealed interface Load<out T> {
    data object Loading : Load<Nothing>
    data class Ok<T>(val value: T) : Load<T>
    data class Error(val message: String) : Load<Nothing>
}

data class StationResult(val code: String, val name: String, val nodeId: Long?)

suspend inline fun <T> loadCatching(block: () -> T): Load<T> = try {
    Load.Ok(block())
} catch (e: CancellationException) {
    throw e
} catch (e: Throwable) {
    Load.Error(e.userMessage())
}

class RailRepository(
    private val ip: InfraestruturasApi,
    private val liveApi: ComboiosLiveApi,
    private val web: TrainStatusWeb,
    private val live: LiveRepository,
) {
    private val homeMutex = Mutex()
    private var homeCache: Pair<Long, TrainStatusHome>? = null

    suspend fun train(number: Int, date: LocalDate): TrainSchedule? {
        val schedule = ip.train(number, date) ?: return null
        // Usa os nomes (com acentos) do comboios.live quando a estação é conhecida.
        val names = live.stationsByCode.value
        return schedule.copy(
            stops = schedule.stops.map { stop ->
                val better = stop.stationCode?.let { names[it]?.name }
                if (better != null) stop.copy(name = better) else stop
            }
        )
    }

    suspend fun stationBoard(nodeId: Long, from: LocalDateTime, hours: Long): StationBoard {
        val board = ip.stationBoard(nodeId, from, from.plusHours(hours))
        val names = live.stationsByCode.value
        fun fix(id: Long?, fallback: String) = id?.let { names[StationIds.nodeIdToCode(it)]?.name } ?: fallback
        return board.copy(
            stationName = names[StationIds.nodeIdToCode(nodeId)]?.name ?: board.stationName,
            departures = board.departures.map { it.copy(originName = fix(it.originId, it.originName), destinationName = fix(it.destinationId, it.destinationName)) },
            arrivals = board.arrivals.map { it.copy(originName = fix(it.originId, it.originName), destinationName = fix(it.destinationId, it.destinationName)) },
        )
    }

    suspend fun liveArrivals(code: String): List<LiveArrival> = liveApi.arrivals(code)

    suspend fun tripOccupancy(trainNumber: Int): Int? = liveApi.tripOccupancy(trainNumber)

    /** Pesquisa local (sem acentos) nas estações conhecidas; recorre à IP se não houver resultados. */
    suspend fun searchStations(query: String): List<StationResult> {
        val q = normalize(query)
        if (q.length < 2) return emptyList()
        val local = live.stations.value
            .filter { normalize(it.name).contains(q) }
            .sortedWith(compareBy({ !normalize(it.name).startsWith(q) }, { it.name.length }))
            .take(30)
            .map { StationResult(it.code, it.name, it.ipNodeId) }
        if (local.isNotEmpty()) return local
        return runCatching { ip.searchStations(query) }.getOrDefault(emptyList<IpStation>())
            .map { StationResult(StationIds.nodeIdToCode(it.nodeId), it.name, it.nodeId) }
            .distinctBy { it.code }
    }

    suspend fun trainStatusHome(force: Boolean = false): TrainStatusHome = homeMutex.withLock {
        val cached = homeCache
        if (!force && cached != null && System.currentTimeMillis() - cached.first < 120_000) return cached.second
        val fresh = web.home()
        homeCache = System.currentTimeMillis() to fresh
        fresh
    }

    companion object {
        fun normalize(s: String): String =
            Normalizer.normalize(s, Normalizer.Form.NFD)
                .replace(Regex("\\p{Mn}+"), "")
                .lowercase()
                .replace('-', ' ')
                .trim()
    }
}
