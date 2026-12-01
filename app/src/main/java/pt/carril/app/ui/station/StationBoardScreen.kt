package pt.carril.app.ui.station

import kotlinx.coroutines.async
import pt.carril.app.data.model.VehicleStatus
import pt.carril.app.data.repo.GtfsBoard
import androidx.compose.foundation.clickable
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
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Star
import androidx.compose.material.icons.outlined.CalendarMonth
import androidx.compose.material.icons.outlined.Info
import androidx.compose.material.icons.outlined.Refresh
import androidx.compose.material.icons.outlined.Schedule
import androidx.compose.material.icons.outlined.StarBorder
import androidx.compose.material.icons.outlined.Train
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.FilterChip
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.SegmentedButton
import androidx.compose.material3.SegmentedButtonDefaults
import androidx.compose.material3.SingleChoiceSegmentedButtonRow
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextDecoration
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.lifecycle.ViewModel
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.viewModelScope
import kotlinx.coroutines.Job
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.launch
import pt.carril.app.AppContainer
import pt.carril.app.data.model.BoardDirection
import pt.carril.app.data.model.BoardEntry
import pt.carril.app.data.model.LiveArrival
import pt.carril.app.data.model.LiveVehicle
import pt.carril.app.data.model.StationBoard
import pt.carril.app.data.model.StationIds
import pt.carril.app.data.model.TrainGroup
import pt.carril.app.data.model.StationService
import pt.carril.app.data.model.ServiceCategory
import pt.carril.app.data.model.gtfsClock
import pt.carril.app.ui.components.FlatCard
import pt.carril.app.data.repo.Load
import pt.carril.app.data.repo.loadCatching
import pt.carril.app.ui.appViewModel
import pt.carril.app.ui.components.DatePickerSheet
import pt.carril.app.ui.components.DelayChip
import pt.carril.app.ui.components.ErrorState
import pt.carril.app.ui.components.InfoBanner
import pt.carril.app.ui.components.LiveDot
import pt.carril.app.ui.components.LoadingState
import pt.carril.app.ui.components.MessageState
import pt.carril.app.ui.components.Pill
import pt.carril.app.ui.components.RowDivider
import pt.carril.app.ui.components.ScreenScaffold
import pt.carril.app.ui.components.ServiceBadge
import pt.carril.app.ui.components.TimePickerDialog
import pt.carril.app.ui.map.ArrivalRow
import pt.carril.app.ui.navigation.AppNav
import pt.carril.app.ui.theme.BigDelay
import pt.carril.app.ui.theme.SmallDelay
import pt.carril.app.util.TimeUtils
import java.time.LocalDate
import java.time.LocalDateTime
import java.time.LocalTime

data class BoardResult(val board: StationBoard?, val fallback: List<LiveArrival>?, val error: String?)

class StationBoardViewModel(private val c: AppContainer, val code: String) : ViewModel() {
    val nodeId: Long? = StationIds.codeToNodeId(code)

    private val _date = MutableStateFlow(TimeUtils.today())
    val date: StateFlow<LocalDate> = _date.asStateFlow()
    private val _time = MutableStateFlow<LocalTime?>(null) // null = agora
    val time: StateFlow<LocalTime?> = _time.asStateFlow()
    private val windowHours: Long get() = c.settings.current.boardHours.toLong()
    private val _hours = MutableStateFlow(c.settings.current.boardHours.toLong())
    val hours: StateFlow<Long> = _hours.asStateFlow()

    private val _result = MutableStateFlow<Load<BoardResult>>(Load.Loading)
    val result: StateFlow<Load<BoardResult>> = _result.asStateFlow()

