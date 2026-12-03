package pt.carril.app.data.local

import android.content.Context
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import kotlinx.serialization.Serializable
import pt.carril.app.util.AppJson
import pt.carril.app.util.TimeUtils
import java.io.File
import java.util.UUID

/** Contribuição feita no dispositivo (material circulante e/ou estado personalizado). */
@Serializable
data class Contribution(
    val id: String = UUID.randomUUID().toString(),
    val trainNumber: Int,
    val date: String,
    val units: List<String> = emptyList(),
    val status: String? = null,
    val author: String? = null,
    val createdAt: Long = System.currentTimeMillis(),
)

/** Registo de que uma unidade de material circulante fez um comboio num dia. */
@Serializable
data class UnitSighting(
    val unit: String,
    val trainNumber: Int,
    val date: String,
    val service: String? = null,
    val origin: String? = null,
    val destination: String? = null,
    val source: String = SOURCE_LIVE,
    val seenAt: Long = System.currentTimeMillis(),
    /** Última vez que a unidade foi vista neste serviço (para a duração da viagem). */
    val lastSeenAt: Long = seenAt,
    val agencyId: String = "CP",
) {
    companion object {
        const val SOURCE_LIVE = "tempo real"
        const val SOURCE_CONTRIBUTION = "contribuição"
        const val SOURCE_TRAINSTATUS = "trainstatus.pt"
    }
}

@Serializable
data class SearchEntry(val key: String, val label: String, val date: String, val count: Int = 1, val lastAt: Long = System.currentTimeMillis())

/** Viagem guardada (Percurso). As horas são segundos absolutos (epoch). */
@Serializable
data class SavedStop(val code: String, val name: String, val platform: String? = null, val arr: Long? = null, val dep: Long? = null)

@Serializable
data class SavedLeg(val train: Int, val category: String, val headsign: String? = null, val serviceDate: String, val stops: List<SavedStop>)

@Serializable
data class SavedJourney(val key: String, val legs: List<SavedLeg>, val savedAt: Long = System.currentTimeMillis())

/** Pesquisa de percurso recente. */
@Serializable
data class RouteSearch(val from: String, val fromName: String, val to: String, val toName: String, val lastAt: Long = System.currentTimeMillis())

@Serializable
data class LocalData(
    val contributions: List<Contribution> = emptyList(),
    val sightings: List<UnitSighting> = emptyList(),
    val trainSearches: List<SearchEntry> = emptyList(),
    val stationSearches: List<SearchEntry> = emptyList(),
    val favoriteTrains: List<Int> = emptyList(),
    val favoriteStations: List<String> = emptyList(),
    val savedJourneys: List<SavedJourney> = emptyList(),
    val routeSearches: List<RouteSearch> = emptyList(),
)

/**
 * Armazenamento local simples em JSON (sem base de dados), com escrita atómica.
 * Guarda contribuições, histórico de material circulante observado e pesquisas.
 */
class LocalStore(context: Context, private val scope: CoroutineScope) {

    private val file = File(context.filesDir, "carril_local.json")
    private val mutex = Mutex()
    private val _data = MutableStateFlow(LocalData())
    val data: StateFlow<LocalData> = _data.asStateFlow()
    private val loaded = CompletableDeferred<Unit>()

    init {
        scope.launch(Dispatchers.IO) {
            val stored = runCatching {
                if (file.exists()) AppJson.decodeFromString(LocalData.serializer(), file.readText()) else null
            }.getOrNull()
            if (stored != null) _data.value = stored
            loaded.complete(Unit)
            // Viagens que terminaram há mais de 30 dias saem ao abrir a app (política de privacidade).
            update { d -> d.copy(savedJourneys = recentJourneys(d.savedJourneys)) }
        }
    }

    /** Viagens guardadas que terminaram há menos de 30 dias. */
    private fun recentJourneys(list: List<SavedJourney>): List<SavedJourney> {
        val cutoff = System.currentTimeMillis() / 1000 - 30L * 86_400
        return list.filter { (it.legs.lastOrNull()?.stops?.lastOrNull()?.arr ?: Long.MAX_VALUE) > cutoff }
    }

    private suspend fun update(transform: (LocalData) -> LocalData) {
        loaded.await()
        mutex.withLock {
            val newValue = transform(_data.value)
            if (newValue == _data.value) return
            _data.value = newValue
            withContext(Dispatchers.IO) {
                runCatching {
                    val tmp = File(file.parentFile, file.name + ".tmp")
                    tmp.writeText(AppJson.encodeToString(LocalData.serializer(), newValue))
                    if (!tmp.renameTo(file)) {
                        file.writeText(tmp.readText()); tmp.delete()
                    }
                }
            }
        }
    }

