package pt.carril.app.ui.lists

import androidx.compose.ui.Alignment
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
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.Add
import androidx.compose.material.icons.outlined.CalendarMonth
import androidx.compose.material.icons.outlined.Close
import androidx.compose.material.icons.outlined.DeleteOutline
import androidx.compose.material.icons.outlined.Info
import androidx.compose.material.icons.outlined.Lock
import androidx.compose.material.icons.outlined.Search
import androidx.compose.material.icons.outlined.Train
import androidx.compose.material.icons.outlined.ViewModule
import androidx.compose.material.icons.outlined.WarningAmber
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.ExtendedFloatingActionButton
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.pulltorefresh.PullToRefreshBox
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.input.KeyboardCapitalization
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
import pt.carril.app.data.local.LocalStore
import pt.carril.app.data.model.TrainStatusHome
import pt.carril.app.data.repo.Load
import pt.carril.app.data.repo.LiveState
import pt.carril.app.data.repo.loadCatching
import pt.carril.app.ui.LocalAppContainer
import pt.carril.app.ui.LocalSettings
import pt.carril.app.ui.appViewModel
import pt.carril.app.ui.components.DatePickerSheet
import pt.carril.app.ui.components.ErrorState
import pt.carril.app.ui.components.FlatCard
import pt.carril.app.ui.components.InfoBanner
import pt.carril.app.ui.components.ListRow
import pt.carril.app.ui.components.LoadingState
import pt.carril.app.ui.components.MessageState
import pt.carril.app.ui.components.Pill
import pt.carril.app.ui.components.RowDivider
import pt.carril.app.ui.components.ScreenScaffold
import pt.carril.app.ui.components.SectionHeader
import pt.carril.app.ui.home.OccurrenceRow
import pt.carril.app.ui.map.formatUnit
import pt.carril.app.ui.navigation.AppNav
import pt.carril.app.ui.navigation.Routes
import pt.carril.app.util.TimeUtils
import java.time.LocalDate

// ---------- Ocorrências ----------

class CommunityViewModel(private val c: AppContainer) : ViewModel() {
    private val _web = MutableStateFlow<Load<TrainStatusHome>>(Load.Loading)
    val web: StateFlow<Load<TrainStatusHome>> = _web.asStateFlow()
    private val _refreshing = MutableStateFlow(false)
    val refreshing: StateFlow<Boolean> = _refreshing.asStateFlow()

    val local: StateFlow<LocalData> = c.local.data
    val live: StateFlow<LiveState> = c.live.state

    init { refresh(false) }

    fun refresh(force: Boolean = true) {
        refreshCarril()
        viewModelScope.launch {
            _refreshing.value = force
            _web.value = loadCatching { c.rail.trainStatusHome(force) }
            _refreshing.value = false
        }
    }

    private val _carril = MutableStateFlow<List<pt.carril.app.data.remote.CarrilOccurrence>>(emptyList())
    /** Ocorrências escritas pelo contribuidor da CarrilPT. */
    val carril: StateFlow<List<pt.carril.app.data.remote.CarrilOccurrence>> = _carril.asStateFlow()

    fun refreshCarril() = viewModelScope.launch {
        runCatching { c.contrib.occurrences() }.onSuccess { _carril.value = it }
    }

    suspend fun addOccurrence(text: String, train: Int?, station: String?) {
        c.contrib.addOccurrence(text, train, station)
        refreshCarril()
    }

