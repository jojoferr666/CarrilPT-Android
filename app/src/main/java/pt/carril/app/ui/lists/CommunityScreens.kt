package pt.carril.app.ui.lists

import androidx.compose.ui.Alignment
import androidx.compose.ui.draw.clipToBounds
import androidx.compose.ui.draw.clip
import androidx.compose.foundation.background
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
import androidx.compose.material.icons.automirrored.outlined.ArrowBack
import androidx.compose.material.icons.outlined.Add
import androidx.compose.material.icons.outlined.CalendarMonth
import androidx.compose.material.icons.outlined.Close
import androidx.compose.material.icons.outlined.DeleteOutline
import androidx.compose.material.icons.outlined.PushPin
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
import androidx.compose.material3.SegmentedButton
import androidx.compose.material3.SegmentedButtonDefaults
import androidx.compose.material3.SingleChoiceSegmentedButtonRow
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.pulltorefresh.PullToRefreshBox
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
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

    private val _netRecent = MutableStateFlow<List<pt.carril.app.data.remote.UnitSummary>>(emptyList())
    /** Unidades vistas na rede nos últimos 3 dias, uma por unidade (contribuidores + arquivo do trainstatus). */
    val netRecent: StateFlow<List<pt.carril.app.data.remote.UnitSummary>> = _netRecent.asStateFlow()
    private val _netService = MutableStateFlow<List<pt.carril.app.data.remote.UnitContribution>>(emptyList())
    /** Unidades (rede) dos comboios a circular agora, hoje e ontem. */
    val netService: StateFlow<List<pt.carril.app.data.remote.UnitContribution>> = _netService.asStateFlow()

    /** Pede à rede as unidades dos comboios a circular (só quando a lista de comboios muda). */
    fun refreshService(trains: Set<Int>) = viewModelScope.launch {
        runCatching { c.contrib.unitsForTrains(trains) }.onSuccess { _netService.value = it }
    }
    private val _netSummary = MutableStateFlow<List<pt.carril.app.data.remote.UnitSummary>>(emptyList())
    /** Todas as unidades já vistas na rede (última viagem e n.º de viagens). */
    val netSummary: StateFlow<List<pt.carril.app.data.remote.UnitSummary>> = _netSummary.asStateFlow()

    /** Material circulante de toda a rede (Supabase), para Recentes e Por modelo (G3). */
    fun refreshNetwork() = viewModelScope.launch {
        launch { runCatching { c.contrib.unitSummary(days = 3) }.onSuccess { _netRecent.value = it } }
        launch { runCatching { c.contrib.unitSummary() }.onSuccess { _netSummary.value = it } }
    }

    private val _error = MutableStateFlow<String?>(null)
    /** Falha ao gravar (a alteração mostrada logo é desfeita). */
    val error: StateFlow<String?> = _error.asStateFlow()
    fun clearError() { _error.value = null }

    /** Otimista: aparece logo na lista; se o pedido falhar, sai e mostra o erro. */
    suspend fun addOccurrence(text: String, train: Int?, station: String?, pinHours: Int = 0) {
        pt.carril.app.data.repo.ContribRepository.validateOccurrence(text)
        val before = _carril.value
        val now = java.time.OffsetDateTime.now(TimeUtils.Lisbon).toString()
        _carril.value = listOf(pt.carril.app.data.remote.CarrilOccurrence(-System.currentTimeMillis(), now, train, station, text.trim(), c.settings.current.contributorName)) + before
        viewModelScope.launch {
            runCatching { c.contrib.addOccurrence(text, train, station, pinHours) }
                .onSuccess { refreshCarril() }
                .onFailure { _carril.value = before; _error.value = "Não foi possível publicar a ocorrência: ${it.message}" }
        }
    }

    fun unpinOccurrence(id: Long) {
        viewModelScope.launch {
            runCatching { c.contrib.unpinOccurrence(id) }
                .onSuccess { refreshCarril() }
                .onFailure { _error.value = "Não foi possível tirar do topo: ${it.message}" }
        }
    }

    fun deleteOccurrence(id: Long) {
        val before = _carril.value
        _carril.value = before.filter { it.id != id }
        viewModelScope.launch {
            runCatching { c.contrib.deleteOccurrence(id) }
                .onSuccess { refreshCarril() }
                .onFailure { _carril.value = before; _error.value = "Não foi possível apagar a ocorrência: ${it.message}" }
        }
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun OccurrencesScreen(nav: AppNav) {
    val vm = appViewModel { CommunityViewModel(it) }
    val saveError by vm.error.collectAsStateWithLifecycle()
    val toastContext = androidx.compose.ui.platform.LocalContext.current
    androidx.compose.runtime.LaunchedEffect(saveError) {
        saveError?.let { android.widget.Toast.makeText(toastContext, it, android.widget.Toast.LENGTH_LONG).show(); vm.clearError() }
    }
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
                            androidx.compose.foundation.layout.Row {
                                if (o.pinned) IconButton(onClick = { vm.unpinOccurrence(o.id) }) { Icon(Icons.Outlined.PushPin, "Tirar do topo da app") }
                                IconButton(onClick = { vm.deleteOccurrence(o.id) }) { Icon(Icons.Outlined.DeleteOutline, "Apagar") }
                            }
                        }) else null,
                    )
                    RowDivider(56.dp)
                }
            }
        }
    }

    if (writing) pt.carril.app.ui.contrib.OccurrenceDialog(
        initialTrain = null,
        onSave = { t, n, st, h -> vm.addOccurrence(t, n, st, h) },
        onDismiss = { writing = false },
    )
}

