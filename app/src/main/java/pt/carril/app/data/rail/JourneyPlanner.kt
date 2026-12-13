package pt.carril.app.data.rail

import java.time.Instant
import java.time.LocalDate
import java.time.LocalTime
import java.time.ZoneId
import java.time.ZonedDateTime

/*
 * Planeador de viagens (Percurso). Código puro, sem Android, para poder ser testado à parte.
 *
 * As horas do GTFS contam a partir do "meio-dia menos 12 h" do dia de serviço e podem passar
 * de 24 h. Aqui tudo é convertido para segundos absolutos (epoch), por isso um comboio que
 * passa a meia-noite, um transbordo para um comboio do dia seguinte e as noites de mudança
 * de hora ficam certos sem casos especiais.
 */

val LISBON: ZoneId = ZoneId.of("Europe/Lisbon")

/** Início do dia de serviço segundo o GTFS: meio-dia menos 12 h (hora de Lisboa). */
fun serviceBase(date: LocalDate): Long =
    ZonedDateTime.of(date, LocalTime.NOON, LISBON).toEpochSecond() - 43_200

fun epochToLocal(epoch: Long): ZonedDateTime = Instant.ofEpochSecond(epoch).atZone(LISBON)

data class PlanStop(val code: String, val name: String, val arr: Int?, val dep: Int?, val platform: String?)

/** Um comboio do horário de um dia (categoria: AP, IC, IR, R, U ou FT). */
data class PlanTrip(
    val tripId: String,
    val train: Int,
    val category: String,
    val headsign: String?,
    val stops: List<PlanStop>,
)

/**
 * Horário de um dia de serviço. [intlUnavailable]: não foi possível juntar os internacionais
 * (Celta) da IP a este dia.
 */
class PlanDay(val date: LocalDate, val trips: List<PlanTrip>, val intlUnavailable: Boolean = false)

/**
 * Comboio internacional (Celta) a partir do horário da IP, que só dá uma hora por estação
 * ("HH:mm"). [stops]: (código "94-7005", nome, hora). Os nomes das estações que já existem no
 * GTFS ([names]) ficam iguais aos dos outros comboios. Devolve null com menos de duas paragens.
 */
fun ipPlanTrip(train: Int, stops: List<Triple<String, String, String?>>, names: Map<String, String>): PlanTrip? {
    var prev = -1
    var add = 0
    val out = stops.mapNotNull { (code, name, hhmm) ->
        val m = hhmm?.let { Regex("""^(\d{1,2}):(\d{2})""").find(it.trim()) } ?: return@mapNotNull null
        var s = m.groupValues[1].toInt() * 3600 + m.groupValues[2].toInt() * 60 + add
        // passou a meia-noite
        if (prev >= 0 && s < prev - 6 * 3600) { add += 86_400; s += 86_400 }
        prev = s
        PlanStop(code, names[code] ?: name, s, s, null)
    }
    if (out.size < 2) return null
    return PlanTrip("IP_$train", train, "IN", out.last().name, out)
}

/** Uma paragem já em hora absoluta. */
data class LegStop(val code: String, val name: String, val platform: String?, val arr: Long?, val dep: Long?)

/** Um troço: um comboio entre a estação onde se entra e a estação onde se sai. */
data class Leg(
    val train: Int,
    val category: String,
    val headsign: String?,
    val serviceDate: LocalDate,
    val stops: List<LegStop>,
) {
    val from: LegStop get() = stops.first()
    val to: LegStop get() = stops.last()
    val dep: Long get() = from.dep ?: from.arr!!
    val arr: Long get() = to.arr ?: to.dep!!
}

data class Journey(val legs: List<Leg>) {
    val dep: Long get() = legs.first().dep
    val arr: Long get() = legs.last().arr
    val durationSec: Long get() = arr - dep
    val transfers: Int get() = legs.size - 1
    /** Chave estável (para guardar e comparar viagens). */
    val key: String get() = legs.joinToString("|") { "${it.train}@${it.serviceDate}:${it.from.code}-${it.to.code}" }
}

