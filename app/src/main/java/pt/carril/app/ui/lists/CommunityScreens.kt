package pt.carril.app.ui.lists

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
import pt.carril.app.data.local.Contribution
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
        viewModelScope.launch {
            _refreshing.value = force
            _web.value = loadCatching { c.rail.trainStatusHome(force) }
            _refreshing.value = false
        }
    }

    fun delete(id: String) = viewModelScope.launch { c.local.deleteContribution(id) }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun OccurrencesScreen(nav: AppNav) {
    val vm = appViewModel { CommunityViewModel(it) }
    val web by vm.web.collectAsStateWithLifecycle()
    val refreshing by vm.refreshing.collectAsStateWithLifecycle()

    ScreenScaffold(title = "Ocorrências", subtitle = "Reportadas pela comunidade · trainstatus.pt", onBack = nav::back) { padding ->
        PullToRefreshBox(isRefreshing = refreshing, onRefresh = { vm.refresh() }, modifier = Modifier.fillMaxSize().padding(padding)) {
            LazyColumn(Modifier.fillMaxSize(), contentPadding = PaddingValues(bottom = 24.dp)) {
                when (val w = web) {
                    is Load.Loading -> item { LoadingState() }
                    is Load.Error -> item { ErrorState(w.message, onRetry = { vm.refresh() }) }
                    is Load.Ok -> {
                        if (w.value.occurrences.isEmpty()) {
                            item { MessageState(Icons.Outlined.WarningAmber, "Sem ocorrências", message = "Não há ocorrências registadas de momento.") }
                        }
                        items(w.value.occurrences) { o ->
                            OccurrenceRow(o, onClick = o.trainNumber?.let { n -> { nav.train(n) } })
                            RowDivider(56.dp)
                        }
                    }
                }
            }
        }
    }
}

// ---------- Material circulante ----------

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

    val inService = remember(live.vehicles) {
        live.vehicles.filter { it.status.isRunning }
            .flatMap { v -> v.units.distinct().map { u -> u to v } }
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

    val current = live.vehicles.filter { v -> v.status.isRunning && v.units.any { unitKey(it) == key } }
    val history = local.sightings.filter { unitKey(it.unit) == key }.sortedWith(compareByDescending<pt.carril.app.data.local.UnitSighting> { it.date }.thenByDescending { it.seenAt })
    val byDate = history.groupBy { it.date }
    val agency = current.firstOrNull()?.agencyId ?: history.firstOrNull()?.agencyId ?: "CP"
    val fleet = pt.carril.app.data.model.FleetCatalog.identify(unit, agency)
    val timeFmt = java.time.format.DateTimeFormatter.ofPattern("HH:mm")
    fun hhmm(ms: Long) = java.time.Instant.ofEpochMilli(ms).atZone(TimeUtils.Lisbon).toLocalTime().format(timeFmt)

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
                                    } else "contribuição",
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

// ---------- Contribuições ----------

