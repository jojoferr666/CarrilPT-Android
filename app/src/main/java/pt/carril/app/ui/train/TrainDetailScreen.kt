package pt.carril.app.ui.train

import android.content.Intent
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.IntrinsicSize
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Star
import androidx.compose.material.icons.outlined.CalendarMonth
import androidx.compose.material.icons.outlined.EditNote
import androidx.compose.material.icons.outlined.History
import androidx.compose.material.icons.outlined.MyLocation
import androidx.compose.material.icons.outlined.Refresh
import androidx.compose.material.icons.outlined.SearchOff
import androidx.compose.material.icons.outlined.Share
import androidx.compose.material.icons.outlined.Speed
import androidx.compose.material.icons.outlined.StarBorder
import androidx.compose.material3.Button
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextDecoration
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.lifecycle.ViewModel
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.viewModelScope
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch
import org.maplibre.android.geometry.LatLng
import pt.carril.app.AppContainer
import pt.carril.app.data.local.Contribution
import pt.carril.app.data.local.UnitSighting
import pt.carril.app.data.model.LiveStation
import pt.carril.app.data.model.LiveVehicle
import pt.carril.app.data.model.ServiceCategory
import pt.carril.app.data.model.TrainSchedule
import pt.carril.app.data.model.TrainStop
import pt.carril.app.data.model.VehicleStatus
import pt.carril.app.data.repo.Load
import pt.carril.app.data.repo.loadCatching
import pt.carril.app.ui.LocalSettings
import pt.carril.app.ui.appViewModel
import pt.carril.app.ui.components.DatePickerSheet
import pt.carril.app.ui.components.DelayChip
import pt.carril.app.ui.components.ErrorState
import pt.carril.app.ui.components.FlatCard
import pt.carril.app.ui.components.InfoBanner
import pt.carril.app.ui.components.LiveDot
import pt.carril.app.ui.components.LoadingState
import pt.carril.app.ui.components.MessageState
import pt.carril.app.ui.components.Pill
import pt.carril.app.ui.components.RowDivider
import pt.carril.app.ui.components.ScreenScaffold
import pt.carril.app.ui.components.SectionHeader
import pt.carril.app.ui.components.ServiceBadge
import pt.carril.app.ui.map.TrainMap
import pt.carril.app.ui.map.formatUnit
import pt.carril.app.ui.map.occupancyLabel
import pt.carril.app.ui.map.statusLine
import pt.carril.app.ui.navigation.AppNav
import pt.carril.app.ui.navigation.Routes
import pt.carril.app.ui.theme.BigDelay
import pt.carril.app.ui.theme.OnTime
import pt.carril.app.ui.theme.SmallDelay
import pt.carril.app.util.TimeUtils
import java.time.LocalDate

data class TrainLocal(
    val contributions: List<Contribution> = emptyList(),
    val history: List<UnitSighting> = emptyList(),
    val favorite: Boolean = false,
)

class TrainDetailViewModel(private val c: AppContainer, val number: Int, initialDate: LocalDate) : ViewModel() {
    private val _date = MutableStateFlow(initialDate)
    val date: StateFlow<LocalDate> = _date.asStateFlow()

    private val _schedule = MutableStateFlow<Load<TrainSchedule?>>(Load.Loading)
    val schedule: StateFlow<Load<TrainSchedule?>> = _schedule.asStateFlow()