    val name: StateFlow<String> = c.live.stationsByCode.map { it[code]?.name ?: code }
        .stateIn(viewModelScope, SharingStarted.Eagerly, c.live.stationName(code) ?: code)
    val favorite: StateFlow<Boolean> = c.local.data.map { code in it.favoriteStations }
        .stateIn(viewModelScope, SharingStarted.Eagerly, false)
    val liveByNumber: StateFlow<Map<Int, LiveVehicle>> = c.live.state.map { s -> s.vehicles.associateBy { it.trainNumber } }
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), emptyMap())

    private var job: Job? = null

    private val _services = MutableStateFlow<List<StationService>?>(null)
    /** Comboios que param aqui no dia (horário GTFS no Supabase). */
    val services: StateFlow<List<StationService>?> = _services.asStateFlow()

    init {
        viewModelScope.launch { c.local.recordStationSearch(code, name.value) }
        load()
    }

    private fun loadServices(d: LocalDate) {
        if (!c.timetable.enabled) return
        viewModelScope.launch {
            _services.value = runCatching { servicesFor(d) }.getOrNull()
                ?.filter { it.at()?.toLocalDate() == d }
        }
    }

    /**
     * Comboios do GTFS que passam aqui no dia [d] (inclui os da véspera depois da meia-noite).
     * Se a estação não existir no GTFS (ex.: Aveiro-Vouga, que no GTFS é a estação de Aveiro),
     * usa a estação mais próxima (até 500 m) e só os comboios das mesmas linhas.
     */
    private suspend fun servicesFor(d: LocalDate): List<StationService> {
        val own = c.timetable.stationServices(code, d)
        if (own.isNotEmpty()) return own
        val stations = c.live.ensureStations()
        val me = stations.firstOrNull { StationIds.same(it.code, code) } ?: return own
        val lat = me.latitude ?: return own
        val lon = me.longitude ?: return own
        val byCode = stations.associateBy { it.code }
        val near = stations.filter { s ->
            !StationIds.same(s.code, code) && s.latitude != null && s.longitude != null &&
                pt.carril.app.data.rail.RailGraph.distance(lat, lon, s.latitude, s.longitude) < 500
        }.sortedBy { pt.carril.app.data.rail.RailGraph.distance(lat, lon, it.latitude!!, it.longitude!!) }
        for (n in near) {
            val rows = c.timetable.stationServices(n.code, d)
            if (rows.isEmpty()) continue
            if (me.railways.isEmpty()) return rows
            fun lines(code: String?) = code?.let { cd -> byCode[cd] ?: stations.firstOrNull { StationIds.same(it.code, cd) } }?.railways.orEmpty()
            return rows.filter { r ->
                val other = if (r.isOrigin) lines(r.destinationCode) else if (r.isDestination) lines(r.originCode)
                else lines(r.destinationCode) + lines(r.originCode)
                other.any { it in me.railways }
            }
        }
        return own
    }

    /** Linhas do GTFS para a janela [start, start + hours] (pode abranger dois dias). */
    private suspend fun gtfsRows(start: LocalDateTime, hours: Long): List<StationService> {
        val endDay = start.plusHours(hours).toLocalDate()
        val days = generateSequence(start.toLocalDate()) { it.plusDays(1) }.takeWhile { !it.isAfter(endDay) }.toList()
        return days.flatMap { servicesFor(it) }.distinctBy { Triple(it.train, it.serviceDate, it.depSeconds ?: it.arrSeconds) }
    }

    fun setDate(d: LocalDate) { _date.value = d; _hours.value = windowHours; load() }
    fun setTime(t: LocalTime?) { _time.value = t; _hours.value = windowHours; load() }
    fun more() { _hours.value = (_hours.value + windowHours).coerceAtMost(24); load() }

    fun load() {
        job?.cancel()
        _result.value = Load.Loading
        loadServices(_date.value)
        job = viewModelScope.launch {
            val now = TimeUtils.now().toLocalDateTime()
            val t = _time.value
            val d = _date.value
            val start: LocalDateTime = when {
                t != null -> LocalDateTime.of(d, t)
                d == now.toLocalDate() -> now.minusMinutes(15).withSecond(0).withNano(0)
                else -> LocalDateTime.of(d, now.toLocalTime().withSecond(0).withNano(0))
            }
            val hours = _hours.value
            // Passageiros pelo horário GTFS (Supabase); mercadorias e serviço pela IP.
            if (c.timetable.enabled) {
                val gtfsRows = async { runCatching { gtfsRows(start, hours) }.getOrNull() }
                val fs = async { if (nodeId != null) loadCatching { c.rail.freightAndService(nodeId, start, hours) } else null }
                val rows = gtfsRows.await()
                if (rows != null) {
                    val cancelled = (c.timetable.cancelledToday.value.orEmpty().map { it.train } +
                        c.live.state.value.vehicles.filter { it.status == VehicleStatus.CANCELLED }.map { it.trainNumber }).toSet()
                    val board = GtfsBoard.build(rows, start, hours, cancelled, name.value)
                    val extra = fs.await()
                    _result.value = Load.Ok(
                        BoardResult(
                            GtfsBoard.merge(board, (extra as? Load.Ok)?.value),
                            null,
                            (extra as? Load.Error)?.let { "Mercadorias e serviço indisponíveis de momento (IP: ${it.message})." },
                        )
                    )
                    return@launch
                }
            }
            val ip = if (nodeId != null) loadCatching { c.rail.stationBoard(nodeId, start, hours) } else Load.Error("Estação sem código IP")
            _result.value = when (ip) {
                is Load.Ok -> Load.Ok(BoardResult(ip.value, null, null))
                is Load.Error -> {
                    // Alternativa: próximos comboios via comboios.live (apenas "agora").
                    val fb = loadCatching { c.rail.liveArrivals(code) }
                    if (fb is Load.Ok) Load.Ok(BoardResult(null, fb.value, ip.message)) else Load.Error(ip.message)
                }
                Load.Loading -> Load.Loading
            }
        }
    }

    fun toggleFavorite() = viewModelScope.launch { c.local.toggleFavoriteStation(code) }
}