data class PlanOptions(
    val minTransferSec: Int = 5 * 60,
    val maxWaitSec: Int = 120 * 60,
    /** Categorias permitidas (todos os troços têm de ser destas). Vazio = todas. */
    val categories: Set<String> = emptySet(),
    val maxTransfers: Int = 4,
    /** Comboios suprimidos: (número, dia de serviço). */
    val cancelled: Set<Pair<Int, LocalDate>> = emptySet(),
)

class JourneyPlanner(days: List<PlanDay>) {

    private class Occ(val trip: PlanTrip, val date: LocalDate, val arr: LongArray, val dep: LongArray)

    private class Board(val occ: Int, val stop: Int, val dep: Long)

    private val occs = ArrayList<Occ>()
    /** Partidas por estação, ordenadas pela hora. */
    private val departures = HashMap<String, MutableList<Board>>()
    private val names = HashMap<String, String>()

    fun stationName(code: String): String? = names[code]

    /** Há comboios de passageiros a parar nesta estação nos dias carregados? */
    fun serves(code: String): Boolean = names.containsKey(code)

    init {
        for (day in days) {
            val base = serviceBase(day.date)
            for (t in day.trips) {
                if (t.stops.size < 2) continue
                val n = t.stops.size
                val arr = LongArray(n) { i -> t.stops[i].let { s -> (s.arr ?: s.dep)?.let { base + it } ?: Long.MIN_VALUE } }
                val dep = LongArray(n) { i -> t.stops[i].let { s -> (s.dep ?: s.arr)?.let { base + it } ?: Long.MIN_VALUE } }
                val idx = occs.size
                occs += Occ(t, day.date, arr, dep)
                t.stops.forEach { st -> if (st.name.isNotBlank()) names.putIfAbsent(st.code, st.name) }
                for (i in 0 until n - 1) {
                    if (dep[i] == Long.MIN_VALUE) continue
                    departures.getOrPut(t.stops[i].code) { ArrayList() } += Board(idx, i, dep[i])
                }
            }
        }
        departures.values.forEach { l -> l.sortBy { it.dep } }
    }

    private class Label(val arr: Long, val occ: Int, val board: Int, val alight: Int, val prev: Label?)

    /**
     * Viagens de [origin] para [destination] com primeira partida em [from, until).
     * Para cada comboio que se apanha na origem devolve a chegada mais cedo com 0, 1, 2… transbordos,
     * guardando uma com mais transbordos só se chegar mais cedo.
     */
    fun search(origin: String, destination: String, from: Long, until: Long, o: PlanOptions = PlanOptions()): List<Journey> {
        if (origin == destination) return emptyList()
        val starts = departures[origin].orEmpty().filter { it.dep in from until until && allowed(it.occ, o) }
        val out = ArrayList<Journey>()
        val seen = HashSet<String>()
        for (s in starts) {
            for (j in fromFirstTrain(s, origin, destination, o)) if (seen.add(j.key)) out += j
        }
        return out.sortedWith(compareBy({ it.dep }, { it.arr }, { it.transfers }))
    }

    private fun allowed(occ: Int, o: PlanOptions): Boolean {
        val oc = occs[occ]
        return (o.categories.isEmpty() || oc.trip.category in o.categories) &&
            (oc.trip.train to oc.date) !in o.cancelled
    }

