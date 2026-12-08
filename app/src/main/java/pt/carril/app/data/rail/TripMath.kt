package pt.carril.app.data.rail

import kotlin.math.asin
import kotlin.math.cos
import kotlin.math.pow
import kotlin.math.sin
import kotlin.math.sqrt

/** Paragem de "A minha viagem": horas planeadas em segundos desde 1970; coordenadas se houver. */
data class TripStop(val code: String, val name: String, val arr: Long?, val dep: Long?, val lat: Double? = null, val lon: Double? = null) {
    val time: Long? get() = dep ?: arr
}

/**
 * Onde vai o comboio dentro de um troço.
 * [passedIndex]: última paragem já feita (-1 antes de partir); [atIndex]: parado nessa paragem agora;
 * [nextIndex]: próxima paragem (null depois de chegar); [secondsToEnd]: até à última paragem do troço.
 */
data class TripPosition(val passedIndex: Int, val atIndex: Int?, val nextIndex: Int?, val secondsToEnd: Long, val progress: Float)

object TripMath {

    /** "94-02006", "94_2006" → "94-2006" (para comparar códigos de fontes diferentes). */
    fun normCode(code: String?): String? {
        val parts = code?.replace('_', '-')?.split('-') ?: return null
        if (parts.size != 2) return code
        val a = parts[0].toLongOrNull() ?: return code
        val b = parts[1].toLongOrNull() ?: return code
        return "$a-$b"
    }

    /** Índice da paragem com o código [code], ou null. */
    fun indexOf(stops: List<TripStop>, code: String?): Int? {
        val n = normCode(code) ?: return null
        return stops.indexOfFirst { normCode(it.code) == n }.takeIf { it >= 0 }
    }

    /**
     * Estima a posição pelo horário + [delaySec] (o último atraso conhecido) à hora [now].
     * [liveIndex]: última estação indicada pelo tempo real (se houver dados frescos, manda);
     * [gpsIndex]: estação onde o GPS diz que estás ou por onde já passaste.
     * Sem tempo real (túnel, sem rede), conta o que for mais à frente: horário, GPS ou o último visto.
     */
    fun estimate(
        stops: List<TripStop>,
        delaySec: Int,
        now: Long,
        liveIndex: Int? = null,
        liveFresh: Boolean = false,
        gpsIndex: Int? = null,
    ): TripPosition {
        require(stops.size >= 2) { "Troço sem paragens" }
        val d = delaySec.coerceAtLeast(-120)
        fun estArr(i: Int) = (stops[i].arr ?: stops[i].dep ?: 0L) + d
        fun estDep(i: Int) = (stops[i].dep ?: stops[i].arr ?: 0L) + d
        val bySchedule = stops.indices.lastOrNull { estDep(it) <= now } ?: -1
        val passed = if (liveFresh && liveIndex != null) {
            maxOf(liveIndex, gpsIndex ?: -1)
        } else {
            maxOf(bySchedule, gpsIndex ?: -1, liveIndex ?: -1)
        }.coerceIn(-1, stops.lastIndex)
        // Parado na estação: entre a chegada e a partida previstas da paragem seguinte à última feita.
        val candidate = (passed + 1).takeIf { it <= stops.lastIndex }
        val atIndex = when {
            candidate != null && now >= estArr(candidate) && now < estDep(candidate) -> candidate
            liveFresh && liveIndex != null && liveIndex == passed && now < estDep(passed) -> passed
            else -> null
        }
        val doneTo = atIndex ?: passed
        val next = (doneTo + 1).takeIf { it <= stops.lastIndex && passed < stops.lastIndex }
        val end = estArr(stops.lastIndex)
        val start = estDep(0)
        val progress = if (end <= start) 1f else ((now - start).toFloat() / (end - start)).coerceIn(0f, 1f)
        return TripPosition(passed, atIndex, next, (end - now).coerceAtLeast(0), progress)
    }

    /**
     * O utilizador já saiu da 1.ª paragem do troço (D1)? Nunca antes da hora de partida prevista
     * (+ atraso). Com GPS ([movedAway] não nulo), só quando ele mostra movimento no sentido do
     * percurso: afastou-se da estação ou já passou na paragem seguinte ([gpsIndex] ≥ 1).
     * Sem GPS, conta a hora.
     */
    fun departed(stops: List<TripStop>, delaySec: Int, now: Long, gpsIndex: Int?, movedAway: Boolean?): Boolean {
        val dep = (stops.first().dep ?: stops.first().arr ?: return true) + delaySec.coerceAtLeast(0)
        if (now < dep) return false
        return movedAway == null || movedAway || (gpsIndex ?: -1) >= 1
    }

    /** Distância aproximada entre paragens seguidas (em linha reta, + 12 % pelas curvas da linha). */
    fun distanceKm(stops: List<TripStop>): Double? {
        val pts = stops.mapNotNull { s -> if (s.lat != null && s.lon != null) s.lat to s.lon else null }
        if (pts.size < 2) return null
        // shortcut: linha reta entre paragens × 1,12; trocar pelo traçado da RailNetwork se for preciso mais rigor.
        return pts.zipWithNext().sumOf { (a, b) -> haversineKm(a.first, a.second, b.first, b.second) } * 1.12
    }

    fun haversineKm(lat1: Double, lon1: Double, lat2: Double, lon2: Double): Double {
        val r = 6371.0
        val dLat = Math.toRadians(lat2 - lat1)
        val dLon = Math.toRadians(lon2 - lon1)
        val a = sin(dLat / 2).pow(2) + cos(Math.toRadians(lat1)) * cos(Math.toRadians(lat2)) * sin(dLon / 2).pow(2)
        return 2 * r * asin(sqrt(a))
    }

    /** Paragem mais próxima do GPS, se estiver a menos de [maxKm]. */
    fun nearestStop(stops: List<TripStop>, lat: Double, lon: Double, maxKm: Double = 0.4): Int? =
        stops.indices
            .filter { stops[it].lat != null && stops[it].lon != null }
            .minByOrNull { haversineKm(lat, lon, stops[it].lat!!, stops[it].lon!!) }
            ?.takeIf { haversineKm(lat, lon, stops[it].lat!!, stops[it].lon!!) <= maxKm }
}
