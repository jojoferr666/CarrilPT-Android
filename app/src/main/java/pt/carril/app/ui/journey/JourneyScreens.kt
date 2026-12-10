@file:OptIn(androidx.compose.material3.ExperimentalMaterial3Api::class, androidx.compose.foundation.layout.ExperimentalLayoutApi::class)

package pt.carril.app.ui.journey

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.IntrinsicSize
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.selection.selectable
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.outlined.Sort
import androidx.compose.material.icons.outlined.Bookmark
import androidx.compose.material.icons.outlined.BookmarkBorder
import androidx.compose.material.icons.outlined.ExpandLess
import androidx.compose.material.icons.outlined.ExpandMore
import androidx.compose.material.icons.outlined.NotificationsActive
import androidx.compose.material.icons.outlined.NotificationsNone
import androidx.compose.material.icons.outlined.Place
import androidx.compose.material.icons.outlined.Schedule
import androidx.compose.material.icons.outlined.Share
import androidx.compose.material.icons.outlined.SwapHoriz
import androidx.compose.material.icons.outlined.SwapVert
import androidx.compose.material.icons.outlined.Route
import androidx.compose.material.icons.outlined.Tune
import androidx.compose.material.icons.outlined.WarningAmber
import androidx.compose.material3.Button
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.FilterChip
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.RadioButton
import androidx.compose.material3.SegmentedButton
import androidx.compose.material3.SegmentedButtonDefaults
import androidx.compose.material3.SingleChoiceSegmentedButtonRow
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextDecoration
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.lifecycle.ViewModel
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.viewModelScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import pt.carril.app.AppContainer
import pt.carril.app.data.local.SavedJourney
import pt.carril.app.data.model.ServiceCategory
import androidx.compose.material.icons.outlined.Info
import androidx.compose.material.icons.outlined.Train
import androidx.compose.material.icons.outlined.CloudOff
import pt.carril.app.ui.components.InfoBanner
import pt.carril.app.data.rail.Journey
import pt.carril.app.data.rail.JourneyPlanner
import pt.carril.app.data.rail.LISBON
import pt.carril.app.data.rail.Leg
import pt.carril.app.data.rail.LegStop
import pt.carril.app.data.rail.TransferStatus
import pt.carril.app.data.rail.epochToLocal
import pt.carril.app.data.rail.serviceBase
import pt.carril.app.data.repo.JourneyCache
import pt.carril.app.data.repo.LegLive
import pt.carril.app.data.repo.Load
import pt.carril.app.data.repo.TransferInfo
import pt.carril.app.data.repo.alternativeFrom
import pt.carril.app.data.repo.clock
import pt.carril.app.data.repo.durationText
import pt.carril.app.data.repo.legLive
import pt.carril.app.data.repo.loadCatching
import pt.carril.app.data.repo.planOptions
import pt.carril.app.data.repo.toJourney
import pt.carril.app.data.repo.toSaved
import pt.carril.app.data.repo.transfers
import pt.carril.app.follow.FollowState
import pt.carril.app.ui.LocalAppContainer
import pt.carril.app.ui.LocalSettings
import pt.carril.app.ui.appViewModel
import pt.carril.app.ui.components.ErrorState
import pt.carril.app.ui.components.FlatCard
import pt.carril.app.ui.components.LoadingState
import pt.carril.app.ui.components.MessageState
import pt.carril.app.ui.components.ScreenScaffold
import pt.carril.app.ui.components.ServiceBadge
import pt.carril.app.ui.components.TimePickerDialog
import pt.carril.app.ui.home.SearchModeRequest
import pt.carril.app.ui.navigation.AppNav
import pt.carril.app.ui.navigation.MainTabs
import pt.carril.app.ui.navigation.Routes
import pt.carril.app.ui.navigation.Tabs
import pt.carril.app.ui.theme.BigDelay
import pt.carril.app.ui.theme.OnTime
import pt.carril.app.ui.theme.SmallDelay
import pt.carril.app.util.TimeUtils
import java.time.LocalDate
import java.time.LocalTime
import java.time.ZonedDateTime

// ---------- Resultados ----------

enum class JourneySort(val label: String) {
    NEAREST("Partida mais próxima"),
    LATEST("Partida mais tardia"),
    SHORTEST("Viagem mais curta"),
    LONGEST("Viagem mais longa"),
}

/** Filtros: categorias (vazio = todas) e n.º de transbordos (3 = 3 ou mais; vazio = todos). */
val JOURNEY_CATEGORIES = listOf("AP", "IC", "IR", "R", "U", "FT", "IN")