    suspend fun addContribution(c: Contribution) = update { d ->
        val sightings = c.units.map {
            UnitSighting(unit = normalizeUnit(it), trainNumber = c.trainNumber, date = c.date, source = UnitSighting.SOURCE_CONTRIBUTION)
        }
        d.copy(
            contributions = (listOf(c) + d.contributions).take(500),
            sightings = mergeSightings(d.sightings, sightings),
        )
    }

    suspend fun deleteContribution(id: String) = update { d -> d.copy(contributions = d.contributions.filterNot { it.id == id }) }

    suspend fun recordSightings(new: List<UnitSighting>) {
        if (new.isEmpty()) return
        update { d -> d.copy(sightings = mergeSightings(d.sightings, new)) }
    }

    private fun mergeSightings(existing: List<UnitSighting>, new: List<UnitSighting>): List<UnitSighting> {
        if (new.isEmpty()) return existing
        val index = HashMap<Triple<String, Int, String>, Int>()
        existing.forEachIndexed { i, s -> index[Triple(s.unit, s.trainNumber, s.date)] = i }
        val updated = existing.toMutableList()
        val toAdd = ArrayList<UnitSighting>()
        var changed = false
        for (n in new) {
            val key = Triple(n.unit, n.trainNumber, n.date)
            val i = index[key]
            if (i == null) {
                toAdd += n
                index[key] = -1
                changed = true
            } else if (i >= 0 && n.lastSeenAt - updated[i].lastSeenAt > 4 * 60_000) {
                updated[i] = updated[i].copy(
                    lastSeenAt = n.lastSeenAt,
                    origin = updated[i].origin ?: n.origin,
                    destination = updated[i].destination ?: n.destination,
                )
                changed = true
            }
        }
        if (!changed) return existing
        // Mantém um histórico razoável (≈ 90 dias ou 12000 registos).
        val cutoff = TimeUtils.today().minusDays(90).format(TimeUtils.isoDate)
        return (toAdd + updated).filter { it.date >= cutoff }.take(12000)
    }

    suspend fun recordTrainSearch(number: Int, label: String) = update { d ->
        d.copy(trainSearches = bump(d.trainSearches, number.toString(), label))
    }

    suspend fun recordStationSearch(code: String, label: String) = update { d ->
        d.copy(stationSearches = bump(d.stationSearches, code, label))
    }

    private fun bump(list: List<SearchEntry>, key: String, label: String): List<SearchEntry> {
        val today = TimeUtils.today().format(TimeUtils.isoDate)
        val existing = list.firstOrNull { it.key == key && it.date == today }
        val updated = existing?.copy(count = existing.count + 1, lastAt = System.currentTimeMillis(), label = label)
            ?: SearchEntry(key, label, today)
        val cutoff = TimeUtils.today().minusDays(30).format(TimeUtils.isoDate)
        return (listOf(updated) + list.filterNot { it.key == key && it.date == today }).filter { it.date >= cutoff }.take(400)
    }

    suspend fun toggleFavoriteTrain(number: Int) = update { d ->
        d.copy(favoriteTrains = if (number in d.favoriteTrains) d.favoriteTrains - number else listOf(number) + d.favoriteTrains)
    }

    suspend fun toggleFavoriteStation(code: String) = update { d ->
        d.copy(favoriteStations = if (code in d.favoriteStations) d.favoriteStations - code else listOf(code) + d.favoriteStations)
    }

    suspend fun clearHistory() = update { d -> d.copy(trainSearches = emptyList(), stationSearches = emptyList(), routeSearches = emptyList()) }

    /** Guarda (ou tira, se já estava) uma viagem. As que acabaram há mais de 30 dias saem. */
    suspend fun toggleSavedJourney(j: SavedJourney) = update { d ->
        val kept = recentJourneys(d.savedJourneys)
        d.copy(savedJourneys = if (kept.any { it.key == j.key }) kept.filterNot { it.key == j.key } else kept + j)
    }

    suspend fun recordRouteSearch(r: RouteSearch) = update { d ->
        d.copy(routeSearches = (listOf(r) + d.routeSearches.filterNot { it.from == r.from && it.to == r.to }).take(6))
    }

    companion object {
        /** "0365", "365", "UQE 3501" -> forma comparável. */
        fun normalizeUnit(raw: String): String = raw.trim().uppercase().replace(Regex("\\s+"), " ")
    }
}