// ---------- Material circulante ----------

/**
 * Unidades indicadas (trainstatus ou contribuições) por comboio e data de serviço, para quando o tempo
 * real não as tem. Hoje e ontem: depois da meia-noite ainda circulam comboios que partiram ontem (G1).
 */
private fun unitsByService(sightings: List<pt.carril.app.data.local.UnitSighting>): Map<Pair<Int, String>, List<String>> {
    val today = TimeUtils.today()
    val days = setOf(today.toString(), today.minusDays(1).toString())
    return sightings.filter { it.date in days }.groupBy({ it.trainNumber to it.date }, { it.unit })
}

/** Chave de comparação: "0365" == "365", "592-123" == "592123", "UQE 3501" == "3501". */
fun unitKey(raw: String): String =
    raw.uppercase().replace("UQE", "").filter { it.isLetterOrDigit() }.trimStart('0')

/** Séries que não aparecem em "Por modelo" (por agora). */
private val HIDDEN_SERIES = setOf("Takargo", "Continental", "IP", "Vapor", "Histórico")

/** Série de uma unidade (ex.: "UQE 2400", "LOC 5600"); a UQE 3500 da Fertagus é uma série à parte da CP. */
private fun seriesOf(model: pt.carril.app.data.model.TrainModel): String =
    if (model == pt.carril.app.data.model.FleetCatalog.UQE3500FT) model.name else model.code

/** Unidade já observada: última viagem (comboio, dia e hora) e n.º de viagens (comboio + dia). */
private data class SeenUnit(val unit: String, val fleet: pt.carril.app.data.model.FleetUnit, val lastTrain: Int, val lastDate: String, val trips: Int, val lastDep: String? = null)

