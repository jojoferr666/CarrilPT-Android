package pt.carril.app.data.repo

import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.async
import kotlinx.coroutines.awaitAll
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import pt.carril.app.data.model.Entity
import pt.carril.app.data.model.LiveVehicle
import pt.carril.app.data.model.ServiceCategory
import pt.carril.app.data.model.TrainGroup
import pt.carril.app.data.model.TrainSchedule
import pt.carril.app.data.model.VehicleStatus
import pt.carril.app.data.rail.LatLon
import pt.carril.app.data.rail.RailGraph
import pt.carril.app.data.rail.RailNetwork
import pt.carril.app.data.rail.TrainRouter
import pt.carril.app.data.rail.serviceBase
import pt.carril.app.util.TimeUtils
import java.time.LocalDate
import java.time.LocalDateTime

/**
 * Mercadorias e serviço não têm GPS público: estima-se a posição pelo horário da IP (B3).
 * Os comboios vêm dos quadros de algumas estações por onde passa a maioria (a cada 10 min); a
 * posição é interpolada no tempo entre as paragens com hora, ao longo do percurso pela via.
 */
class FreightEstimator(
    private val rail: RailRepository,
    private val live: LiveRepository,
    private val network: RailNetwork,
) {
    private val mutex = Mutex()
    private var trainsAt = 0L
    private var trains: Set<Pair<Int, LocalDate>> = emptySet()
    private val schedules = HashMap<Pair<Int, LocalDate>, TrainSchedule?>()
    private val paths = HashMap<Pair<Int, LocalDate>, List<List<LatLon>>>()

    suspend fun estimate(): List<LiveVehicle> = mutex.withLock {
        val now = System.currentTimeMillis() / 1000
        if (System.currentTimeMillis() - trainsAt > 10 * 60_000) {
            trains = runCatching { discover() }.getOrNull() ?: trains
            trainsAt = System.currentTimeMillis()
            // Só os de hoje e de ontem (depois da meia-noite) ficam guardados.
            val keep = setOf(TimeUtils.today(), TimeUtils.today().minusDays(1))
            schedules.keys.filter { it.second !in keep }.forEach { schedules.remove(it); paths.remove(it) }
        }
        coroutineScope {
            trains.filter { it !in schedules }.map { k -> async { k to runCatching { rail.train(k.first, k.second) }.getOrNull() } }
                .awaitAll().forEach { (k, s) -> schedules[k] = s }
        }
        val graph = network.graph.value
        trains.mapNotNull { k -> schedules[k]?.let { s -> runCatching { position(k, s, now, graph) }.getOrNull() } }
    }

    /** Mercadorias e serviço nas estações por onde passa a maioria, das últimas 4 h à próxima meia hora. */
    private suspend fun discover(): Set<Pair<Int, LocalDate>> = coroutineScope {
        val stations = live.ensureStations()
        val from = LocalDateTime.now(TimeUtils.Lisbon).minusHours(4)
        HUBS.mapNotNull { name -> stations.firstOrNull { it.name.equals(name, true) }?.ipNodeId }
            .map { node -> async { runCatching { rail.freightAndService(node, from, 5) }.getOrNull() } }
            .awaitAll().filterNotNull()
            .flatMap { b -> b.departures + b.arrivals }
            .filter { it.category.group != TrainGroup.PASSENGERS && !it.suppressed }
            .mapTo(HashSet()) { e -> e.trainNumber to (e.date?.let { TimeUtils.parseRunDate(it) } ?: TimeUtils.today()) }
    }

    private suspend fun position(k: Pair<Int, LocalDate>, s: TrainSchedule, now: Long, graph: RailGraph?): LiveVehicle? {
        val base = serviceBase(k.second)
        // Horas absolutas das paragens (a IP só dá hora em algumas); passa a meia-noite se andar para trás.
        var add = 0L
        var prev = -1L
        val times = s.stops.map { st ->
            val t = TimeUtils.parseHHmm(st.expected ?: st.scheduled) ?: return@map null
            var v = base + t.toSecondOfDay() + add
            if (prev >= 0 && v < prev - 6 * 3600) { add += 86_400; v += 86_400 }
            prev = v
            v
        }
        val timed = times.indices.filter { times[it] != null }
        if (timed.size < 2) return null
        val a = timed.lastOrNull { times[it]!! <= now } ?: return null
        val b = timed.firstOrNull { it > a } ?: return null   // já terminou
        val pathSegments = paths[k] ?: withContext(Dispatchers.Default) { route(s, graph) }.also { paths[k] = it }
        val line = (a until b).flatMap { pathSegments.getOrNull(it).orEmpty() }
        if (line.size < 2) return null
        val f = ((now - times[a]!!).toDouble() / (times[b]!! - times[a]!!).coerceAtLeast(1)).coerceIn(0.0, 1.0)
        val p = pointAt(line, f)
        val cat = s.category
        return LiveVehicle(
            agencyId = "IP", trainNumber = s.trainNumber, runDate = k.second.toString(), delaySeconds = null,
            speedKmh = null, occupancy = null, lastStation = s.stops[a].stationCode, latitude = p.lat, longitude = p.lon,
            status = VehicleStatus.IN_TRANSIT, timestamp = now, hasDisruptions = false, units = emptyList(),
            service = Entity(cat.short, cat.label),
            origin = s.origin?.let { Entity("", it) }, destination = s.destination?.let { Entity("", it) },
            bearing = null, platform = null, positionEstimated = true,
        )
    }

    /** Percurso pela via entre paragens (como na página do comboio). */
    private fun route(s: TrainSchedule, graph: RailGraph?): List<List<LatLon>> {
        val stations = live.stations.value
        val stops = s.stops.map { st ->
            val station = live.station(st.nodeId)
            TrainRouter.Stop(
                st.stationCode,
                if (station?.latitude != null && station.longitude != null) LatLon(station.latitude, station.longitude) else graph?.pointNamed(st.name),
                station?.railways.orEmpty(),
                approx = station?.latitude == null,
            )
        }
        val points = stations.mapNotNull { x ->
            if (x.latitude != null && x.longitude != null) TrainRouter.StationPoint(x.code, x.name, LatLon(x.latitude, x.longitude), x.railways) else null
        }
        return TrainRouter.route(graph, stops, points).segments
    }

    companion object {
        /** Estações por onde passa a maioria das mercadorias e marchas de serviço. */
        private val HUBS = listOf("Entroncamento", "Pampilhosa", "Alfarelos", "Setil", "Pinhal Novo", "Funcheira", "Contumil", "Abrantes")

        /** Ponto a [f] (0..1) do comprimento de [line]. */
        fun pointAt(line: List<LatLon>, f: Double): LatLon {
            val lens = line.zipWithNext { p, q -> RailGraph.distance(p.lat, p.lon, q.lat, q.lon) }
            var target = lens.sum() * f
            lens.forEachIndexed { i, len ->
                if (target <= len && len > 0) {
                    val t = target / len
                    return LatLon(line[i].lat + (line[i + 1].lat - line[i].lat) * t, line[i].lon + (line[i + 1].lon - line[i].lon) * t)
                }
                target -= len
            }
            return line.last()
        }
    }
}
