package pt.carril.app.data.repo

import pt.carril.app.data.model.Entity
import pt.carril.app.data.model.LiveVehicle
import pt.carril.app.data.model.StationIds
import pt.carril.app.data.model.TimetableTrip
import pt.carril.app.data.model.VehicleStatus
import pt.carril.app.data.remote.RtSnapshot
import pt.carril.app.data.remote.RtVehicle

/**
 * Junta as duas fontes de tempo real:
 *  - GTFS-RT (feed da CP): posição, estado, atraso e linha de cada paragem;
 *  - comboios.live: velocidade, ocupação, unidades, perturbações e Fertagus (posição estimada).
 * O horário do dia (GTFS, via Supabase) dá categoria, origem e destino aos comboios do GTFS-RT.
 */
object LiveMerge {

    fun merge(
        rt: RtSnapshot?,
        live: List<LiveVehicle>?,
        timetable: Map<Int, TimetableTrip>,
        today: String,
    ): List<LiveVehicle> {
        if (rt == null) return live.orEmpty()
        val cl = live.orEmpty().filter { it.agencyId.equals("CP", true) }.associateBy { it.trainNumber }
        val out = LinkedHashMap<String, LiveVehicle>()

        rt.vehicles.forEach { v ->
            val built = fromRt(v, rt, timetable[v.train], cl[v.train])
            out[built.key] = built
        }
        // Suprimidos (do dia) que não estão a circular.
        rt.trips.values.filter { it.cancelled && (it.runDate == null || it.runDate == today) }.forEach { t ->
            val key = "CP-${t.train}"
            if (key in out) return@forEach
            val tt = timetable[t.train]
            val c = cl[t.train]
            out[key] = LiveVehicle(
                agencyId = "CP", trainNumber = t.train, runDate = t.runDate ?: today, delaySeconds = null,
                speedKmh = null, occupancy = c?.occupancy, lastStation = null, latitude = null, longitude = null,
                status = VehicleStatus.CANCELLED, timestamp = null, hasDisruptions = true, units = c?.units.orEmpty(),
                service = serviceOf(tt) ?: c?.service, origin = originOf(tt) ?: c?.origin,
                destination = destinationOf(tt) ?: c?.destination, bearing = null, platform = null,
            )
        }
        // Tudo o resto do comboios.live (Fertagus, comboios que o GTFS-RT não tem).
        live.orEmpty().forEach { v -> if (v.key !in out) out[v.key] = v }
        return out.values.toList()
    }

    private fun serviceOf(t: TimetableTrip?): Entity? = t?.let { Entity(it.category.short, it.category.label) }
    private fun originOf(t: TimetableTrip?): Entity? =
        t?.originName?.let { Entity(t.originCode ?: it, it) }
    private fun destinationOf(t: TimetableTrip?): Entity? =
        t?.destinationName?.let { Entity(t.destinationCode ?: it, it) }

    private fun fromRt(v: RtVehicle, rt: RtSnapshot, tt: TimetableTrip?, c: LiveVehicle?): LiveVehicle {
        val trip = rt.trips[v.train]?.takeIf { it.runDate == null || v.runDate == null || it.runDate == v.runDate }
        val done = trip?.stops.orEmpty()
        val lastDone = done.maxByOrNull { it.seq }
        // Ainda na origem: sem paragens feitas (com o feed de horas reais disponível) e o veículo
        // refere-se à primeira paragem.
        val atOrigin = rt.trips.isNotEmpty() && done.isEmpty() && (
            (v.stopSequence != null && v.stopSequence <= 0) ||
                (tt?.originCode != null && StationIds.same(v.stopCode, tt.originCode))
        )
        val status = when {
            trip?.cancelled == true -> VehicleStatus.CANCELLED
            atOrigin -> VehicleStatus.AT_ORIGIN
            v.currentStatus.equals("STOPPED_AT", true) -> VehicleStatus.AT_STATION
            v.currentStatus.equals("INCOMING_AT", true) -> VehicleStatus.NEAR_NEXT
            else -> VehicleStatus.IN_TRANSIT
        }
        // "lastStation" = última estação feita (ou onde está parado), como no comboios.live.
        val lastStation = when (status) {
            VehicleStatus.AT_STATION -> v.stopCode ?: lastDone?.code
            VehicleStatus.AT_ORIGIN -> tt?.originCode ?: v.stopCode
            else -> lastDone?.code ?: c?.lastStation
        }
        val platform = when (status) {
            VehicleStatus.AT_STATION -> done.firstOrNull { StationIds.same(it.code, v.stopCode) }?.platform ?: c?.platform
            else -> c?.platform?.takeIf { status == VehicleStatus.AT_ORIGIN }
        }
        val useRtPos = v.latitude != null && v.longitude != null &&
            (c?.timestamp == null || v.timestamp == null || v.timestamp * 1000 >= c.timestamp - 30_000)
        return LiveVehicle(
            agencyId = "CP",
            trainNumber = v.train,
            runDate = v.runDate ?: trip?.runDate ?: c?.runDate,
            delaySeconds = trip?.delaySeconds ?: c?.delaySeconds,
            speedKmh = c?.speedKmh,
            occupancy = c?.occupancy,
            lastStation = lastStation,
            latitude = if (useRtPos) v.latitude else c?.latitude ?: v.latitude,
            longitude = if (useRtPos) v.longitude else c?.longitude ?: v.longitude,
            status = status,
            timestamp = v.timestamp?.let { it * 1000 } ?: c?.timestamp,
            hasDisruptions = c?.hasDisruptions ?: false,
            units = c?.units.orEmpty(),
            service = serviceOf(tt) ?: c?.service,
            origin = originOf(tt) ?: c?.origin,
            destination = destinationOf(tt) ?: c?.destination,
            bearing = if (useRtPos) v.bearing ?: c?.bearing else c?.bearing ?: v.bearing,
            platform = platform,
        )
    }
}
