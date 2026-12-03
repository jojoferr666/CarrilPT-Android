package pt.carril.app.data.model

import androidx.compose.runtime.Immutable
import androidx.compose.ui.graphics.Color
import pt.carril.app.ui.theme.ServiceColors

@Immutable
data class Entity(val code: String, val name: String)

enum class VehicleStatus(val label: String) {
    NOT_STARTED("Por iniciar"),
    AT_ORIGIN("Na origem"),
    IN_TRANSIT("Em circulação"),
    NEAR_NEXT("A chegar"),
    AT_STATION("Na estação"),
    COMPLETED("Terminado"),
    CANCELLED("Suprimido"),
    UNKNOWN("Desconhecido");

    val isRunning: Boolean get() = this == IN_TRANSIT || this == NEAR_NEXT || this == AT_STATION || this == AT_ORIGIN

    companion object {
        fun from(raw: String?): VehicleStatus =
            entries.firstOrNull { it.name.equals(raw?.trim(), ignoreCase = true) } ?: UNKNOWN
    }
}

/** Categoria de serviço, unificada entre a IP e o comboios.live. */
enum class ServiceCategory(val label: String, val short: String, val color: Color, val group: TrainGroup) {
    ALFA("Alfa Pendular", "AP", ServiceColors.AlfaPendular, TrainGroup.PASSENGERS),
    IC("Intercidades", "IC", ServiceColors.Intercidades, TrainGroup.PASSENGERS),
    INTERNACIONAL("Internacional", "IN", ServiceColors.Internacional, TrainGroup.PASSENGERS),
    IR("InterRegional", "IR", ServiceColors.InterRegional, TrainGroup.PASSENGERS),
    REGIONAL("Regional", "R", ServiceColors.Regional, TrainGroup.PASSENGERS),
    URBANO("Urbano", "U", ServiceColors.Urbano, TrainGroup.PASSENGERS),
    FERTAGUS("Fertagus", "FT", ServiceColors.Fertagus, TrainGroup.PASSENGERS),
    ESPECIAL("Especial", "E", ServiceColors.Especial, TrainGroup.PASSENGERS),
    MERCADORIAS("Mercadorias", "M", ServiceColors.Mercadorias, TrainGroup.FREIGHT),
    SERVICO("Serviço", "S", ServiceColors.Outro, TrainGroup.SERVICE),
    OUTRO("Outro", "?", ServiceColors.Outro, TrainGroup.PASSENGERS);

    companion object {
        fun from(service: String?, operator: String? = null, agencyId: String? = null): ServiceCategory {
            val s = service.orEmpty().uppercase()
            val op = operator.orEmpty().uppercase()
            return when {
                agencyId.equals("FT", true) || op.contains("FERTAGUS") || s.contains("FERTAGUS") || s == "FT" -> FERTAGUS
                op.contains("MEDWAY") || op.contains("TAKARGO") || op.contains("CAPTRAIN") ||
                    s.contains("MERCADORIA") || op.contains("MERCADORIA") -> MERCADORIAS
                s.contains("ALFA") || s == "AP" || s == "1" -> ALFA
                s.contains("INTERCIDADE") || s == "IC" -> IC
                s.contains("INTERNACIONAL") || s == "IN" || s.contains("CELTA") -> INTERNACIONAL
                s.contains("INTERREGIONAL") || s == "IR" -> IR
                s.contains("REGIONAL") || s == "R" -> REGIONAL
                s.contains("URB") || s.contains("SUBUR") || s == "U" -> URBANO
                s.contains("ESPECIAL") || s.contains("HIST") || s.contains("TURIST") -> ESPECIAL
                s.contains("SERVI") || s.contains("MARCHA") || s.contains("VAZIO") -> SERVICO
                else -> OUTRO
            }
        }
    }
}

enum class TrainGroup(val label: String) { PASSENGERS("Passageiros"), FREIGHT("Mercadorias"), SERVICE("Serviço") }

/** Comboio em tempo real (comboios.live). */
@Immutable
data class LiveVehicle(
    val agencyId: String,
    val trainNumber: Int,
    val runDate: String?,
    val delaySeconds: Int?,
    val speedKmh: Double?,
    val occupancy: Int?,
    val lastStation: String?,
    val latitude: Double?,
    val longitude: Double?,
    val status: VehicleStatus,
    val timestamp: Long?,
    val hasDisruptions: Boolean,
    val units: List<String>,
    val service: Entity?,
    val origin: Entity?,
    val destination: Entity?,
    val bearing: Double?,
    val platform: String?,
    /** N.º de carruagens (Fertagus: 4 = composição curta, 8 = longa). */
    val carriages: Int? = null,
    /** A ocupação é a prevista para este comboio, não medida agora (Fertagus). */
    val occupancyPlanned: Boolean = false,
    /** Posição calculada pelo horário entre estações (sem GPS). */
    val positionEstimated: Boolean = false,
) {
    val hasPosition: Boolean get() = latitude != null && longitude != null && latitude != 0.0
    val category: ServiceCategory get() = ServiceCategory.from(service?.name ?: service?.code, agencyId = agencyId)
    val key: String get() = "$agencyId-$trainNumber"
}