@OptIn(ExperimentalLayoutApi::class, ExperimentalMaterial3Api::class)
@Composable
fun StationBoardScreen(nav: AppNav, code: String) {
    val vm = appViewModel(key = "station-$code") { StationBoardViewModel(it, code) }
    val name by vm.name.collectAsStateWithLifecycle()
    val favorite by vm.favorite.collectAsStateWithLifecycle()
    val date by vm.date.collectAsStateWithLifecycle()
    val time by vm.time.collectAsStateWithLifecycle()
    val result by vm.result.collectAsStateWithLifecycle()
    val hours by vm.hours.collectAsStateWithLifecycle()
    val liveByNumber by vm.liveByNumber.collectAsStateWithLifecycle()
    val services by vm.services.collectAsStateWithLifecycle()
    val platformOf = remember(services) { services.orEmpty().associate { it.train to it.platform } }

    var direction by rememberSaveable { mutableStateOf(BoardDirection.DEPARTURES) }
    var groups by rememberSaveable { mutableStateOf(setOf(TrainGroup.PASSENGERS.name, TrainGroup.FREIGHT.name, TrainGroup.SERVICE.name)) }
    var showDate by rememberSaveable { mutableStateOf(false) }
    var showTime by rememberSaveable { mutableStateOf(false) }

    ScreenScaffold(
        title = name,
        subtitle = "${TimeUtils.niceDate(date)} · desde ${time?.format(TimeUtils.hhmm) ?: "agora"} · ${hours} h",
        onBack = nav::back,
        actions = {
            IconButton(onClick = { vm.toggleFavorite() }) {
                Icon(
                    if (favorite) Icons.Filled.Star else Icons.Outlined.StarBorder,
                    contentDescription = if (favorite) "Remover dos favoritos" else "Adicionar aos favoritos",
                    tint = if (favorite) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.onSurface,
                )
            }
            IconButton(onClick = { vm.load() }) { Icon(Icons.Outlined.Refresh, "Atualizar") }
        },
    ) { padding ->
        LazyColumn(Modifier.fillMaxSize().padding(padding), contentPadding = PaddingValues(bottom = 32.dp)) {
            item {
                Column(Modifier.padding(horizontal = 16.dp)) {
                    SingleChoiceSegmentedButtonRow(Modifier.fillMaxWidth()) {
                        BoardDirection.entries.forEachIndexed { i, d ->
                            SegmentedButton(
                                selected = direction == d,
                                onClick = { direction = d },
                                shape = SegmentedButtonDefaults.itemShape(i, BoardDirection.entries.size),
                                label = { Text(d.label) },
                            )
                        }
                    }
                    Spacer(Modifier.height(12.dp))
                    FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                        Pill(TimeUtils.niceDate(date), icon = Icons.Outlined.CalendarMonth, onClick = { showDate = true })
                        Pill(time?.format(TimeUtils.hhmm) ?: "Agora", icon = Icons.Outlined.Schedule, onClick = { showTime = true })
                        if (time != null || date != TimeUtils.today()) {
                            Pill("Repor para agora", onClick = { vm.setDate(TimeUtils.today()); vm.setTime(null) })
                        }
                    }
                    Spacer(Modifier.height(8.dp))
                    FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        TrainGroup.entries.forEach { g ->
                            FilterChip(
                                selected = g.name in groups,
                                onClick = { groups = if (g.name in groups) groups - g.name else groups + g.name },
                                label = { Text(g.label) },
                            )
                        }
                    }
                    Spacer(Modifier.height(4.dp))
                }
            }
            services?.takeIf { it.isNotEmpty() }?.let { list ->
                item { StationServicesCard(list, TimeUtils.niceDate(date)) }
            }

            when (val r = result) {
                is Load.Loading -> item { LoadingState(label = "A carregar quadro…") }
                is Load.Error -> item { ErrorState(r.message, onRetry = { vm.load() }) }
                is Load.Ok -> {
                    val board = r.value.board
                    val fallback = r.value.fallback
                    if (board != null) {
                        r.value.error?.let { msg ->
                            item { InfoBanner(msg, modifier = Modifier.padding(horizontal = 16.dp, vertical = 8.dp), icon = Icons.Outlined.Info) }
                        }
                        val entries: List<BoardItem> = when (direction) {
                            BoardDirection.DEPARTURES -> board.departures.map { BoardItem(it, true) }
                            BoardDirection.ARRIVALS -> board.arrivals.map { BoardItem(it, false) }
                            BoardDirection.ALL -> mergeArrivalsDepartures(board.departures, board.arrivals)
                        }.filter { it.entry.category.group.name in groups }

                        if (entries.isEmpty()) {
                            item {
                                MessageState(
                                    Icons.Outlined.Train,
                                    "Sem comboios neste período",
                                    message = "Experimenta outra hora, outro dia ou outros filtros.",
                                )
                            }
                        }
                        items(entries) { (e, isDeparture, arrivesAt) ->
                            BoardRow(
                                e = e,
                                isDeparture = isDeparture,
                                showKind = direction == BoardDirection.ALL,
                                arrivesAt = arrivesAt,
                                live = liveByNumber[e.trainNumber],
                                platform = e.platform ?: platformOf[e.trainNumber],
                                onClick = { nav.train(e.trainNumber, e.date?.let(::ipDateToIso) ?: date.toString()) },
                            )
                            RowDivider()
                        }
                        if (entries.isNotEmpty()) {
                            item {
                                Row(Modifier.fillMaxWidth().padding(16.dp), horizontalArrangement = Arrangement.Center) {
                                    OutlinedButton(onClick = { vm.more() }) { Text("Ver mais ${pt.carril.app.ui.LocalSettings.current.boardHours} h") }
                                }
                            }
                        }
                    } else if (fallback != null) {
                        item {
                            InfoBanner(
                                "Horários da IP indisponíveis (${r.value.error ?: "erro"}). A mostrar os próximos comboios segundo o comboios.live.",
                                modifier = Modifier.padding(16.dp),
                                icon = Icons.Outlined.Info,
                            )
                        }
                        items(fallback) { a ->
                            ArrivalRow(a, onClick = { nav.train(a.trainNumber) })
                            RowDivider()
                        }
                    }
                }
            }
        }
    }

    if (showDate) DatePickerSheet(date, onDismiss = { showDate = false }, onPick = { vm.setDate(it) })
    if (showTime) TimePickerDialog(time ?: LocalTime.now(TimeUtils.Lisbon), onDismiss = { showTime = false }, onPick = { vm.setTime(it) })
}