    val vehicle: StateFlow<LiveVehicle?> = c.live.vehicle(number)
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), null)
    val liveUpdatedAt = c.live.state
    val stations: StateFlow<Map<String, LiveStation>> = c.live.stationsByCode

    private val _occupancy = MutableStateFlow<Int?>(null)
    val occupancy: StateFlow<Int?> = _occupancy.asStateFlow()

    val local: StateFlow<TrainLocal> = combine(c.local.data, _date) { d, date ->
        TrainLocal(
            contributions = d.contributions.filter { it.trainNumber == number },
            history = d.sightings.filter { it.trainNumber == number }.sortedByDescending { it.date },
            favorite = number in d.favoriteTrains,
        )
    }.stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), TrainLocal())

    private var job: Job? = null

    init {
        viewModelScope.launch { c.local.recordTrainSearch(number, number.toString()) }
        load()
        viewModelScope.launch { _occupancy.value = c.rail.tripOccupancy(number) }
        // Atualiza o horário (atrasos previstos) a cada minuto enquanto o ecrã está aberto.
        viewModelScope.launch {
            while (isActive) {
                delay(60_000)
                if (_date.value == TimeUtils.today()) load(silent = true)
            }
        }
    }

    fun setDate(d: LocalDate) {
        if (d == _date.value) return
        _date.value = d
        load()
    }

    fun load(silent: Boolean = false) {
        job?.cancel()
        if (!silent || _schedule.value !is Load.Ok) _schedule.value = Load.Loading
        job = viewModelScope.launch {
            val result = loadCatching { c.rail.train(number, _date.value) }
            if (!(silent && result is Load.Error)) _schedule.value = result
        }
        c.live.refresh()
    }

    fun toggleFavorite() = viewModelScope.launch { c.local.toggleFavoriteTrain(number) }
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
fun TrainDetailScreen(nav: AppNav, number: Int, initialDate: String?) {
    val start = remember(initialDate) { initialDate?.let { runCatching { LocalDate.parse(it) }.getOrNull() } ?: TimeUtils.today() }
    val vm = appViewModel(key = "train-$number") { TrainDetailViewModel(it, number, start) }
    val date by vm.date.collectAsStateWithLifecycle()
    val schedule by vm.schedule.collectAsStateWithLifecycle()
    val vehicle by vm.vehicle.collectAsStateWithLifecycle()
    val liveState by vm.liveUpdatedAt.collectAsStateWithLifecycle()
    val stations by vm.stations.collectAsStateWithLifecycle()
    val occupancy by vm.occupancy.collectAsStateWithLifecycle()
    val local by vm.local.collectAsStateWithLifecycle()
    val settings = LocalSettings.current
    val context = LocalContext.current
    var showDate by rememberSaveable { mutableStateOf(false) }

    val isToday = date == TimeUtils.today()
    val sched = (schedule as? Load.Ok)?.value
    val liveVehicle = vehicle?.takeIf { isToday }
    val category = sched?.category ?: liveVehicle?.category ?: ServiceCategory.OUTRO

    val route = remember(sched, stations) {
        sched?.stops.orEmpty().mapNotNull { s ->
            val st = s.stationCode?.let { stations[it] }
            if (st?.latitude != null && st.longitude != null) LatLng(st.latitude, st.longitude) else null
        }
    }

    ScreenScaffold(
        title = "Comboio $number",
        subtitle = listOfNotNull(
            sched?.serviceType?.let { category.label } ?: liveVehicle?.service?.name,
            TimeUtils.niceDate(date),
        ).joinToString(" · "),
        onBack = nav::back,
        actions = {
            IconButton(onClick = { vm.toggleFavorite() }) {
                Icon(
                    if (local.favorite) Icons.Filled.Star else Icons.Outlined.StarBorder,
                    contentDescription = if (local.favorite) "Remover dos favoritos" else "Adicionar aos favoritos",
                    tint = if (local.favorite) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.onSurface,
                )
            }
            IconButton(onClick = {
                val text = buildString {
                    append("Comboio $number")
                    sched?.let { append(" · ${it.origin ?: ""} → ${it.destination ?: ""} (${it.departure ?: ""}–${it.arrival ?: ""})") }
                    liveVehicle?.delaySeconds?.let { d -> TimeUtils.formatDelaySeconds(d)?.let { append(" · $it") } }
                }
                context.startActivity(Intent.createChooser(Intent(Intent.ACTION_SEND).setType("text/plain").putExtra(Intent.EXTRA_TEXT, text), "Partilhar"))
            }) { Icon(Icons.Outlined.Share, contentDescription = "Partilhar") }
            IconButton(onClick = { vm.load() }) { Icon(Icons.Outlined.Refresh, contentDescription = "Atualizar") }
        },
    ) { padding ->
        LazyColumn(
            Modifier.fillMaxSize().padding(padding),
            contentPadding = PaddingValues(start = 16.dp, end = 16.dp, bottom = 32.dp),
        ) {
            // Data
            item {
                FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    val today = TimeUtils.today()
                    listOf(today.minusDays(1), today, today.plusDays(1)).forEach { d ->
                        DateChip(TimeUtils.niceDate(d), selected = d == date) { vm.setDate(d) }
                    }
                    Pill(
                        if (date !in listOf(today.minusDays(1), today, today.plusDays(1))) TimeUtils.niceDate(date) else "Outra data",
                        icon = Icons.Outlined.CalendarMonth,
                        onClick = { showDate = true },
                    )
                }
                Spacer(Modifier.height(16.dp))
            }

            // Cabeçalho
            item {
                when {
                    sched != null -> ScheduleHeader(sched, category)
                    liveVehicle != null -> LiveOnlyHeader(liveVehicle)
                    schedule is Load.Loading -> LoadingState(label = "A obter horário…")
                    schedule is Load.Error -> {
                        ErrorState((schedule as Load.Error).message, onRetry = { vm.load() })
                    }
                    else -> MessageState(
                        icon = Icons.Outlined.SearchOff,
                        title = "Comboio não encontrado",
                        message = "Não há registo do comboio $number para ${TimeUtils.niceDate(date).lowercase()}. Confirma o número e a data.",
                    )
                }
            }

            // Tempo real (comboios.live)
            if (liveVehicle != null) {
                item {
                    SectionHeader("Em tempo real", caption = liveState.updatedAt?.let { "Atualizado ${TimeUtils.relative(it)} · comboios.live" })
                    LiveCard(
                        v = liveVehicle,
                        stationName = { code -> code?.let { stations[it]?.name } },
                        occupancy = occupancy,
                        route = route,
                        showLabels = settings.showTrainLabels,
                        onTrack = { nav.trackOnMap(number) },
                        onUnit = { nav.unit(it) },
                    )
                }
            } else if (isToday && schedule !is Load.Loading) {
                item {
                    Spacer(Modifier.height(12.dp))
                    InfoBanner(
                        "Sem posição em tempo real: o comboio pode ainda não ter partido, já ter terminado, " +
                            "ou não ser de um operador com GPS público (CP e Fertagus).",
                        icon = Icons.Outlined.MyLocation,
                    )
                }
            }

            // Mapa do percurso (sem tempo real)
            if (liveVehicle == null && route.size >= 2) {
                item {
                    SectionHeader("Percurso")
                    Box(
                        Modifier
                            .fillMaxWidth()
                            .height(200.dp)
                            .clip(MaterialTheme.shapes.medium)
                            .border(1.dp, MaterialTheme.colorScheme.outlineVariant, MaterialTheme.shapes.medium)
                    ) {
                        TrainMap(
                            vehicles = emptyList(),
                            stations = emptyList(),
                            modifier = Modifier.fillMaxSize(),
                            route = route,
                            fitRoute = true,
                            gesturesEnabled = false,
                        )
                    }
                }
            }

            // Paragens
            if (sched != null && sched.stops.isNotEmpty()) {
                item {
                    SectionHeader(
                        "Paragens",
                        caption = "${sched.stops.size} estações · horário da Infraestruturas de Portugal",
                    )
                }
                val nextIndex = sched.stops.indexOfFirst { !it.passed }
                itemsIndexed(sched.stops, key = { i, s -> "$i-${s.nodeId}" }) { i, stop ->
                    StopRow(
                        stop = stop,
                        isFirst = i == 0,
                        isLast = i == sched.stops.lastIndex,
                        isNext = i == nextIndex && isToday,
                        isLiveHere = liveVehicle?.lastStation != null && liveVehicle.lastStation == stop.stationCode &&
                            (liveVehicle.status == VehicleStatus.AT_STATION || liveVehicle.status == VehicleStatus.AT_ORIGIN),
                        onClick = stop.stationCode?.let { code -> { nav.station(code) } },
                    )
                }
            }

            // Contribuições
            item {
                SectionHeader(
                    "Contribuições",
                    caption = "Material circulante e estado reportados",
                    actionLabel = if (settings.isContributor) "Contribuir" else null,
                    onAction = { nav.go(Routes.contribute(number, date.toString())) },
                )
                val forDate = local.contributions.filter { it.date == date.toString() }
                if (forDate.isEmpty()) {
                    Text(
                        if (settings.isContributor) "Ainda não há contribuições para este dia."
                        else "Sem contribuições. Ativa o acesso de contribuidor em Mais › Contribuidor para registares o material circulante.",
                        style = MaterialTheme.typography.bodyMedium,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                } else {
                    FlatCard(Modifier.fillMaxWidth(), contentPadding = PaddingValues(0.dp)) {
                        forDate.forEachIndexed { i, c ->
                            Column(Modifier.padding(16.dp)) {
                                if (c.units.isNotEmpty()) {
                                    FlowRow(horizontalArrangement = Arrangement.spacedBy(6.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                                        c.units.forEach { u -> Pill(u, onClick = { nav.unit(u) }) }
                                    }
                                }
                                c.status?.let {
                                    Spacer(Modifier.height(6.dp))
                                    Row(verticalAlignment = Alignment.CenterVertically) {
                                        Icon(Icons.Outlined.EditNote, null, Modifier.size(16.dp), tint = MaterialTheme.colorScheme.onSurfaceVariant)
                                        Spacer(Modifier.width(6.dp))
                                        Text(it, style = MaterialTheme.typography.bodyMedium)
                                    }
                                }
                                Text(
                                    listOfNotNull(c.author, TimeUtils.relative(c.createdAt)).joinToString(" · "),
                                    style = MaterialTheme.typography.bodySmall,
                                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                                )
                            }
                            if (i < forDate.lastIndex) RowDivider()
                        }
                    }
                }
            }

            // Histórico de material circulante
            item {
                SectionHeader("Histórico", caption = "Material circulante que fez este comboio")
                val byDate = local.history.groupBy { it.date }.entries.take(14)
                if (byDate.isEmpty()) {
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        Icon(Icons.Outlined.History, null, tint = MaterialTheme.colorScheme.onSurfaceVariant)
                        Spacer(Modifier.width(10.dp))
                        Text(
                            "O histórico é construído automaticamente a partir dos dados em tempo real e das contribuições.",
                            style = MaterialTheme.typography.bodyMedium,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                        )
                    }
                } else {
                    FlatCard(Modifier.fillMaxWidth(), contentPadding = PaddingValues(0.dp)) {
                        byDate.forEachIndexed { i, (d, list) ->
                            Row(Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 12.dp), verticalAlignment = Alignment.CenterVertically) {
                                Text(
                                    runCatching { TimeUtils.niceDate(LocalDate.parse(d)) }.getOrDefault(d),
                                    Modifier.width(96.dp),
                                    style = MaterialTheme.typography.bodyMedium,
                                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                                )
                                FlowRow(Modifier.weight(1f), horizontalArrangement = Arrangement.spacedBy(6.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                                    list.map { it.unit }.distinct().forEach { u -> Pill(u, onClick = { nav.unit(u) }) }
                                }
                            }
                            if (i < byDate.lastIndex) RowDivider()
                        }
                    }
                }
            }
        }
    }

    if (showDate) {
        DatePickerSheet(initial = date, onDismiss = { showDate = false }, onPick = { vm.setDate(it) })
    }
}