class JourneyResultsViewModel(
    private val c: AppContainer,
    from: String,
    to: String,
    val date: LocalDate,
    timeMin: Int?,
) : ViewModel() {
    var from by mutableStateOf(from); private set
    var to by mutableStateOf(to); private set
    var fromName by mutableStateOf(""); private set
    var toName by mutableStateOf(""); private set
    var timeMin by mutableStateOf(timeMin); private set
    var sort by mutableStateOf(JourneySort.NEAREST)
    var categories by mutableStateOf<Set<String>>(emptySet()); private set
    var transferCounts by mutableStateOf<Set<Int>>(emptySet())
    /** A IP não respondeu: as viagens deste dia não incluem os internacionais (Celta). */
    var intlUnavailable by mutableStateOf(false); private set
    var state by mutableStateOf<Load<List<Journey>>>(Load.Loading); private set
    val isToday: Boolean get() = date == TimeUtils.today()
    private var planner: JourneyPlanner? = null
    private var job: Job? = null

    init { load() }

    fun load() {
        job?.cancel()
        state = Load.Loading
        job = viewModelScope.launch {
            state = loadCatching {
                if (isToday) c.timetable.refreshCancelled()
                // a véspera entra nas pesquisas de hoje (comboios que ainda circulam depois da meia-noite)
                val days = listOfNotNull(date.minusDays(1).takeIf { isToday }, date, date.plusDays(1))
                val planDays = c.timetable.planDays(days)
                intlUnavailable = planDays.any { it.date == date && it.intlUnavailable }
                val p = withContext(Dispatchers.Default) { JourneyPlanner(planDays) }
                planner = p
                compute(p)
            }
        }
    }

    private suspend fun compute(p: JourneyPlanner): List<Journey> = withContext(Dispatchers.Default) {
        fromName = p.stationName(from) ?: c.live.stationName(from) ?: from
        toName = p.stationName(to) ?: c.live.stationName(to) ?: to
        if (!p.serves(from)) error("Não há comboios de passageiros a partir de $fromName neste dia.")
        if (!p.serves(to)) error("Não há comboios de passageiros para $toName neste dia.")
        val start = when {
            timeMin != null -> ZonedDateTime.of(date, LocalTime.of(timeMin!! / 60, timeMin!! % 60), LISBON).toEpochSecond()
            // agora: uma hora para trás, porque um comboio atrasado ainda pode não ter saído
            isToday -> System.currentTimeMillis() / 1000 - 3600
            else -> serviceBase(date)
        }
        val until = ZonedDateTime.of(date.plusDays(1), LocalTime.of(3, 0), LISBON).toEpochSecond()
        val cancelled = if (isToday) c.timetable.cancelledToday.value.orEmpty().map { it.train to date }.toSet() else emptySet()
        p.search(from, to, start, until, c.settings.current.planOptions(categories, cancelled)).onEach(JourneyCache::put)
    }

    private fun recompute() {
        val p = planner ?: return load()
        job?.cancel()
        job = viewModelScope.launch { state = loadCatching { compute(p) } }
    }

    fun swap() { val f = from; from = to; to = f; recompute() }
    fun setTime(m: Int?) { timeMin = m; recompute() }
    fun applyCategories(v: Set<String>) { if (v != categories) { categories = v; recompute() } }

    /** Viagens a mostrar: filtro de transbordos, só as que ainda não partiram (com o atraso), e ordem. */
    fun visible(all: List<Journey>, live: (Leg) -> LegLive?): List<Journey> {
        val nowSec = System.currentTimeMillis() / 1000
        return all.filter { j ->
            (transferCounts.isEmpty() || j.transfers.coerceAtMost(3) in transferCounts) &&
                (!isToday || timeMin != null || j.dep + ((live(j.legs.first())?.delaySeconds ?: 0).coerceAtLeast(0)) >= nowSec)
        }.let { l ->
            when (sort) {
                JourneySort.NEAREST -> l.sortedWith(compareBy({ it.dep }, { it.arr }))
                JourneySort.LATEST -> l.sortedWith(compareByDescending<Journey> { it.dep }.thenBy { it.arr })
                JourneySort.SHORTEST -> l.sortedWith(compareBy({ it.durationSec }, { it.dep }))
                JourneySort.LONGEST -> l.sortedWith(compareByDescending<Journey> { it.durationSec }.thenBy { it.dep })
            }
        }
    }
}