    fun deleteOccurrence(id: Long) = viewModelScope.launch {
        runCatching { c.contrib.deleteOccurrence(id) }
        refreshCarril()
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun OccurrencesScreen(nav: AppNav) {
    val vm = appViewModel { CommunityViewModel(it) }
    val web by vm.web.collectAsStateWithLifecycle()
    val refreshing by vm.refreshing.collectAsStateWithLifecycle()
    val carril by vm.carril.collectAsStateWithLifecycle()
    val settings = LocalSettings.current
    var writing by rememberSaveable { mutableStateOf(false) }

    ScreenScaffold(
        title = "Ocorrências",
        subtitle = "CarrilPT e trainstatus.pt",
        onBack = nav::back,
        floatingActionButton = {
            if (settings.isContributor) ExtendedFloatingActionButton(
                onClick = { writing = true },
                icon = { Icon(Icons.Outlined.Add, null) },
                text = { Text("Nova ocorrência") },
                containerColor = MaterialTheme.colorScheme.primary,
                contentColor = MaterialTheme.colorScheme.onPrimary,
                elevation = androidx.compose.material3.FloatingActionButtonDefaults.elevation(0.dp, 0.dp, 0.dp, 0.dp),
            )
        },
    ) { padding ->
        PullToRefreshBox(isRefreshing = refreshing, onRefresh = { vm.refresh() }, modifier = Modifier.fillMaxSize().padding(padding), indicator = { if (refreshing) pt.carril.app.ui.components.CarrilLoader(Modifier.align(Alignment.TopCenter).padding(top = 12.dp), size = 44.dp) }) {
            LazyColumn(Modifier.fillMaxSize(), contentPadding = PaddingValues(bottom = 96.dp)) {
                // O que o trainstatus mostra agora e ainda não está no arquivo (sem dia: acabou de aparecer).
                when (val w = web) {
                    is Load.Loading -> if (carril.isEmpty()) item { LoadingState() }
                    is Load.Error -> if (carril.isEmpty()) item { ErrorState(w.message, onRetry = { vm.refresh() }) }
                    is Load.Ok -> {
                        if (w.value.occurrences.isEmpty() && carril.isEmpty()) {
                            item { MessageState(Icons.Outlined.WarningAmber, "Sem ocorrências", message = "Não há ocorrências registadas de momento.") }
                        }
                        val archived = carril.filter { it.fromTrainStatus }.map { it.text.trim() }.toSet()
                        items(w.value.occurrences.filter { it.text.trim() !in archived }) { o ->
                            OccurrenceRow(o, onClick = o.trainNumber?.let { n -> { nav.train(n) } })
                            RowDivider(56.dp)
                        }
                    }
                }
                // Arquivo público (CarrilPT + trainstatus), com dia e hora, do mais recente para o mais antigo.
                items(carril, key = { "c-${it.id}" }) { o ->
                    pt.carril.app.ui.contrib.CarrilOccurrenceRow(
                        o,
                        // abre o comboio no dia da ocorrência
                        onClick = o.train?.let { n -> { nav.train(n, o.day?.toString()) } },
                        trailing = if (settings.isContributor && !o.fromTrainStatus) ({
                            IconButton(onClick = { vm.deleteOccurrence(o.id) }) { Icon(Icons.Outlined.DeleteOutline, "Apagar") }
                        }) else null,
                    )
                    RowDivider(56.dp)
                }
            }
        }
    }

    if (writing) pt.carril.app.ui.contrib.OccurrenceDialog(
        initialTrain = null,
        onSave = { t, n, st -> vm.addOccurrence(t, n, st) },
        onDismiss = { writing = false },
    )
}

// ---------- Material circulante ----------

/** Unidades indicadas hoje (trainstatus ou contribuições) por comboio, para quando o tempo real não as tem (ex.: Alfa Pendular). */
private fun unitsToday(sightings: List<pt.carril.app.data.local.UnitSighting>): Map<Int, List<String>> {
    val today = TimeUtils.today().toString()
    return sightings.filter { it.date == today }.groupBy({ it.trainNumber }, { it.unit })
}

/** Chave de comparação: "0365" == "365", "592-123" == "592123", "UQE 3501" == "3501". */
fun unitKey(raw: String): String =
    raw.uppercase().replace("UQE", "").filter { it.isLetterOrDigit() }.trimStart('0')

@Composable
fun RollingStockScreen(nav: AppNav) {
    val vm = appViewModel { CommunityViewModel(it) }
    val live by vm.live.collectAsStateWithLifecycle()
    val local by vm.local.collectAsStateWithLifecycle()
    var query by rememberSaveable { mutableStateOf("") }
    val key = unitKey(query)

    val inService = remember(live.vehicles, local.sightings) {
        val known = unitsToday(local.sightings)
        live.vehicles.filter { it.status.isRunning }
            .flatMap { v -> v.units.ifEmpty { known[v.trainNumber].orEmpty() }.distinct().map { u -> u to v } }
            .sortedBy { it.first }
    }
    val recent = remember(local.sightings) {
        local.sightings.groupBy { it.unit }
            .map { (unit, list) -> Triple(unit, list.maxOf { it.date }, list.map { it.trainNumber }.distinct().size) }
            .sortedByDescending { it.second }
    }

    ScreenScaffold(title = "Material circulante", subtitle = "Unidades em serviço e histórico", onBack = nav::back) { padding ->
        Column(Modifier.fillMaxSize().padding(padding).imePadding()) {
            OutlinedTextField(
                value = query,
                onValueChange = { query = it },
                modifier = Modifier.fillMaxWidth().padding(horizontal = 16.dp),
                placeholder = { Text("Número da unidade (ex.: 0365, 2240, 592-123)") },
                leadingIcon = { Icon(Icons.Outlined.Search, null) },
                trailingIcon = { if (query.isNotEmpty()) IconButton(onClick = { query = "" }) { Icon(Icons.Outlined.Close, "Limpar") } },
                singleLine = true,
                shape = MaterialTheme.shapes.small,
                keyboardOptions = KeyboardOptions(imeAction = ImeAction.Search, capitalization = KeyboardCapitalization.Characters),
            )
            LazyColumn(Modifier.fillMaxSize(), contentPadding = PaddingValues(bottom = 24.dp)) {
                if (key.isNotEmpty()) {
                    item {
                        ListRow(
                            title = "Ver histórico da unidade ${query.trim()}",
                            leading = { Icon(Icons.Outlined.Search, null, tint = MaterialTheme.colorScheme.primary) },
                            onClick = { nav.unit(query.trim()) },
                        )
                        RowDivider(56.dp)
                    }
                }
                val filteredService = inService.filter { key.isEmpty() || unitKey(it.first).startsWith(key) }
                item { Header("Em serviço agora (${filteredService.size})") }
                if (filteredService.isEmpty()) {
                    item {
                        Text(
                            if (live.loading) "A carregar…" else "Sem unidades em serviço com dados disponíveis.",
                            Modifier.padding(horizontal = 16.dp),
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                        )
                    }
                }
                items(filteredService, key = { "s-${it.first}-${it.second.key}" }) { (unit, v) ->
                    val fu = pt.carril.app.data.model.FleetCatalog.identify(unit, v.agencyId)
                    ListRow(
                        modifier = Modifier.animateItem(),
                        title = "${fu.model.code} · ${fu.number}",
                        subtitle = "Comboio ${v.trainNumber} · ${v.origin?.name ?: "—"} → ${v.destination?.name ?: "—"}",
                        leading = { Icon(Icons.Outlined.ViewModule, null, tint = MaterialTheme.colorScheme.onSurfaceVariant) },
                        onClick = { nav.unit(unit) },
                    )
                    RowDivider(56.dp)
                }
                val filteredRecent = recent.filter { key.isEmpty() || unitKey(it.first).startsWith(key) }.take(100)
                if (filteredRecent.isNotEmpty()) {
                    item { Header("Vistas recentemente") }
                    items(filteredRecent, key = { "r-${it.first}" }) { (unit, lastDate, trains) ->
                        val fu = pt.carril.app.data.model.FleetCatalog.identify(unit)
                        ListRow(
                            title = "${fu.model.code} · ${fu.number}",
                            subtitle = "Última vez: ${runCatching { TimeUtils.niceDate(LocalDate.parse(lastDate)) }.getOrDefault(lastDate)} · $trains comboio(s)",
                            onClick = { nav.unit(unit) },
                        )
                        RowDivider()
                    }
                }
            }
        }
    }
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
fun UnitScreen(nav: AppNav, unit: String) {
    val vm = appViewModel(key = "unit-$unit") { CommunityViewModel(it) }
    val live by vm.live.collectAsStateWithLifecycle()
    val local by vm.local.collectAsStateWithLifecycle()
    val key = unitKey(unit)

    val known = unitsToday(local.sightings)
    val current = live.vehicles.filter { v -> v.status.isRunning && v.units.ifEmpty { known[v.trainNumber].orEmpty() }.any { unitKey(it) == key } }
    val history = local.sightings.filter { unitKey(it.unit) == key }.sortedWith(compareByDescending<pt.carril.app.data.local.UnitSighting> { it.date }.thenByDescending { it.seenAt })
    val byDate = history.groupBy { it.date }
    val agency = current.firstOrNull()?.agencyId ?: history.firstOrNull()?.agencyId ?: "CP"
    val fleet = pt.carril.app.data.model.FleetCatalog.identify(unit, agency)
    val timeFmt = java.time.format.DateTimeFormatter.ofPattern("HH:mm")
    fun hhmm(ms: Long) = java.time.Instant.ofEpochMilli(ms).atZone(TimeUtils.Lisbon).toLocalTime().format(timeFmt)
    val container = pt.carril.app.ui.LocalAppContainer.current
    val carrilHistory by androidx.compose.runtime.produceState(emptyList<pt.carril.app.data.remote.UnitContribution>(), unit) {
        value = runCatching { container.contrib.unitHistory(unit) }.getOrDefault(emptyList())
    }

    ScreenScaffold(title = "${fleet.model.code} · ${fleet.number}", subtitle = fleet.model.description, onBack = nav::back) { padding ->
        LazyColumn(Modifier.fillMaxSize().padding(padding), contentPadding = PaddingValues(start = 16.dp, end = 16.dp, bottom = 24.dp)) {
            item {
                FlatCard(Modifier.fillMaxWidth()) {
                    pt.carril.app.ui.components.TrainComposition(
                        units = listOf(unit),
                        agencyId = agency,
                        accent = current.firstOrNull()?.category?.color ?: MaterialTheme.colorScheme.primary,
                    )
                }
            }
            item {
                SectionHeader("Agora", caption = "Segundo os dados em tempo real")
                if (current.isEmpty()) {
                    Text(
                        "Esta unidade não está a fazer nenhum comboio de momento (ou o operador não publica esta informação).",
                        style = MaterialTheme.typography.bodyMedium,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                } else {
                    FlatCard(Modifier.fillMaxWidth(), contentPadding = PaddingValues(0.dp)) {
                        current.forEachIndexed { i, v ->
                            TrainListRow(v, onClick = { nav.train(v.trainNumber, v.runDate) })
                            if (i < current.lastIndex) RowDivider(72.dp)
                        }
                    }
                }
            }
            if (carrilHistory.isNotEmpty()) {
                item {
                    SectionHeader("Registos públicos", caption = "Serviços desta unidade indicados na CarrilPT e no trainstatus.pt")
                    FlatCard(Modifier.fillMaxWidth(), contentPadding = PaddingValues(0.dp)) {
                        carrilHistory.forEachIndexed { i, h ->
                            ListRow(
                                title = "Comboio ${h.train}",
                                subtitle = listOfNotNull(
                                    TimeUtils.niceDate(h.date) + (h.dep?.let { ", partida às $it" } ?: ""),
                                    h.units.takeIf { it.size > 1 }?.joinToString(" + "),
                                    h.author,
                                    if (h.fromTrainStatus) "trainstatus.pt" else "CarrilPT",
                                ).joinToString(" · "),
                                leading = { Icon(Icons.Outlined.Train, null, tint = MaterialTheme.colorScheme.onSurfaceVariant) },
                                onClick = { nav.train(h.train, h.date.toString()) },
                            )
                            if (i < carrilHistory.lastIndex) RowDivider(56.dp)
                        }
                    }
                }
            }
            item {
                SectionHeader(
                    "Histórico de serviços",
                    caption = "${history.map { it.trainNumber to it.date }.distinct().size} viagem(ns) em ${byDate.size} dia(s)",
                )
                if (history.isEmpty()) {
                    Text(
                        "Ainda sem histórico. É construído automaticamente (a cada 15 min, mesmo com a app fechada) " +
                            "sempre que esta unidade aparece em tempo real, e pelas contribuições.",
                        style = MaterialTheme.typography.bodyMedium,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                }
            }
            byDate.forEach { (d, list) ->
                item(key = "d-$d") {
                    Text(
                        runCatching { TimeUtils.niceDate(LocalDate.parse(d)) }.getOrDefault(d),
                        Modifier.padding(top = 14.dp, bottom = 6.dp),
                        style = MaterialTheme.typography.labelLarge,
                        color = MaterialTheme.colorScheme.primary,
                    )
                    FlatCard(Modifier.fillMaxWidth(), contentPadding = PaddingValues(0.dp)) {
                        val trips = list.distinctBy { it.trainNumber }
                        trips.forEachIndexed { i, s ->
                            ListRow(
                                title = "Comboio ${s.trainNumber}" + (s.service?.let { " · $it" } ?: ""),
                                subtitle = listOfNotNull(
                                    if (s.origin != null || s.destination != null) "${s.origin ?: "—"} → ${s.destination ?: "—"}" else null,
                                    if (s.source == pt.carril.app.data.local.UnitSighting.SOURCE_LIVE) {
                                        if (s.lastSeenAt - s.seenAt > 60_000) "visto ${hhmm(s.seenAt)}–${hhmm(s.lastSeenAt)}" else "visto às ${hhmm(s.seenAt)}"
                                    } else s.source,
                                ).joinToString(" · "),
                                leading = { Icon(Icons.Outlined.Train, null, tint = MaterialTheme.colorScheme.onSurfaceVariant) },
                                onClick = { nav.train(s.trainNumber, s.date) },
                            )
                            if (i < trips.lastIndex) RowDivider(56.dp)
                        }
                    }
                }
            }
        }
    }
}

@Composable
private fun Header(text: String) {
    Text(
        text.uppercase(),
        Modifier.padding(start = 16.dp, top = 20.dp, bottom = 6.dp),
        style = MaterialTheme.typography.labelMedium,
        color = MaterialTheme.colorScheme.primary,
    )
}
