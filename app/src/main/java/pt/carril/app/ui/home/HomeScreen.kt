package pt.carril.app.ui.home

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.outlined.ArrowForward
import androidx.compose.material.icons.outlined.CalendarMonth
import androidx.compose.material.icons.outlined.Map
import androidx.compose.material.icons.outlined.Settings
import androidx.compose.material.icons.outlined.Train
import androidx.compose.material.icons.outlined.WarningAmber
import androidx.compose.material3.Button
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalFocusManager
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.unit.dp
import androidx.lifecycle.ViewModel
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.viewModelScope
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.launch
import pt.carril.app.AppContainer
import pt.carril.app.data.local.LocalData
import pt.carril.app.data.model.TrainStatusHome
import pt.carril.app.data.repo.Load
import pt.carril.app.data.repo.LiveState
import pt.carril.app.data.repo.loadCatching
import pt.carril.app.ui.appViewModel
import pt.carril.app.ui.components.DatePickerSheet
import pt.carril.app.ui.components.FlatCard
import pt.carril.app.ui.components.Pill
import pt.carril.app.ui.components.RowDivider
import pt.carril.app.ui.components.SectionHeader
import pt.carril.app.ui.components.StatTile
import pt.carril.app.ui.navigation.AppNav
import pt.carril.app.ui.navigation.Routes
import pt.carril.app.ui.navigation.TrainListMode
import pt.carril.app.ui.theme.BigDelay
import pt.carril.app.util.TimeUtils
import java.time.LocalDate

class HomeViewModel(private val c: AppContainer) : ViewModel() {
    val live: StateFlow<LiveState> = c.live.state
    val local: StateFlow<LocalData> = c.local.data
    val stationNames = c.live.stationsByCode
    /** Suprimidos acumulados no dia (Supabase); null se não houver Supabase. */
    val cancelledToday = c.timetable.cancelledToday

    private val _web = MutableStateFlow<Load<TrainStatusHome>>(Load.Loading)
    val web: StateFlow<Load<TrainStatusHome>> = _web.asStateFlow()

    private val _alerts = MutableStateFlow<Load<List<pt.carril.app.data.remote.RailAlert>>>(Load.Loading)
    val alerts: StateFlow<Load<List<pt.carril.app.data.remote.RailAlert>>> = _alerts.asStateFlow()

    init {
        viewModelScope.launch { _alerts.value = loadCatching { c.rail.railAlerts() } }
        viewModelScope.launch { c.timetable.refreshCancelled(force = true) }
    }