@Composable
fun RollingStockScreen(nav: AppNav) {
    val vm = appViewModel { CommunityViewModel(it) }
    val live by vm.live.collectAsStateWithLifecycle()
    val local by vm.local.collectAsStateWithLifecycle()
    val netRecent by vm.netRecent.collectAsStateWithLifecycle()
    val netSummary by vm.netSummary.collectAsStateWithLifecycle()
    val netService by vm.netService.collectAsStateWithLifecycle()
    LaunchedEffect(Unit) { vm.refreshNetwork() }
    val runningTrains = remember(live.vehicles) { live.vehicles.filter { it.status.isRunning }.mapTo(HashSet()) { it.trainNumber } }
    LaunchedEffect(runningTrains) { vm.refreshService(runningTrains) }
    var query by rememberSaveable { mutableStateOf("") }
    val key = unitKey(query)

    val inService = remember(live.vehicles, local.sightings, netService) {
        // Este telemóvel primeiro (o que abriste agora); o resto vem do arquivo na rede (trainstatus + contribuições).
        val known = netService.associate { (it.train to it.date.toString()) to it.units } + unitsByService(local.sightings)
        val today = TimeUtils.today().toString()
        live.vehicles.filter { it.status.isRunning }
            .flatMap { v -> v.units.ifEmpty { known[v.trainNumber to (v.runDate ?: today)].orEmpty() }.distinct().map { u -> u to v } }
            .sortedBy { it.first }
    }
    // Recentes: vistas na rede nos últimos dias (Supabase) + o que este telemóvel viu (G3).
    val recent = remember(local.sightings, netRecent) {
        val since = TimeUtils.today().minusDays(3).toString()
        // (unidade, último dia, n.º de viagens); a rede já vem resumida por unidade.
        val net = netRecent.associate { unitKey(it.unit) to Triple(it.unit, it.lastDate.toString(), it.trips) }
        val mine = local.sightings.filter { it.date >= since }.groupBy { unitKey(it.unit) }
            .mapValues { (_, l) -> Triple(l.maxBy { it.date }.unit, l.maxOf { it.date }, l.map { it.trainNumber to it.date }.distinct().size) }
        (net.keys + mine.keys).map { k ->
            val a = net[k]; val b = mine[k]
            when {
                a == null -> b!!
                b == null -> a
                else -> Triple(if (a.second >= b.second) a.first else b.first, maxOf(a.second, b.second), maxOf(a.third, b.third))
            }
        }.sortedByDescending { it.second }
    }
    // Por série: todas as do catálogo, cada uma com as unidades já observadas (rede + este telemóvel).
    val seen = remember(local.sightings, netSummary) {
        val mine = local.sightings.groupBy { unitKey(it.unit) }.mapValues { (_, list) ->
            val last = list.maxWith(compareBy({ it.date }, { it.dep ?: "" }, { it.lastSeenAt }))
            SeenUnit(last.unit, pt.carril.app.data.model.FleetCatalog.identify(last.unit, last.agencyId).withModel(last.model), last.trainNumber, last.date,
                list.map { it.trainNumber to it.date }.distinct().size, last.dep)
        }
        val net = netSummary.groupBy { unitKey(it.unit) }.mapValues { (_, list) ->
            val last = list.maxWith(compareBy({ it.lastDate }, { it.lastDep ?: "" }))
            SeenUnit(last.unit, pt.carril.app.data.model.FleetCatalog.identify(last.unit).withModel(last.model), last.lastTrain, last.lastDate.toString(),
                list.sumOf { it.trips }, last.lastDep)
        }
        // shortcut: o n.º de viagens é o maior dos dois (rede ou telemóvel), não a soma, para não contar duas vezes; somar só o que não está na rede se fizer falta.
        (mine.keys + net.keys).map { k ->
            val a = mine[k]; val b = net[k]
            when {
                a == null -> b!!
                b == null -> a
                else -> (if ("${a.lastDate} ${a.lastDep ?: ""}" >= "${b.lastDate} ${b.lastDep ?: ""}") a else b)
                    .copy(trips = maxOf(a.trips, b.trips))
            }
        }
    }
    val series = remember(seen) {
        val bySeries = seen.groupBy { seriesOf(it.fleet.model) }
        pt.carril.app.data.model.FleetCatalog.models.distinctBy { seriesOf(it) }.filter { seriesOf(it) !in HIDDEN_SERIES }
            .map { m -> m to bySeries[seriesOf(m)].orEmpty().sortedBy { it.fleet.number.filter(Char::isDigit).toIntOrNull() ?: Int.MAX_VALUE } }
    }
    var selectedSeries by rememberSaveable { mutableStateOf<String?>(null) }

    // Famílias em serviço agora (por modelo), da maior para a menor.
    val families = remember(inService) {
        inService.groupBy { (u, v) -> pt.carril.app.data.model.FleetCatalog.identify(u, v.agencyId).model }
            .map { (model, list) -> Family(model, list.size, list.first().second.category.color) }
            .sortedByDescending { it.count }
    }
    var family by rememberSaveable { mutableStateOf<String?>(null) }

    // Separadores: Em serviço, Vistas recentemente, Por modelo (deslizar acompanha o dedo, como na estação).
    val pager = androidx.compose.foundation.pager.rememberPagerState { 3 }
    val pagerScope = rememberCoroutineScope()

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
            Spacer(Modifier.height(12.dp))
            SingleChoiceSegmentedButtonRow(Modifier.fillMaxWidth().padding(horizontal = 16.dp)) {
                val labels = listOf("Em serviço", "Recentes", "Por modelo")
                labels.forEachIndexed { i, label ->
                    SegmentedButton(
                        selected = pager.targetPage == i,
                        onClick = { pagerScope.launch { pager.animateScrollToPage(i) } },
                        shape = SegmentedButtonDefaults.itemShape(i, labels.size),
                        label = { Text(label, maxLines = 1) },
                    )
                }
            }
            androidx.compose.foundation.pager.HorizontalPager(state = pager, modifier = Modifier.weight(1f).fillMaxWidth(), beyondViewportPageCount = 1) { page ->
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
                when (page) {
                0 -> {
                if (key.isEmpty() && inService.isNotEmpty()) {
                    item {
                        FleetHero(
                            units = inService.size,
                            trains = inService.map { it.second.trainNumber }.distinct().size,
                            families = families,
                        )
                    }
                    item {
                        FamilyCards(families, selected = family, onSelect = { family = if (family == it) null else it })
                    }
                }
                val filteredService = inService.filter { (u, v) ->
                    (key.isEmpty() || unitKey(u).startsWith(key)) &&
                        (family == null || pt.carril.app.data.model.FleetCatalog.identify(u, v.agencyId).model.name == family)
                }
                item { Header("Em serviço agora (${filteredService.size})" + (family?.let { " · $it" } ?: "")) }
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
                        leading = { UnitLeading(fu.model) },
                        onClick = { nav.unit(unit) },
                    )
                    RowDivider(56.dp)
                }
                }
                1 -> {
                val filteredRecent = recent.filter { key.isEmpty() || unitKey(it.first).startsWith(key) }
                item { Header("Vistas recentemente") }
                if (filteredRecent.isEmpty()) {
                    item {
                        Text(
                            "Ainda sem unidades vistas. O histórico é construído sempre que uma unidade aparece em tempo real, e pelas contribuições.",
                            Modifier.padding(horizontal = 16.dp),
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                        )
                    }
                }
                items(filteredRecent, key = { "r-${it.first}" }) { (unit, lastDate, trains) ->
                    val fu = pt.carril.app.data.model.FleetCatalog.identify(unit)
                    ListRow(
                        title = "${fu.model.code} · ${fu.number}",
                        subtitle = "Última vez: ${runCatching { TimeUtils.niceDate(LocalDate.parse(lastDate)) }.getOrDefault(lastDate)} · $trains comboio(s)",
                        leading = { UnitLeading(fu.model) },
                        onClick = { nav.unit(unit) },
                    )
                    RowDivider()
                }
                }
                else -> {
                val open = series.firstOrNull { seriesOf(it.first) == selectedSeries }
                if (open == null) {
                    item { Header("Séries") }
                    items(series, key = { "m-${seriesOf(it.first)}" }) { (model, units) ->
                        val n = units.count { key.isEmpty() || unitKey(it.unit).startsWith(key) }
                        ListRow(
                            title = "$n • ${seriesOf(model)}",
                            subtitle = if (n == 0) "Nenhuma unidade observada" else null,
                            leading = { UnitLeading(model) },
                            onClick = { selectedSeries = seriesOf(model) },
                        )
                        RowDivider(56.dp)
                    }
                } else {
                    val (model, all) = open
                    val units = all.filter { key.isEmpty() || unitKey(it.unit).startsWith(key) }
                    item {
                        ListRow(
                            title = "Todas as séries",
                            leading = { Icon(Icons.AutoMirrored.Outlined.ArrowBack, null, tint = MaterialTheme.colorScheme.primary) },
                            onClick = { selectedSeries = null },
                        )
                        RowDivider(56.dp)
                    }
                    item { Header("${seriesOf(model)} (${units.size})") }
                    if (units.isEmpty()) {
                        item {
                            Text("Ainda nenhuma unidade desta série foi observada.", Modifier.padding(horizontal = 16.dp), color = MaterialTheme.colorScheme.onSurfaceVariant)
                        }
                    }
                    items(units, key = { "u-${it.unit}" }) { u ->
                        ListRow(
                            title = "${u.fleet.model.code} · ${u.fleet.number}",
                            subtitle = listOfNotNull(
                                "Última viagem: comboio ${u.lastTrain}, ${runCatching { TimeUtils.niceDate(LocalDate.parse(u.lastDate)) }.getOrDefault(u.lastDate)}" +
                                    (u.lastDep?.let { " às $it" } ?: ""),
                                "${u.trips} viage${if (u.trips == 1) "m" else "ns"}",
                            ).joinToString(" · "),
                            leading = { UnitLeading(u.fleet.model) },
                            onClick = { nav.unit(u.unit) },
                        )
                        RowDivider(56.dp)
                    }
                }
                }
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

    val known = unitsByService(local.sightings)
    val todayStr = TimeUtils.today().toString()
    val current = live.vehicles.filter { v ->
        v.status.isRunning && v.units.ifEmpty { known[v.trainNumber to (v.runDate ?: todayStr)].orEmpty() }.any { unitKey(it) == key }
    }
    val history = local.sightings.filter { unitKey(it.unit) == key }
    val agency = current.firstOrNull()?.agencyId ?: history.firstOrNull()?.agencyId ?: "CP"
    val fleet = pt.carril.app.data.model.FleetCatalog.identify(unit, agency)
    val timeFmt = java.time.format.DateTimeFormatter.ofPattern("HH:mm")
    fun hhmm(ms: Long) = java.time.Instant.ofEpochMilli(ms).atZone(TimeUtils.Lisbon).toLocalTime().format(timeFmt)
    val container = pt.carril.app.ui.LocalAppContainer.current
    val carrilHistory by androidx.compose.runtime.produceState(emptyList<pt.carril.app.data.remote.UnitContribution>(), unit) {
        value = runCatching { container.contrib.unitHistory(unit) }.getOrDefault(emptyList())
    }
    // Rota pelo horário de hoje do mesmo número, só quando o registo não a tem (os registos antigos).
    // shortcut: um comboio que hoje não circula fica sem rota nesses registos antigos; pedir o GTFS de cada dia se fizer falta.
    val todayTrips by androidx.compose.runtime.produceState(emptyMap<Int, pt.carril.app.data.model.TimetableTrip>()) {
        value = runCatching { container.timetable.ensureToday() }.getOrDefault(emptyMap())
    }
    // Serviços por dia: registos públicos (Supabase) + o que este telemóvel viu, juntos por comboio e dia (G8).
    val services = remember(history, carrilHistory, todayTrips) {
        val m = LinkedHashMap<Pair<Int, String>, UnitService>()
        fun add(sv: UnitService) {
            val k = sv.train to sv.date
            m[k] = m[k]?.let { o ->
                o.copy(
                    dep = o.dep ?: sv.dep, origin = o.origin ?: sv.origin, destination = o.destination ?: sv.destination,
                    service = o.service ?: sv.service, seen = o.seen ?: sv.seen, seenAt = o.seenAt ?: sv.seenAt,
                    sources = (o.sources + sv.sources).distinct(),
                )
            } ?: sv
        }
        carrilHistory.forEach { h ->
            add(UnitService(h.train, h.date.toString(), h.dep, h.origin, h.destination, null, null, null,
                listOf(if (h.fromTrainStatus) "trainstatus.pt" else (h.author ?: "CarrilPT"))))
        }
        history.forEach { s ->
            val live = s.source == pt.carril.app.data.local.UnitSighting.SOURCE_LIVE
            add(UnitService(s.trainNumber, s.date, s.dep, s.origin, s.destination, s.service,
                if (live) (if (s.lastSeenAt - s.seenAt > 60_000) "visto ${hhmm(s.seenAt)}–${hhmm(s.lastSeenAt)}" else "visto às ${hhmm(s.seenAt)}") else null,
                if (live) s.seenAt else null,
                listOf(if (live) "tempo real" else s.source)))
        }
        m.values.map { sv ->
            if (sv.origin != null || sv.destination != null) sv
            else todayTrips[sv.train]?.let { t -> sv.copy(origin = t.originName, destination = t.destinationName) } ?: sv
        }
    }
    val byDate = services.groupBy { it.date }.toSortedMap(compareByDescending { it })
    var shownDays by rememberSaveable { mutableStateOf(3) }

    ScreenScaffold(
        title = "${fleet.model.code} · ${fleet.number}",
        subtitle = fleet.model.description,
        onBack = nav::back,
    ) { padding ->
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
            item {
                SectionHeader(
                    "Serviços por dia",
                    caption = "${services.size} viagem(ns) em ${byDate.size} dia(s) · CarrilPT, trainstatus.pt e tempo real",
                )
                if (services.isEmpty()) {
                    Text(
                        "Ainda sem histórico. É construído automaticamente sempre que esta unidade aparece em tempo real, " +
                            "pelas contribuições e pelo arquivo do trainstatus.pt.",
                        style = MaterialTheme.typography.bodyMedium,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                }
            }
            byDate.entries.take(shownDays).forEach { (d, list) ->
                item(key = "d-$d") {
                    Text(
                        runCatching { TimeUtils.niceDate(LocalDate.parse(d)) }.getOrDefault(d),
                        Modifier.padding(top = 14.dp, bottom = 6.dp),
                        style = MaterialTheme.typography.labelLarge,
                        color = MaterialTheme.colorScheme.primary,
                    )
                    FlatCard(Modifier.fillMaxWidth(), contentPadding = PaddingValues(0.dp)) {
                        // Pela hora de partida real do serviço, a mais tardia em cima (sem ela, a hora a que foi visto).
                        val trips = list.sortedByDescending { it.sortKey() }
                        trips.forEachIndexed { i, sv ->
                            ListRow(
                                title = "Comboio ${sv.train}" + (sv.service?.let { " · $it" } ?: "") + (sv.dep?.let { " · $it" } ?: ""),
                                subtitle = listOfNotNull(
                                    if (sv.origin != null || sv.destination != null) "${sv.origin ?: "—"} → ${sv.destination ?: "—"}" else null,
                                    sv.seen,
                                    sv.sources.joinToString(", "),
                                ).joinToString(" · "),
                                leading = { Icon(Icons.Outlined.Train, null, tint = MaterialTheme.colorScheme.onSurfaceVariant) },
                                onClick = { nav.train(sv.train, sv.date) },
                            )
                            if (i < trips.lastIndex) RowDivider(56.dp)
                        }
                    }
                }
            }
            if (byDate.size > shownDays) {
                item {
                    Row(Modifier.fillMaxWidth().padding(top = 12.dp), horizontalArrangement = Arrangement.Center) {
                        androidx.compose.material3.OutlinedButton(onClick = { shownDays += 7 }) { Text("Mostrar mais") }
                    }
                }
            }
        }
    }
}