/** "24-11-2026" -> "2026-11-24" */
private fun ipDateToIso(d: String): String? {
    val p = d.trim().split('-', '/')
    if (p.size != 3) return null
    return if (p[0].length == 4) d else "${p[2]}-${p[1]}-${p[0]}"
}

@Composable
private fun BoardRow(
    e: BoardEntry,
    isDeparture: Boolean,
    showKind: Boolean,
    live: LiveVehicle?,
    platform: String? = null,
    arrivesAt: String? = null,
    onClick: () -> Unit,
) {
    val dim = e.passed
    val alpha = if (dim) 0.55f else 1f
    Row(
        Modifier
            .fillMaxWidth()
            .clickable(onClick = onClick)
            .padding(horizontal = 16.dp, vertical = 12.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Column(Modifier.width(62.dp)) {
            Text(
                e.time,
                style = MaterialTheme.typography.titleMedium,
                color = MaterialTheme.colorScheme.onSurface.copy(alpha = alpha),
                textDecoration = if (e.suppressed || (e.delayMinutes ?: 0) > 0) TextDecoration.LineThrough else null,
            )
            e.expectedTime?.takeIf { it != e.time }?.let {
                Text(
                    it,
                    style = MaterialTheme.typography.labelMedium,
                    fontWeight = FontWeight.SemiBold,
                    color = if ((e.delayMinutes ?: 0) > 5) BigDelay else SmallDelay,
                )
            }
        }
        Column(Modifier.weight(1f)) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                ServiceBadge(e.category)
                Spacer(Modifier.width(8.dp))
                Text(
                    if (isDeparture) e.destinationName else e.originName,
                    style = MaterialTheme.typography.bodyLarge,
                    color = MaterialTheme.colorScheme.onSurface.copy(alpha = alpha),
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                    textDecoration = if (e.suppressed) TextDecoration.LineThrough else null,
                )
            }
            Spacer(Modifier.height(2.dp))
            Text(
                listOfNotNull(
                    when {
                        arrivesAt != null -> "Chega $arrivesAt · parte ${e.time}"
                        showKind -> if (isDeparture) "Partida" else "Chegada"
                        else -> null
                    },
                    "Comboio ${e.trainNumber}" + (e.secondNumber?.let { "/$it" } ?: ""),
                    if (isDeparture) "de ${e.originName}" else "para ${e.destinationName}",
                    platform?.let { "Linha $it" },
                    e.operator,
                ).joinToString(" · "),
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
            )
            val note = when {
                e.suppressed -> "Suprimido"
                e.passed -> if (isDeparture) "Partiu" else "Chegou"
                else -> null
            }
            if (note != null) {
                Text(note, style = MaterialTheme.typography.labelMedium, color = if (e.suppressed) BigDelay else MaterialTheme.colorScheme.onSurfaceVariant)
            }
        }
        if (live != null && live.status.isRunning && !e.passed) {
            Spacer(Modifier.width(8.dp))
            Column(horizontalAlignment = Alignment.End) {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    LiveDot(Modifier.size(8.dp))
                    Spacer(Modifier.width(4.dp))
                    Text("ao vivo", style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                }
                Spacer(Modifier.height(2.dp))
                DelayChip(live.delaySeconds)
            }
        }
    }
}

