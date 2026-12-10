package pt.carril.app.data.repo

import pt.carril.app.data.remote.LtTrain
import pt.carril.app.data.model.TrainStop
import pt.carril.app.data.model.gtfsClock
import pt.carril.app.data.model.GtfsStop
import pt.carril.app.data.model.GtfsTripDetail
import pt.carril.app.data.model.LiveVehicle
import pt.carril.app.data.model.stillRunningNextDayAt
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.async
import kotlinx.coroutines.withTimeoutOrNull
import kotlinx.coroutines.awaitAll
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.Semaphore
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.sync.withPermit
import pt.carril.app.data.model.BoardEntry
import pt.carril.app.data.model.IpStation
import pt.carril.app.data.model.LiveArrival
import pt.carril.app.data.model.ServiceCategory
import pt.carril.app.data.model.StationBoard
import pt.carril.app.data.model.StationIds
import pt.carril.app.data.model.TrainSchedule
import pt.carril.app.data.model.TrainStatusHome
import pt.carril.app.data.remote.AlertsApi
import pt.carril.app.data.remote.ComboiosLiveApi
import pt.carril.app.data.remote.InfraestruturasApi
import pt.carril.app.data.remote.IpAlert
import pt.carril.app.data.remote.RailAlert
import pt.carril.app.data.remote.TrainStatusWeb
import pt.carril.app.data.remote.userMessage
import pt.carril.app.util.TimeUtils
import java.text.Normalizer
import java.time.LocalDate
import java.time.LocalDateTime
import java.time.LocalTime
import kotlin.math.abs

sealed interface Load<out T> {
    data object Loading : Load<Nothing>
    data class Ok<T>(val value: T) : Load<T>
    data class Error(val message: String) : Load<Nothing>
}

data class StationResult(val code: String, val name: String, val nodeId: Long?)

/**
 * Cruzamento ou ultrapassagem: outro comboio que está na mesma estação à mesma hora.
 * Em linhas de via única (ex.: Linha do Oeste) um comboio pode ter de esperar pelo outro.
 */
data class Crossing(
    val stopIndex: Int,
    val stationName: String,
    val otherTrain: Int,
    val otherTime: String,
    val otherOrigin: String,
    val otherDestination: String,
    val opposite: Boolean,
    val category: ServiceCategory,
    val minutesApart: Int,
    /** Calculado com os atrasos atuais (e não só pelo horário). */
    val predicted: Boolean = false,
    /** Estação prevista pelo horário, quando o atraso a muda. */
    val plannedStation: String? = null,
    /** N.º de vias no local (0 = desconhecido). Em via dupla não é preciso esperar numa estação. */
    val tracks: Int = 0,
    /** Num sítio onde este comboio não para (estação sem paragem ou estação técnica). */
    val atPassing: Boolean = false,
    /** Minutos que um dos comboios espera pelo outro (via única). */
    val waitMinutes: Int? = null,
)

suspend inline fun <T> loadCatching(block: () -> T): Load<T> = try {
    Load.Ok(block())
} catch (e: CancellationException) {
    throw e
} catch (e: Throwable) {
    Load.Error(e.userMessage())
}

/** Tempo máximo à espera da IP quando já há horário GTFS. */
private const val IP_TIMEOUT_MS = 8_000L