    private fun fromFirstTrain(start: Board, origin: String, dest: String, o: PlanOptions): List<Journey> {
        val best = HashMap<String, Long>()          // chegada mais cedo a cada estação (qualquer ronda)
        var marked = HashMap<String, Label>()
        val atDest = ArrayList<Label>()             // melhor chegada ao destino em cada ronda

        fun ride(occ: Int, board: Int, prev: Label?, into: HashMap<String, Label>) {
            val oc = occs[occ]
            for (j in board + 1 until oc.trip.stops.size) {
                val a = oc.arr[j]
                if (a == Long.MIN_VALUE) continue
                val code = oc.trip.stops[j].code
                if (code == origin) break                                // voltar à origem não faz sentido
                val bestDest = best[dest] ?: Long.MAX_VALUE
                if (a >= bestDest) break                                 // já não melhora nada
                if (a < (best[code] ?: Long.MAX_VALUE)) {
                    best[code] = a
                    into[code] = Label(a, occ, board, j, prev)
                }
            }
        }

        ride(start.occ, start.stop, null, marked)
        marked[dest]?.let { atDest += it }
        for (round in 1..o.maxTransfers) {
            if (marked.isEmpty()) break
            val next = HashMap<String, Label>()
            for ((code, label) in marked) {
                if (code == dest) continue
                val list = departures[code] ?: continue
                val earliest = label.arr + o.minTransferSec
                val latest = label.arr + o.maxWaitSec
                var i = lowerBound(list, earliest)
                while (i < list.size && list[i].dep <= latest) {
                    val b = list[i++]
                    if (b.occ == label.occ || !allowed(b.occ, o)) continue
                    if (passesBefore(b, boardedAt(label, origin))) continue // dava para o apanhar antes
                    ride(b.occ, b.stop, label, next)
                }
            }
            next[dest]?.let { atDest += it }
            marked = next
        }
        // cada ronda só guardou o destino se chegou mais cedo, por isso a lista já é a fronteira certa
        return atDest.map { build(it) }
    }

    /**
     * Estações onde já se entrou num comboio nesta viagem (origem e transbordos), com a hora a que
     * se partiu de lá (a mais cedo, se lá se entrou mais de uma vez).
     */
    private fun boardedAt(label: Label, origin: String): Map<String, Long> {
        val out = HashMap<String, Long>()
        var l: Label? = label
        var first = label
        while (l != null) { out[occs[l.occ].trip.stops[l.board].code] = occs[l.occ].dep[l.board]; first = l; l = l.prev }
        out.putIfAbsent(origin, occs[first.occ].dep[first.board])
        return out
    }

    /**
     * O comboio [b] passa por uma estação onde se entrou antes, DEPOIS de se ter partido de lá?
     * Então bastava esperar por ele lá; sem esta regra apareciam voltas como "U até à estação
     * seguinte só para esperar menos". Se já tinha partido quando se entrou (ex.: o direto que sai
     * de São Bento 5 min antes e fica parado em Campanhã), a opção é válida e fica.
     */
    private fun passesBefore(b: Board, boarded: Map<String, Long>): Boolean {
        val o = occs[b.occ]
        for (i in 0 until b.stop) {
            val t = boarded[o.trip.stops[i].code] ?: continue
            if (o.dep[i] >= t) return true
        }
        return false
    }

    private fun lowerBound(list: List<Board>, t: Long): Int {
        var lo = 0
        var hi = list.size
        while (lo < hi) {
            val m = (lo + hi) ushr 1
            if (list[m].dep < t) lo = m + 1 else hi = m
        }
        return lo
    }

    private fun build(last: Label): Journey {
        val legs = ArrayList<Leg>()
        var l: Label? = last
        while (l != null) {
            val oc = occs[l.occ]
            val stops = (l.board..l.alight).map { i ->
                val s = oc.trip.stops[i]
                LegStop(
                    s.code, s.name, s.platform,
                    arr = oc.arr[i].takeIf { i > l!!.board && it != Long.MIN_VALUE },
                    dep = oc.dep[i].takeIf { i < l!!.alight && it != Long.MIN_VALUE },
                )
            }
            legs += Leg(oc.trip.train, oc.trip.category, oc.trip.headsign, oc.date, stops)
            l = l.prev
        }
        return Journey(legs.reversed())
    }
}

/** Estado de um transbordo, com os atrasos conhecidos (segundos; nulo = desconhecido, conta como a horas). */
enum class TransferStatus { OK, TIGHT, AT_RISK }

fun transferStatus(arrival: Long, arrDelay: Int?, departure: Long, depDelay: Int?, minTransferSec: Int): Pair<TransferStatus, Long> {
    val margin = (departure + (depDelay ?: 0).coerceAtLeast(0)) - (arrival + (arrDelay ?: 0).coerceAtLeast(0))
    val status = when {
        margin < minTransferSec -> TransferStatus.AT_RISK
        margin < minTransferSec + 180 -> TransferStatus.TIGHT
        else -> TransferStatus.OK
    }
    return status to margin
}
