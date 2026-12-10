package pt.carril.app.data.model

import androidx.compose.runtime.Immutable

/** Horas do GTFS em segundos desde a meia-noite do dia de serviço (podem passar de 24h). */
fun gtfsClock(seconds: Int?): String? {
    if (seconds == null) return null
    val m = (seconds / 60) % (24 * 60)
    return "%02d:%02d".format(m / 60, m % 60)
}

/** Um comboio do horário do dia (GTFS da CP, via Supabase). */
@Immutable
data class TimetableTrip(
    val train: Int,
    val tripId: String,
    val category: ServiceCategory,
    val line: String?,
    val headsign: String?,
    val originCode: String?,
    val originName: String?,
    val destinationCode: String?,
    val destinationName: String?,
    val depSeconds: Int?,
    val arrSeconds: Int?,
    val nStops: Int,
    val shapeId: String?,
    val agencyId: String = "CP",
) {
    val departure: String? get() = gtfsClock(depSeconds)
    val arrival: String? get() = gtfsClock(arrSeconds)
}

@Immutable
data class GtfsStop(
    val seq: Int,
    val code: String,
    val name: String,
    /** Linha (plataforma) prevista. */
    val platform: String?,
    val arrSeconds: Int?,
    val depSeconds: Int?,
    val lat: Double?,
    val lon: Double?,
)

@Immutable
data class GtfsTripDetail(
    val tripId: String,
    val shapeId: String?,
    val category: ServiceCategory,
    val stops: List<GtfsStop>,
)

/** Um comboio que serve uma estação (para "serviços da estação"). */
@Immutable
data class StationService(
    val train: Int,
    val category: ServiceCategory,
    val line: String?,
    val headsign: String?,
    val originName: String?,
    val destinationName: String?,
    /** Segundos desde a meia-noite do [serviceDate] (podem passar de 24h). */
    val arrSeconds: Int?,
    val depSeconds: Int?,
    val platform: String?,
    val originCode: String? = null,
    val destinationCode: String? = null,
    /** Dia em que o comboio partiu (ISO). */
    val serviceDate: String? = null,
    val isOrigin: Boolean = false,
    val isDestination: Boolean = false,
) {
    /** Hora real da passagem (partida, ou chegada no destino). */
    fun at(): java.time.LocalDateTime? {
        val d = serviceDate?.let { runCatching { java.time.LocalDate.parse(it) }.getOrNull() } ?: return null
        val s = (if (isDestination) arrSeconds ?: depSeconds else depSeconds ?: arrSeconds) ?: return null
        return d.atStartOfDay().plusSeconds(s.toLong())
    }
}

/** Hora de outro comboio numa estação partilhada (para prever cruzamentos). */
@Immutable
data class CandidateStop(
    val train: Int,
    val category: ServiceCategory,
    val headsign: String?,
    val seq: Int,
    val code: String,
    val arrSeconds: Int?,
    val depSeconds: Int?,
)

@Immutable
data class TrainReliability(
    val daysObserved: Int,
    val daysCancelled: Int,
    val onTimePct: Double?,
    val avgFinalDelay: Int?,
    val p90FinalDelay: Int?,
    val maxFinalDelay: Int?,
    val firstDay: String?,
)

/** Pontualidade num dia da semana (1 = segunda … 7 = domingo; feriados contam como domingo). */
@Immutable
data class WeekdayReliability(val dow: Int, val runs: Int, val cancelled: Int, val onTimePct: Double?, val avgFinalDelay: Int?)

@Immutable
data class StationDelay(val seq: Int, val code: String, val name: String, val samples: Int, val avgDelay: Int?, val p90Delay: Int?)

@Immutable
data class CategoryReliability(
    val category: ServiceCategory,
    val trains: Int,
    val runs: Int,
    val cancelled: Int,
    val onTimePct: Double?,
    val avgFinalDelay: Int?,
)

@Immutable
data class RouteReliability(
    val a: String,
    val aName: String,
    val b: String,
    val bName: String,
    val categories: List<ServiceCategory>,
    val trains: Int,
    val runs: Int,
    val cancelled: Int,
    val onTimePct: Double?,
    val avgFinalDelay: Int?,
    val p90FinalDelay: Int?,
)

@Immutable
data class RouteTrain(
    val train: Int,
    val category: ServiceCategory,
    val originName: String?,
    val destinationName: String?,
    val runs: Int,
    val cancelled: Int,
    val onTimePct: Double?,
    val avgFinalDelay: Int?,
)

@Immutable
data class WorstTrain(val train: Int, val category: ServiceCategory, val runs: Int, val onTimePct: Double?, val avgFinalDelay: Int?)

@Immutable
data class Cancellation(val train: Int, val category: ServiceCategory?)

/** Paragem já feita segundo o feed GTFS-RT (hora real e linha usada). */
@Immutable
data class RtStopUpdate(
    val seq: Int,
    val code: String,
    val platform: String?,
    val arrDelay: Int?,
    val depDelay: Int?,
    val arrEpoch: Long?,
    val depEpoch: Long?,
)

// ---------- Pontualidade (1.14): regra única a horas / moderado / elevado / severo ----------

/** Contagens pelas categorias da regra única, em paragens (comboio) ou partidas (estação). */
@Immutable
data class DelayCounts(
    val total: Int,
    val onTime: Int,
    val moderate: Int,
    val high: Int,
    val severe: Int,
    val avgDelay: Int?,
    val maxDelay: Int?,
) {
    val onTimePct: Double? get() = if (total > 0) 100.0 * onTime / total else null
}

@Immutable
data class ServicePunctuality(val category: ServiceCategory, val trains: Int, val departures: Int, val onTimePct: Double?, val avgDelay: Int?, val highPct: Double?)

/** Últimos [windowDays] dias contra os [windowDays] anteriores. */
@Immutable
data class PunctualityTrend(val windowDays: Int, val curPct: Double?, val curAvg: Int?, val prevPct: Double?, val prevAvg: Int?)

@Immutable
data class HourPunctuality(val hour: Int, val departures: Int, val onTimePct: Double?, val avgDelay: Int?)

@Immutable
data class WeekdayPunctuality(val dow: Int, val days: Int, val departures: Int, val onTimePct: Double?, val avgDelay: Int?)

@Immutable
data class StationRank(val code: String, val name: String, val departures: Int, val onTimePct: Double?, val avgDelay: Int?, val maxDelay: Int?)

@Immutable
data class DayDelay(
    val date: String,
    val avgDelay: Int?,          // média nas paragens
    val stops: Int,
    val maxDelay: Int? = null,   // pior paragem
    val finalDelay: Int? = null, // chegada ao destino (último atraso conhecido)
    val cancelled: Boolean = false,
)

/** Pontualidade da rede num dia (aba "Pontualidade"). */
@Immutable
data class DayPunctuality(val date: String, val departures: Int, val onTimePct: Double?, val avgDelay: Int?)

@Immutable
data class TrainPunctuality(val trips: Int, val counts: DelayCounts, val medianDelay: Int?, val cancelledDays: Int, val days: List<DayDelay>)

/** Probabilidade a partir do histórico: dias observados, dias que correram bem, dias suprimidos. */
@Immutable
data class Odds(val observed: Int, val ok: Int, val cancelled: Int) {
    val total: Int get() = observed + cancelled
    val pct: Double? get() = if (total > 0) 100.0 * ok / total else null
}
