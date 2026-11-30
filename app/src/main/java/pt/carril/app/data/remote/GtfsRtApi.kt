package pt.carril.app.data.remote

import kotlinx.coroutines.async
import kotlinx.coroutines.coroutineScope
import okhttp3.HttpUrl.Companion.toHttpUrl
import pt.carril.app.data.model.RtStopUpdate
import pt.carril.app.util.TimeUtils
import pt.carril.app.util.child
import pt.carril.app.util.double
import pt.carril.app.util.int
import pt.carril.app.util.list
import pt.carril.app.util.long
import pt.carril.app.util.obj
import pt.carril.app.util.parseJson
import pt.carril.app.util.str

/** Posição de um comboio segundo o feed GTFS-RT. */
data class RtVehicle(
    val train: Int,
    val runDate: String?,
    val latitude: Double?,
    val longitude: Double?,
    val bearing: Double?,
    /** IN_TRANSIT_TO, STOPPED_AT ou INCOMING_AT. */
    val currentStatus: String?,
    val stopSequence: Int?,
    /** Código da estação ("94-31039") a que se refere o estado. */
    val stopCode: String?,
    val timestamp: Long?,
)

data class RtTrip(
    val train: Int,
    val runDate: String?,
    val cancelled: Boolean,
    val stops: List<RtStopUpdate>,
) {
    /** Atraso atual: o da última paragem feita. */
    val delaySeconds: Int? get() = stops.maxByOrNull { it.seq }?.let { it.depDelay ?: it.arrDelay }
}

data class RtSnapshot(val vehicles: List<RtVehicle>, val trips: Map<Int, RtTrip>)

/**
 * Feed GTFS-RT não oficial da CP (projeto cp-gtfs-enhanced): posições e horas reais.
 * Usa a versão JSON das rotas (sem "/pb"), com a linha (plataforma) de cada paragem.
 */
class GtfsRtApi(private val baseUrl: String = BASE_URL) {

    suspend fun snapshot(): RtSnapshot = coroutineScope {
        val vp = async { Http.get("$baseUrl/vehicle-positions".toHttpUrl(), mapOf("Accept" to "application/json")) }
        val tu = async {
            runCatching {
                Http.get("$baseUrl/trip-updates?includes=platforms".toHttpUrl(), mapOf("Accept" to "application/json"))
            }.getOrNull()
        }
        RtSnapshot(parseVehicles(vp.await()), tu.await()?.let(::parseTrips).orEmpty())
    }

    companion object {
        const val BASE_URL = "https://cp-gtfsrt.jdcp.workers.dev"

        /** "94_39164_2" -> ("94-39164", "2"); "94_39164_0" -> ("94-39164", null). */
        fun splitStopId(stopId: String?): Pair<String?, String?> {
            if (stopId.isNullOrBlank()) return null to null
            val p = stopId.split('_')
            if (p.size < 2) return stopId to null
            val code = "${p[0]}-${p[1]}"
            val platform = p.getOrNull(2)?.takeIf { it.isNotBlank() && it != "0" }
            return code to platform
        }

        private fun trainOf(tripId: String?): Int? = tripId?.substringBefore('_')?.toIntOrNull()

        fun parseVehicles(text: String): List<RtVehicle> {
            val root = parseJson(text).obj() ?: return emptyList()
            return root.list("entity").orEmpty().mapNotNull { el ->
                val v = el.obj()?.child("vehicle") ?: return@mapNotNull null
                val trip = v.child("trip")
                val train = trainOf(trip?.str("tripId")) ?: v.child("vehicle")?.str("label")?.toIntOrNull() ?: return@mapNotNull null
                val pos = v.child("position")
                RtVehicle(
                    train = train,
                    runDate = TimeUtils.parseRunDate(trip?.str("startDate"))?.toString(),
                    latitude = pos?.double("latitude"),
                    longitude = pos?.double("longitude"),
                    bearing = pos?.double("bearing"),
                    currentStatus = v.str("currentStatus"),
                    stopSequence = v.int("currentStopSequence"),
                    stopCode = splitStopId(v.str("stopId")).first,
                    timestamp = v.long("timestamp"),
                )
            }
        }

        fun parseTrips(text: String): Map<Int, RtTrip> {
            val root = parseJson(text).obj() ?: return emptyMap()
            val out = HashMap<Int, RtTrip>()
            root.list("entity").orEmpty().forEach { el ->
                val tu = el.obj()?.child("tripUpdate") ?: return@forEach
                val trip = tu.child("trip")
                val train = trainOf(trip?.str("tripId")) ?: return@forEach
                val stops = tu.list("stopTimeUpdate").orEmpty().mapNotNull { s ->
                    val o = s.obj() ?: return@mapNotNull null
                    val (code, platform) = splitStopId(o.str("stopId"))
                    RtStopUpdate(
                        seq = o.int("stopSequence") ?: return@mapNotNull null,
                        code = code ?: return@mapNotNull null,
                        platform = platform,
                        arrDelay = o.child("arrival")?.int("delay"),
                        depDelay = o.child("departure")?.int("delay"),
                        arrEpoch = o.child("arrival")?.long("time"),
                        depEpoch = o.child("departure")?.long("time"),
                    )
                }.sortedBy { it.seq }
                val rt = RtTrip(
                    train = train,
                    runDate = TimeUtils.parseRunDate(trip?.str("startDate"))?.toString(),
                    cancelled = trip?.str("scheduleRelationship").equals("CANCELED", true) ||
                        trip?.str("scheduleRelationship").equals("CANCELLED", true),
                    stops = stops,
                )
                // Se houver duas entradas do mesmo comboio (ex.: dois dias), fica a mais recente.
                val prev = out[train]
                if (prev == null || (rt.runDate ?: "") >= (prev.runDate ?: "")) out[train] = rt
            }
            return out
        }
    }
}
