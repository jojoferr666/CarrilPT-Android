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
    /** Hora de partida do serviço ("HH:mm"), para ordenar os serviços de cada dia (G8). */
    val dep: String? = null,
    /** Modelo indicado para esta unidade (contribuições). */
    val model: String? = null,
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
    /** Alertas da IP: quando cada um foi visto pela 1.ª vez (a IP não publica a data). link → epoch ms */
    val alertsSeen: Map<String, Long> = emptyMap(),
    val routeSearches: List<RouteSearch> = emptyList(),
    /** Horário completo dos comboios das viagens guardadas, para abrir sem rede. */
    val offlineTrains: List<OfflineTrain> = emptyList(),
    /** Viagens feitas com "A minha viagem" (só neste telemóvel; para as estatísticas). */
    val trips: List<TripRecord> = emptyList(),
)

/** "A minha viagem" em curso: um ou mais troços (de uma viagem guardada ou de um só comboio). */
@Serializable
data class MyTrip(val legs: List<SavedLeg>, val journeyKey: String? = null, val startedAt: Long = System.currentTimeMillis()) {
    val key: String get() = legs.joinToString("|") { "${it.train}@${it.serviceDate}:${it.stops.first().code}-${it.stops.last().code}" }
}

/**
 * Um comboio apanhado com "A minha viagem" (histórico local). Só estações e horas: o percurso do
 * GPS não é guardado. [km] é aproximado.
 */
@Serializable
data class TripRecord(
    val train: Int,
    val category: String,
    val date: String,
    val fromCode: String,
    val fromName: String,
    val toCode: String,
    val toName: String,
    val depPlanned: Long,
    val arrPlanned: Long,
    val arrDelaySec: Int? = null,
    val km: Double? = null,
    val journeyKey: String? = null,
    val transferAtRisk: Boolean = false,
    val doneAt: Long = System.currentTimeMillis(),
)

/** Cópia do horário de um comboio de uma viagem guardada ([date] em ISO). */
@Serializable
data class OfflineTrain(val train: Int, val date: String, val schedule: pt.carril.app.data.model.TrainSchedule)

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

    /** Espera que os dados do disco estejam carregados (ex.: num lembrete com a app fechada). */
    suspend fun awaitLoaded() = loaded.await()

    init {
        scope.launch(Dispatchers.IO) {
            val stored = runCatching {
                if (file.exists()) AppJson.decodeFromString(LocalData.serializer(), file.readText()) else null
            }.getOrNull()
            if (stored != null) _data.value = stored
            loaded.complete(Unit)
            // Viagens que terminaram há mais de 30 dias saem ao abrir a app (política de privacidade).
            update { d -> withOffline(d.copy(savedJourneys = recentJourneys(d.savedJourneys))) }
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

    /** Substitui o que esta [source] disse sobre o comboio neste dia (ex.: a unidade planeada mudou). */
    suspend fun replaceSightings(train: Int, date: String, source: String, new: List<UnitSighting>) = update { d ->
        d.copy(sightings = mergeSightings(d.sightings.filterNot { it.trainNumber == train && it.date == date && it.source == source }, new))
    }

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
                    dep = updated[i].dep ?: n.dep,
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
        withOffline(d.copy(savedJourneys = if (kept.any { it.key == j.key }) kept.filterNot { it.key == j.key } else kept + j))
    }

    suspend fun addTrips(records: List<TripRecord>) = update { d -> d.copy(trips = d.trips + records) }

    suspend fun clearTrips() = update { d -> d.copy(trips = emptyList()) }

    /** Regista os alertas ainda não vistos e devolve quando cada um foi visto pela 1.ª vez. */
    suspend fun markAlertsSeen(links: List<String>): Map<String, Long> {
        update { d ->
            val now = System.currentTimeMillis()
            val added = links.filter { it !in d.alertsSeen }.associateWith { now }
            if (added.isEmpty()) d
            else d.copy(alertsSeen = (d.alertsSeen + added).entries.sortedByDescending { it.value }.take(300).associate { it.toPair() })
        }
        return _data.value.alertsSeen
    }

    /** Apaga só esta viagem do histórico (D2). */
    suspend fun deleteTrip(r: TripRecord) = update { d -> d.copy(trips = d.trips.filterNot { it == r }) }

    /** Guarda o horário de um comboio de uma viagem guardada (só se pertencer a uma). */
    suspend fun saveOfflineTrain(train: Int, date: String, schedule: pt.carril.app.data.model.TrainSchedule) = update { d ->
        withOffline(d.copy(offlineTrains = d.offlineTrains.filterNot { it.train == train && it.date == date } + OfflineTrain(train, date, schedule)))
    }

    fun offlineTrain(train: Int, date: String): pt.carril.app.data.model.TrainSchedule? =
        _data.value.offlineTrains.firstOrNull { it.train == train && it.date == date }?.schedule

    /** Comboios de viagens guardadas que ainda não têm cópia sem rede. */
    fun missingOffline(): List<Pair<Int, String>> {
        val d = _data.value
        val have = d.offlineTrains.map { it.train to it.date }.toSet()
        return d.savedJourneys.flatMap { j -> j.legs.map { it.train to it.serviceDate } }.distinct().filter { it !in have }
    }

    /** As cópias sem rede só existem para comboios de viagens guardadas. */
    private fun withOffline(d: LocalData): LocalData {
        val used = d.savedJourneys.flatMap { j -> j.legs.map { it.train to it.serviceDate } }.toSet()
        return d.copy(offlineTrains = d.offlineTrains.filter { (it.train to it.date) in used })
    }

    suspend fun recordRouteSearch(r: RouteSearch) = update { d ->
        d.copy(routeSearches = (listOf(r) + d.routeSearches.filterNot { it.from == r.from && it.to == r.to }).take(6))
    }

    companion object {
        /** "0365", "365", "UQE 3501" -> forma comparável. */
        fun normalizeUnit(raw: String): String = raw.trim().uppercase().replace(Regex("\\s+"), " ")

        /**
         * Unidades acopladas num texto do trainstatus (igual ao ts_split_units do 07):
         * "2241+2245" → [2241, 2245]; "2282 (MUX-LSA) / 5605 (GUA-MUX)" → [2282, 5605].
         */
        fun splitUnits(raw: String?): List<String> =
            (raw ?: "").replace(Regex("\\([^)]*\\)"), " ").split('+', '/', ',', ';', '&')
                .map { it.trim() }
                .filter { u -> u.matches(Regex("[0-9][0-9 .\\-]*")) && u.count { it.isDigit() } >= 3 }
    }
}
