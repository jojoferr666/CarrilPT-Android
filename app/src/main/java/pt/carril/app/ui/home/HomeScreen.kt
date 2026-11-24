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

    private val _web = MutableStateFlow<Load<TrainStatusHome>>(Load.Loading)
    val web: StateFlow<Load<TrainStatusHome>> = _web.asStateFlow()

    init { refreshWeb() }

    fun refreshWeb(force: Boolean = false) {
        viewModelScope.launch { _web.value = loadCatching { c.rail.trainStatusHome(force) } }
    }
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
fun HomeScreen(nav: AppNav) {
    val vm = appViewModel { HomeViewModel(it) }
    val live by vm.live.collectAsStateWithLifecycle()
    val web by vm.web.collectAsStateWithLifecycle()
    val local by vm.local.collectAsStateWithLifecycle()
    val stationNames by vm.stationNames.collectAsStateWithLifecycle()

    var number by rememberSaveable { mutableStateOf("") }
    var dateIso by rememberSaveable { mutableStateOf(TimeUtils.today().toString()) }
    var showDate by rememberSaveable { mutableStateOf(false) }
    val focus = LocalFocusManager.current
    val date = LocalDate.parse(dateIso)

    fun search() {
        val n = number.trim().toIntOrNull() ?: return
        focus.clearFocus()
        nav.train(n, dateIso)
    }

    val webData = (web as? Load.Ok)?.value
    val todayIso = TimeUtils.today().format(TimeUtils.isoDate)

    LazyColumn(
        modifier = Modifier.fillMaxSize().statusBarsPadding(),
        contentPadding = PaddingValues(start = 20.dp, end = 20.dp, bottom = 32.dp),
    ) {
        item {
            Row(Modifier.fillMaxWidth().padding(top = 12.dp), verticalAlignment = Alignment.CenterVertically) {
                Column(Modifier.weight(1f)) {
                    Text("Carril", style = MaterialTheme.typography.headlineMedium)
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

        // Pesquisa de comboio
        item {
            FlatCard(Modifier.fillMaxWidth()) {
                Text("Pesquisar comboio", style = MaterialTheme.typography.titleMedium)
                Spacer(Modifier.height(12.dp))
                OutlinedTextField(
                    value = number,
                    onValueChange = { v -> number = v.filter { it.isDigit() }.take(6) },
                    modifier = Modifier.fillMaxWidth(),
                    label = { Text("Número do comboio") },
                    placeholder = { Text("ex.: 510") },
                    leadingIcon = { Icon(Icons.Outlined.Train, null) },
                    singleLine = true,
                    keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number, imeAction = ImeAction.Search),
                    keyboardActions = KeyboardActions(onSearch = { search() }),
                    shape = MaterialTheme.shapes.small,
                )
                Spacer(Modifier.height(12.dp))
                Row(verticalAlignment = Alignment.CenterVertically) {
                    OutlinedButton(onClick = { showDate = true }, contentPadding = PaddingValues(horizontal = 14.dp)) {
                        Icon(Icons.Outlined.CalendarMonth, null, Modifier.size(18.dp))
                        Spacer(Modifier.width(8.dp))
                        Text(TimeUtils.niceDate(date))
                    }
                    Spacer(Modifier.weight(1f))
                    Button(onClick = { search() }, enabled = number.isNotBlank()) { Text("Pesquisar") }
                }
                Spacer(Modifier.height(10.dp))
                Text(
                    "Introduz o número e carrega em Pesquisar. Para procurar por estação, usa o separador Estações.",
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }
        }

        // Estado da rede
        item {
            SectionHeader(
                "Agora na rede",
                caption = live.updatedAt?.let { "Atualizado ${TimeUtils.relative(it)} · comboios.live" } ?: live.error ?: "A carregar…",
                actionLabel = "Mapa",
                onAction = { nav.topLevel(Routes.map()) },
            )
            val stats = live.stats
            val running = stats?.running ?: live.running.size
            val cancelled = stats?.cancelled ?: live.cancelled.size
            val avg = stats?.avgDelaySeconds?.let { "${(it / 60).toInt()} min" } ?: "—"
            val max = stats?.maxRunningDelaySeconds?.let { "${it / 60} min" } ?: "—"
            Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                    StatTile(running.toString(), "Em circulação", Modifier.weight(1f), valueColor = MaterialTheme.colorScheme.primary)
                    StatTile(cancelled.toString(), "Suprimidos", Modifier.weight(1f), valueColor = if (cancelled > 0) BigDelay else MaterialTheme.colorScheme.onSurface)
                }
                Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                    StatTile(avg, "Atraso médio", Modifier.weight(1f))
                    StatTile(max, "Maior atraso em curso", Modifier.weight(1f))
                }
                FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    Pill("Em circulação", onClick = { nav.trains(TrainListMode.RUNNING) })
                    Pill("Suprimidos", onClick = { nav.trains(TrainListMode.CANCELED) })
                    Pill("Atrasados", onClick = { nav.trains(TrainListMode.DELAYED) })
                    Pill("Especiais", onClick = { nav.trains(TrainListMode.SPECIAL) })
                    Pill("Ver no mapa", icon = Icons.Outlined.Map, onClick = { nav.topLevel(Routes.map()) })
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

        // Ocorrências recentes (trainstatus.pt)
        item {
            SectionHeader(
                "Ocorrências recentes",
                caption = "Reportadas pela comunidade em trainstatus.pt",
                actionLabel = "Ver todas",
                onAction = { nav.go(Routes.OCCURRENCES) },
            )
            FlatCard(Modifier.fillMaxWidth(), contentPadding = PaddingValues(0.dp)) {
                when (val w = web) {
                    is Load.Loading -> Text("A carregar…", Modifier.padding(16.dp), color = MaterialTheme.colorScheme.onSurfaceVariant)
                    is Load.Error -> Text(w.message, Modifier.padding(16.dp), color = MaterialTheme.colorScheme.onSurfaceVariant)
                    is Load.Ok -> {
                        val items = w.value.occurrences.take(5)
                        if (items.isEmpty()) {
                            Text("Sem ocorrências registadas hoje.", Modifier.padding(16.dp), color = MaterialTheme.colorScheme.onSurfaceVariant)
                        }
                        items.forEachIndexed { i, o ->
                            OccurrenceRow(o, onClick = o.trainNumber?.let { n -> { nav.train(n) } })
                            if (i < items.lastIndex) RowDivider()
                        }
                    }
                }
            }
        }

        // Comboios mais pesquisados
        item {
            val remote = webData?.topTrains.orEmpty()
            val localTop = local.trainSearches.filter { it.date == todayIso }.sortedByDescending { it.count }.take(10)
            SectionHeader(
                "Comboios mais pesquisados hoje",
                caption = if (remote.isNotEmpty()) "trainstatus.pt" else "Neste dispositivo",
            )
            ChipsOrEmpty(
                items = if (remote.isNotEmpty()) remote.map { it to it.leadingNumber() }
                else localTop.map { "${it.key} · ${it.count}×" to it.key.toIntOrNull() },
                empty = "Ainda não pesquisaste comboios hoje.",
                onClick = { n -> nav.train(n) },
            )
        }

        // Estações mais pesquisadas
        item {
            val remote = webData?.topStations.orEmpty()
            val localTop = local.stationSearches.filter { it.date == todayIso }.sortedByDescending { it.count }.take(10)
            SectionHeader(
                "Estações mais pesquisadas hoje",
                caption = if (remote.isNotEmpty()) "trainstatus.pt" else "Neste dispositivo",
            )
            if (remote.isNotEmpty()) {
                FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    remote.forEach { Pill(it) }
                }
            } else if (localTop.isEmpty()) {
                EmptyLine("Ainda não pesquisaste estações hoje.")
            } else {
                FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    localTop.forEach { e -> Pill("${e.label} · ${e.count}×", onClick = { nav.station(e.key) }) }
                }
            }
        }

        // Contribuições recentes
        item {
            val remote = webData?.contributions.orEmpty()
            SectionHeader(
                "Contribuições recentes",
                caption = if (remote.isNotEmpty()) "trainstatus.pt" else "Neste dispositivo",
                actionLabel = "Ver todas",
                onAction = { nav.go(Routes.CONTRIBUTIONS) },
            )
            if (remote.isNotEmpty()) {
                FlatCard(Modifier.fillMaxWidth(), contentPadding = PaddingValues(0.dp)) {
                    remote.take(5).forEachIndexed { i, line ->
                        Text(line, Modifier.padding(16.dp), style = MaterialTheme.typography.bodyMedium)
                        if (i < minOf(remote.size, 5) - 1) RowDivider()
                    }
                }
            } else if (local.contributions.isEmpty()) {
                EmptyLine("Sem contribuições. Os contribuidores podem registar o material circulante de cada comboio.")
            } else {
                FlatCard(Modifier.fillMaxWidth(), contentPadding = PaddingValues(0.dp)) {
                    val items = local.contributions.take(5)
                    items.forEachIndexed { i, c ->
                        pt.carril.app.ui.components.ListRow(
                            title = "Comboio ${c.trainNumber}" + (c.status?.let { " · $it" } ?: ""),
                            subtitle = listOfNotNull(c.units.takeIf { it.isNotEmpty() }?.joinToString(" + "), c.date).joinToString(" · "),
                            onClick = { nav.train(c.trainNumber, c.date) },
                        )
                        if (i < items.lastIndex) RowDivider()
                    }
                }
            }
        }

        // Material circulante
        item {
            val remote = webData?.rollingStock.orEmpty()
            val todayUnits = local.sightings.filter { it.date == todayIso }
                .groupBy { it.unit }
                .entries.sortedByDescending { it.value.size }
                .take(12)
            SectionHeader(
                "Material circulante",
                caption = if (remote.isNotEmpty()) "Com mais contribuições · trainstatus.pt" else "Unidades vistas hoje em tempo real",
                actionLabel = "Pesquisar",
                onAction = { nav.go(Routes.ROLLING_STOCK) },
            )
            if (remote.isNotEmpty()) {
                FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    remote.forEach { u -> Pill(u, onClick = { nav.unit(u.substringBefore(' ').ifBlank { u }) }) }
                }
            } else if (todayUnits.isEmpty()) {
                EmptyLine("Ainda sem dados de material circulante hoje.")
            } else {
                FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    todayUnits.forEach { (unit, list) -> Pill("$unit · ${list.map { it.trainNumber }.distinct().size} comb.", onClick = { nav.unit(unit) }) }
                }
            }
        }
    }

    if (showDate) {
        DatePickerSheet(initial = date, onDismiss = { showDate = false }, onPick = { dateIso = it.toString() })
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