@Composable
private fun DateChip(label: String, selected: Boolean, onClick: () -> Unit) {
    val bg = if (selected) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.surfaceContainerHigh
    val fg = if (selected) MaterialTheme.colorScheme.onPrimary else MaterialTheme.colorScheme.onSurface
    Box(
        Modifier
            .clip(CircleShape)
            .background(bg)
            .clickable(onClick = onClick)
            .padding(horizontal = 14.dp, vertical = 6.dp)
    ) {
        Text(label, color = fg, style = MaterialTheme.typography.labelLarge)
    }
}

private fun situationColor(text: String?): Color? {
    val t = text?.lowercase() ?: return null
    return when {
        "suprim" in t -> BigDelay
        "atras" in t -> SmallDelay
        "realizado" in t || "hora" in t || "circula" in t -> OnTime
        else -> null
    }
}

@Composable
private fun ScheduleHeader(s: TrainSchedule, category: ServiceCategory) {
    FlatCard(Modifier.fillMaxWidth()) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            ServiceBadge(category, large = true)
            Spacer(Modifier.width(10.dp))
            Text(
                listOfNotNull(category.label.takeIf { category != ServiceCategory.OUTRO } ?: s.serviceType, s.operator).joinToString(" · "),
                style = MaterialTheme.typography.labelLarge,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
            )
        }
        Spacer(Modifier.height(14.dp))
        Row(verticalAlignment = Alignment.CenterVertically) {
            Column(Modifier.weight(1f)) {
                Text(s.departure ?: "--:--", style = MaterialTheme.typography.headlineSmall)
                Text(s.origin ?: "—", style = MaterialTheme.typography.bodyMedium, maxLines = 2)
            }
            Column(horizontalAlignment = Alignment.CenterHorizontally, modifier = Modifier.padding(horizontal = 8.dp)) {
                Text("→", style = MaterialTheme.typography.titleLarge, color = MaterialTheme.colorScheme.outline)
                s.duration?.let { Text(it, style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.onSurfaceVariant) }
            }
            Column(Modifier.weight(1f), horizontalAlignment = Alignment.End) {
                Text(s.arrival ?: "--:--", style = MaterialTheme.typography.headlineSmall)
                Text(s.destination ?: "—", style = MaterialTheme.typography.bodyMedium, maxLines = 2)
            }
        }
        s.situation?.let { sit ->
            Spacer(Modifier.height(12.dp))
            val color = situationColor(sit) ?: MaterialTheme.colorScheme.onSurfaceVariant
            Row(verticalAlignment = Alignment.CenterVertically) {
                Box(Modifier.size(8.dp).clip(CircleShape).background(color))
                Spacer(Modifier.width(8.dp))
                Text(sit, style = MaterialTheme.typography.bodyMedium, color = color, fontWeight = FontWeight.Medium)
            }
        }
    }
}

