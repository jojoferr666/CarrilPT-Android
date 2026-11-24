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
import kotlinx.coroutines.flow.StateFlow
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

class LiveListViewModel(c: AppContainer) : ViewModel() {
    val live: StateFlow<LiveState> = c.live.state
}

fun isSpecial(v: LiveVehicle): Boolean {
    val name = v.service?.name.orEmpty().lowercase()
    return v.category == ServiceCategory.ESPECIAL || "especial" in name || "históric" in name || "turíst" in name
}

@Composable
fun TrainsListScreen(nav: AppNav, mode: TrainListMode) {
    val vm = appViewModel { LiveListViewModel(it) }
    val live by vm.live.collectAsStateWithLifecycle()
    var query by rememberSaveable { mutableStateOf("") }
    var filter by rememberSaveable { mutableStateOf<String?>(null) }

    val base = remember(live.vehicles, mode) {
        when (mode) {
            TrainListMode.ALL -> live.vehicles.sortedBy { it.trainNumber }
            TrainListMode.RUNNING -> live.vehicles.filter { it.status.isRunning }.sortedBy { it.trainNumber }
            TrainListMode.CANCELED -> live.vehicles.filter { it.status == VehicleStatus.CANCELLED }.sortedBy { it.trainNumber }
            TrainListMode.SPECIAL -> live.vehicles.filter(::isSpecial).sortedBy { it.trainNumber }
            TrainListMode.DELAYED -> live.vehicles.filter { it.status.isRunning && (it.delaySeconds ?: 0) > 300 }
                .sortedByDescending { it.delaySeconds ?: 0 }
        }
    }
    val q = RailRepository.normalize(query)
    val list = base.filter { v ->
        (filter == null || v.category.name == filter) &&
            (q.isEmpty() || v.trainNumber.toString().startsWith(q) ||
                RailRepository.normalize(v.origin?.name.orEmpty()).contains(q) ||
                RailRepository.normalize(v.destination?.name.orEmpty()).contains(q))
    }
    val categories = remember(base) { base.map { it.category }.distinct().sortedBy { it.ordinal } }

    ScreenScaffold(
        title = mode.title,
        subtitle = live.updatedAt?.let { "${base.size} comboios · atualizado ${TimeUtils.relative(it)}" } ?: "Dados em tempo real · comboios.live",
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
            if (categories.size > 1) {
                LazyRow(
                    contentPadding = PaddingValues(horizontal = 16.dp, vertical = 8.dp),
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                ) {
                    item { FilterChip(selected = filter == null, onClick = { filter = null }, label = { Text("Todos") }) }
                    items(categories, key = { it.name }) { cat ->
                        FilterChip(
                            selected = filter == cat.name,
                            onClick = { filter = if (filter == cat.name) null else cat.name },
                            label = { Text(cat.label) },
                        )
                    }
                }
            }
            LazyColumn(Modifier.fillMaxSize(), contentPadding = PaddingValues(bottom = 24.dp)) {
                when {
                    live.loading && live.vehicles.isEmpty() -> item { LoadingState(label = "A obter comboios…") }
                    live.error != null && live.vehicles.isEmpty() -> item { ErrorState(live.error ?: "") }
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
                    else -> items(list, key = { it.key }) { v ->
                        TrainListRow(v, onClick = { nav.train(v.trainNumber, v.runDate) })
                        RowDivider(72.dp)
                    }
                }
            }
        }
    }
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
