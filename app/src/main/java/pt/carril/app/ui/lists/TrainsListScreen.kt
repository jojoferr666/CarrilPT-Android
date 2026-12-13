package pt.carril.app.ui.lists

import java.time.LocalDate
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.Close
import androidx.compose.material.icons.outlined.Search
import androidx.compose.material.icons.outlined.Train
import androidx.compose.material3.FilterChip
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.unit.dp
import androidx.lifecycle.ViewModel
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.launch
import androidx.lifecycle.viewModelScope
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import pt.carril.app.data.model.TimetableTrip
import pt.carril.app.AppContainer
import pt.carril.app.data.model.LiveVehicle
import pt.carril.app.data.model.ServiceCategory
import pt.carril.app.data.model.VehicleStatus
import pt.carril.app.data.repo.LiveState
import pt.carril.app.data.repo.RailRepository
import pt.carril.app.ui.appViewModel
import pt.carril.app.ui.components.DelayChip
import pt.carril.app.ui.components.ErrorState
import pt.carril.app.ui.components.ListRow
import pt.carril.app.ui.components.LoadingState
import pt.carril.app.ui.components.MessageState
import pt.carril.app.ui.components.RowDivider
import pt.carril.app.ui.components.ScreenScaffold
import pt.carril.app.ui.components.ServiceBadge
import pt.carril.app.ui.navigation.AppNav
import pt.carril.app.ui.navigation.TrainListMode
import pt.carril.app.util.TimeUtils

class LiveListViewModel(private val c: AppContainer) : ViewModel() {
    val live: StateFlow<LiveState> = c.live.state
    val cancelledToday = c.timetable.cancelledToday
    private val _timetable = MutableStateFlow<List<Pair<TimetableTrip, LocalDate>>?>(null)
    /**
     * Comboios de hoje (GTFS no Supabase) e os de ontem que ainda circulam depois da meia-noite,
     * cada um com o seu dia de serviço. null se não houver Supabase.
     */
    val timetable: StateFlow<List<Pair<TimetableTrip, LocalDate>>?> = _timetable.asStateFlow()

    /** Carga do horário do dia (os especiais juntam-se depois desta, para não serem apagados por ela). */
    private val baseJob: kotlinx.coroutines.Job

    init {
        baseJob = viewModelScope.launch {
            val today = TimeUtils.today()
            val t = runCatching { c.timetable.trips(today) }.getOrNull().orEmpty().map { it to today }
            val y = runCatching { c.timetable.trips(today.minusDays(1)) }.getOrNull().orEmpty()
                .filter { (it.arrSeconds ?: 0) >= 86_400 }.map { it to today.minusDays(1) }
            _timetable.value = (y + t).takeIf { it.isNotEmpty() }
            // Os internacionais (Celta) não estão no GTFS: vêm da IP e juntam-se depois, sem atrasar a lista.
            val intl = runCatching { c.timetable.internationalTimetable(today, t.mapTo(HashSet()) { it.first.train }) }.getOrNull().orEmpty()
            if (intl.isNotEmpty()) _timetable.value = (_timetable.value.orEmpty() + intl.map { it to today }).sortedBy { it.first.depSeconds ?: 0 }
        }
        viewModelScope.launch { c.timetable.refreshCancelled() }
    }

    private var specialsRequested = false

    /**
     * Especiais e históricos não estão no GTFS: junta à lista os já vistos hoje e os previstos para
     * hoje nos quadros da IP das estações onde costumam passar (só para a lista "Especiais").
     */
    fun loadSpecials() {
        if (specialsRequested) return
        specialsRequested = true
        viewModelScope.launch {
            baseJob.join()
            val today = TimeUtils.today()
            val stations = runCatching { c.live.ensureStations() }.getOrDefault(emptyList())
            // "Porto - Campanhã" -> "porto campanha"
            fun nameKey(n: String) = RailRepository.normalize(n).split(Regex("\\s+")).filter { it.isNotEmpty() }.joinToString(" ")
            val hubs = SPECIAL_HUBS.mapNotNull { key ->
                stations.firstOrNull { nameKey(it.name) == key }
                    ?.code?.let { pt.carril.app.data.model.StationIds.codeToNodeId(it) }
            }.distinct()
            val inGtfs = _timetable.value.orEmpty().mapTo(HashSet()) { it.first.train }
            val specials = runCatching { c.timetable.specialTimetable(today, hubs, inGtfs) }.getOrNull().orEmpty()
            if (specials.isNotEmpty()) _timetable.value = (_timetable.value.orEmpty().filter { (t, _) -> specials.none { it.train == t.train } } + specials.map { it to today })
                .sortedBy { it.first.depSeconds ?: 0 }
        }
    }

