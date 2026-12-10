package pt.carril.app.data.remote

import kotlinx.coroutines.async
import kotlinx.coroutines.coroutineScope
import kotlinx.serialization.json.JsonObject
import okhttp3.HttpUrl.Companion.toHttpUrl
import pt.carril.app.data.model.Entity
import pt.carril.app.data.model.LiveVehicle
import pt.carril.app.data.model.StationIds
import pt.carril.app.data.model.VehicleStatus
import pt.carril.app.data.rail.LatLon
import pt.carril.app.util.TimeUtils
import pt.carril.app.util.arr
import pt.carril.app.util.bool
import pt.carril.app.util.double
import pt.carril.app.util.int
import pt.carril.app.util.long
import pt.carril.app.util.obj
import pt.carril.app.util.parseJson
import pt.carril.app.util.str
import java.time.LocalDate
import java.time.LocalDateTime
import kotlin.math.atan2
import kotlin.math.cos

/** Passagem de um comboio Fertagus numa estação (formato da IP). */
data class LtNode(
    val code: String?,
    val name: String,
    /** "HH:mm" */
    val scheduled: String?,
    val expected: String?,
    val passed: Boolean,
)

/** Comboio Fertagus em circulação (recolhido na IP). */
data class LtTrain(
    val number: Int,
    val origin: String,
    val destination: String,
    val nodes: List<LtNode>,
    val situation: String?,
    val suppressed: Boolean,
    val occupancy: Int?,
    val delaySeconds: Int,
    /** Carruagens (4 curta, 8 longa) e ocupação prevista (1–3), dos horários públicos do projeto LiveTagus. */
    val carriages: Int? = null,
    val plannedOccupancy: Int? = null,
    /** Dia da partida (DataHoraOrigem). */
    val runDate: LocalDate,
    /** Hora da partida em segundos desde a meia-noite de [runDate]. */
    val originSec: Int,
    /** Há dados recentes da IP deste comboio (senão segue o horário, "sem tempo real"). */
    val live: Boolean = false,
)

/**
 * Fertagus em tempo real, recolhida pelo Supabase da CarrilPT na Infraestruturas de Portugal
 * (função fertagus_live; ver supabase/14_fertagus_ip.sql). Vem no mesmo formato que a app já lia.
 * Não há posição real: é estimada entre a última estação passada e a próxima, pelas horas previstas.
 * Comboios sem dados da IP chegam com Live = false e aparecem "sem tempo real" (atraso desconhecido).
 */
class FertagusApi(private val timetable: pt.carril.app.data.repo.TimetableRepository) {

    suspend fun snapshot(): Pair<List<LtTrain>, Map<Int, LatLon>> = coroutineScope {
        val trains = async { parseTrains(timetable.fertagusLive() ?: return@async emptyList<LtTrain>()) }
        val plan = async { runCatching { plan() }.getOrDefault(emptyMap()) }
        val p = plan.await()
        trains.await().map { t ->
            val info = p[t.number] ?: return@map t
            t.copy(carriages = info.first, plannedOccupancy = t.occupancy ?: info.second)
        } to emptyMap()
    }

    private var planDay: LocalDate? = null
    private var planCache: Map<Int, Pair<Int, Int?>> = emptyMap()

    /**
     * Composição e ocupação prevista de cada comboio: vêm dos horários públicos do projeto
     * LiveTagus (fertagus_sentido_*.json, licença MIT), lidos do GitHub e não do servidor deles;
     * ao fim de semana e feriados
     * circulam todos com 4 carruagens e sem ocupação prevista. Guardado para o dia.
     */
    private suspend fun plan(): Map<Int, Pair<Int, Int?>> {
        val day = operationalDate()
        synchronized(this) { if (planDay == day && planCache.isNotEmpty()) return planCache }
        val special = runCatching {
            parseJson(Http.get("$SITE/json/feriados.json".toHttpUrl())).obj()?.containsKey(day.toString())
        }.getOrNull() ?: (day.dayOfWeek.value >= 6)
        val okHorario = if (special) setOf(1, 2) else setOf(0, 1)
        val out = HashMap<Int, Pair<Int, Int?>>()
        for (dir in listOf("lisboa", "margem")) {
            val root = parseJson(Http.get("$SITE/json/fertagus_sentido_$dir.json".toHttpUrl())).obj() ?: continue
            root["trips"].arr()?.forEach { el ->
                val o = el.obj() ?: return@forEach
                val id = o.int("id") ?: return@forEach
                if ((o.int("horario") ?: 1) !in okHorario) return@forEach
                val cars = if (special) 4 else (o.int("carruagens") ?: 4)
                val occ = if (special) null else occupancyLevel(o.str("ocupacao"))
                out[id] = cars to occ
            }
        }
        synchronized(this) { planDay = day; planCache = out }
        return out
    }