@Composable
private fun LiveOnlyHeader(v: LiveVehicle) {
    FlatCard(Modifier.fillMaxWidth()) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            ServiceBadge(v.category, large = true)
            Spacer(Modifier.width(10.dp))
            Text(v.service?.name ?: v.category.label, style = MaterialTheme.typography.labelLarge, color = MaterialTheme.colorScheme.onSurfaceVariant)
        }
        Spacer(Modifier.height(12.dp))
        Text("${v.origin?.name ?: "—"} → ${v.destination?.name ?: "—"}", style = MaterialTheme.typography.titleLarge)
        Spacer(Modifier.height(6.dp))
        Text(
            "Horário detalhado indisponível de momento — a mostrar só os dados em tempo real.",
            style = MaterialTheme.typography.bodySmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
        )
    }
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun LiveCard(
    v: LiveVehicle,
    stationName: (String?) -> String?,
    occupancy: Int?,
    route: List<LatLng>,
    showLabels: Boolean,
    onTrack: () -> Unit,
    onUnit: (String) -> Unit,
) {
    FlatCard(Modifier.fillMaxWidth(), contentPadding = PaddingValues(0.dp)) {
        if (v.hasPosition && v.status != VehicleStatus.CANCELLED) {
            Box(
                Modifier
                    .fillMaxWidth()
                    .height(220.dp)
                    .clickable(onClick = onTrack)
            ) {
                TrainMap(
                    vehicles = listOf(v),
                    stations = emptyList(),
                    modifier = Modifier.fillMaxSize(),
                    selectedKey = v.key,
                    follow = route.size < 2,
                    showLabels = showLabels,
                    route = route,
                    fitRoute = route.size >= 2,
                    gesturesEnabled = false,
                    onMapClick = onTrack,
                    onVehicleClick = { onTrack() },
                )
            }
        }
        Column(Modifier.padding(16.dp)) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                LiveDot(color = if (v.status == VehicleStatus.CANCELLED) BigDelay else OnTime)
                Spacer(Modifier.width(8.dp))
                Text(statusLine(v, stationName), style = MaterialTheme.typography.titleSmall, modifier = Modifier.weight(1f))
            }
            Spacer(Modifier.height(10.dp))
            FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                DelayChip(v.delaySeconds, cancelled = v.status == VehicleStatus.CANCELLED)
                v.speedKmh?.let { Pill("${it.toInt()} km/h", icon = Icons.Outlined.Speed) }
                occupancyLabel(occupancy ?: v.occupancy)?.let { (label, color) -> Pill(label, color = color) }
                if (v.hasDisruptions) Pill("Perturbações", color = BigDelay)
            }
            if (v.units.isNotEmpty()) {
                Spacer(Modifier.height(12.dp))
                Text("Material circulante", style = MaterialTheme.typography.labelMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
                Spacer(Modifier.height(6.dp))
                FlowRow(horizontalArrangement = Arrangement.spacedBy(6.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                    v.units.forEach { u -> Pill(formatUnit(u, v.agencyId), onClick = { onUnit(u) }) }
                }
            }
            if (v.hasPosition && v.status != VehicleStatus.CANCELLED) {
                Spacer(Modifier.height(14.dp))
                Button(onClick = onTrack, modifier = Modifier.fillMaxWidth()) {
                    Icon(Icons.Outlined.MyLocation, null, Modifier.size(18.dp))
                    Spacer(Modifier.width(8.dp))
                    Text("Acompanhar no mapa")
                }
            }
        }
    }
}