    private companion object {
        /** Estações (nome normalizado) onde passam os históricos e especiais: Vouga, Douro, Porto, Lisboa, Coimbra, Entroncamento. */
        val SPECIAL_HUBS = listOf("aveiro", "peso da regua", "porto campanha", "porto sao bento", "lisboa santa apolonia", "coimbra b", "entroncamento")
    }
}

fun isSpecial(v: LiveVehicle): Boolean {
    val name = v.service?.name.orEmpty().lowercase()
    return v.category == ServiceCategory.ESPECIAL || "especial" in name || "históric" in name || "turíst" in name
}

/** Estado de um comboio do dia, juntando horário e tempo real. */
enum class RowState(val label: String) {
    RUNNING("Em circulação"), NOT_STARTED("Por partir"), FINISHED("Terminados"), CANCELLED("Suprimidos"), UNKNOWN("Sem tempo real")
}

data class DayTrain(
    val train: Int,
    val category: ServiceCategory,
    val agency: String,
    val origin: String?,
    val destination: String?,
    val departure: String?,
    val arrival: String?,
    val state: RowState,
    val live: LiveVehicle?,
    val runDate: String?,
    val sortKey: Int,
)

private fun buildDay(trips: List<Pair<TimetableTrip, LocalDate>>?, live: List<LiveVehicle>, cancelled: Set<Int>): List<DayTrain> {
    val today = TimeUtils.today()
    // Por operador e número: a Fertagus também está no GTFS (agência FT) e tem tempo real próprio.
    val byNumber = live.groupBy { it.trainNumber }
    val out = ArrayList<DayTrain>()
    trips.orEmpty().forEach { (t, day) ->
        // Segundos desde a meia-noite do dia de serviço do comboio (ontem: +24h).
        val nowSec = TimeUtils.now().toLocalTime().toSecondOfDay() + if (day.isBefore(today)) 86_400 else 0
        val v = byNumber[t.train]?.firstOrNull {
            it.agencyId.equals(t.agencyId, true) && (TimeUtils.parseRunDate(it.runDate)?.let { rd -> rd == day } ?: (day == today))
        }
        val state = when {
            v?.status == VehicleStatus.CANCELLED || (day == today && t.train in cancelled) -> RowState.CANCELLED
            v != null && v.status.isRunning -> RowState.RUNNING
            v?.status == VehicleStatus.COMPLETED -> RowState.FINISHED
            t.depSeconds != null && nowSec < t.depSeconds -> RowState.NOT_STARTED
            t.arrSeconds != null && nowSec > t.arrSeconds + 15 * 60 -> RowState.FINISHED
            else -> RowState.UNKNOWN
        }
        val sortKey = (t.depSeconds ?: 0) - if (day.isBefore(today)) 86_400 else 0
        out.add(DayTrain(t.train, t.category, t.agencyId, t.originName, t.destinationName, t.departure, t.arrival, state, v, day.toString(), sortKey))
    }
    val known = trips.orEmpty().map { it.first.agencyId.uppercase() to it.first.train }.toSet()
    live.filter { (it.agencyId.uppercase() to it.trainNumber) !in known }.forEach { v ->
        val state = when {
            v.status == VehicleStatus.CANCELLED -> RowState.CANCELLED
            v.status.isRunning -> RowState.RUNNING
            v.status == VehicleStatus.COMPLETED -> RowState.FINISHED
            v.status == VehicleStatus.NOT_STARTED -> RowState.NOT_STARTED
            else -> RowState.UNKNOWN
        }
        out.add(DayTrain(v.trainNumber, v.category, v.agencyId, v.origin?.name, v.destination?.name, null, null, state, v, v.runDate, Int.MAX_VALUE))
    }
    return out
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
fun TrainsListScreen(nav: AppNav, mode: TrainListMode) {
    val vm = appViewModel { LiveListViewModel(it) }
    val live by vm.live.collectAsStateWithLifecycle()
    val timetable by vm.timetable.collectAsStateWithLifecycle()
    val cancelledToday by vm.cancelledToday.collectAsStateWithLifecycle()
    var query by rememberSaveable { mutableStateOf("") }
    var filter by rememberSaveable { mutableStateOf<String?>(null) }
    var operator by rememberSaveable { mutableStateOf<String?>(null) }
    var stateFilter by rememberSaveable { mutableStateOf<String?>(if (mode == TrainListMode.ALL) null else null) }

    if (mode == TrainListMode.SPECIAL) androidx.compose.runtime.LaunchedEffect(Unit) { vm.loadSpecials() }
    val day = remember(timetable, live.vehicles, cancelledToday) {
        buildDay(timetable, live.vehicles, cancelledToday.orEmpty().map { it.train }.toSet())
    }
    val base = remember(day, mode) {
        when (mode) {
            TrainListMode.ALL -> day.sortedWith(compareBy({ it.sortKey }, { it.train }))
            TrainListMode.RUNNING -> day.filter { it.state == RowState.RUNNING }.sortedBy { it.train }
            TrainListMode.CANCELED -> day.filter { it.state == RowState.CANCELLED }.sortedBy { it.sortKey }
            TrainListMode.SPECIAL -> day.filter { it.category == ServiceCategory.ESPECIAL || (it.live != null && isSpecial(it.live)) }
                .sortedWith(compareBy({ it.sortKey }, { it.train }))
            TrainListMode.DELAYED -> day.filter { it.state == RowState.RUNNING && pt.carril.app.ui.theme.isDelayed(it.live?.delaySeconds) }
                .sortedByDescending { it.live?.delaySeconds ?: 0 }
        }
    }
    val q = RailRepository.normalize(query)
    val list = base.filter { t ->
        (filter == null || t.category.name == filter) &&
            (operator == null || (if (operator == "FT") t.agency.equals("FT", true) else !t.agency.equals("FT", true))) &&
            (stateFilter == null || t.state.name == stateFilter) &&
            (q.isEmpty() || t.train.toString().startsWith(q) ||
                RailRepository.normalize(t.origin.orEmpty()).contains(q) ||
                RailRepository.normalize(t.destination.orEmpty()).contains(q))
    }
    val categories = remember(base) { base.map { it.category }.distinct().sortedBy { it.ordinal } }
    val hasFertagus = remember(base) { base.any { it.agency.equals("FT", true) } }

    ScreenScaffold(
        title = if (mode == TrainListMode.ALL) "Todos os comboios" else mode.title,
        subtitle = buildString {
            append("${base.size} comboios")
            if (mode == TrainListMode.ALL) append(if (timetable != null) " hoje · horário CP + tempo real" else " em tempo real")
            live.updatedAt?.let { append(" · atualizado ${TimeUtils.relative(it)}") }
        },
        onBack = nav::back,
    ) { padding ->
        Column(Modifier.fillMaxSize().padding(padding)) {
            OutlinedTextField(
                value = query,
                onValueChange = { query = it },
                modifier = Modifier.fillMaxWidth().padding(horizontal = 16.dp),
                placeholder = { Text("Número, origem ou destino") },
                leadingIcon = { Icon(Icons.Outlined.Search, null) },
                trailingIcon = { if (query.isNotEmpty()) IconButton(onClick = { query = "" }) { Icon(Icons.Outlined.Close, "Limpar") } },
                singleLine = true,
                shape = MaterialTheme.shapes.small,
                keyboardOptions = KeyboardOptions(imeAction = ImeAction.Search),
            )
            LazyRow(
                contentPadding = PaddingValues(horizontal = 16.dp, vertical = 8.dp),
                horizontalArrangement = Arrangement.spacedBy(8.dp),
            ) {
                if (categories.size > 1) {
                    item { FilterChip(selected = filter == null, onClick = { filter = null }, label = { Text("Todos os serviços") }) }
                    items(categories, key = { it.name }) { cat ->
                        FilterChip(
                            selected = filter == cat.name,
                            onClick = { filter = if (filter == cat.name) null else cat.name },
                            label = { Text(cat.label) },
                        )
                    }
                }
            }
            if (mode == TrainListMode.ALL) {
                LazyRow(
                    contentPadding = PaddingValues(start = 16.dp, end = 16.dp, bottom = 8.dp),
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                ) {
                    if (hasFertagus) {
                        item { FilterChip(selected = operator == "CP", onClick = { operator = if (operator == "CP") null else "CP" }, label = { Text("CP") }) }
                        item { FilterChip(selected = operator == "FT", onClick = { operator = if (operator == "FT") null else "FT" }, label = { Text("Fertagus") }) }
                    }
                    items(listOf(RowState.RUNNING, RowState.NOT_STARTED, RowState.FINISHED, RowState.CANCELLED), key = { it.name }) { st ->
                        FilterChip(
                            selected = stateFilter == st.name,
                            onClick = { stateFilter = if (stateFilter == st.name) null else st.name },
                            label = { Text(st.label) },
                        )
                    }
                }
            }
            LazyColumn(Modifier.fillMaxSize(), contentPadding = PaddingValues(bottom = 24.dp)) {
                when {
                    live.loading && base.isEmpty() -> item { LoadingState(label = "A obter comboios…") }
                    live.error != null && base.isEmpty() -> item { ErrorState(live.error ?: "") }
                    list.isEmpty() -> item {
                        MessageState(
                            Icons.Outlined.Train,
                            when (mode) {
                                TrainListMode.CANCELED -> "Sem comboios suprimidos"
                                TrainListMode.SPECIAL -> "Sem comboios especiais hoje"
                                TrainListMode.DELAYED -> "Sem atrasos relevantes"
                                else -> "Sem comboios"
                            },
                            message = if (query.isNotEmpty()) "Nenhum resultado para \"$query\"." else null,
                        )
                    }
                    else -> items(list, key = { "${it.agency}-${it.train}-${it.runDate}" }) { t ->
                        DayTrainRow(t, onClick = { nav.train(t.train, t.runDate ?: t.live?.runDate) })
                        RowDivider(72.dp)
                    }
                }
            }
        }
    }
}

@Composable
private fun DayTrainRow(t: DayTrain, onClick: () -> Unit) {
    val v = t.live
    ListRow(
        title = "${t.train} · ${t.destination ?: "—"}",
        subtitle = buildString {
            append(t.origin ?: "—").append(" → ").append(t.destination ?: "—")
            when (t.state) {
                RowState.NOT_STARTED -> append(" · parte às ${t.departure ?: "—"}")
                RowState.FINISHED -> append(" · terminou" + (t.arrival?.let { " às $it" } ?: ""))
                RowState.RUNNING -> append(" · ${v?.status?.label ?: "em circulação"}")
                RowState.CANCELLED -> Unit
                RowState.UNKNOWN -> append(" · ${t.departure ?: ""}–${t.arrival ?: ""}")
            }
            if (t.agency.equals("FT", true)) append(" · posição estimada")
        },
        leading = { ServiceBadge(t.category, large = true) },
        trailing = { DelayChip(if (t.state == RowState.RUNNING) v?.delaySeconds else null, cancelled = t.state == RowState.CANCELLED) },
        onClick = onClick,
    )
}

@Composable
fun TrainListRow(v: LiveVehicle, onClick: () -> Unit) {
    ListRow(
        title = "${v.trainNumber} · ${v.destination?.name ?: "—"}",
        subtitle = "${v.origin?.name ?: "—"} → ${v.destination?.name ?: "—"} · ${v.status.label}",
        leading = { ServiceBadge(v.category, large = true) },
        trailing = { DelayChip(v.delaySeconds, cancelled = v.status == VehicleStatus.CANCELLED) },
        onClick = onClick,
    )
}