    companion object {
        /** Ficheiros públicos do projeto LiveTagus no GitHub (o servidor deles é só para o site deles). */
        const val SITE = "https://raw.githubusercontent.com/simonsays16/livetagus/main/WebApp"

        /** "B"/"M"/"A" ou percentagem → 1 (baixa), 2 (média), 3 (alta). */
        fun occupancyLevel(raw: String?): Int? {
            val r = raw?.trim()?.uppercase() ?: return null
            return when (r) {
                "B" -> 1
                "M" -> 2
                "A" -> 3
                else -> r.toDoubleOrNull()?.let { p -> if (p <= 40) 1 else if (p <= 75) 2 else 3 }
            }
        }

        /** Códigos IP da Fertagus que o resto da app conhece com outro código (CP). */
        private val ALIASES = mapOf("94-67033" to "94-60004") // Campolide

        fun codeOf(id: Long?): String? = id?.let { StationIds.nodeIdToCode(it) }?.let { ALIASES[it] ?: it }

        private fun hhmm(s: String?): String? = s?.takeIf { it.length >= 5 && it[0].isDigit() }?.take(5)

        fun operationalDate(now: LocalDateTime = TimeUtils.now().toLocalDateTime()): LocalDate =
            if (now.hour < 5) now.toLocalDate().minusDays(1) else now.toLocalDate()

        fun parseTrains(text: String): List<LtTrain> {
            val root = parseJson(text).obj() ?: return emptyList()
            val fallbackDay = operationalDate()
            val objs = ArrayList<JsonObject>()
            root.values.forEach { it.obj()?.let(objs::add) }
            root["extratrains"].obj()?.values?.forEach { it.obj()?.let(objs::add) }
            return objs.mapNotNull { o ->
                val number = o.str("id-comboio")?.toIntOrNull() ?: return@mapNotNull null
                val nodes = o["NodesPassagemComboio"].arr()?.mapNotNull { el ->
                    val n = el.obj() ?: return@mapNotNull null
                    LtNode(
                        code = codeOf(n.long("EstacaoID")),
                        name = n.str("NomeEstacao").orEmpty(),
                        scheduled = hhmm(n.str("HoraProgramada")),
                        expected = hhmm(n.str("HoraPrevista")),
                        passed = n.bool("ComboioPassou") ?: false,
                    )
                } ?: return@mapNotNull null
                if (nodes.isEmpty()) return@mapNotNull null
                val situation = o.str("SituacaoComboio")
                // Atraso: diferença entre a hora prevista e a programada na próxima estação.
                val next = nodes.firstOrNull { !it.passed } ?: nodes.last()
                val sch = TimeUtils.parseHHmm(next.scheduled)
                val exp = TimeUtils.parseHHmm(next.expected)
                var delay = if (sch != null && exp != null) {
                    var d = exp.toSecondOfDay() - sch.toSecondOfDay()
                    if (d < -12 * 3600) d += 86_400
                    d
                } else 0
                // Sem diferença nas horas dos nós: "Circula com atraso de N min." e, por fim,
                // AtrasoCalculado, que vem em SEGUNDOS (469 = 7 min 49 s; lido como minutos dava +7 h 49).
                if (delay <= 0) {
                    val fromText = situation?.let { Regex("""atraso de (\d+) ?min""", RegexOption.IGNORE_CASE).find(it) }
                        ?.groupValues?.get(1)?.toIntOrNull()?.times(60)
                    delay = fromText ?: (o.int("AtrasoCalculado") ?: 0)
                }
                if (delay > 3 * 3600) delay = 0 // valor sem sentido para a Fertagus: ignora
                // "01/12/2026 00:03"
                val origin = o.str("DataHoraOrigem")?.let { raw ->
                    runCatching {
                        LocalDateTime.parse(raw.trim(), java.time.format.DateTimeFormatter.ofPattern("dd/MM/yyyy HH:mm"))
                    }.getOrNull()
                }
                val day = origin?.toLocalDate() ?: fallbackDay
                val originSec = origin?.toLocalTime()?.toSecondOfDay()
                    ?: TimeUtils.parseHHmm(nodes.first().scheduled)?.toSecondOfDay() ?: 0
                LtTrain(
                    number = number,
                    origin = o.str("Origem") ?: nodes.first().name,
                    destination = o.str("Destino") ?: nodes.last().name,
                    nodes = nodes,
                    situation = situation,
                    suppressed = situation?.contains("suprim", true) == true,
                    occupancy = occupancyLevel(o.str("Ocupacao")),
                    delaySeconds = delay.coerceAtLeast(0),
                    runDate = day,
                    originSec = originSec,
                    live = o.bool("Live") ?: false,
                )
            }.distinctBy { it.number }
        }

        fun parsePositions(text: String): Map<Int, LatLon> {
            val root = parseJson(text).obj() ?: return emptyMap()
            if (root.str("erro") != null) return emptyMap()
            return root.mapNotNull { (k, v) ->
                val o = v.obj() ?: return@mapNotNull null
                val la = o.double("latitude") ?: return@mapNotNull null
                val lo = o.double("longitude") ?: return@mapNotNull null
                (k.toIntOrNull() ?: return@mapNotNull null) to LatLon(la, lo)
            }.toMap()
        }

        /** Converte para o modelo comum, com posição real ou estimada. */
        fun toVehicles(
            trains: List<LtTrain>,
            positions: Map<Int, LatLon>,
            stationPoint: (String) -> LatLon?,
            now: LocalDateTime = TimeUtils.now().toLocalDateTime(),
            /** Ponto à fração f do caminho pela via entre duas estações (null = linha reta). */
            along: (LatLon, LatLon, Double) -> LatLon? = { _, _, _ -> null },
        ): List<LiveVehicle> = trains.map { t ->
            val days = java.time.temporal.ChronoUnit.DAYS.between(t.runDate, now.toLocalDate()).toInt()
            val nowSec = now.toLocalTime().toSecondOfDay() + days * 86_400
            fun sec(n: LtNode): Int? {
                val tm = TimeUtils.parseHHmm(n.expected ?: n.scheduled) ?: return null
                var s = tm.toSecondOfDay()
                // Passou a meia-noite depois de partir.
                if (s < t.originSec - 12 * 3600) s += 86_400
                return s
            }
            val lastIdx = t.nodes.indexOfLast { it.passed }
            val last = t.nodes.getOrNull(lastIdx)
            val next = t.nodes.getOrNull(lastIdx + 1)
            val firstSec = sec(t.nodes.first())
            val lastSec = sec(t.nodes.last())
            val status = when {
                t.suppressed -> VehicleStatus.CANCELLED
                lastIdx == t.nodes.lastIndex -> VehicleStatus.COMPLETED
                // A lista pode incluir comboios de ontem que nunca
                // foram marcados como "passou": fora da janela do horário não estão a circular.
                lastSec != null && nowSec > lastSec + 15 * 60 -> VehicleStatus.COMPLETED
                firstSec != null && nowSec < firstSec - 60 -> VehicleStatus.NOT_STARTED
                lastIdx < 0 && !t.live && firstSec != null && nowSec > firstSec + 10 * 60 -> VehicleStatus.UNKNOWN
                lastIdx < 0 -> VehicleStatus.AT_ORIGIN
                next != null && sec(next)?.let { it - nowSec in 0..60 } == true -> VehicleStatus.NEAR_NEXT
                else -> VehicleStatus.IN_TRANSIT
            }
            // Posição: real (TML) ou estimada entre a última estação passada e a próxima.
            var pos: LatLon? = positions[t.number]
            val gps = pos != null
            var bearing: Double? = null
            val a = (last ?: t.nodes.first()).code?.let(stationPoint)
            val b = (next ?: last)?.code?.let(stationPoint)
            if (a != null && b != null && (a.lat != b.lat || a.lon != b.lon)) {
                val dx = (b.lon - a.lon) * cos(Math.toRadians(a.lat))
                val dy = b.lat - a.lat
                bearing = (Math.toDegrees(atan2(dx, dy)) + 360) % 360
            }
            if (pos == null && status.isRunning && a != null) {
                val ta = last?.let(::sec)
                val tb = next?.let(::sec)
                pos = if (b != null && ta != null && tb != null && tb > ta) {
                    val f = ((nowSec - ta).toDouble() / (tb - ta)).coerceIn(0.0, 1.0)
                    along(a, b, f) ?: LatLon(a.lat + (b.lat - a.lat) * f, a.lon + (b.lon - a.lon) * f)
                } else a
            }
            LiveVehicle(
                agencyId = "FT",
                trainNumber = t.number,
                runDate = t.runDate.toString(),
                // Sem dados da IP o atraso é desconhecido (cinzento, "sem tempo real"), não 0.
                delaySeconds = if (!t.live) null else if (status.isRunning) t.delaySeconds else 0,
                speedKmh = null,
                occupancy = t.occupancy ?: t.plannedOccupancy,
                lastStation = last?.code ?: if (status == VehicleStatus.AT_ORIGIN) t.nodes.first().code else null,
                latitude = pos?.lat,
                longitude = pos?.lon,
                status = status,
                timestamp = System.currentTimeMillis(),
                hasDisruptions = t.suppressed,
                units = emptyList(),
                service = Entity("FT", "Fertagus"),
                origin = Entity(t.nodes.first().code ?: t.origin, t.nodes.first().name.ifBlank { t.origin }),
                destination = Entity(t.nodes.last().code ?: t.destination, t.nodes.last().name.ifBlank { t.destination }),
                bearing = bearing,
                platform = null,
                carriages = t.carriages,
                occupancyPlanned = t.occupancy == null && t.plannedOccupancy != null,
                positionEstimated = !gps && pos != null,
            )
        }
    }
}
