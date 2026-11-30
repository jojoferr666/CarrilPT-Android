package pt.carril.app.ui.lists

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
    private val _timetable = MutableStateFlow<List<TimetableTrip>?>(null)
    /** Todos os comboios de hoje (GTFS no Supabase), ou null se não houver. */
    val timetable: StateFlow<List<TimetableTrip>?> = _timetable.asStateFlow()

    init {
        viewModelScope.launch {
            _timetable.value = runCatching { c.timetable.trips(TimeUtils.today()) }.getOrNull()?.takeIf { it.isNotEmpty() }
        }
        viewModelScope.launch { c.timetable.refreshCancelled() }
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

private fun buildDay(trips: List<TimetableTrip>?, live: List<LiveVehicle>, cancelled: Set<Int>): List<DayTrain> {
    val nowSec = TimeUtils.now().toLocalTime().toSecondOfDay()
    val byNumber = live.associateBy { it.trainNumber }
    val out = ArrayList<DayTrain>()
    trips.orEmpty().forEach { t ->
        val v = byNumber[t.train]?.takeIf { it.agencyId.equals("CP", true) }
        val state = when {
            v?.status == VehicleStatus.CANCELLED || t.train in cancelled -> RowState.CANCELLED
            v != null && v.status.isRunning -> RowState.RUNNING
            v?.status == VehicleStatus.COMPLETED -> RowState.FINISHED
            t.depSeconds != null && nowSec < t.depSeconds -> RowState.NOT_STARTED
            t.arrSeconds != null && nowSec > t.arrSeconds + 15 * 60 -> RowState.FINISHED
            else -> RowState.UNKNOWN
        }
        out.add(DayTrain(t.train, t.category, "CP", t.originName, t.destinationName, t.departure, t.arrival, state, v, null, t.depSeconds ?: 0))
    }
    val known = trips.orEmpty().map { it.train }.toSet()
    live.filter { it.trainNumber !in known }.forEach { v ->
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

    val day = remember(timetable, live.vehicles, cancelledToday) {
        buildDay(timetable, live.vehicles, cancelledToday.orEmpty().map { it.train }.toSet())
    }
    val base = remember(day, mode) {
        when (mode) {
            TrainListMode.ALL -> day.sortedWith(compareBy({ it.sortKey }, { it.train }))
            TrainListMode.RUNNING -> day.filter { it.state == RowState.RUNNING }.sortedBy { it.train }
            TrainListMode.CANCELED -> day.filter { it.state == RowState.CANCELLED }.sortedBy { it.sortKey }
            TrainListMode.SPECIAL -> day.filter { it.live != null && isSpecial(it.live) }.sortedBy { it.train }
            TrainListMode.DELAYED -> day.filter { it.state == RowState.RUNNING && (it.live?.delaySeconds ?: 0) > 300 }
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
                    else -> items(list, key = { "${it.agency}-${it.train}" }) { t ->
                        DayTrainRow(t, onClick = { nav.train(t.train, t.live?.runDate ?: t.runDate) })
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