@Composable
private fun StopRow(
    stop: TrainStop,
    isFirst: Boolean,
    isLast: Boolean,
    isNext: Boolean,
    isLiveHere: Boolean,
    onClick: (() -> Unit)?,
) {
    val passedColor = MaterialTheme.colorScheme.primary
    val futureColor = MaterialTheme.colorScheme.outlineVariant
    val topColor = if (stop.passed || isNext) passedColor else futureColor
    val bottomColor = if (stop.passed && !isNext) passedColor else futureColor
    val delay = run {
        val exp = TimeUtils.parseHHmm(stop.expected) ?: return@run null
        val sch = TimeUtils.parseHHmm(stop.scheduled) ?: return@run null
        TimeUtils.minutesBetween(sch, exp)
    }
    val textAlpha = if (stop.passed && !isLiveHere) 0.6f else 1f

    Row(
        Modifier
            .fillMaxWidth()
            .height(IntrinsicSize.Min)
            .then(if (onClick != null) Modifier.clickable(onClick = onClick) else Modifier)
            .padding(horizontal = 4.dp),
    ) {
        // Horas
        Column(Modifier.width(60.dp).padding(vertical = 10.dp), horizontalAlignment = Alignment.End) {
            Text(
                stop.scheduled ?: "",
                style = MaterialTheme.typography.titleSmall,
                color = MaterialTheme.colorScheme.onSurface.copy(alpha = textAlpha),
                textDecoration = if (delay != null && delay > 0 || stop.suppressed) TextDecoration.LineThrough else null,
            )
            if (stop.expected != null && stop.expected != stop.scheduled) {
                Text(
                    stop.expected!!,
                    style = MaterialTheme.typography.labelMedium,
                    fontWeight = FontWeight.SemiBold,
                    color = if ((delay ?: 0) > 5) BigDelay else SmallDelay,
                )
            }
        }
        // Linha
        Box(Modifier.width(36.dp).fillMaxHeight(), contentAlignment = Alignment.Center) {
            Column(Modifier.fillMaxHeight(), horizontalAlignment = Alignment.CenterHorizontally) {
                Box(Modifier.width(3.dp).weight(1f).background(if (isFirst) Color.Transparent else topColor))
                Box(Modifier.width(3.dp).weight(1f).background(if (isLast) Color.Transparent else bottomColor))
            }
            val dotSize = if (isNext || isLiveHere || isFirst || isLast) 14.dp else 10.dp
            Box(
                Modifier
                    .size(dotSize)
                    .clip(CircleShape)
                    .background(if (stop.passed || isLiveHere) passedColor else MaterialTheme.colorScheme.background)
                    .border(2.dp, if (stop.passed || isNext || isLiveHere) passedColor else MaterialTheme.colorScheme.outline, CircleShape)
            )
        }
        // Estação
        Column(Modifier.weight(1f).padding(vertical = 10.dp)) {
            Text(
                stop.name,
                style = MaterialTheme.typography.bodyLarge,
                fontWeight = if (isFirst || isLast || isNext) FontWeight.SemiBold else FontWeight.Normal,
                color = MaterialTheme.colorScheme.onSurface.copy(alpha = textAlpha),
                textDecoration = if (stop.suppressed) TextDecoration.LineThrough else null,
            )
            val note = when {
                isLiveHere -> "O comboio está aqui"
                stop.suppressed -> "Paragem suprimida"
                isNext -> "Próxima paragem"
                stop.passed -> "Passou"
                else -> null
            }
            if (note != null) {
                Text(
                    note,
                    style = MaterialTheme.typography.bodySmall,
                    color = when {
                        stop.suppressed -> BigDelay
                        isNext || isLiveHere -> MaterialTheme.colorScheme.primary
                        else -> MaterialTheme.colorScheme.onSurfaceVariant
                    },
                )
            }
        }
    }
}