    fun refreshWeb(force: Boolean = false) {
        viewModelScope.launch { _web.value = loadCatching { c.rail.trainStatusHome(force) } }
    }
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
fun HomeScreen(nav: AppNav) {
    val vm = appViewModel { HomeViewModel(it) }
    val live by vm.live.collectAsStateWithLifecycle()
    val cancelledToday by vm.cancelledToday.collectAsStateWithLifecycle()
    val web by vm.web.collectAsStateWithLifecycle()
    val alerts by vm.alerts.collectAsStateWithLifecycle()
    val local by vm.local.collectAsStateWithLifecycle()
    val stationNames by vm.stationNames.collectAsStateWithLifecycle()


    val webData = (web as? Load.Ok)?.value
    val todayIso = TimeUtils.today().format(TimeUtils.isoDate)

    LazyColumn(
        modifier = Modifier.fillMaxSize().statusBarsPadding(),
        contentPadding = PaddingValues(start = 20.dp, end = 20.dp, bottom = 32.dp),
    ) {
        item {
            Row(Modifier.fillMaxWidth().padding(top = 12.dp), verticalAlignment = Alignment.CenterVertically) {
                Column(Modifier.weight(1f)) {
                    Text("CarrilPT", style = MaterialTheme.typography.headlineMedium)
                    Text(
                        "Estado da ferrovia em tempo real · ${TimeUtils.longDate(TimeUtils.today())}",
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                }
                IconButton(onClick = { nav.go(Routes.SETTINGS) }) {
                    Icon(Icons.Outlined.Settings, contentDescription = "Definições")
                }
            }
            Spacer(Modifier.height(20.dp))
        }

        // Pesquisa: comboio ou estação
        item { HomeSearchCard(nav) }

        // Estado da rede
        item {
            SectionHeader(
                "Agora na rede",
                caption = live.updatedAt?.let { "Atualizado ${TimeUtils.relative(it)} · CP (GTFS-RT) e comboios.live" } ?: live.error ?: "A carregar…",
                actionLabel = "Mapa",
                onAction = { nav.topLevel(Routes.map()) },
            )
            // Calculado a partir da mesma lista de comboios que o mapa usa.
            val stats = live.stats
            val loaded = live.updatedAt != null
            val running = stats?.running ?: 0
            // Total do dia (recolhido no Supabase); sem Supabase, só os que estão no feed agora.
            val dayTotal = cancelledToday?.let { list -> (list.map { it.train } + live.cancelled.map { it.trainNumber }).distinct().size }
            val cancelled = dayTotal ?: stats?.cancelled ?: 0
            val delayed = live.vehicles.count { it.status.isRunning && it.hasPosition && (it.delaySeconds ?: 0) > 300 }
            val avg = stats?.avgDelaySeconds?.let { TimeUtils.formatDelaySeconds(it.toInt())?.removePrefix("+") ?: "0 min" } ?: "—"
            val max = stats?.maxRunningDelaySeconds?.let { if (it <= 0) "0 min" else TimeUtils.formatDelaySeconds(it)?.removePrefix("+") } ?: "—"
            Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                    StatTile(if (loaded) running.toString() else "—", "Em circulação", Modifier.weight(1f), valueColor = MaterialTheme.colorScheme.primary, onClick = { nav.trains(TrainListMode.RUNNING) })
                    StatTile(if (loaded) delayed.toString() else "—", "Atrasados > 5 min", Modifier.weight(1f), valueColor = if (delayed > 0) pt.carril.app.ui.theme.SmallDelay else MaterialTheme.colorScheme.onSurface, onClick = { nav.trains(TrainListMode.DELAYED) })
                }
                Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                    StatTile(if (loaded) cancelled.toString() else "—", if (dayTotal != null) "Suprimidos hoje" else "Suprimidos agora", Modifier.weight(1f), valueColor = if (cancelled > 0) BigDelay else MaterialTheme.colorScheme.onSurface, onClick = { nav.trains(TrainListMode.CANCELED) })
                    StatTile(avg, "Atraso médio", Modifier.weight(1f))
                }
                StatTile(max, "Maior atraso em curso", Modifier.fillMaxWidth(), onClick = { nav.trains(TrainListMode.DELAYED) })
                FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    Pill("Em circulação", onClick = { nav.trains(TrainListMode.RUNNING) })
                    Pill("Suprimidos", onClick = { nav.trains(TrainListMode.CANCELED) })
                    Pill("Atrasados", onClick = { nav.trains(TrainListMode.DELAYED) })
                    Pill("Especiais", onClick = { nav.trains(TrainListMode.SPECIAL) })
                    Pill("Ver no mapa", icon = Icons.Outlined.Map, onClick = { nav.topLevel(Routes.map()) })
                    Pill("Avisos IP e CP", icon = Icons.Outlined.WarningAmber, onClick = { nav.go(Routes.ALERTS) })
                }
            }
        }

        // Alertas da IP (só os que ainda não estão normalizados)
        (alerts as? Load.Ok)?.value?.filter { it.level != pt.carril.app.data.remote.AlertLevel.NORMALIZED }?.take(3)?.takeIf { it.isNotEmpty() }?.let { active ->
            item {
                SectionHeader(
                    "Alertas da IP",
                    caption = "Constrangimentos na rede ferroviária",
                    actionLabel = "Ver todos",
                    onAction = { nav.go(Routes.ALERTS) },
                )
                FlatCard(Modifier.fillMaxWidth(), contentPadding = PaddingValues(0.dp)) {
                    active.forEachIndexed { i, a ->
                        pt.carril.app.ui.alerts.RailAlertRow(a, onClick = { nav.go(Routes.ALERTS) })
                        if (i < active.lastIndex) RowDivider(36.dp)
                    }
                }
            }
        }

        // Favoritos
        if (local.favoriteTrains.isNotEmpty() || local.favoriteStations.isNotEmpty()) {
            item {
                SectionHeader("Favoritos")
                FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    local.favoriteTrains.forEach { n -> Pill("Comboio $n", icon = Icons.Outlined.Train, onClick = { nav.train(n) }) }
                    local.favoriteStations.forEach { code ->
                        val name = stationNames[code]?.name ?: code
                        Pill(name, onClick = { nav.station(code) })
                    }
                }
            }
        }

        // Comboios mais pesquisados (por ti, nesta app)
        item {
            val top = local.trainSearches.filter { it.date == todayIso }.sortedByDescending { it.count }.take(10)
            SectionHeader("Comboios mais pesquisados hoje", caption = "As tuas pesquisas")
            ChipsOrEmpty(
                items = top.map { "${it.key} · ${it.count}×" to it.key.toIntOrNull() },
                empty = "Ainda não pesquisaste comboios hoje.",
                onClick = { n -> nav.train(n) },
            )
        }

        // Estações mais pesquisadas (por ti, nesta app)
        item {
            val top = local.stationSearches.filter { it.date == todayIso }.sortedByDescending { it.count }.take(10)
            SectionHeader("Estações mais pesquisadas hoje", caption = "As tuas pesquisas")
            if (top.isEmpty()) {
                EmptyLine("Ainda não pesquisaste estações hoje.")
            } else {
                FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    top.forEach { e -> Pill("${stationNames[e.key]?.name ?: e.label} · ${e.count}×", onClick = { nav.station(e.key) }) }
                }
            }
        }
    }

}

@Composable
fun OccurrenceRow(o: pt.carril.app.data.model.Occurrence, onClick: (() -> Unit)?) {
    pt.carril.app.ui.components.ListRow(
        title = o.text,
        subtitle = listOfNotNull(o.trainNumber?.let { "Comboio $it" }, o.author).joinToString(" · ").ifBlank { null },
        leading = { Icon(Icons.Outlined.WarningAmber, null, tint = MaterialTheme.colorScheme.onSurfaceVariant) },
        trailing = if (onClick != null) ({ Icon(Icons.AutoMirrored.Outlined.ArrowForward, null, Modifier.size(18.dp), tint = MaterialTheme.colorScheme.outline) }) else null,
        onClick = onClick,
    )
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun ChipsOrEmpty(items: List<Pair<String, Int?>>, empty: String, onClick: (Int) -> Unit) {
    if (items.isEmpty()) {
        EmptyLine(empty)
        return
    }
    FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
        items.forEach { (label, n) -> Pill(label, icon = Icons.Outlined.Train, onClick = n?.let { num -> { onClick(num) } }) }
    }
}

@Composable
private fun EmptyLine(text: String) {
    Text(text, style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
}

private fun String.leadingNumber(): Int? = Regex("""^\s*(\d{2,6})""").find(this)?.groupValues?.get(1)?.toIntOrNull()