@Immutable
data class LiveStation(
    val code: String,
    val name: String,
    val latitude: Double?,
    val longitude: Double?,
    val railways: List<String>,
) {
    /** Código CP "94-31039" -> NodeID da IP 9431039. */
    val ipNodeId: Long? get() = StationIds.codeToNodeId(code)
}

object StationIds {
    fun codeToNodeId(code: String): Long? {
        val parts = code.split('-')
        if (parts.size != 2) return null
        val country = parts[0].toLongOrNull() ?: return null
        val local = parts[1].toLongOrNull() ?: return null
        return country * 100_000 + local
    }

    fun nodeIdToCode(nodeId: Long): String = "${nodeId / 100_000}-${nodeId % 100_000}"

    /** Compara códigos ignorando zeros à esquerda ("94-02006" == "94-2006"). */
    fun same(a: String?, b: String?): Boolean {
        if (a == null || b == null) return false
        if (a == b) return true
        val na = codeToNodeId(a) ?: return false
        return na == codeToNodeId(b)
    }
}

@Immutable
data class LiveStats(
    val cancelled: Int,
    val running: Int,
    val avgSpeed: Double?,
    val avgDelaySeconds: Double?,
    val maxDelaySeconds: Int?,
    val maxRunningDelaySeconds: Int?,
    val trainsWithOccupancy: Int?,
)

/** Próximas chegadas/partidas de uma estação segundo o comboios.live. */
@Immutable
data class LiveArrival(
    val trainNumber: Int,
    val service: Entity?,
    val origin: Entity?,
    val destination: Entity?,
    val arrivalTime: String?,
    val departureTime: String?,
    val platform: String?,
    val delayMinutes: Int?,
    val occupancy: Int?,
    val suppressed: Boolean,
    val eta: String?,
    val etd: String?,
) {
    val category: ServiceCategory get() = ServiceCategory.from(service?.name ?: service?.code)
}

// ---------- Infraestruturas de Portugal ----------

@Immutable
data class IpStation(val nodeId: Long, val name: String)

@Immutable
data class BoardEntry(
    val trainNumber: Int,
    val secondNumber: Int?,
    val time: String,
    val date: String?,
    val originId: Long?,
    val originName: String,
    val destinationId: Long?,
    val destinationName: String,
    val operator: String?,
    val serviceType: String?,
    val observations: String?,
    val passed: Boolean,
    /** Linha (plataforma) prevista, quando vem do GTFS. */
    val platform: String? = null,
    /** Hora real (epoch s) para ordenar; [date] é o dia de serviço (pode ser a véspera). */
    val at: Long? = null,
) {
    val category: ServiceCategory get() = ServiceCategory.from(serviceType, operator)
    val expectedTime: String? get() = observations?.takeIf { it.contains("prevista", true) }?.let { pt.carril.app.util.TimeUtils.extractTime(it) }
    val suppressed: Boolean get() = observations?.contains("suprim", true) == true
    val delayMinutes: Int?
        get() {
            val exp = pt.carril.app.util.TimeUtils.parseHHmm(expectedTime) ?: return null
            val sch = pt.carril.app.util.TimeUtils.parseHHmm(time) ?: return null
            return pt.carril.app.util.TimeUtils.minutesBetween(sch, exp)
        }
}

enum class BoardDirection(val label: String) { DEPARTURES("Partidas"), ARRIVALS("Chegadas"), ALL("Todos") }

@Immutable
data class StationBoard(
    val stationName: String,
    val departures: List<BoardEntry>,
    val arrivals: List<BoardEntry>,
)

@Immutable
@kotlinx.serialization.Serializable
data class TrainStop(
    val nodeId: Long?,
    val name: String,
    val scheduled: String?,
    val passed: Boolean,
    val observations: String?,
) {
    val expected: String? get() = observations?.takeIf { it.contains("prevista", true) }?.let { pt.carril.app.util.TimeUtils.extractTime(it) }
    val suppressed: Boolean get() = observations?.contains("suprim", true) == true
    val stationCode: String? get() = nodeId?.let { StationIds.nodeIdToCode(it) }
}

@Immutable
@kotlinx.serialization.Serializable
data class TrainSchedule(
    val trainNumber: Int,
    val date: String,
    val origin: String?,
    val destination: String?,
    val departure: String?,
    val arrival: String?,
    val duration: String?,
    val operator: String?,
    val serviceType: String?,
    val situation: String?,
    val stops: List<TrainStop>,
) {
    val category: ServiceCategory get() = ServiceCategory.from(serviceType, operator)
    val suppressed: Boolean get() = situation?.contains("suprim", true) == true || (stops.isNotEmpty() && stops.all { it.suppressed })
}

// ---------- trainstatus.pt (página pública) ----------

@Immutable
data class Occurrence(val trainNumber: Int?, val text: String, val author: String?)

@Immutable
data class TrainStatusHome(
    val occurrences: List<Occurrence>,
    val contributions: List<String>,
    val topTrains: List<String>,
    val topStations: List<String>,
    val rollingStock: List<String>,
)
