package pt.carril.app.data.model

import pt.carril.app.util.TimeUtils

/**
 * Onde está o comboio no percurso.
 *
 * Nota: no comboio.live, `lastStation` é a ÚLTIMA estação por onde o comboio passou
 * (ou onde está parado), não a próxima. A próxima obtém-se pelo horário da IP.
 */
data class TrainProgress(
    /** Índice da estação onde o comboio está parado (ou null se está em andamento). */
    val currentIndex: Int?,
    /** Índice da última estação por onde passou. */
    val lastIndex: Int?,
    /** Índice da próxima paragem. */
    val nextIndex: Int?,
)

fun progressOf(schedule: TrainSchedule?, v: LiveVehicle?): TrainProgress {
    val stops = schedule?.stops.orEmpty()
    if (stops.isEmpty()) return TrainProgress(null, null, null)

    fun nextAfter(i: Int): Int? = (i + 1..stops.lastIndex).firstOrNull { !stops[it].suppressed }

    // Suprimido: sem progresso. Na origem (ainda não partiu): está na primeira paragem.
    if (schedule?.suppressed == true || v?.status == VehicleStatus.CANCELLED) return TrainProgress(null, null, null)
    if (v?.status == VehicleStatus.AT_ORIGIN) return TrainProgress(0, 0, nextAfter(0))

    if (v != null && v.lastStation != null) {
        val idx = stops.indexOfFirst { StationIds.same(it.stationCode, v.lastStation) }
        if (idx >= 0) {
            return when (v.status) {
                VehicleStatus.AT_STATION, VehicleStatus.AT_ORIGIN -> TrainProgress(idx, idx, nextAfter(idx))
                VehicleStatus.COMPLETED -> TrainProgress(stops.lastIndex, stops.lastIndex, null)
                else -> TrainProgress(null, idx, nextAfter(idx))
            }
        }
    }
    val next = stops.indices.firstOrNull { !stops[it].passed && !stops[it].suppressed }
    val last = when {
        next == null -> stops.indices.lastOrNull { stops[it].passed }
        next > 0 -> next - 1
        else -> null
    }
    return TrainProgress(null, last, next)
}

/** Texto curto de estado para um comboio em tempo real, com ou sem horário. */
fun liveStatusText(
    v: LiveVehicle,
    stationName: (String?) -> String?,
    schedule: TrainSchedule? = null,
    /** Próxima paragem já conhecida (ex.: o mapa, que não carrega o horário). */
    nextStop: String? = null,
): String {
    val last = stationName(v.lastStation) ?: v.lastStation
    val progress = progressOf(schedule, v)
    val next = progress.nextIndex?.let { schedule?.stops?.getOrNull(it)?.name } ?: nextStop
    return when (v.status) {
        VehicleStatus.AT_ORIGIN -> {
            val first = schedule?.stops?.firstOrNull()
            val dep = first?.expected ?: TimeUtils.parseHHmm(first?.scheduled)
                ?.plusSeconds((v.delaySeconds ?: 0).coerceAtLeast(0).toLong())?.format(TimeUtils.hhmm)
            "Na estação de partida" + ((first?.name ?: last)?.let { " · $it" } ?: "") + (dep?.let { " · parte às $it" } ?: "") +
                (v.platform?.let { " · linha $it" } ?: "")
        }
        VehicleStatus.AT_STATION -> "Parado em ${last ?: "estação"}" + (v.platform?.let { " · linha $it" } ?: "")
        VehicleStatus.NEAR_NEXT -> when {
            next != null -> "A chegar a $next"
            last != null -> "A chegar à estação a seguir a $last"
            else -> "A chegar à próxima estação"
        }
        VehicleStatus.IN_TRANSIT -> when {
            next != null -> "Em viagem · próxima $next"
            last != null -> "Em viagem · passou em $last"
            else -> "Em viagem"
        }
        else -> v.status.label
    }
}


/** O horário passa a meia-noite (ex.: parte às 23:45 e chega à 01:10 do dia seguinte). */
fun TrainSchedule.crossesMidnight(): Boolean {
    var prev: java.time.LocalTime? = null
    stops.forEach { st ->
        val t = TimeUtils.parseHHmm(st.scheduled) ?: return@forEach
        if (prev != null && t < prev) return true
        prev = t
    }
    return false
}

/**
 * Para um horário que passa a meia-noite: o comboio desta data ainda está em viagem
 * no dia seguinte à hora [now]? (Chegada prevista + 45 min de margem.)
 */
fun TrainSchedule.stillRunningNextDayAt(now: java.time.LocalTime): Boolean {
    if (!crossesMidnight()) return false
    val last = stops.lastOrNull() ?: return false
    if (last.passed) return false
    val arrival = TimeUtils.parseHHmm(last.expected) ?: TimeUtils.parseHHmm(last.scheduled) ?: return false
    val departure = stops.firstNotNullOfOrNull { TimeUtils.parseHHmm(it.scheduled) } ?: return false
    if (arrival >= departure) return false
    return now < arrival.plusMinutes(45) && now < departure
}
