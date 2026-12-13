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
import pt.carril.app.data.model.ServiceCategory
import pt.carril.app.data.model.TimetableTrip
import pt.carril.app.data.model.TrainReliability
import pt.carril.app.data.model.WorstTrain
import kotlinx.coroutines.async
import kotlinx.coroutines.awaitAll
import kotlinx.coroutines.coroutineScope
import pt.carril.app.data.rail.LatLon
import pt.carril.app.data.rail.PlanDay
import pt.carril.app.data.rail.PlanTrip
import pt.carril.app.data.rail.ipPlanTrip
import pt.carril.app.data.remote.InfraestruturasApi
import pt.carril.app.data.remote.SupabaseApi
import pt.carril.app.util.TimeUtils
import java.time.LocalDate

/**
 * Horários do GTFS e métricas, a partir do Supabase, com cache em memória.
 * Todas as funções devolvem vazio/nulo (sem rebentar) se o Supabase não estiver configurado.
 */
class TimetableRepository(private val api: SupabaseApi, private val ip: InfraestruturasApi? = null) {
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

    /**
     * Horário completo (com paragens) dos dias pedidos, para o planeador de viagens: o GTFS e,
     * da IP, os internacionais (Celta) que o GTFS não tem.
     */
    suspend fun planDays(dates: List<LocalDate>): List<PlanDay> = coroutineScope {
        check(enabled) { "Sem base de dados de horários" }
        dates.map { d ->
            async {
                mutex.withLock { planDayCache[d] } ?: run {
                    val gtfs = api.dayTimetable(d)
                    val names = HashMap<String, String>()
                    gtfs.forEach { t -> t.stops.forEach { names.putIfAbsent(it.code, it.name) } }
                    val intl = runCatching { internationalTrips(d, gtfs.mapTo(HashSet()) { it.train }, names) }
                    val day = PlanDay(d, gtfs + intl.getOrDefault(emptyList()), intlUnavailable = intl.isFailure)
                    // Sem os internacionais, tenta outra vez na próxima pesquisa.
                    if (!day.intlUnavailable) mutex.withLock {
                        if (planDayCache.size > 5) planDayCache.keys.filter { it !in dates }.forEach { planDayCache.remove(it) }
                        planDayCache[d] = day
                    }
                    day
                }
            }
        }.awaitAll()
    }

    /**
     * Internacionais do dia [d] pela IP: os comboios "Internacional" que passam em Valença e
     * que o GTFS não tem (se um dia o GTFS os tiver, usa-se o GTFS e não se pede nada à IP).
     */
    private suspend fun internationalTrips(d: LocalDate, inGtfs: Set<Int>, names: Map<String, String>): List<PlanTrip> = coroutineScope {
        val ip = ip ?: return@coroutineScope emptyList()
        val board = runCatching { ip.stationBoard(VALENCA_NODE, d.atStartOfDay(), d.atTime(23, 59), InfraestruturasApi.INTERNATIONAL_TYPES.first()) }
        // O quadro de Valença deixa de listar os comboios que já passaram: junta-se sempre os Celta conhecidos (F1).
        val numbers = ((board.getOrNull()?.let { b -> (b.departures + b.arrivals).map { it.trainNumber } } ?: emptyList()) + KNOWN_INTERNATIONAL)
            .distinct().filter { it !in inGtfs }
        if (board.isFailure && numbers.isEmpty()) throw board.exceptionOrNull()!!
        if (numbers.isEmpty()) return@coroutineScope emptyList()
        numbers.map { n ->
            async {
                val s = ip.train(n, d) ?: return@async null
                ipPlanTrip(n, s.stops.mapNotNull { st -> st.stationCode?.let { Triple(it, st.name, st.scheduled) } }, names)
            }
        }.awaitAll().filterNotNull()
    }

    /** Internacionais já obtidos por dia: não desaparecem da lista depois de terminarem (F1). */
    private val intlByDate = HashMap<LocalDate, Map<Int, TimetableTrip>>()

    /** Internacionais do dia [d] (Celta, pela IP) que não estão em [inGtfs], no formato da lista de comboios. */
    suspend fun internationalTimetable(d: LocalDate, inGtfs: Set<Int>): List<TimetableTrip> {
        val fresh = runCatching { internationalTimetableFromIp(d, inGtfs) }.getOrNull().orEmpty()
        return mutex.withLock {
            val merged = intlByDate[d].orEmpty() + fresh.associateBy { it.train }
            if (intlByDate.size > 4) intlByDate.keys.filter { it != d }.forEach { intlByDate.remove(it) }
            intlByDate[d] = merged
            merged.values.sortedBy { it.depSeconds ?: 0 }
        }
    }

    private suspend fun internationalTimetableFromIp(d: LocalDate, inGtfs: Set<Int>): List<TimetableTrip> =
        internationalTrips(d, inGtfs, emptyMap()).map { p ->
            val a = p.stops.first()
            val b = p.stops.last()
            TimetableTrip(
                train = p.train, tripId = p.tripId, category = ServiceCategory.INTERNACIONAL, line = null, headsign = p.headsign,
                originCode = a.code, originName = a.name, destinationCode = b.code, destinationName = b.name,
                depSeconds = a.dep, arrSeconds = b.arr, nStops = p.stops.size, shapeId = null,
            )
        }

    /** Especiais e históricos já obtidos por dia: os que já terminaram continuam na lista. */
    private val specialByDate = HashMap<LocalDate, Map<Int, TimetableTrip>>()

