package pt.carril.app.data.repo

import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import pt.carril.app.data.model.Cancellation
import pt.carril.app.data.model.CandidateStop
import pt.carril.app.data.model.CategoryReliability
import pt.carril.app.data.model.GtfsTripDetail
import pt.carril.app.data.model.StationDelay
import pt.carril.app.data.model.StationService
import pt.carril.app.data.model.TimetableTrip
import pt.carril.app.data.model.TrainReliability
import pt.carril.app.data.model.WorstTrain
import kotlinx.coroutines.async
import kotlinx.coroutines.awaitAll
import kotlinx.coroutines.coroutineScope
import pt.carril.app.data.rail.LatLon
import pt.carril.app.data.rail.PlanDay
import pt.carril.app.data.remote.SupabaseApi
import pt.carril.app.util.TimeUtils
import java.time.LocalDate

/**
 * Horários do GTFS e métricas, a partir do Supabase, com cache em memória.
 * Todas as funções devolvem vazio/nulo (sem rebentar) se o Supabase não estiver configurado.
 */
class TimetableRepository(private val api: SupabaseApi) {
    val enabled: Boolean get() = api.enabled

    private val mutex = Mutex()
    private val tripsByDate = HashMap<LocalDate, List<TimetableTrip>>()
    private val shapes = HashMap<String, List<LatLon>>()
    private val planDayCache = HashMap<LocalDate, PlanDay>()
    private var lastFailure = 0L

    private val _today = MutableStateFlow<Map<Int, TimetableTrip>>(emptyMap())
    /** Comboios de hoje por número (para dar nome/categoria aos comboios do GTFS-RT). */
    val today: StateFlow<Map<Int, TimetableTrip>> = _today.asStateFlow()

    private val _cancelledToday = MutableStateFlow<List<Cancellation>?>(null)
    /** Suprimidos hoje (acumulado do dia), ou null se não há dados. */
    val cancelledToday: StateFlow<List<Cancellation>?> = _cancelledToday.asStateFlow()
    private var cancelledAt = 0L

    suspend fun trips(date: LocalDate): List<TimetableTrip> {
        if (!enabled) return emptyList()
        mutex.withLock { tripsByDate[date]?.let { return it } }
        val list = api.tripsOn(date)
        mutex.withLock {
            if (tripsByDate.size > 4) tripsByDate.clear()
            tripsByDate[date] = list
        }
        return list
    }

    /** Horário completo (com paragens) dos dias pedidos, para o planeador de viagens. */
    suspend fun planDays(dates: List<LocalDate>): List<PlanDay> = coroutineScope {
        check(enabled) { "Sem base de dados de horários" }
        dates.map { d ->
            async {
                mutex.withLock { planDayCache[d] }
                    ?: PlanDay(d, api.dayTimetable(d)).also { day ->
                        mutex.withLock {
                            if (planDayCache.size > 5) planDayCache.keys.filter { it !in dates }.forEach { planDayCache.remove(it) }
                            planDayCache[d] = day
                        }
                    }
            }
        }.awaitAll()
    }

    /** Garante o horário de hoje em [today] (com recuo de 5 min após uma falha). */
    suspend fun ensureToday(): Map<Int, TimetableTrip> {
        if (!enabled) return emptyMap()
        val d = TimeUtils.today()
        val cached = mutex.withLock { tripsByDate[d] }
        if (cached != null) {
            if (_today.value.isEmpty() && cached.isNotEmpty()) _today.value = cached.associateBy { it.train }
            return _today.value
        }
        if (System.currentTimeMillis() - lastFailure < 5 * 60_000) return _today.value
        return try {
            val list = trips(d)
            _today.value = list.associateBy { it.train }
            _today.value
        } catch (e: CancellationException) {
            throw e
        } catch (e: Throwable) {
            lastFailure = System.currentTimeMillis()
            _today.value
        }
    }

    suspend fun refreshCancelled(force: Boolean = false) {
        if (!enabled) return
        if (!force && System.currentTimeMillis() - cancelledAt < 4 * 60_000) return
        cancelledAt = System.currentTimeMillis()
        runCatching { api.cancelledOn(TimeUtils.today()) }.onSuccess { _cancelledToday.value = it }
    }

    private val trips = HashMap<Pair<Int, LocalDate>, Pair<Long, GtfsTripDetail?>>()

    /** Horário GTFS de um comboio (cache de 30 min; null se não estiver no GTFS). */
    suspend fun trip(train: Int, date: LocalDate): GtfsTripDetail? {
        if (!enabled) return null
        val key = train to date
        mutex.withLock { trips[key]?.let { (t, v) -> if (System.currentTimeMillis() - t < 30 * 60_000) return v } }
        val v = try { api.trip(train, date) } catch (e: CancellationException) { throw e } catch (e: Throwable) { return null }
        mutex.withLock {
            if (trips.size > 200) trips.clear()
            trips[key] = System.currentTimeMillis() to v
        }
        return v
    }

    suspend fun shape(id: String): List<LatLon> {
        if (!enabled) return emptyList()
        mutex.withLock { shapes[id]?.let { return it } }
        val s = runCatching { api.shape(id) }.getOrDefault(emptyList())
        if (s.isNotEmpty()) mutex.withLock { shapes[id] = s }
        return s
    }

    suspend fun stationServices(code: String, date: LocalDate): List<StationService> =
        if (!enabled) emptyList() else api.stationServices(code, date)

    suspend fun crossingCandidates(train: Int, date: LocalDate): List<CandidateStop> =
        if (!enabled) emptyList() else api.crossingCandidates(train, date)

    suspend fun trainReliability(train: Int): TrainReliability? =
        if (!enabled) null else api.trainReliability(train)

    suspend fun trainStationDelays(train: Int): List<StationDelay> =
        if (!enabled) emptyList() else api.trainStationDelays(train)

    suspend fun overview(days: Int = 30): List<CategoryReliability> =
        if (!enabled) emptyList() else api.reliabilityOverview(days)

    suspend fun worst(days: Int = 30): List<WorstTrain> =
        if (!enabled) emptyList() else api.worstTrains(days)

    suspend fun reliabilityByRoute(days: Int): List<pt.carril.app.data.model.RouteReliability> =
        if (!enabled) emptyList() else api.reliabilityByRoute(days)

    suspend fun routeTrains(a: String, b: String, days: Int): List<pt.carril.app.data.model.RouteTrain> =
        if (!enabled) emptyList() else api.routeTrains(a, b, days)
}