class RailRepository(
    private val ip: InfraestruturasApi,
    private val liveApi: ComboiosLiveApi,
    private val web: TrainStatusWeb,
    private val alerts: AlertsApi,
    private val live: LiveRepository,
    private val timetable: TimetableRepository,
) {
    private val homeMutex = Mutex()
    private var homeCache: Pair<Long, TrainStatusHome>? = null
    private val alertsMutex = Mutex()
    private var alertsCache: Pair<Long, List<IpAlert>>? = null

    /**
     * Data de circulação "atual" do comboio [number]. Comboios que partem perto da meia-noite
     * continuam no dia seguinte: o 529 que saiu ontem às 22:30 e ainda está em viagem à 00:40
     * é o comboio de ontem, não o de hoje (que só parte esta noite).
     */
    suspend fun runningDate(number: Int, live: LiveVehicle?): LocalDate {
        pt.carril.app.util.TimeUtils.parseRunDate(live?.runDate)?.let { return it }
        val now = pt.carril.app.util.TimeUtils.now()
        val today = now.toLocalDate()
        if (now.hour < 10) {
            val yesterday = runCatching { train(number, today.minusDays(1)) }.getOrNull()
            if (yesterday != null && yesterday.stillRunningNextDayAt(now.toLocalTime())) return today.minusDays(1)
        }
        return today
    }

    /**
     * Horário do comboio. Comboios de passageiros da CP: horário do GTFS (Supabase), completado com
     * a IP (paragens já feitas, horas previstas, supressões) quando a IP responde. Mercadorias,
     * serviço e Fertagus (fora do GTFS): só IP.
     */
    suspend fun train(number: Int, date: LocalDate, onPartial: ((TrainSchedule) -> Unit)? = null): TrainSchedule? = coroutineScope {
        val gt = async { timetable.trip(number, date) }
        val ipRes = async {
            try { Result.success(ip.train(number, date)) }
            catch (e: CancellationException) { throw e }
            catch (e: Throwable) { Result.failure(e) }
        }
        val g = gt.await()
        // Fertagus: horas previstas e passagens recolhidas na IP (só para o dia em circulação).
        val ft = live.ftTrains.value[number]?.takeIf { it.runDate == date }
        if (g == null || g.stops.size < 2) {
            val ipSched = ipRes.await()
            if (ipSched.isFailure && ft != null) return@coroutineScope withLiveNames(fromLiveTagus(number, date, ft)).also { rememberTrain(number, date, it) }
            return@coroutineScope ipSched.getOrThrow()?.let { withLiveNames(if (ft != null) applyLiveTagus(it, ft) else it) }?.also { rememberTrain(number, date, it) }
        }
        // As paragens do horário aparecem logo; a IP (passagens, horas previstas) chega depois.
        if (onPartial != null && !ipRes.isCompleted) {
            val first = mergeGtfs(number, date, g, null)
            onPartial(withLiveNames(if (ft != null) applyLiveTagus(first, ft) else first))
        }
        // A IP às vezes demora muito: ao fim de [IP_TIMEOUT_MS] segue sem ela.
        val fromIp = withTimeoutOrNull(IP_TIMEOUT_MS) { ipRes.await().getOrNull() }
        if (!ipRes.isCompleted) ipRes.cancel()
        val merged = mergeGtfs(number, date, g, fromIp)
        withLiveNames(if (ft != null) applyLiveTagus(merged, ft) else merged).also { rememberTrain(number, date, it) }
    }

    private val trainCache = object : LinkedHashMap<Pair<Int, LocalDate>, TrainSchedule>(32, 0.75f, true) {
        override fun removeEldestEntry(eldest: MutableMap.MutableEntry<Pair<Int, LocalDate>, TrainSchedule>?) = size > 40
    }

    private fun rememberTrain(number: Int, date: LocalDate, s: TrainSchedule) = synchronized(trainCache) { trainCache[number to date] = s }

    /** Última versão vista do horário (mostrada logo ao abrir, enquanto se atualiza). */
    fun cachedTrain(number: Int, date: LocalDate): TrainSchedule? = synchronized(trainCache) { trainCache[number to date] }

    /** Passagens e horas previstas (IP, via Supabase) nas paragens de um horário da Fertagus. */
    private fun applyLiveTagus(s: TrainSchedule, ft: LtTrain): TrainSchedule = s.copy(
        situation = ft.situation ?: s.situation,
        stops = s.stops.map { st ->
            val n = ft.nodes.firstOrNull { StationIds.same(it.code, st.stationCode) } ?: return@map st
            st.copy(
                passed = n.passed,
                observations = when {
                    ft.suppressed -> "Suprimido"
                    n.expected != null && n.expected != n.scheduled -> "Hora prevista:${n.expected}"
                    else -> st.observations
                },
            )
        },
    )

    private fun fromLiveTagus(number: Int, date: LocalDate, ft: LtTrain): TrainSchedule = TrainSchedule(
        trainNumber = number,
        date = date.toString(),
        origin = ft.nodes.first().name,
        destination = ft.nodes.last().name,
        departure = ft.nodes.first().scheduled,
        arrival = ft.nodes.last().scheduled,
        duration = null,
        operator = "FERTAGUS",
        serviceType = "Fertagus",
        situation = ft.situation,
        stops = ft.nodes.map { n ->
            TrainStop(
                nodeId = n.code?.let { StationIds.codeToNodeId(it) },
                name = n.name,
                scheduled = n.scheduled,
                passed = n.passed,
                observations = if (ft.suppressed) "Suprimido" else n.expected?.takeIf { it != n.scheduled }?.let { "Hora prevista:$it" },
            )
        },
    )

    /** Horário a partir do GTFS, com as observações/estado da IP nas paragens que coincidem. */
    private fun mergeGtfs(number: Int, date: LocalDate, g: GtfsTripDetail, ipSched: TrainSchedule?): TrainSchedule {
        // Percurso do dia. Ordem de confiança: tempo real observado > percurso da IP > horário da CP.
        // Ex.: o 529 que a IP faz terminar em Pombal enquanto o horário da CP continua até Campanhã.
        val ipCodes = ipSched?.stops?.mapNotNull { it.stationCode }.orEmpty()
        fun inIp(code: String) = ipCodes.any { StationIds.same(it, code) }
        var keepTo = g.stops.lastIndex
        var keepFrom = 0
        if (ipCodes.size >= 2) {
            val last = g.stops.indexOfLast { StationIds.same(ipCodes.last(), it.code) }
            // só estações portuguesas (94-…): o Celta segue para Vigo, que a IP não mostra
            fun cuttable(l: List<GtfsStop>) = l.all { it.code.startsWith("94") } && l.none { inIp(it.code) }
            if (last in 1 until g.stops.lastIndex && cuttable(g.stops.drop(last + 1))) keepTo = last
            val first = g.stops.indexOfFirst { StationIds.same(ipCodes.first(), it.code) }
            if (first in 1 until keepTo && cuttable(g.stops.take(first))) keepFrom = first
        }
        val seen = live.state.value.vehicles.firstOrNull { v ->
            v.trainNumber == number && (TimeUtils.parseRunDate(v.runDate)?.let { it == date } ?: true)
        }?.lastStation?.let { code -> g.stops.indexOfFirst { StationIds.same(it.code, code) } } ?: -1
        if (seen > keepTo) keepTo = g.stops.lastIndex      // foi visto depois do fim indicado pela IP
        if (seen in 0 until keepFrom) keepFrom = 0
        val cut = keepTo < g.stops.lastIndex || keepFrom > 0

        val stops = g.stops.mapIndexed { i, st ->
            val sec = if (i == g.stops.lastIndex) st.arrSeconds ?: st.depSeconds else st.depSeconds ?: st.arrSeconds
            val ipStop = ipSched?.stops?.firstOrNull { StationIds.same(it.stationCode, st.code) }
            TrainStop(
                nodeId = StationIds.codeToNodeId(st.code),
                name = st.name,
                scheduled = gtfsClock(sec),
                passed = ipStop?.passed ?: false,
                observations = if (i < keepFrom || i > keepTo) "Suprimido hoje (fora do percurso indicado pela IP)" else ipStop?.observations,
            )
        }
        val routeNote = when {
            !cut -> null
            keepTo < g.stops.lastIndex && keepFrom > 0 -> "Hoje só entre ${g.stops[keepFrom].name} e ${g.stops[keepTo].name}, segundo a IP"
            keepTo < g.stops.lastIndex -> "Hoje termina em ${g.stops[keepTo].name}, segundo a IP (no horário da CP vai até ${g.stops.last().name})"
            else -> "Hoje parte de ${g.stops[keepFrom].name}, segundo a IP (no horário da CP parte de ${g.stops.first().name})"
        }
        val dep = g.stops[keepFrom].let { it.depSeconds ?: it.arrSeconds }
        val arr = g.stops[keepTo].let { it.arrSeconds ?: it.depSeconds }
        val duration = if (dep != null && arr != null && arr >= dep) {
            val m = (arr - dep) / 60
            "%dh%02d".format(m / 60, m % 60)
        } else null
        return TrainSchedule(
            trainNumber = number,
            date = date.toString(),
            origin = g.stops[keepFrom].name,
            destination = g.stops[keepTo].name,
            departure = gtfsClock(dep),
            arrival = gtfsClock(arr),
            duration = ipSched?.duration ?: duration,
            operator = ipSched?.operator ?: "CP",
            serviceType = ipSched?.serviceType ?: g.category.label,
            situation = listOfNotNull(routeNote, ipSched?.situation).joinToString(" · ").ifBlank { null },
            stops = stops,
        )
    }

    private suspend fun withLiveNames(schedule: TrainSchedule): TrainSchedule {
        live.ensureStations()
        // Usa os nomes (com acentos) do comboios.live quando a estação é conhecida.
        return schedule.copy(
            stops = schedule.stops.map { stop ->
                val better = live.station(stop.nodeId)?.name
                if (better != null) stop.copy(name = better) else stop
            }
        )
    }

    /**
     * Mercadorias, serviço e internacionais (Celta) numa estação: só a IP os tem, o horário GTFS
     * da CP não. Lança erro se todos falharem.
     */
    suspend fun freightAndService(nodeId: Long, from: LocalDateTime, hours: Long): StationBoard = coroutineScope {
        val to = from.plusHours(hours)
        val freight = async { firstNonEmptyOrError(InfraestruturasApi.FREIGHT_TYPES) { t -> ip.stationBoard(nodeId, from, to, t) } }
        val service = async { firstNonEmptyOrError(InfraestruturasApi.SERVICE_TYPES) { t -> ip.stationBoard(nodeId, from, to, t) } }
        val intl = async { firstNonEmptyOrError(InfraestruturasApi.INTERNATIONAL_TYPES) { t -> ip.stationBoard(nodeId, from, to, t) } }
        val f = freight.await()
        val sv = service.await()
        val i = intl.await()
        if (f.isFailure && sv.isFailure && i.isFailure) throw f.exceptionOrNull()!!
        val parts = listOfNotNull(f.getOrNull(), sv.getOrNull(), i.getOrNull())
        live.ensureStations()
        fun fix(id: Long?, fallback: String) = live.station(id)?.name ?: fallback
        StationBoard(
            stationName = "",
            departures = parts.flatMap { it.departures }.map { it.copy(originName = fix(it.originId, it.originName), destinationName = fix(it.destinationId, it.destinationName)) },
            arrivals = parts.flatMap { it.arrivals }.map { it.copy(originName = fix(it.originId, it.originName), destinationName = fix(it.destinationId, it.destinationName)) },
        )
    }

    /** Tenta os tipos por ordem; vazio é sucesso, só falha se todos derem erro. */
    private suspend fun firstNonEmptyOrError(types: List<String>, fetch: suspend (String) -> StationBoard): Result<StationBoard?> {
        var lastError: Throwable? = null
        var anyOk = false
        for (t in types) {
            val b = try { fetch(t) } catch (e: CancellationException) { throw e } catch (e: Throwable) { lastError = e; null }
            if (b != null) {
                anyOk = true
                if (b.departures.isNotEmpty() || b.arrivals.isNotEmpty()) return Result.success(b)
            }
        }
        return if (anyOk || lastError == null) Result.success(null) else Result.failure(lastError)
    }

    /**
     * Quadro da estação com passageiros, mercadorias e serviço. Os três pedidos correm em
     * paralelo; os de mercadorias/serviço são opcionais (se falharem, mostra-se o resto).
     */
    suspend fun stationBoard(nodeId: Long, from: LocalDateTime, hours: Long): StationBoard = coroutineScope {
        val to = from.plusHours(hours)
        val passengers = async { ip.stationBoard(nodeId, from, to) }
        val freight = async { firstNonEmpty(InfraestruturasApi.FREIGHT_TYPES) { t -> ip.stationBoard(nodeId, from, to, t) } }
        val service = async { firstNonEmpty(InfraestruturasApi.SERVICE_TYPES) { t -> ip.stationBoard(nodeId, from, to, t) } }
        val extra = listOfNotNull(freight.await(), service.await())
        val p = passengers.await()
        val board = p.copy(
            departures = (p.departures + extra.flatMap { it.departures }).distinctBy { it.trainNumber to it.time }.sortedBy { sortKey(it) },
            arrivals = (p.arrivals + extra.flatMap { it.arrivals }).distinctBy { it.trainNumber to it.time }.sortedBy { sortKey(it) },
        )
        live.ensureStations()
        fun fix(id: Long?, fallback: String) = live.station(id)?.name ?: fallback
        board.copy(
            stationName = live.station(nodeId)?.name ?: board.stationName,
            departures = board.departures.map { it.copy(originName = fix(it.originId, it.originName), destinationName = fix(it.destinationId, it.destinationName)) },
            arrivals = board.arrivals.map { it.copy(originName = fix(it.originId, it.originName), destinationName = fix(it.destinationId, it.destinationName)) },
        )
    }

    private suspend fun firstNonEmpty(types: List<String>, fetch: suspend (String) -> StationBoard): StationBoard? {
        for (t in types) {
            val b = try { fetch(t) } catch (e: CancellationException) { throw e } catch (_: Throwable) { null }
            if (b != null && (b.departures.isNotEmpty() || b.arrivals.isNotEmpty())) return b
        }
        return null
    }

    private fun sortKey(e: BoardEntry): String = (e.date.orEmpty().split('-').reversed().joinToString("")) + e.time

    suspend fun liveArrivals(code: String): List<LiveArrival> = liveApi.arrivals(code)

    suspend fun tripOccupancy(trainNumber: Int): Int? = liveApi.tripOccupancy(trainNumber)

    private val facilitiesCache = HashMap<Long, pt.carril.app.data.remote.StationFacilities?>()

    /** Serviços da estação (IP), guardados em memória enquanto a app está aberta. */
    suspend fun stationFacilities(nodeId: Long): pt.carril.app.data.remote.StationFacilities? {
        synchronized(facilitiesCache) { if (facilitiesCache.containsKey(nodeId)) return facilitiesCache[nodeId] }
        val f = ip.stationFacilities(nodeId)
        synchronized(facilitiesCache) { facilitiesCache[nodeId] = f }
        return f
    }

    private val unitCache = HashMap<Pair<Int, LocalDate>, Pair<Long, String?>>()

    /** Unidade contribuída no TrainStatus (cache de 15 min para não sobrecarregar o site). */
    suspend fun contributedUnit(trainNumber: Int, date: LocalDate): String? {
        val key = trainNumber to date
        synchronized(unitCache) {
            unitCache[key]?.let { (t, v) -> if (System.currentTimeMillis() - t < 15 * 60_000) return v }
        }
        val v = runCatching { web.contributedUnit(trainNumber, date) }.getOrElse { return null }
        synchronized(unitCache) { unitCache[key] = System.currentTimeMillis() to v }
        return v
    }

    /** Pesquisa local (sem acentos) nas estações conhecidas; recorre à IP se não houver resultados. */
    suspend fun searchStations(query: String): List<StationResult> {
        val q = normalize(query)
        if (q.length < 2) return emptyList()
        val local = live.ensureStations()
            .filter { normalize(it.name).contains(q) }
            .sortedWith(compareBy({ !normalize(it.name).startsWith(q) }, { it.name.length }))
            .take(30)
            .map { StationResult(it.code, it.name, it.ipNodeId) }
        if (local.isNotEmpty()) return local
        return runCatching { ip.searchStations(query) }.getOrDefault(emptyList<IpStation>())
            .map { StationResult(StationIds.nodeIdToCode(it.nodeId), it.name, it.nodeId) }
            .distinctBy { it.code }
    }

    suspend fun trainStatusHome(force: Boolean = false): TrainStatusHome {
        return homeMutex.withLock {
            val cached = homeCache
            if (!force && cached != null && System.currentTimeMillis() - cached.first < 120_000) {
                cached.second
            } else {
                val fresh = web.home()
                homeCache = System.currentTimeMillis() to fresh
                fresh
            }
        }
    }

    /** Comunicados da IP (feed RSS "Alertas / Avisos / Condicionamentos"). */
    suspend fun ipAlerts(force: Boolean = false): List<IpAlert> {
        return alertsMutex.withLock {
            val cached = alertsCache
            if (!force && cached != null && System.currentTimeMillis() - cached.first < 10 * 60_000) {
                cached.second
            } else {
                val fresh = alerts.ipAlerts()
                alertsCache = System.currentTimeMillis() to fresh
                fresh
            }
        }
    }

    private var railAlertsCache: Pair<Long, List<RailAlert>>? = null

    /** Alertas ferroviários em servicos.infraestruturasdeportugal.pt/pt-pt/alertas. */
    suspend fun railAlerts(force: Boolean = false): List<RailAlert> {
        return alertsMutex.withLock {
            val cached = railAlertsCache
            if (!force && cached != null && System.currentTimeMillis() - cached.first < 5 * 60_000) {
                cached.second
            } else {
                val fresh = alerts.railAlerts()
                railAlertsCache = System.currentTimeMillis() to fresh
                fresh
            }
        }
    }

    /**
     * Estima cruzamentos/ultrapassagens nas próximas paragens: para cada paragem consulta o
     * quadro da IP à volta da hora de passagem e procura comboios na mesma estação a ±[toleranceMin].
     */
    suspend fun crossings(
        s: TrainSchedule,
        date: LocalDate,
        fromIndex: Int,
        toleranceMin: Int = 6,
    ): List<Crossing> = coroutineScope {
        val stopIds = s.stops.map { it.nodeId }
        // Data real de cada paragem (o percurso pode passar a meia-noite).
        var day = date
        var prev: LocalTime? = null
        val stopDateTimes = s.stops.map { stop ->
            val t = TimeUtils.parseHHmm(stop.scheduled)
            if (t != null && prev != null && t.isBefore(prev!!.minusHours(6))) day = day.plusDays(1)
            if (t != null) prev = t
            t?.let { LocalDateTime.of(day, it) }
        }
        val gate = Semaphore(4)
        val indices = (fromIndex.coerceAtLeast(0)..s.stops.lastIndex).take(40)
        indices.map { i ->
            async {
                val stop = s.stops[i]
                val node = stop.nodeId ?: return@async emptyList<Crossing>()
                val at = stopDateTimes[i] ?: return@async emptyList<Crossing>()
                val board = gate.withPermit {
                    runCatching { ip.stationBoard(node, at.minusMinutes(toleranceMin + 5L), at.plusMinutes(toleranceMin + 5L)) }.getOrNull()
                } ?: return@async emptyList<Crossing>()
                val myTime = at.toLocalTime()
                (board.departures + board.arrivals)
                    .distinctBy { it.trainNumber }
                    .filter { it.trainNumber != s.trainNumber && it.secondNumber != s.trainNumber && !it.suppressed }
                    .mapNotNull { e -> toCrossing(e, i, stop.name, myTime, stopIds, toleranceMin) }
            }
        }.awaitAll().flatten().sortedBy { it.stopIndex }
    }

    private fun toCrossing(
        e: BoardEntry,
        i: Int,
        stationName: String,
        myTime: LocalTime,
        stopIds: List<Long?>,
        toleranceMin: Int,
    ): Crossing? {
        val t = TimeUtils.parseHHmm(e.time) ?: return null
        val diff = TimeUtils.minutesBetween(myTime, t)
        if (abs(diff) > toleranceMin) return null
        val originIdx = stopIds.indexOf(e.originId)
        val destIdx = stopIds.indexOf(e.destinationId)
        val opposite = (destIdx in 0 until i) || originIdx > i
        val sameDirection = (originIdx in 0 until i) || destIdx > i
        if (!opposite && !sameDirection) return null
        return Crossing(
            stopIndex = i,
            stationName = stationName,
            otherTrain = e.trainNumber,
            otherTime = e.time,
            otherOrigin = live.station(e.originId)?.name ?: e.originName,
            otherDestination = live.station(e.destinationId)?.name ?: e.destinationName,
            opposite = opposite,
            category = e.category,
            minutesApart = diff,
        )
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