    /**
     * Comboios especiais e históricos do dia [d] (não estão no GTFS da CP): os já vistos em tempo
     * real (Supabase) e os previstos nos quadros da IP das estações [hubs] (NodeID), com o horário da IP.
     */
    suspend fun specialTimetable(d: LocalDate, hubs: List<Long>, inGtfs: Set<Int>): List<TimetableTrip> = coroutineScope {
        val ip = ip ?: return@coroutineScope emptyList()
        val seen = async { if (enabled) runCatching { api.extraTrains(d, "E") }.getOrDefault(emptyList()) else emptyList() }
        val planned = hubs.map { node ->
            async {
                runCatching { ip.stationBoard(node, d.atStartOfDay(), d.atTime(23, 59), "ESPECIAL") }.getOrNull()
                    ?.let { b -> (b.departures + b.arrivals).map { it.trainNumber } }.orEmpty()
            }
        }
        val known = mutex.withLock { specialByDate[d].orEmpty() }
        val numbers = (seen.await() + planned.awaitAll().flatten()).distinct().filter { it !in inGtfs && it !in known }
        val fresh = numbers.map { n ->
            async {
                val s = runCatching { ip.train(n, d) }.getOrNull() ?: return@async null
                val p = ipPlanTrip(n, s.stops.mapNotNull { st -> st.stationCode?.let { Triple(it, st.name, st.scheduled) } }, emptyMap()) ?: return@async null
                val a = p.stops.first()
                val b = p.stops.last()
                TimetableTrip(
                    train = n, tripId = p.tripId, category = ServiceCategory.ESPECIAL, line = null, headsign = p.headsign,
                    originCode = a.code, originName = a.name, destinationCode = b.code, destinationName = b.name,
                    depSeconds = a.dep, arrSeconds = b.arr, nStops = p.stops.size, shapeId = null,
                )
            }
        }.awaitAll().filterNotNull()
        mutex.withLock {
            val merged = known + fresh.associateBy { it.train }
            if (specialByDate.size > 4) specialByDate.keys.filter { it != d }.forEach { specialByDate.remove(it) }
            specialByDate[d] = merged
            merged.values.sortedBy { it.depSeconds ?: 0 }
        }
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

    suspend fun trainStationDelays(train: Int, days: Int = 90): List<StationDelay> =
        if (!enabled) emptyList() else api.trainStationDelays(train, days)

    suspend fun trainWeekdays(train: Int): List<pt.carril.app.data.model.WeekdayReliability> =
        if (!enabled) emptyList() else api.trainWeekdays(train)

    suspend fun routeWeekdays(a: String, b: String): List<pt.carril.app.data.model.WeekdayReliability> =
        if (!enabled) emptyList() else api.routeWeekdays(a, b)

    suspend fun overview(days: Int = 30): List<CategoryReliability> =
        if (!enabled) emptyList() else api.reliabilityOverview(days)

    suspend fun worst(days: Int = 30): List<WorstTrain> =
        if (!enabled) emptyList() else api.worstTrains(days)

    // Pontualidade (1.14). Probabilidades em cache 1 dia: só mudam com o resumo noturno.
    suspend fun punctualityByService(days: Int) = if (!enabled) emptyList() else api.punctualityByService(days)
    suspend fun punctualityTrend() = if (!enabled) emptyList() else api.punctualityTrend()
    suspend fun punctualityByHour(days: Int) = if (!enabled) emptyList() else api.punctualityByHour(days)
    suspend fun punctualityDaily(days: Int) = if (!enabled) emptyList() else api.punctualityDaily(days)
    suspend fun fertagusLive(): String? = if (!enabled) null else api.fertagusLive()
    suspend fun punctualityByWeekday(days: Int) = if (!enabled) emptyList() else api.punctualityByWeekday(days)
    suspend fun stationRanking(days: Int = 7) = if (!enabled) emptyList() else api.stationRanking(days)
    suspend fun stationPunctuality(code: String) = if (!enabled) null else api.stationPunctuality(code)
    suspend fun stationPhotos(code: String) = if (!enabled) emptyList() else api.stationPhotos(code)
    suspend fun trainPunctuality(train: Int) = if (!enabled) null else api.trainPunctuality(train)

    private val oddsCache = java.util.concurrent.ConcurrentHashMap<String, Pair<java.time.LocalDate, pt.carril.app.data.model.Odds?>>()
    private suspend fun cachedOdds(key: String, load: suspend () -> pt.carril.app.data.model.Odds?): pt.carril.app.data.model.Odds? {
        if (!enabled) return null
        val today = pt.carril.app.util.TimeUtils.today()
        oddsCache[key]?.takeIf { it.first == today }?.let { return it.second }
        return load().also { oddsCache[key] = today to it }
    }
    suspend fun arrivalOdds(train: Int, code: String) = cachedOdds("a$train@$code") { api.arrivalOdds(train, code) }
    suspend fun transferOdds(trainA: Int, trainB: Int, code: String, plannedMin: Int, minTransfer: Int) =
        cachedOdds("t$trainA>$trainB@$code/$plannedMin/$minTransfer") { api.transferOdds(trainA, trainB, code, plannedMin, minTransfer) }

    suspend fun reliabilityByRoute(days: Int): List<pt.carril.app.data.model.RouteReliability> =
        if (!enabled) emptyList() else api.reliabilityByRoute(days)

    suspend fun routeTrains(a: String, b: String, days: Int): List<pt.carril.app.data.model.RouteTrain> =
        if (!enabled) emptyList() else api.routeTrains(a, b, days)

    companion object {
        /** Valença (94-7005): todos os Celta passam aqui. */
        const val VALENCA_NODE = 9_407_005L

        /** Celta (Porto – Vigo): pedidos sempre à IP, mesmo que o quadro de Valença já não os liste. */
        val KNOWN_INTERNATIONAL = listOf(420, 421, 422, 423)
    }
}