/** Um serviço feito pela unidade num dia (junta as várias fontes). */
private data class UnitService(
    val train: Int,
    val date: String,
    val dep: String?,
    val origin: String?,
    val destination: String?,
    val service: String?,
    val seen: String?,
    val seenAt: Long?,
    val sources: List<String>,
) {
    /** Minutos do dia da partida (ou da hora a que foi visto), para ordenar. */
    fun sortKey(): Int = TimeUtils.parseHHmm(dep)?.toSecondOfDay()?.div(60)
        ?: seenAt?.let { java.time.Instant.ofEpochMilli(it).atZone(TimeUtils.Lisbon).toLocalTime().toSecondOfDay() / 60 }
        ?: -1
}

/** Família (modelo) de material circulante com o n.º de unidades em serviço. */
private data class Family(val model: pt.carril.app.data.model.TrainModel, val count: Int, val color: androidx.compose.ui.graphics.Color)

/** Resumo no topo: unidades em serviço e barra com o peso de cada família. */
@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun FleetHero(units: Int, trains: Int, families: List<Family>) {
    FlatCard(Modifier.fillMaxWidth().padding(start = 16.dp, end = 16.dp, top = 12.dp)) {
        Row(verticalAlignment = Alignment.Bottom) {
            Text("$units", style = MaterialTheme.typography.displaySmall, color = MaterialTheme.colorScheme.primary)
            Spacer(Modifier.width(10.dp))
            Column(Modifier.padding(bottom = 6.dp)) {
                Text("unidades em serviço agora", style = MaterialTheme.typography.bodyMedium)
                Text("em $trains comboio${if (trains == 1) "" else "s"} · ${families.size} família${if (families.size == 1) "" else "s"}", style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
            }
        }
        Spacer(Modifier.height(12.dp))
        // Barra: cada família com a largura proporcional ao n.º de unidades em serviço.
        Row(Modifier.fillMaxWidth().height(10.dp).clip(androidx.compose.foundation.shape.RoundedCornerShape(5.dp))) {
            families.forEachIndexed { i, f ->
                androidx.compose.foundation.layout.Box(
                    Modifier.weight(f.count.toFloat()).fillMaxSize()
                        .background(f.color.copy(alpha = if (i % 2 == 0) 1f else 0.7f)),
                )
            }
        }
        Spacer(Modifier.height(8.dp))
        FlowRow(horizontalArrangement = Arrangement.spacedBy(12.dp), verticalArrangement = Arrangement.spacedBy(4.dp)) {
            families.forEachIndexed { i, f ->
                Row(verticalAlignment = Alignment.CenterVertically) {
                    androidx.compose.foundation.layout.Box(Modifier.size(8.dp).background(f.color.copy(alpha = if (i % 2 == 0) 1f else 0.7f), androidx.compose.foundation.shape.CircleShape))
                    Spacer(Modifier.width(4.dp))
                    Text("${f.model.code} ${f.count}", style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                }
            }
        }
    }
}

/** Cartões por família, com o desenho; tocar filtra a lista "Em serviço agora". */
@Composable
private fun FamilyCards(families: List<Family>, selected: String?, onSelect: (String) -> Unit) {
    androidx.compose.foundation.lazy.LazyRow(
        contentPadding = PaddingValues(horizontal = 16.dp, vertical = 12.dp),
        horizontalArrangement = Arrangement.spacedBy(10.dp),
    ) {
        items(families, key = { it.model.name }) { f ->
            val on = selected == f.model.name
            androidx.compose.material3.Surface(
                onClick = { onSelect(f.model.name) },
                shape = MaterialTheme.shapes.medium,
                color = if (on) MaterialTheme.colorScheme.primaryContainer else MaterialTheme.colorScheme.surfaceContainerLow,
                border = androidx.compose.foundation.BorderStroke(1.dp, if (on) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.outlineVariant),
            ) {
                Column(Modifier.width(150.dp).padding(12.dp)) {
                    androidx.compose.foundation.layout.Box(Modifier.height(30.dp).fillMaxWidth().clipToBounds(), contentAlignment = Alignment.CenterStart) {
                        pt.carril.app.ui.components.UnitDrawing(f.model, 26.dp)
                    }
                    Spacer(Modifier.height(8.dp))
                    Text(f.model.name, style = MaterialTheme.typography.titleSmall, maxLines = 1, overflow = androidx.compose.ui.text.style.TextOverflow.Ellipsis)
                    Text("${f.count} em serviço", style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                }
            }
        }
    }
}

/** Desenho pequeno da unidade à esquerda de cada linha (ícone se não houver desenho). */
@Composable
private fun UnitLeading(model: pt.carril.app.data.model.TrainModel) {
    androidx.compose.foundation.layout.Box(Modifier.width(56.dp).height(24.dp).clipToBounds(), contentAlignment = Alignment.CenterStart) {
        if (pt.carril.app.ui.components.trainImageRes(model.image) != null) pt.carril.app.ui.components.UnitDrawing(model, 18.dp)
        else Icon(Icons.Outlined.ViewModule, null, tint = MaterialTheme.colorScheme.onSurfaceVariant)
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