@Composable
fun ContributionsScreen(nav: AppNav) {
    val vm = appViewModel { CommunityViewModel(it) }
    val web by vm.web.collectAsStateWithLifecycle()
    val local by vm.local.collectAsStateWithLifecycle()
    val settings = LocalSettings.current
    var showLogin by rememberSaveable { mutableStateOf(false) }

    ScreenScaffold(
        title = "Contribuições",
        subtitle = "Material circulante e estados reportados",
        onBack = nav::back,
        floatingActionButton = {
            ExtendedFloatingActionButton(
                onClick = { if (settings.isContributor) nav.go(Routes.contribute()) else showLogin = true },
                icon = { Icon(if (settings.isContributor) Icons.Outlined.Add else Icons.Outlined.Lock, null) },
                text = { Text(if (settings.isContributor) "Contribuir" else "Acesso de contribuidor") },
                containerColor = MaterialTheme.colorScheme.primary,
                contentColor = MaterialTheme.colorScheme.onPrimary,
                elevation = androidx.compose.material3.FloatingActionButtonDefaults.elevation(0.dp, 0.dp, 0.dp, 0.dp),
            )
        },
    ) { padding ->
        LazyColumn(Modifier.fillMaxSize().padding(padding), contentPadding = PaddingValues(bottom = 96.dp)) {
            item { Header("Neste dispositivo") }
            if (local.contributions.isEmpty()) {
                item {
                    Text(
                        "Ainda não fizeste contribuições.",
                        Modifier.padding(horizontal = 16.dp),
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                }
            }
            items(local.contributions, key = { it.id }) { c ->
                ContributionRow(c, onOpen = { nav.train(c.trainNumber, c.date) }, onDelete = { vm.delete(c.id) })
                RowDivider()
            }
            val remote = (web as? Load.Ok)?.value?.contributions.orEmpty()
            if (remote.isNotEmpty()) {
                item { Header("Recentes em trainstatus.pt") }
                items(remote) { line ->
                    Text(line, Modifier.padding(horizontal = 16.dp, vertical = 12.dp), style = MaterialTheme.typography.bodyMedium)
                    RowDivider()
                }
            }
            item {
                InfoBanner(
                    "O trainstatus.pt não tem API pública, por isso as tuas contribuições ficam guardadas neste dispositivo " +
                        "e alimentam o histórico de material circulante da app.",
                    modifier = Modifier.padding(16.dp),
                    icon = Icons.Outlined.Info,
                )
            }
        }
    }

    if (showLogin) ContributorDialog(onDismiss = { showLogin = false })
}

@Composable
private fun ContributionRow(c: Contribution, onOpen: () -> Unit, onDelete: () -> Unit) {
    ListRow(
        title = "Comboio ${c.trainNumber}" + (c.status?.let { " · $it" } ?: ""),
        subtitle = listOfNotNull(
            c.units.takeIf { it.isNotEmpty() }?.joinToString(" + "),
            runCatching { TimeUtils.niceDate(LocalDate.parse(c.date)) }.getOrDefault(c.date),
            c.author,
        ).joinToString(" · "),
        trailing = { IconButton(onClick = onDelete) { Icon(Icons.Outlined.DeleteOutline, "Apagar") } },
        onClick = onOpen,
    )
}

/** Normaliza as unidades segundo as regras do trainstatus.pt (unidades de 3 dígitos com zero à esquerda). */
fun normalizeUnits(raw: String): List<String> =
    raw.split(',', ';', '+', '\n', ' ')
        .map { it.trim() }
        .filter { it.isNotEmpty() }
        .map { t -> if (t.all { it.isDigit() } && t.length == 3) "0$t" else LocalStore.normalizeUnit(t) }
        .distinct()

@Composable
fun ContributeScreen(nav: AppNav, initialTrain: Int?, initialDate: String?) {
    val container = LocalAppContainer.current
    val settings = LocalSettings.current
    val scope = rememberCoroutineScope()
    var train by rememberSaveable { mutableStateOf(initialTrain?.toString().orEmpty()) }
    var dateIso by rememberSaveable { mutableStateOf(initialDate ?: TimeUtils.today().toString()) }
    var units by rememberSaveable { mutableStateOf("") }
    var status by rememberSaveable { mutableStateOf("") }
    var showDate by rememberSaveable { mutableStateOf(false) }
    var showLogin by rememberSaveable { mutableStateOf(false) }

    val parsedUnits = normalizeUnits(units)
    val valid = train.toIntOrNull() != null && (parsedUnits.isNotEmpty() || status.isNotBlank())

    ScreenScaffold(title = "Nova contribuição", onBack = nav::back) { padding ->
        Column(
            Modifier
                .fillMaxSize()
                .padding(padding)
                .imePadding()
                .verticalScroll(rememberScrollState())
                .padding(16.dp),
        ) {
            if (!settings.isContributor) {
                MessageState(
                    Icons.Outlined.Lock,
                    "Acesso reservado a contribuidores",
                    message = "Introduz o teu código pessoal de 10 caracteres para poderes contribuir.",
                    actionLabel = "Introduzir código",
                    onAction = { showLogin = true },
                )
            } else {
                OutlinedTextField(
                    value = train,
                    onValueChange = { v -> train = v.filter { it.isDigit() }.take(6) },
                    modifier = Modifier.fillMaxWidth(),
                    label = { Text("Número do comboio") },
                    singleLine = true,
                    keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number, imeAction = ImeAction.Next),
                    shape = MaterialTheme.shapes.small,
                )
                Spacer(Modifier.height(12.dp))
                OutlinedButton(onClick = { showDate = true }) {
                    Icon(Icons.Outlined.CalendarMonth, null, Modifier.size(18.dp))
                    Spacer(Modifier.width(8.dp))
                    Text(TimeUtils.niceDate(LocalDate.parse(dateIso)))
                }
                Spacer(Modifier.height(16.dp))
                OutlinedTextField(
                    value = units,
                    onValueChange = { units = it },
                    modifier = Modifier.fillMaxWidth(),
                    label = { Text("Material circulante") },
                    placeholder = { Text("ex.: 2240, 0365") },
                    supportingText = { Text("Separa as unidades por vírgulas. Unidades de 3 dígitos levam um zero à esquerda (0365).") },
                    keyboardOptions = KeyboardOptions(capitalization = KeyboardCapitalization.Characters, imeAction = ImeAction.Next),
                    shape = MaterialTheme.shapes.small,
                )
                if (parsedUnits.isNotEmpty()) {
                    Spacer(Modifier.height(6.dp))
                    Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) { parsedUnits.take(6).forEach { Pill(it) } }
                }
                Spacer(Modifier.height(16.dp))
                OutlinedTextField(
                    value = status,
                    onValueChange = { status = it.take(140) },
                    modifier = Modifier.fillMaxWidth(),
                    label = { Text("Estado personalizado (opcional)") },
                    placeholder = { Text("ex.: Retido em Santarém") },
                    supportingText = { Text("Fica ativo até submeteres um estado em branco.") },
                    shape = MaterialTheme.shapes.small,
                )
                Spacer(Modifier.height(24.dp))
                Button(
                    onClick = {
                        val n = train.toIntOrNull() ?: return@Button
                        scope.launch {
                            container.local.addContribution(
                                Contribution(
                                    trainNumber = n,
                                    date = dateIso,
                                    units = parsedUnits,
                                    status = status.trim().ifEmpty { null },
                                    author = settings.contributorName,
                                )
                            )
                            nav.back()
                        }
                    },
                    enabled = valid,
                    modifier = Modifier.fillMaxWidth(),
                ) { Text("Guardar contribuição") }
            }
        }
    }

    if (showDate) DatePickerSheet(LocalDate.parse(dateIso), onDismiss = { showDate = false }, onPick = { dateIso = it.toString() })
    if (showLogin) ContributorDialog(onDismiss = { showLogin = false })
}