@Composable
fun JourneyResultsScreen(nav: AppNav, from: String, to: String, date: String, timeMin: Int?) {
    val day = runCatching { LocalDate.parse(date) }.getOrDefault(TimeUtils.today())
    val vm = appViewModel(key = "journeys:$from:$to:$date:$timeMin") { JourneyResultsViewModel(it, from, to, day, timeMin) }
    val c = LocalAppContainer.current
    val settings = LocalSettings.current
    val live = rememberLive(enabled = vm.isToday)
    var sheet by rememberSaveable { mutableStateOf(false) }
    var showTime by rememberSaveable { mutableStateOf(false) }

    val subtitle = TimeUtils.niceDate(day) + " · " + when {
        vm.timeMin != null -> "depois das %02d:%02d".format(vm.timeMin!! / 60, vm.timeMin!! % 60)
        vm.isToday -> "a partir de agora"
        else -> "todo o dia"
    }
    ScreenScaffold(
        title = if (vm.fromName.isBlank()) "Percurso" else "${vm.fromName} → ${vm.toName}",
        subtitle = subtitle,
        onBack = nav::back,
        actions = { IconButton(onClick = vm::swap) { Icon(Icons.Outlined.SwapHoriz, "Inverter sentido") } },
    ) { padding ->
        Column(Modifier.fillMaxSize().padding(padding)) {
            Row(
                Modifier.fillMaxWidth().horizontalScroll(rememberScrollState()).padding(horizontal = 16.dp, vertical = 8.dp),
                horizontalArrangement = Arrangement.spacedBy(8.dp),
            ) {
                FilterChip(selected = false, onClick = { sheet = true }, label = { Text(vm.sort.label, maxLines = 1) }, leadingIcon = { Icon(Icons.AutoMirrored.Outlined.Sort, null, Modifier.size(18.dp)) })
                val n = (if (vm.categories.isEmpty()) 0 else 1) + (if (vm.transferCounts.isEmpty()) 0 else 1)
                FilterChip(selected = n > 0, onClick = { sheet = true }, label = { Text(if (n > 0) "Filtros · $n" else "Filtros") }, leadingIcon = { Icon(Icons.Outlined.Tune, null, Modifier.size(18.dp)) })
                FilterChip(selected = vm.timeMin != null, onClick = { showTime = true }, label = { Text("Hora") }, leadingIcon = { Icon(Icons.Outlined.Schedule, null, Modifier.size(18.dp)) })
            }
            when (val s = vm.state) {
                Load.Loading -> Column(Modifier.padding(horizontal = 16.dp, vertical = 8.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
                    val sk = pt.carril.app.ui.components.skeletonColor()
                    repeat(4) { pt.carril.app.ui.components.SkeletonJourneyCard(sk) }
                }
                is Load.Error -> ErrorState(s.message, onRetry = vm::load)
                is Load.Ok -> {
                    val list = vm.visible(s.value) { live.of(it) }
                    if (list.isEmpty()) {
                        MessageState(
                            icon = Icons.Outlined.Route,
                            title = "Sem viagens",
                            message = if (vm.categories.isNotEmpty() || vm.transferCounts.isNotEmpty()) "Nenhuma viagem com estes filtros. Experimenta tirar algum." else "Não há ligações neste dia com transbordos entre ${settings.minTransferMin} e ${settings.maxWaitMin} min.",
                        )
                    } else {
                        LazyColumn(contentPadding = PaddingValues(start = 16.dp, end = 16.dp, bottom = 24.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
                            if (vm.intlUnavailable) item {
                                InfoBanner("Sem o horário do Celta para este dia (a IP não respondeu). As viagens mostradas não incluem comboios internacionais.", icon = Icons.Outlined.Info)
                            }
                            item {
                                Text(
                                    "${list.size} viagens · transbordos com pelo menos ${settings.minTransferMin} min",
                                    style = MaterialTheme.typography.bodySmall,
                                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                                )
                            }
                            items(list, key = { it.key }) { j ->
                                JourneyCard(j, live.takeIf { vm.isToday }, settings.minTransferMin) { nav.go(Routes.journey(j.key)) }
                            }
                        }
                    }
                }
            }
        }
    }

    if (sheet) FilterSheet(vm, onDismiss = { sheet = false })
    if (showTime) {
        TimePickerDialog(
            initial = vm.timeMin?.let { LocalTime.of(it / 60, it % 60) } ?: TimeUtils.now().toLocalTime(),
            title = "Partir depois das",
            onDismiss = { showTime = false },
            onPick = { vm.setTime(it.hour * 60 + it.minute) },
        )
    }
}

@OptIn(ExperimentalMaterial3Api::class, ExperimentalLayoutApi::class)
@Composable
private fun FilterSheet(vm: JourneyResultsViewModel, onDismiss: () -> Unit) {
    var cats by remember { mutableStateOf(vm.categories) }
    var counts by remember { mutableStateOf(vm.transferCounts) }
    ModalBottomSheet(onDismissRequest = onDismiss) {
        Column(Modifier.padding(horizontal = 20.dp).padding(bottom = 24.dp)) {
            Text("Ordenar e filtrar", style = MaterialTheme.typography.titleLarge)
            SheetLabel("Ordenar por")
            JourneySort.entries.forEach { s ->
                Row(
                    Modifier.fillMaxWidth().heightIn(min = 44.dp).selectable(vm.sort == s, role = Role.RadioButton) { vm.sort = s },
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    RadioButton(selected = vm.sort == s, onClick = null)
                    Spacer(Modifier.width(12.dp))
                    Text(s.label, style = MaterialTheme.typography.bodyLarge)
                }
            }
            SheetLabel("Tipo de comboio")
            Text("Mostra viagens feitas só com os tipos escolhidos, sozinhos ou combinados.", style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
            Spacer(Modifier.height(8.dp))
            FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                FilterChip(selected = cats.isEmpty(), onClick = { cats = emptySet() }, label = { Text("Todos") })
                JOURNEY_CATEGORIES.forEach { code ->
                    val cat = ServiceCategory.from(code)
                    FilterChip(
                        selected = code in cats,
                        onClick = { cats = if (code in cats) cats - code else cats + code },
                        label = { Text(when (code) { "FT" -> "Fertagus"; "IN" -> "Internacional"; else -> code }) },
                        leadingIcon = { Box(Modifier.size(10.dp).background(cat.color, RoundedCornerShape(3.dp))) },
                    )
                }
            }
            SheetLabel("Transbordos")
            SingleChoiceSegmentedButtonRow(Modifier.fillMaxWidth()) {
                listOf(0, 1, 2, 3).forEachIndexed { i, n ->
                    SegmentedButton(
                        selected = counts.isEmpty() || n in counts,
                        onClick = {
                            val base = counts.ifEmpty { setOf(0, 1, 2, 3) }
                            val next = if (n in base) base - n else base + n
                            counts = if (next.size == 4 || next.isEmpty()) emptySet() else next
                        },
                        shape = SegmentedButtonDefaults.itemShape(i, 4),
                        label = { Text(if (n == 3) "3+" else "$n") },
                    )
                }
            }
            Spacer(Modifier.height(20.dp))
            Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                OutlinedButton(onClick = { cats = emptySet(); counts = emptySet(); vm.sort = JourneySort.NEAREST }, modifier = Modifier.weight(1f)) { Text("Limpar") }
                Button(onClick = { vm.transferCounts = counts; vm.applyCategories(cats); onDismiss() }, modifier = Modifier.weight(1f)) { Text("Aplicar") }
            }
        }
    }
}

@Composable
private fun SheetLabel(text: String) {
    Text(text, Modifier.padding(top = 18.dp, bottom = 4.dp), style = MaterialTheme.typography.titleSmall, color = MaterialTheme.colorScheme.primary)
}

// ---------- Tempo real (partilhado) ----------

/** Tempo real dos comboios (só pede ao comboios.live e ao Supabase enquanto o ecrã está aberto). */
class LiveLookup(private val vehicles: List<pt.carril.app.data.model.LiveVehicle>, private val cancelled: Set<Int>, val active: Boolean) {
    fun of(leg: Leg): LegLive? = if (!active) null else legLive(leg, vehicles, cancelled)
    fun all(j: Journey): List<LegLive>? = if (!active) null else j.legs.map { legLive(it, vehicles, cancelled) }
}

@Composable
fun rememberLive(enabled: Boolean): LiveLookup {
    val c = LocalAppContainer.current
    if (!enabled) return remember { LiveLookup(emptyList(), emptySet(), false) }
    val live by c.live.state.collectAsStateWithLifecycle()
    val cancelled by c.timetable.cancelledToday.collectAsStateWithLifecycle()
    LaunchedEffect(Unit) { c.timetable.refreshCancelled() }
    return remember(live.vehicles, cancelled) { LiveLookup(live.vehicles, cancelled.orEmpty().map { it.train }.toSet(), true) }
}

// ---------- Probabilidades pelo histórico (últimos 90 dias, 09_pontualidade.sql) ----------

/** Dias em que o último comboio chegou a horas (até 5 min) à estação de destino. */
@Composable
fun rememberArrivalOdds(leg: Leg): pt.carril.app.data.model.Odds? {
    val c = LocalAppContainer.current
    return androidx.compose.runtime.produceState<pt.carril.app.data.model.Odds?>(null, leg.train, leg.to.code) {
        value = runCatching { c.timetable.arrivalOdds(leg.train, leg.to.code) }.getOrNull()
    }.value
}

/** Dias em que o transbordo de [a] para [b] correu bem (só quando é na mesma estação). */
@Composable
fun rememberTransferOdds(a: Leg, b: Leg, minTransferMin: Int): pt.carril.app.data.model.Odds? =
    rememberTransferOdds(a.train, a.to.code, a.arr, b.train, b.from.code, b.dep, minTransferMin)

/** O mesmo, para uma viagem guardada ("A minha viagem"). */
@Composable
fun rememberTransferOdds(a: pt.carril.app.data.local.SavedLeg, b: pt.carril.app.data.local.SavedLeg, minTransferMin: Int): pt.carril.app.data.model.Odds? {
    val arr = a.stops.last().let { it.arr ?: it.dep } ?: return null
    val dep = b.stops.first().let { it.dep ?: it.arr } ?: return null
    return rememberTransferOdds(a.train, a.stops.last().code, arr, b.train, b.stops.first().code, dep, minTransferMin)
}

@Composable
private fun rememberTransferOdds(trainA: Int, codeA: String, arrA: Long, trainB: Int, codeB: String, depB: Long, minTransferMin: Int): pt.carril.app.data.model.Odds? {
    val c = LocalAppContainer.current
    val planned = ((depB - arrA) / 60).toInt()
    return androidx.compose.runtime.produceState<pt.carril.app.data.model.Odds?>(null, trainA, trainB, codeA, planned, minTransferMin) {
        value = if (codeA != codeB) null
        else runCatching { c.timetable.transferOdds(trainA, trainB, codeA, planned, minTransferMin) }.getOrNull()
    }.value
}

/** "Chegou a horas em 74 de 88 dias (84%)"; com menos de 10 dias, "poucos dados". */
@Composable
fun OddsText(odds: pt.carril.app.data.model.Odds?, label: String, modifier: Modifier = Modifier) {
    val o = odds ?: return
    if (o.total == 0) return
    val pct = o.pct
    val text: String
    val color: Color
    if (o.total < 10 || pct == null) {
        text = "$label: poucos dados (${o.total} dias)"
        color = MaterialTheme.colorScheme.onSurfaceVariant
    } else {
        text = "$label em ${o.ok} de ${o.total} dias (%.0f%%)".format(pct)
        color = when {
            pct >= 85 -> OnTime
            pct >= 60 -> pt.carril.app.ui.theme.DelayHigh
            else -> BigDelay
        }
    }
    Text(text, modifier, style = MaterialTheme.typography.bodySmall, color = color)
}

// ---------- Cartão de uma viagem ----------

@Composable
fun JourneyCard(j: Journey, live: LiveLookup?, minTransferMin: Int, note: String? = null, showRoute: Boolean = false, onClick: () -> Unit) {
    val ref = j.legs.first().serviceDate
    val lives = live?.all(j)
    val tr = transfers(j, lives, minTransferMin * 60)
    FlatCard(Modifier.fillMaxWidth(), onClick = onClick, contentPadding = PaddingValues(14.dp)) {
        if (showRoute) {
            Text(
                "${j.legs.first().from.name} → ${j.legs.last().to.name}",
                style = MaterialTheme.typography.titleSmall,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
            )
            Spacer(Modifier.height(6.dp))
        }
        Row(verticalAlignment = Alignment.Bottom) {
            Text(clock(j.dep, ref), style = MaterialTheme.typography.headlineSmall)
            Text(
                durationText(j.durationSec),
                Modifier.weight(1f),
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                textAlign = androidx.compose.ui.text.style.TextAlign.Center,
            )
            Text(clock(j.arr, ref), style = MaterialTheme.typography.headlineSmall)
        }
        Spacer(Modifier.height(10.dp))
        LegBar(j, tr)
        Spacer(Modifier.height(10.dp))
        Text(
            when (j.transfers) {
                0 -> "Direto"
                else -> "${j.transfers} transbordo${if (j.transfers > 1) "s" else ""} · " +
                    tr.joinToString(", ") { "${it.station}, ${durationText(it.waitSec)}" }
            },
            style = MaterialTheme.typography.bodySmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
        )
        lives?.let { StatusLine(j, it, tr) }
        // Histórico: chegar a horas ao destino e cada transbordo.
        Spacer(Modifier.height(4.dp))
        OddsText(rememberArrivalOdds(j.legs.last()), "Chegou a horas")
        j.legs.zipWithNext().forEach { (a, b) ->
            OddsText(rememberTransferOdds(a, b, minTransferMin), "Transbordo em ${a.to.name} correu bem")
        }
        note?.let {
            Spacer(Modifier.height(6.dp))
            Text(it, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.error)
        }
    }
}

@Composable
private fun LegBar(j: Journey, tr: List<TransferInfo>) {
    val compact = j.legs.size >= 3
    val line = MaterialTheme.colorScheme.primary
    Row(verticalAlignment = Alignment.CenterVertically) {
        Box(Modifier.size(10.dp).border(2.dp, line, CircleShape))
        j.legs.forEachIndexed { i, leg ->
            Box(Modifier.weight(1f).height(2.dp).background(line))
            val cat = ServiceCategory.from(leg.category)
            if (compact) ServiceBadge(cat) else ServiceBadgeWithNumber(cat, leg.train)
            Box(Modifier.weight(1f).height(2.dp).background(line))
            tr.getOrNull(i)?.let { t ->
                Icon(Icons.Outlined.SwapHoriz, "Transbordo em ${t.station}", Modifier.size(18.dp), tint = statusColor(t.status) ?: MaterialTheme.colorScheme.onSurfaceVariant)
            }
        }
        Icon(Icons.Outlined.Place, null, Modifier.size(16.dp), tint = line)
    }
}

@Composable
private fun ServiceBadgeWithNumber(cat: ServiceCategory, train: Int) {
    Surface(color = cat.color, contentColor = Color.White, shape = RoundedCornerShape(6.dp)) {
        Text("${cat.short} $train", Modifier.padding(horizontal = 6.dp, vertical = 1.dp), style = MaterialTheme.typography.labelMedium, fontWeight = FontWeight.Bold, maxLines = 1)
    }
}

@Composable
private fun statusColor(s: TransferStatus?): Color? = when (s) {
    TransferStatus.AT_RISK -> BigDelay
    TransferStatus.TIGHT -> SmallDelay
    else -> null
}

/** Linha de estado em tempo real: suprimido, transbordo em risco/apertado, ou o atraso do primeiro comboio. */
@Composable
private fun StatusLine(j: Journey, lives: List<LegLive>, tr: List<TransferInfo>) {
    val cancelled = j.legs.indices.firstOrNull { lives[it].cancelled }
    val risk = tr.indexOfFirst { it.status == TransferStatus.AT_RISK }.takeIf { it >= 0 }
    val tight = tr.indexOfFirst { it.status == TransferStatus.TIGHT }.takeIf { it >= 0 }
    val firstDelay = lives.firstOrNull()?.delaySeconds
    val (text, color) = when {
        cancelled != null -> "${legName(j.legs[cancelled])} suprimido" to BigDelay
        risk != null -> "Transbordo em risco em ${tr[risk].station}" + (lives[risk].delaySeconds?.let { " · ${legName(j.legs[risk])} ${TimeUtils.formatDelaySeconds(it)}" } ?: "") to BigDelay
        tight != null -> "Ligação apertada em ${tr[tight].station}" to SmallDelay
        firstDelay != null && firstDelay > 60 -> "${legName(j.legs[0])} com ${TimeUtils.formatDelaySeconds(firstDelay)}" + (if (tr.isNotEmpty()) " · ligações OK" else "") to SmallDelay
        lives.firstOrNull()?.running == true -> "A horas" to OnTime
        else -> return
    }
    Spacer(Modifier.height(8.dp))
    Surface(shape = RoundedCornerShape(12.dp), color = color.copy(alpha = 0.14f), contentColor = color) {
        Row(Modifier.padding(horizontal = 10.dp, vertical = 4.dp), verticalAlignment = Alignment.CenterVertically) {
            if (color == BigDelay) { Icon(Icons.Outlined.WarningAmber, null, Modifier.size(14.dp)); Spacer(Modifier.width(6.dp)) }
            Text(text, style = MaterialTheme.typography.labelMedium, fontWeight = FontWeight.SemiBold)
        }
    }
}

fun legName(l: Leg) = "${ServiceCategory.from(l.category).short} ${l.train}"

// ---------- Detalhe ----------

class JourneyDetailViewModel(private val c: AppContainer) : ViewModel() {
    var alternative by mutableStateOf<Journey?>(null); private set
    private var altKey: String? = null

    fun findAlternative(j: Journey, station: String, after: Long) {
        val k = "$station@${after / 60}"
        if (k == altKey) return
        altKey = k
        viewModelScope.launch {
            alternative = runCatching { alternativeFrom(c.timetable, j, station, after, c.settings.current) }.getOrNull()?.also(JourneyCache::put)
        }
    }
}

@Composable
fun JourneyDetailScreen(nav: AppNav, key: String) {
    val c = LocalAppContainer.current
    val settings = LocalSettings.current
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    val data by c.local.data.collectAsStateWithLifecycle()
    val follows by FollowState.targets.collectAsStateWithLifecycle()
    val online by pt.carril.app.util.NetworkStatus.online.collectAsStateWithLifecycle()
    val myTripStarter = pt.carril.app.ui.mytrip.rememberMyTripStarter(nav)
    val follow = follows.firstOrNull { it.journey?.key == key }
    val saved = data.savedJourneys.firstOrNull { it.key == key }
    val journey = remember(key, saved, follow) {
        JourneyCache[key] ?: saved?.toJourney() ?: follow?.journey?.toJourney()
    }
    if (journey == null) {
        ScreenScaffold(title = "Viagem", onBack = nav::back) { p ->
            Box(Modifier.padding(p)) { MessageState(icon = Icons.Outlined.Route, title = "Viagem indisponível", message = "Volta a pesquisar o percurso.") }
        }
        return
    }
    val ref = journey.legs.first().serviceDate
    val nowSec = System.currentTimeMillis() / 1000
    val isLiveWindow = nowSec > journey.dep - 12 * 3600 && nowSec < journey.arr + 3600
    val live = rememberLive(enabled = isLiveWindow)
    val lives = live.all(journey)
    val tr = transfers(journey, lives, settings.minTransferMin * 60)
    val following = follow != null
    val vm = appViewModel(key = "journey:$key") { JourneyDetailViewModel(it) }

    // Transbordo em risco ou comboio suprimido: procura a próxima ligação a partir desse ponto.
    val riskIdx = tr.indexOfFirst { it.status == TransferStatus.AT_RISK }.takeIf { it >= 0 }
    val cancelIdx = lives?.indexOfFirst { it.cancelled }?.takeIf { it >= 0 }
    val breakAt = listOfNotNull(riskIdx?.plus(1), cancelIdx).minOrNull()
    LaunchedEffect(breakAt, lives?.getOrNull((breakAt ?: 1) - 1)?.delaySeconds) {
        val b = breakAt ?: return@LaunchedEffect
        val station = if (b == 0) journey.legs[0].from.code else journey.legs[b - 1].to.code
        val after = if (b == 0) nowSec else journey.legs[b - 1].arr + (lives?.getOrNull(b - 1)?.delaySeconds ?: 0).coerceAtLeast(0)
        vm.findAlternative(journey, station, after)
    }

    ScreenScaffold(
        title = "Viagem",
        subtitle = "${journey.legs.first().from.name} → ${journey.legs.last().to.name}",
        onBack = nav::back,
        actions = {
            IconButton(onClick = { scope.launch { c.local.toggleSavedJourney(journey.toSaved()); c.prefetchOffline() } }) {
                Icon(if (saved != null) Icons.Outlined.Bookmark else Icons.Outlined.BookmarkBorder, if (saved != null) "Tirar das guardadas" else "Guardar viagem")
            }
            IconButton(onClick = { shareJourney(context, journey) }) { Icon(Icons.Outlined.Share, "Partilhar") }
        },
    ) { padding ->
        LazyColumn(Modifier.fillMaxSize().padding(padding), contentPadding = PaddingValues(16.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
            if (!online) item {
                InfoBanner("Sem rede: a mostrar o horário planeado. Os atrasos e as linhas em tempo real voltam quando houver rede.", icon = Icons.Outlined.CloudOff)
            }
            item {
                FlatCard(Modifier.fillMaxWidth()) {
                    Row(verticalAlignment = Alignment.Bottom) {
                        Column(Modifier.weight(1f)) {
                            Text(clock(journey.dep, ref), style = MaterialTheme.typography.headlineMedium)
                            Text(journey.legs.first().from.name, style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
                        }
                        Text(durationText(journey.durationSec), Modifier.padding(horizontal = 8.dp, vertical = 6.dp), style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                        Column(Modifier.weight(1f), horizontalAlignment = Alignment.End) {
                            Text(clock(journey.arr, ref), style = MaterialTheme.typography.headlineMedium)
                            Text(journey.legs.last().to.name, style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurfaceVariant, textAlign = androidx.compose.ui.text.style.TextAlign.End)
                        }
                    }
                    Spacer(Modifier.height(10.dp))
                    Text(
                        TimeUtils.longDate(ref) + " · " + (if (journey.transfers == 0) "direto" else "${journey.transfers} transbordo${if (journey.transfers > 1) "s" else ""}"),
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                }
            }
            item {
                Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                    OutlinedButton(onClick = { scope.launch { c.local.toggleSavedJourney(journey.toSaved()); c.prefetchOffline() } }, modifier = Modifier.weight(1f)) {
                        Icon(if (saved != null) Icons.Outlined.Bookmark else Icons.Outlined.BookmarkBorder, null, Modifier.size(18.dp))
                        Spacer(Modifier.width(8.dp))
                        Text(if (saved != null) "Guardada" else "Guardar")
                    }
                    // Seguir: até 3 h antes da partida e enquanto a viagem não acabou
                    val canFollow = nowSec >= journey.dep - 3 * 3600 && nowSec < journey.arr + 1800
                    Button(
                        onClick = { if (follow != null) FollowState.stop(context, follow.key) else FollowState.startJourney(context, saved ?: journey.toSaved()) },
                        enabled = following || canFollow,
                        modifier = Modifier.weight(1f),
                    ) {
                        Icon(if (following) Icons.Outlined.NotificationsActive else Icons.Outlined.NotificationsNone, null, Modifier.size(18.dp))
                        Spacer(Modifier.width(8.dp))
                        Text(if (following) "A seguir" else "Seguir viagem")
                    }
                }
                if (!following && nowSec < journey.dep - 3 * 3600) {
                    Text("Podes seguir a viagem a partir de 3 h antes da partida.", Modifier.padding(top = 6.dp), style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                }
            }
            // "Começar viagem": a app passa a trabalhar só para esta viagem (A minha viagem).
            if (nowSec >= journey.dep - 3 * 3600 && nowSec < journey.arr + 1800) item {
                val tripLive by pt.carril.app.follow.MyTripState.live.collectAsStateWithLifecycle()
                val active = tripLive?.trip?.journeyKey == key
                androidx.compose.material3.FilledTonalButton(
                    onClick = {
                        if (active) nav.go(Routes.MYTRIP)
                        else myTripStarter.start(pt.carril.app.data.local.MyTrip((saved ?: journey.toSaved()).legs, journeyKey = key))
                    },
                    modifier = Modifier.fillMaxWidth(),
                ) {
                    Icon(Icons.Outlined.Train, null, Modifier.size(18.dp))
                    Spacer(Modifier.width(8.dp))
                    Text(if (active) "A minha viagem" else "Começar viagem")
                }
                if (!active) Text(
                    pt.carril.app.ui.mytrip.LOCATION_EXPLANATION,
                    Modifier.padding(top = 6.dp),
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }
            if (breakAt != null) {
                item { RiskCard(journey, lives, tr, breakAt, cancelIdx, vm.alternative, ref) { a -> nav.go(Routes.journey(a.key)) } }
            }
            journey.legs.forEachIndexed { i, leg ->
                item(key = "leg$i") { LegCard(leg, lives?.getOrNull(i), ref) { nav.train(leg.train, leg.serviceDate.toString()) } }
                tr.getOrNull(i)?.let { t -> item(key = "tr$i") { TransferCard(t, leg, journey.legs[i + 1], lives != null, settings.minTransferMin) } }
            }
            item(key = "odds") {
                OddsText(rememberArrivalOdds(journey.legs.last()), "Chegou a horas ao destino", Modifier.padding(top = 8.dp))
            }
            item {
                Text(
                    "Transbordos calculados com o horário planeado e um mínimo de ${settings.minTransferMin} min (Mais › Definições › Percursos). " +
                        "As percentagens vêm dos últimos 90 dias observados em tempo real. " +
                        "A CarrilPT não vende bilhetes nem garante ligações.",
                    Modifier.padding(top = 6.dp),
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }
        }
    }
}

@Composable
private fun RiskCard(j: Journey, lives: List<LegLive>?, tr: List<TransferInfo>, breakAt: Int, cancelIdx: Int?, alt: Journey?, ref: LocalDate, onAlt: (Journey) -> Unit) {
    Surface(shape = RoundedCornerShape(18.dp), color = BigDelay.copy(alpha = 0.12f), border = BorderStroke(1.dp, BigDelay.copy(alpha = 0.4f))) {
        Column(Modifier.fillMaxWidth().padding(16.dp)) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Icon(Icons.Outlined.WarningAmber, null, tint = BigDelay)
                Spacer(Modifier.width(8.dp))
                Text(
                    if (cancelIdx == breakAt) "${legName(j.legs[breakAt])} suprimido" else "Transbordo em risco em ${j.legs[breakAt - 1].to.name}",
                    style = MaterialTheme.typography.titleMedium,
                    color = BigDelay,
                )
            }
            if (cancelIdx != breakAt) {
                val a = j.legs[breakAt - 1]
                val b = j.legs[breakAt]
                val da = (lives?.getOrNull(breakAt - 1)?.delaySeconds ?: 0).coerceAtLeast(0)
                val db = (lives?.getOrNull(breakAt)?.delaySeconds ?: 0).coerceAtLeast(0)
                Spacer(Modifier.height(10.dp))
                KeyValue("${legName(a)} chega (estimado)", clock(a.arr + da, ref) + (TimeUtils.formatDelaySeconds(da)?.let { " ($it)" } ?: ""))
                KeyValue("Tempo mínimo de transbordo", "${LocalSettings.current.minTransferMin} min")
                KeyValue("${legName(b)} parte", clock(b.dep + db, ref))
                Spacer(Modifier.height(8.dp))
                Text(
                    "Com o atraso atual faltam ${durationText(-tr[breakAt - 1].marginSec + LocalSettings.current.minTransferMin * 60L)} para conseguires o transbordo. Ainda pode dar se o atraso diminuir ou se o ${legName(b)} também se atrasar.",
                    style = MaterialTheme.typography.bodySmall,
                )
            }
            Spacer(Modifier.height(12.dp))
            HorizontalDivider(color = BigDelay.copy(alpha = 0.3f))
            Spacer(Modifier.height(10.dp))
            if (alt == null) {
                Text("A procurar a próxima ligação…", style = MaterialTheme.typography.bodySmall)
            } else {
                Text("Próxima ligação possível", style = MaterialTheme.typography.labelMedium)
                Row(Modifier.fillMaxWidth().clickable { onAlt(alt) }.padding(vertical = 6.dp), verticalAlignment = Alignment.CenterVertically) {
                    Text(alt.legs.joinToString(" + ") { legName(it) } + " · ${clock(alt.dep, ref)} → ${clock(alt.arr, ref)}", Modifier.weight(1f), style = MaterialTheme.typography.bodyLarge)
                    TextButton(onClick = { onAlt(alt) }) { Text("Ver") }
                }
                Text("Chegas ${durationText(alt.arr - j.arr)} depois do previsto.", style = MaterialTheme.typography.bodySmall)
            }
        }
    }
}

@Composable
private fun KeyValue(k: String, v: String) {
    Row(Modifier.fillMaxWidth().padding(vertical = 2.dp)) {
        Text(k, Modifier.weight(1f), style = MaterialTheme.typography.bodyMedium)
        Text(v, style = MaterialTheme.typography.bodyMedium, fontWeight = FontWeight.SemiBold)
    }
}

@Composable
private fun LegCard(leg: Leg, live: LegLive?, ref: LocalDate, onTrain: () -> Unit) {
    val cat = ServiceCategory.from(leg.category)
    var expanded by rememberSaveable(leg.train) { mutableStateOf(false) }
    val delay = (live?.delaySeconds ?: 0).coerceAtLeast(0)
    FlatCard(Modifier.fillMaxWidth(), contentPadding = PaddingValues(14.dp)) {
        Row(Modifier.fillMaxWidth().clickable(onClick = onTrain), verticalAlignment = Alignment.CenterVertically) {
            ServiceBadge(cat, large = true)
            Spacer(Modifier.width(10.dp))
            Column(Modifier.weight(1f)) {
                Text("${cat.label} ${leg.train}", style = MaterialTheme.typography.titleMedium)
                leg.headsign?.let { Text("Destino $it", style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant) }
            }
            Text("Ver comboio", style = MaterialTheme.typography.labelLarge, color = MaterialTheme.colorScheme.primary)
        }
        if (live != null) {
            val (text, color) = when {
                live.cancelled -> "Suprimido" to BigDelay
                live.done -> "Chegou ao destino" to MaterialTheme.colorScheme.onSurfaceVariant
                live.running && delay > 60 -> "Circula com atraso de ${TimeUtils.formatDelaySeconds(delay)?.removePrefix("+")}" to SmallDelay
                live.running -> "Circula a horas" to OnTime
                else -> "Ainda não iniciou · conta-se que parta à hora" to MaterialTheme.colorScheme.onSurfaceVariant
            }
            Spacer(Modifier.height(8.dp))
            Row(verticalAlignment = Alignment.CenterVertically) {
                Box(Modifier.size(8.dp).background(color, CircleShape))
                Spacer(Modifier.width(8.dp))
                Text(text, style = MaterialTheme.typography.bodySmall, color = color)
            }
        }
        Spacer(Modifier.height(8.dp))
        val stops = leg.stops
        val middle = stops.subList(1, stops.size - 1)
        StopRow(stops.first(), ref, delay, strong = true, first = true, last = false, livePlatform = live?.platform)
        if (middle.isNotEmpty()) {
            if (expanded || middle.size <= 2) {
                middle.forEach { StopRow(it, ref, delay, strong = false, first = false, last = false) }
            }
            if (middle.size > 2) {
                // A linha continua ao lado do botão, como na página do comboio.
                Row(Modifier.fillMaxWidth().height(IntrinsicSize.Min), verticalAlignment = Alignment.CenterVertically) {
                    Spacer(Modifier.width(56.dp))
                    Box(Modifier.width(20.dp).fillMaxHeight(), contentAlignment = Alignment.Center) {
                        Box(Modifier.width(2.dp).fillMaxHeight().background(MaterialTheme.colorScheme.primary))
                    }
                    TextButton(onClick = { expanded = !expanded }) {
                        Text(if (expanded) "Esconder paragens" else "Mais ${middle.size} paragens")
                        Icon(if (expanded) Icons.Outlined.ExpandLess else Icons.Outlined.ExpandMore, null, Modifier.size(18.dp))
                    }
                }
            }
        }
        StopRow(stops.last(), ref, delay, strong = true, first = false, last = true)
    }
}

@Composable
private fun StopRow(s: LegStop, ref: LocalDate, delaySec: Int, strong: Boolean, first: Boolean, last: Boolean, livePlatform: String? = null) {
    val t = (if (first) s.dep else s.arr) ?: s.dep ?: s.arr ?: return
    val line = MaterialTheme.colorScheme.primary
    Row(Modifier.fillMaxWidth().height(IntrinsicSize.Min), verticalAlignment = Alignment.CenterVertically) {
        Column(Modifier.width(56.dp).heightIn(min = 44.dp), verticalArrangement = Arrangement.Center) {
            Text(
                clock(t, ref),
                style = if (strong) MaterialTheme.typography.titleMedium else MaterialTheme.typography.bodyMedium,
                color = if (strong) MaterialTheme.colorScheme.onSurface else MaterialTheme.colorScheme.onSurfaceVariant,
                textDecoration = if (delaySec > 60 && strong) TextDecoration.LineThrough else null,
            )
            if (delaySec > 60 && strong) Text(clock(t + delaySec, ref), style = MaterialTheme.typography.labelMedium, color = SmallDelay)
        }
        // Linha contínua entre as paragens do troço (como na página do comboio).
        Box(Modifier.width(20.dp).fillMaxHeight(), contentAlignment = Alignment.Center) {
            if (!first) Box(Modifier.align(Alignment.TopCenter).width(2.dp).fillMaxHeight(0.5f).background(line))
            if (!last) Box(Modifier.align(Alignment.BottomCenter).width(2.dp).fillMaxHeight(0.5f).background(line))
            if (strong) Box(Modifier.size(12.dp).background(MaterialTheme.colorScheme.surfaceContainerLow, CircleShape).border(2.dp, line, CircleShape))
            else Box(Modifier.size(8.dp).background(line, CircleShape))
        }
        Spacer(Modifier.width(8.dp))
        Column(Modifier.weight(1f)) {
            Text(s.name, style = if (strong) MaterialTheme.typography.bodyLarge else MaterialTheme.typography.bodyMedium, fontWeight = if (strong) FontWeight.Medium else null)
            val plat = livePlatform ?: s.platform
            plat?.let { Text("Linha $it" + if (livePlatform == null) " (planeada)" else "", style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant) }
        }
    }
}

@Composable
private fun TransferCard(t: TransferInfo, a: Leg, b: Leg, withLive: Boolean, minTransferMin: Int) {
    Surface(shape = RoundedCornerShape(18.dp), color = Color.Transparent, border = BorderStroke(1.dp, MaterialTheme.colorScheme.outline)) {
        Row(Modifier.fillMaxWidth().padding(14.dp), verticalAlignment = Alignment.Top) {
            Box(Modifier.size(36.dp).background(MaterialTheme.colorScheme.surfaceVariant, CircleShape), contentAlignment = Alignment.Center) {
                Icon(Icons.Outlined.SwapVert, null, Modifier.size(18.dp))
            }
            Spacer(Modifier.width(12.dp))
            Column(Modifier.weight(1f)) {
                Text("Transbordo em ${t.station}", style = MaterialTheme.typography.titleSmall)
                val plat = listOfNotNull(a.to.platform?.let { "da linha $it" }, b.from.platform?.let { "para a linha $it" }).joinToString(" ")
                Text("${durationText(t.waitSec)} de espera" + (if (plat.isNotEmpty()) " · $plat" else ""), style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                OddsText(rememberTransferOdds(a, b, minTransferMin), "Correu bem", Modifier.padding(top = 4.dp))
                if (withLive) {
                    val (text, color) = when (t.status) {
                        TransferStatus.OK -> "Ligação OK · sobram ${durationText(t.marginSec)}" to OnTime
                        TransferStatus.TIGHT -> "Ligação apertada · sobram ${durationText(t.marginSec)}" to SmallDelay
                        TransferStatus.AT_RISK -> "Transbordo em risco (precisas de $minTransferMin min)" to BigDelay
                    }
                    Spacer(Modifier.height(6.dp))
                    Surface(shape = RoundedCornerShape(12.dp), color = color.copy(alpha = 0.14f), contentColor = color) {
                        Text(text, Modifier.padding(horizontal = 10.dp, vertical = 4.dp), style = MaterialTheme.typography.labelMedium, fontWeight = FontWeight.SemiBold)
                    }
                }
            }
        }
    }
}

private fun shareJourney(context: android.content.Context, j: Journey) {
    val ref = j.legs.first().serviceDate
    val text = buildString {
        append("${j.legs.first().from.name} → ${j.legs.last().to.name}, ${TimeUtils.longDate(ref)}\n")
        j.legs.forEach { l -> append("${legName(l)}: ${l.from.name} ${clock(l.dep, ref)} → ${l.to.name} ${clock(l.arr, ref)}\n") }
        append("(CarrilPT · horário planeado)")
    }
    val send = android.content.Intent(android.content.Intent.ACTION_SEND).setType("text/plain").putExtra(android.content.Intent.EXTRA_TEXT, text)
    context.startActivity(android.content.Intent.createChooser(send, "Partilhar viagem"))
}

// ---------- Viagens guardadas (separador Viagens) ----------

class SavedJourneysViewModel(private val c: AppContainer) : ViewModel() {
    /** Viagens cujo horário já não bate com o atual (chave → aviso). */
    var changed by mutableStateOf<Map<String, String>>(emptyMap()); private set
    private var checked = emptySet<String>()

    fun check(list: List<SavedJourney>) {
        // Viagens guardadas antes da 1.11 (ou sem rede na altura): descarrega o horário para abrir sem rede.
        viewModelScope.launch { c.prefetchOffline() }
        val today = TimeUtils.today()
        val todo = list.filter { s -> s.key !in checked && s.legs.all { LocalDate.parse(it.serviceDate) in today.minusDays(1)..today.plusDays(14) } }
        if (todo.isEmpty()) return
        checked = checked + todo.map { it.key }
        viewModelScope.launch {
            val out = HashMap(changed)
            for (s in todo) {
                for (leg in s.legs) {
                    // Internacionais (Celta) vêm da IP, não do GTFS: não há horário do GTFS para comparar.
                    if (leg.category == "IN") continue
                    val d = LocalDate.parse(leg.serviceDate)
                    val trip = runCatching { c.timetable.trip(leg.train, d) }.getOrNull()
                    val note = when {
                        trip == null -> "O ${ServiceCategory.from(leg.category).short} ${leg.train} já não consta do horário deste dia"
                        else -> {
                            val base = serviceBase(d)
                            val from = trip.stops.firstOrNull { it.code == leg.stops.first().code }
                            val to = trip.stops.lastOrNull { it.code == leg.stops.last().code }
                            val dep = from?.let { (it.depSeconds ?: it.arrSeconds)?.plus(base) }
                            val arr = to?.let { (it.arrSeconds ?: it.depSeconds)?.plus(base) }
                            if (dep != leg.stops.first().dep || arr != leg.stops.last().arr) "O horário mudou desde que guardaste · pesquisa de novo" else null
                        }
                    }
                    if (note != null) { out[s.key] = note; break }
                }
            }
            changed = out
        }
    }
}

@Composable
fun SavedJourneysScreen(nav: AppNav, inTab: Boolean) {
    val c = LocalAppContainer.current
    val settings = LocalSettings.current
    val data by c.local.data.collectAsStateWithLifecycle()
    val follows by FollowState.targets.collectAsStateWithLifecycle()
    val vm = appViewModel { SavedJourneysViewModel(it) }
    var past by rememberSaveable { mutableStateOf(false) }
    val nowSec = System.currentTimeMillis() / 1000
    val all = data.savedJourneys.map { it to it.toJourney() }
    val upcoming = all.filter { it.second.arr >= nowSec }.sortedBy { it.second.dep }
    val previous = all.filter { it.second.arr < nowSec && it.second.arr > nowSec - 30L * 86_400 }.sortedByDescending { it.second.dep }
    LaunchedEffect(upcoming.map { it.first.key }) { vm.check(upcoming.map { it.first }) }
    val live = rememberLive(enabled = upcoming.any { it.second.dep < nowSec + 12 * 3600 })
    val followedJourneys = follows.mapNotNull { it.journey }

    ScreenScaffold(title = if (inTab) "Viagens" else "Viagens guardadas", onBack = if (inTab) null else nav::back) { padding ->
        LazyColumn(Modifier.fillMaxSize().padding(padding), contentPadding = PaddingValues(start = 16.dp, end = 16.dp, bottom = 24.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
            if (inTab) {
                item {
                    Button(
                        onClick = { SearchModeRequest.mode.value = 2; MainTabs.select(Tabs.HOME) },
                        modifier = Modifier.fillMaxWidth(),
                    ) { Text("Planear viagem") }
                }
            }
            if (followedJourneys.isNotEmpty()) {
                item { SectionLabel("A seguir agora") }
                followedJourneys.forEach { followed ->
                    item(key = "follow-${followed.key}") {
                        val j = followed.toJourney()
                        JourneyCard(j, live, settings.minTransferMin, showRoute = true) { JourneyCache.put(j); nav.go(Routes.journey(j.key)) }
                    }
                }
            }
            item {
                SingleChoiceSegmentedButtonRow(Modifier.fillMaxWidth().padding(top = 4.dp)) {
                    SegmentedButton(selected = !past, onClick = { past = false }, shape = SegmentedButtonDefaults.itemShape(0, 2), label = { Text("Próximas (${upcoming.size})") })
                    SegmentedButton(selected = past, onClick = { past = true }, shape = SegmentedButtonDefaults.itemShape(1, 2), label = { Text("Anteriores") })
                }
            }
            val list = if (past) previous else upcoming
            if (list.isEmpty()) {
                item {
                    Text(
                        if (past) "Ainda não há viagens anteriores." else "Ainda não guardaste nenhuma viagem. Pesquisa um percurso no Início e toca em Guardar.",
                        Modifier.padding(vertical = 24.dp),
                        style = MaterialTheme.typography.bodyMedium,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                }
            }
            var lastDate: LocalDate? = null
            list.forEach { (s, j) ->
                val d = epochToLocal(j.dep).toLocalDate()
                if (d != lastDate) { lastDate = d; item(key = "d$d$past") { SectionLabel(TimeUtils.niceDate(d)) } }
                item(key = s.key) {
                    JourneyCard(j, live.takeIf { !past }, settings.minTransferMin, note = vm.changed[s.key].takeIf { !past }, showRoute = true) {
                        JourneyCache.put(j); nav.go(Routes.journey(j.key))
                    }
                }
            }
            item {
                Text(
                    "Guardadas só neste telemóvel. As anteriores ficam 30 dias.",
                    Modifier.padding(top = 8.dp),
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }
        }
    }
}

@Composable
private fun SectionLabel(text: String) {
    Text(text, Modifier.padding(top = 8.dp, start = 4.dp), style = MaterialTheme.typography.titleSmall, color = MaterialTheme.colorScheme.primary)
}
