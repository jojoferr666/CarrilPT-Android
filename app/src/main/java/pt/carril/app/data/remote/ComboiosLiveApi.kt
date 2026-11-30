package pt.carril.app.data.remote

import kotlinx.coroutines.Deferred
import kotlinx.coroutines.async
import kotlinx.coroutines.coroutineScope
import kotlinx.serialization.json.JsonObject
import okhttp3.HttpUrl
import okhttp3.HttpUrl.Companion.toHttpUrl
import pt.carril.app.data.model.Entity
import pt.carril.app.data.model.LiveArrival
import pt.carril.app.data.model.LiveStation
import pt.carril.app.data.model.LiveStats
import pt.carril.app.data.model.LiveVehicle
import pt.carril.app.data.model.VehicleStatus
import pt.carril.app.util.arr
import pt.carril.app.util.bool
import pt.carril.app.util.child
import pt.carril.app.util.double
import pt.carril.app.util.int
import pt.carril.app.util.list
import pt.carril.app.util.long
import pt.carril.app.util.obj
import pt.carril.app.util.parseJson
import pt.carril.app.util.str
import pt.carril.app.util.stringList

/**
 * Cliente das rotas públicas do comboios.live (projeto open-source joaodcp/cp-rt-ui).
 * Fornece posições em tempo real (CP + Fertagus), estações com coordenadas,
 * estatísticas e próximas chegadas por estação.
 */
class ComboiosLiveApi(private val baseUrl: String = BASE_URL) {

    private fun url(path: String): HttpUrl.Builder = "$baseUrl$path".toHttpUrl().newBuilder()

    private val headers = mapOf("Accept" to "application/json", "Referer" to "$baseUrl/")

    suspend fun vehicles(includeFertagus: Boolean): List<LiveVehicle> = coroutineScope {
        val cp = async { fetchVehicles(url("/api/vehicles").build()) }
        val extra: Deferred<List<LiveVehicle>>? = if (includeFertagus) async {
            runCatching {
                fetchVehicles(
                    url("/api/vehicles")
                        .addQueryParameter("excludes", "defaultAgencies")
                        .addQueryParameter("includes", "extraAgencies")
                        .build()
                )
            }.getOrDefault(emptyList())
        } else null
        val all = cp.await() + (extra?.await() ?: emptyList())
        all.distinctBy { it.key }
    }

    private suspend fun fetchVehicles(url: HttpUrl): List<LiveVehicle> {
        val root = parseJson(Http.get(url, headers))
        val array = root.obj()?.list("vehicles") ?: root.arr() ?: return emptyList()
        return array.mapNotNull { it.obj()?.toVehicle() }
    }

    suspend fun stations(): List<LiveStation> {
        val root = parseJson(Http.get(url("/api/stations").build(), headers))
        val array = root.obj()?.list("stations") ?: root.arr() ?: return emptyList()
        return array.mapNotNull { el ->
            val o = el.obj() ?: return@mapNotNull null
            val code = o.str("code") ?: return@mapNotNull null
            LiveStation(
                code = code,
                name = o.str("designation") ?: code,
                latitude = o.double("latitude"),
                longitude = o.double("longitude"),
                railways = o.stringList("railways"),
            )
        }.distinctBy { it.code }
    }

    suspend fun stats(): LiveStats {
        val o = parseJson(Http.get(url("/api/stats").build(), headers)).obj() ?: JsonObject(emptyMap())
        return LiveStats(
            cancelled = o.int("cancelled") ?: 0,
            running = o.int("running") ?: 0,
            avgSpeed = o.double("avgSpeed"),
            avgDelaySeconds = o.double("avgDelay"),
            maxDelaySeconds = o.int("maxDelay"),
            maxRunningDelaySeconds = o.int("maxRunningDelay"),
            trainsWithOccupancy = o.int("trainsSupportingOccupancyData"),
        )
    }

    suspend fun arrivals(stationCode: String): List<LiveArrival> {
        val root = parseJson(Http.get(url("/api/stations/$stationCode/arrivals").build(), headers))
        val array = root.obj()?.list("arrivals") ?: root.arr() ?: return emptyList()
        return array.mapNotNull { el ->
            val o = el.obj() ?: return@mapNotNull null
            val number = o.int("trainNumber") ?: return@mapNotNull null
            val suppression = o.child("supression") ?: o.child("suppression")
            LiveArrival(
                trainNumber = number,
                service = o.child("trainService")?.toEntity(),
                origin = o.child("trainOrigin")?.toEntity(),
                destination = o.child("trainDestination")?.toEntity(),
                arrivalTime = o.str("arrivalTime"),
                departureTime = o.str("departureTime"),
                platform = o.str("platform")?.takeIf { it != "0" },
                delayMinutes = o.int("delay")?.takeIf { it >= 0 },
                occupancy = o.int("occupancy")?.takeIf { it > 0 },
                suppressed = suppression != null,
                eta = o.str("ETA"),
                etd = o.str("ETD"),
            )
        }
    }

    /** Ocupação prevista (1 baixa, 2 média, 3 alta) — só comboios CP. */
    suspend fun tripOccupancy(trainNumber: Int): Int? = runCatching {
        parseJson(Http.get(url("/api/trips/$trainNumber").build(), headers)).obj()?.int("occupancy")
    }.getOrNull()?.takeIf { it in 1..3 }

    private fun JsonObject.toEntity(): Entity? {
        val code = str("code") ?: return null
        return Entity(code, str("designation") ?: code)
    }

    private fun JsonObject.toVehicle(): LiveVehicle? {
        val number = int("trainNumber") ?: return null
        val agency = str("agencyId") ?: "CP"
        return LiveVehicle(
            agencyId = agency,
            trainNumber = number,
            runDate = str("runDate")?.let { raw -> pt.carril.app.util.TimeUtils.parseRunDate(raw)?.toString() ?: raw },
            delaySeconds = int("delay"),
            speedKmh = double("speed"),
            occupancy = int("occupancy"),
            lastStation = str("lastStation"),
            latitude = double("latitude"),
            longitude = double("longitude"),
            status = VehicleStatus.from(str("status")),
            timestamp = long("timestamp"),
            hasDisruptions = bool("hasDisruptions") ?: false,
            units = stringList("units"),
            service = child("service")?.toEntity(),
            origin = child("origin")?.toEntity(),
            destination = child("destination")?.toEntity(),
            bearing = double("bearing"),
            platform = str("lastStationPlatform")?.takeIf { it != "0" },
        )
    }

    companion object {
        const val BASE_URL = "https://comboios.live"
    }
}