/** Equivalente ao "Login" do trainstatus.pt: código pessoal de 10 caracteres. */
@Composable
fun ContributorDialog(onDismiss: () -> Unit) {
    val container = LocalAppContainer.current
    val settings = LocalSettings.current
    val scope = rememberCoroutineScope()
    var name by rememberSaveable { mutableStateOf(settings.contributorName.orEmpty()) }
    var code by rememberSaveable { mutableStateOf(settings.contributorCode.orEmpty()) }
    val valid = code.trim().length == 10

    AlertDialog(
        onDismissRequest = onDismiss,
        icon = { Icon(Icons.Outlined.Lock, null) },
        title = { Text("Acesso de contribuidor") },
        text = {
            Column {
                Text(
                    "O acesso é reservado a contribuidores. Pede o teu código pessoal e intransmissível ao responsável do projeto.",
                    style = MaterialTheme.typography.bodyMedium,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
                Spacer(Modifier.height(16.dp))
                OutlinedTextField(
                    value = name,
                    onValueChange = { name = it.take(40) },
                    label = { Text("Nome (aparece nas contribuições)") },
                    singleLine = true,
                    shape = MaterialTheme.shapes.small,
                )
                Spacer(Modifier.height(8.dp))
                OutlinedTextField(
                    value = code,
                    onValueChange = { code = it.trim().take(10) },
                    label = { Text("Código (10 caracteres)") },
                    singleLine = true,
                    isError = code.isNotEmpty() && !valid,
                    supportingText = { Text("${code.length}/10") },
                    shape = MaterialTheme.shapes.small,
                )
            }
        },
        confirmButton = {
            TextButton(enabled = valid, onClick = {
                scope.launch { container.settings.setContributor(code, name) }
                onDismiss()
            }) { Text("Entrar") }
        },
        dismissButton = {
            Row {
                if (settings.isContributor) {
                    TextButton(onClick = {
                        scope.launch { container.settings.setContributor(null, null) }
                        onDismiss()
                    }) { Text("Terminar sessão") }
                }
                TextButton(onClick = onDismiss) { Text("Cancelar") }
            }
        },
    )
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