/** Serviços da estação no dia: categorias, linhas, destinos e primeiro/último comboio. */
@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun StationServicesCard(list: List<StationService>, dayLabel: String) {
    val byCat = list.groupBy { it.category }.toList().sortedBy { it.first.ordinal }
    val lines = list.mapNotNull { it.line }.distinct()
    val destinations = list.mapNotNull { it.destinationName }.groupingBy { it }.eachCount()
        .entries.sortedByDescending { it.value }.take(6)
    val times = list.mapNotNull { it.depSeconds ?: it.arrSeconds }.sorted()
    FlatCard(Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 8.dp)) {
        Text("Serviços · ${dayLabel.lowercase()}", style = MaterialTheme.typography.titleSmall)
        Text(
            "${list.size} comboios param aqui" + if (times.isNotEmpty()) " · primeiro ${gtfsClock(times.first())}, último ${gtfsClock(times.last())}" else "",
            style = MaterialTheme.typography.bodySmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
        )
        Spacer(Modifier.height(10.dp))
        FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
            byCat.forEach { (cat, l) ->
                Row(verticalAlignment = Alignment.CenterVertically) {
                    ServiceBadge(cat)
                    Spacer(Modifier.width(4.dp))
                    Text("${cat.label} · ${l.size}", style = MaterialTheme.typography.labelLarge)
                }
            }
        }
        if (lines.isNotEmpty()) {
            Spacer(Modifier.height(8.dp))
            Text(lines.joinToString(" · "), style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
        }
        if (destinations.isNotEmpty()) {
            Spacer(Modifier.height(8.dp))
            Text(
                "Destinos: " + destinations.joinToString(", ") { "${it.key} (${it.value})" },
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
        }
    }
}


/** Uma linha do quadro; [arrivesAt] preenchido quando chegada e partida foram juntas numa só linha. */
private data class BoardItem(val entry: BoardEntry, val isDeparture: Boolean, val arrivesAt: String? = null)

/**
 * "Ambos": um comboio que chega e parte desta estação (paragem intermédia) aparece uma só vez,
 * como partida com a hora de chegada indicada. Só ficam separadas as viagens que começam ou terminam aqui.
 */
private fun mergeArrivalsDepartures(departures: List<BoardEntry>, arrivals: List<BoardEntry>): List<BoardItem> {
    val arrByTrain = arrivals.groupBy { it.trainNumber to it.date }
    val usedArrivals = HashSet<BoardEntry>()
    val out = ArrayList<Pair<BoardItem, Long>>()
    departures.forEach { d ->
        val dAt = GtfsBoard.atOf(d)
        val a = arrByTrain[d.trainNumber to d.date].orEmpty().firstOrNull { a ->
            a !in usedArrivals && run {
                val aAt = GtfsBoard.atOf(a)
                aAt == null || dAt == null || (dAt - aAt) in 0L..3 * 3600L
            }
        }
        if (a != null) {
            usedArrivals += a
            out += BoardItem(d, true, a.time.takeIf { it != d.time }) to (GtfsBoard.atOf(a) ?: dAt ?: Long.MAX_VALUE)
        } else out += BoardItem(d, true) to (dAt ?: Long.MAX_VALUE)
    }
    arrivals.filter { it !in usedArrivals }.forEach { a -> out += BoardItem(a, false) to (GtfsBoard.atOf(a) ?: Long.MAX_VALUE) }
    return out.sortedBy { it.second }.map { it.first }
}
