package pt.carril.app.ui.station

import androidx.compose.foundation.background
import androidx.compose.ui.graphics.Color
import kotlinx.coroutines.async
import pt.carril.app.data.model.VehicleStatus
import pt.carril.app.data.repo.GtfsBoard
import androidx.compose.foundation.clickable
import okhttp3.HttpUrl.Companion.toHttpUrl
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.draw.clip
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import pt.carril.app.data.model.LiveStation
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
import androidx.compose.material.icons.outlined.Dvr
import androidx.compose.material.icons.outlined.ViewList
import androidx.compose.material.icons.outlined.MoreHoriz
import androidx.compose.material.icons.outlined.Storefront
import androidx.compose.material.icons.outlined.DirectionsBus
import androidx.compose.material.icons.outlined.LocalParking
import androidx.compose.material.icons.outlined.EventSeat
import androidx.compose.material.icons.outlined.Wc
import androidx.compose.material.icons.outlined.Accessible
import androidx.compose.material.icons.outlined.ConfirmationNumber
import androidx.compose.material.icons.filled.Star
import androidx.compose.material.icons.outlined.CalendarMonth
import androidx.compose.material.icons.outlined.Info
import androidx.compose.material.icons.outlined.NorthEast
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
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.LaunchedEffect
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
import androidx.compose.ui.unit.sp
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
    // Antes do init: o load() do init já a lê.
    private val _earlier = MutableStateFlow(0)
    /** Horas de comboios anteriores acrescentadas por cima ("agora"). */
    val earlier: StateFlow<Int> = _earlier.asStateFlow()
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

    // Declarado antes do init: o init chama load(), que já o usa.
    private val _refreshing = MutableStateFlow(false)
    /** Há um pedido em curso (o botão de atualizar roda). */
    val refreshing: StateFlow<Boolean> = _refreshing.asStateFlow()

    init {
        viewModelScope.launch { c.local.recordStationSearch(code, name.value) }
        load()
        viewModelScope.launch {
            _result.collect { r -> if (r is Load.Ok && r.value.board != null) synchronized(boardCache) { boardCache[cacheKey()] = r.value } }
        }
    }

    companion object {
        /** Últimos quadros vistos nesta sessão da app. */
        private val boardCache = object : LinkedHashMap<String, BoardResult>(16, 0.75f, true) {
            override fun removeEldestEntry(eldest: MutableMap.MutableEntry<String, BoardResult>?) = size > 20
        }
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

    fun setDate(d: LocalDate) { _date.value = d; _hours.value = windowHours; _earlier.value = 0; load() }
    fun setTime(t: LocalTime?) { _time.value = t; _hours.value = windowHours; _earlier.value = 0; load() }
    fun more() { _hours.value = (_hours.value + windowHours).coerceAtMost(24); load() }

    /** "Ver comboios anteriores": mais uma hora para trás, sem mudar o filtro. */
    fun earlier() { _earlier.value = (_earlier.value + 1).coerceAtMost(12); load() }

    private fun cacheKey() = "$code|${_date.value}|${_time.value}|${_hours.value}|${_earlier.value}"

    fun load() {
        job?.cancel()
        // Abre logo com o último quadro visto (mesma estação, dia, hora e janela) e atualiza por cima.
        val key = cacheKey()
        _result.value = synchronized(boardCache) { boardCache[key] }?.let { Load.Ok(it) } ?: Load.Loading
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
            // "Agora": pede também as últimas 3 h, para apanhar comboios atrasados que pelo horário
            // já deviam ter passado mas ainda não passaram (filtrados depois pela hora prevista).
            val isNow = t == null && d == now.toLocalDate()
            val earlier = _earlier.value
            val back = maxOf(3L, earlier + 1L)
            val fetchStart = if (isNow) now.minusHours(back).withSecond(0).withNano(0) else start
            val fetchHours = if (isNow) hours + back else hours
            fun finish(b: StationBoard): StationBoard = if (isNow) withEta(b, now, start, earlier) else b
            // Passageiros pelo horário GTFS (Supabase); mercadorias e serviço pela IP.
            if (c.timetable.enabled) {
                val gtfsRows = async { runCatching { gtfsRows(fetchStart, fetchHours) }.getOrNull() }
                val fs = async { if (nodeId != null) loadCatching { c.rail.freightAndService(nodeId, fetchStart, fetchHours) } else null }
                val rows = gtfsRows.await()
                if (rows != null) {
                    val cancelled = (c.timetable.cancelledToday.value.orEmpty().map { it.train } +
                        c.live.state.value.vehicles.filter { it.status == VehicleStatus.CANCELLED }.map { it.trainNumber }).toSet()
                    val board = GtfsBoard.build(rows, fetchStart, fetchHours, cancelled, name.value)
                    val extra = fs.await()
                    _result.value = Load.Ok(
                        BoardResult(
                            finish(GtfsBoard.merge(board, (extra as? Load.Ok)?.value)),
                            null,
                            (extra as? Load.Error)?.let { "Mercadorias, serviço e internacionais indisponíveis de momento (IP: ${it.message})." },
                        )
                    )
                    return@launch
                }
            }
            val ip = if (nodeId != null) loadCatching { c.rail.stationBoard(nodeId, fetchStart, fetchHours) } else Load.Error("Estação sem código IP")
            _result.value = when (ip) {
                is Load.Ok -> Load.Ok(BoardResult(finish(ip.value), null, null))
                is Load.Error -> {
                    // Alternativa: próximos comboios via comboios.live (apenas "agora").
                    val fb = loadCatching { c.rail.liveArrivals(code) }
                    if (fb is Load.Ok) Load.Ok(BoardResult(null, fb.value, ip.message)) else Load.Error(ip.message)
                }
                Load.Loading -> Load.Loading
            }
        }
        _refreshing.value = true
        job?.invokeOnCompletion { if (job?.isActive != true) _refreshing.value = false }
    }

    fun toggleFavorite() = viewModelScope.launch { c.local.toggleFavoriteStation(code) }

    private val _facilities = MutableStateFlow<Load<pt.carril.app.data.remote.StationFacilities?>?>(null)
    /** Serviços da estação segundo a IP (bilheteira, WC, acessibilidade…). */
    val facilities: StateFlow<Load<pt.carril.app.data.remote.StationFacilities?>?> = _facilities.asStateFlow()
    private val _freightDay = MutableStateFlow<Pair<LocalDate, Load<Pair<Int, Int>>>?>(null)
    /** N.º de comboios de mercadorias e de serviço que passam aqui no dia (IP). */
    val freightDay: StateFlow<Pair<LocalDate, Load<Pair<Int, Int>>>?> = _freightDay.asStateFlow()

    private val _photos = MutableStateFlow<List<pt.carril.app.data.remote.StationPhoto>?>(null)
    /** Fotos da estação (Wikimedia Commons); null = a carregar, vazia = sem foto (mostra o minimapa). */
    val photos: StateFlow<List<pt.carril.app.data.remote.StationPhoto>?> = _photos.asStateFlow()
    private val bitmaps = HashMap<String, androidx.compose.ui.graphics.ImageBitmap>()

    /** Descarrega só a foto que está à vista (miniatura de 800 px), guardada enquanto o ecrã está aberto. */
    suspend fun photoBitmap(p: pt.carril.app.data.remote.StationPhoto): androidx.compose.ui.graphics.ImageBitmap? {
        synchronized(bitmaps) { bitmaps[p.thumbUrl] }?.let { return it }
        val bmp = runCatching {
            val bytes = pt.carril.app.data.remote.Http.bytes(p.thumbUrl.toHttpUrl())
            android.graphics.BitmapFactory.decodeByteArray(bytes, 0, bytes.size)?.asImageBitmap()
        }.getOrNull() ?: return null
        synchronized(bitmaps) { bitmaps[p.thumbUrl] = bmp }
        return bmp
    }

    /** A estação no mapa (para o minimapa quando não há foto). */
    val stationPoint: LiveStation? get() = c.live.stations.value.firstOrNull { StationIds.same(it.code, code) }
    private val _punctuality = MutableStateFlow<Load<pt.carril.app.data.model.DelayCounts?>?>(null)
    /** Pontualidade das partidas desta estação nos últimos 7 dias. */
    val punctuality: StateFlow<Load<pt.carril.app.data.model.DelayCounts?>?> = _punctuality.asStateFlow()
    private var photoRequested = false

    /** Dados da aba "Informações" (pedidos só quando a aba é aberta). */
    fun loadServicesTab() {
        if (!photoRequested) {
            photoRequested = true
            viewModelScope.launch {
                _photos.value = runCatching { c.timetable.stationPhotos(code) }.getOrDefault(emptyList())
            }
        }
        if (_punctuality.value == null || _punctuality.value is Load.Error) viewModelScope.launch {
            _punctuality.value = Load.Loading
            _punctuality.value = loadCatching { c.timetable.stationPunctuality(code) }
        }
        val id = nodeId ?: return
        if (_facilities.value == null || _facilities.value is Load.Error) viewModelScope.launch {
            _facilities.value = Load.Loading
            _facilities.value = loadCatching { c.rail.stationFacilities(id) }
        }
        val d = _date.value
        if (_freightDay.value?.first != d || _freightDay.value?.second is Load.Error) viewModelScope.launch {
            _freightDay.value = d to Load.Loading
            _freightDay.value = d to loadCatching {
                val b = c.rail.freightAndService(id, d.atStartOfDay(), 24)
                val all = (b.departures + b.arrivals).distinctBy { it.trainNumber }
                all.count { it.category.group == TrainGroup.FREIGHT } to all.count { it.category.group == TrainGroup.SERVICE }
            }
        }
    }

    /**
     * Quadro "a partir de agora" pela hora prevista: um comboio cuja hora do horário já passou
     * continua no quadro enquanto, com o atraso atual, ainda não passou aqui.
     * Junta também a hora prevista aos comboios atrasados que ainda não têm observação.
     */
    private fun withEta(b: StationBoard, now: LocalDateTime, from: LocalDateTime, earlierHours: Int = 0): StationBoard {
        val live = c.live.state.value.vehicles.filter { it.status.isRunning }.associateBy { it.trainNumber }
        val zone = TimeUtils.Lisbon
        val nowSec = now.atZone(zone).toEpochSecond()
        val fromSec = from.atZone(zone).toEpochSecond()
        fun eta(e: BoardEntry, at: Long, delay: Int): BoardEntry =
            if (delay >= 60 && e.expectedTime == null && !e.suppressed) e.copy(
                observations = "Hora prevista:" + java.time.Instant.ofEpochSecond(at + delay).atZone(zone).toLocalTime().format(TimeUtils.hhmm)
            ) else e
        fun keep(e: BoardEntry): BoardEntry? {
            val at = GtfsBoard.atOf(e) ?: return e
            val v = live[e.trainNumber]
            val delay = (v?.delaySeconds ?: 0).coerceAtLeast(0)
            val passedHere = v != null && StationIds.same(v.lastStation, code) && v.status != VehicleStatus.AT_STATION
            if (at >= fromSec) return eta(e, at, delay)
            // Antes da janela: só se, pela hora prevista, ainda não passou.
            val expectedSec = e.expectedTime?.let { TimeUtils.parseHHmm(it) }?.let { tm ->
                var x = java.time.Instant.ofEpochSecond(at).atZone(zone).toLocalDate().atTime(tm).atZone(zone).toEpochSecond()
                if (x < at - 6 * 3600) x += 86_400
                x
            } ?: (at + delay)
            if (e.passed || passedHere || e.suppressed || expectedSec < nowSec - 60) {
                // "Ver comboios anteriores": os da(s) última(s) hora(s) ficam, esbatidos.
                if (earlierHours > 0 && at >= fromSec - earlierHours * 3600L) return if (e.suppressed) e else e.copy(passed = true)
                return null
            }
            return eta(e, at, delay)
        }
        return b.copy(
            departures = b.departures.mapNotNull(::keep),
            arrivals = b.arrivals.mapNotNull(::keep),
        )
    }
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
    val earlier by vm.earlier.collectAsStateWithLifecycle()
    val refreshing by vm.refreshing.collectAsStateWithLifecycle()
    val hours by vm.hours.collectAsStateWithLifecycle()
    val liveByNumber by vm.liveByNumber.collectAsStateWithLifecycle()
    val services by vm.services.collectAsStateWithLifecycle()
    val photos by vm.photos.collectAsStateWithLifecycle()
    val punctuality by vm.punctuality.collectAsStateWithLifecycle()
    val platformOf = remember(services) { services.orEmpty().associate { it.train to it.platform } }

    // Separadores: Serviços, Partidas, Chegadas, Todos. Deslizar acompanha o dedo (como as abas principais).
    val pager = androidx.compose.foundation.pager.rememberPagerState(initialPage = 1) { BoardDirection.entries.size + 1 }
    val pagerScope = rememberCoroutineScope()
    val servicesTab = pager.currentPage == 0
    // Vista de painel (como os painéis de partidas da IP), lembrada entre estações nesta sessão.
    var panelView by rememberSaveable { mutableStateOf(false) }
    val facilities by vm.facilities.collectAsStateWithLifecycle()
    val freightDay by vm.freightDay.collectAsStateWithLifecycle()
    LaunchedEffect(servicesTab, date) { if (servicesTab) vm.loadServicesTab() }
    var groups by rememberSaveable { mutableStateOf(setOf(TrainGroup.PASSENGERS.name, TrainGroup.FREIGHT.name, TrainGroup.SERVICE.name, INTL)) }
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
            if (!servicesTab) IconButton(onClick = { panelView = !panelView }) {
                Icon(
                    if (panelView) Icons.Outlined.ViewList else Icons.Outlined.Dvr,
                    contentDescription = if (panelView) "Vista de lista" else "Vista de painel",
                )
            }
            pt.carril.app.ui.components.RefreshButton(refreshing = refreshing, onClick = { vm.load() })
        },
    ) { padding ->
      Column(Modifier.fillMaxSize().padding(padding)) {
        // "Informações" primeiro, depois partidas, chegadas e ambos.
        SingleChoiceSegmentedButtonRow(Modifier.fillMaxWidth().padding(horizontal = 16.dp)) {
            val n = BoardDirection.entries.size + 1
            val labels = listOf("Informações") + BoardDirection.entries.map { it.label }
            labels.forEachIndexed { i, label ->
                SegmentedButton(
                    selected = pager.targetPage == i,
                    onClick = { pagerScope.launch { pager.animateScrollToPage(i) } },
                    shape = SegmentedButtonDefaults.itemShape(i, n),
                    icon = {}, // sem o visto: em 4 segmentos não sobra espaço para "Informações"
                    // Reduz a letra só se não couber (ecrãs estreitos), em vez de cortar a palavra.
                    label = {
                        androidx.compose.foundation.text.BasicText(
                            label,
                            style = MaterialTheme.typography.labelLarge.copy(color = androidx.compose.material3.LocalContentColor.current),
                            maxLines = 1,
                            autoSize = androidx.compose.foundation.text.TextAutoSize.StepBased(minFontSize = 9.sp, maxFontSize = 14.sp),
                        )
                    },
                )
            }
        }
        androidx.compose.foundation.pager.HorizontalPager(state = pager, modifier = Modifier.weight(1f).fillMaxWidth(), beyondViewportPageCount = 1) { page ->
        val pageServices = page == 0
        val direction = if (pageServices) BoardDirection.DEPARTURES else BoardDirection.entries[page - 1]
        LazyColumn(Modifier.fillMaxSize(), contentPadding = PaddingValues(bottom = 32.dp)) {
            if (pageServices) photos?.let { list ->
                item {
                    if (list.isNotEmpty()) StationPhotoCard(list, vm::photoBitmap)
                    else vm.stationPoint?.let { StationMiniMap(it) }
                }
            }
            item {
                Column(Modifier.padding(horizontal = 16.dp)) {
                    Spacer(Modifier.height(12.dp))
                    FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                        Pill(TimeUtils.niceDate(date), icon = Icons.Outlined.CalendarMonth, onClick = { showDate = true })
                        if (!pageServices) Pill(time?.format(TimeUtils.hhmm) ?: "Agora", icon = Icons.Outlined.Schedule, onClick = { showTime = true })
                        if (time != null || date != TimeUtils.today()) {
                            Pill("Repor para agora", onClick = { vm.setDate(TimeUtils.today()); vm.setTime(null) })
                        }
                    }
                    if (!pageServices) Spacer(Modifier.height(8.dp))
                    if (!pageServices) FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        TrainGroup.entries.forEach { g ->
                            FilterChip(
                                selected = g.name in groups,
                                onClick = { groups = if (g.name in groups) groups - g.name else groups + g.name },
                                label = { Text(g.label) },
                            )
                        }
                        FilterChip(
                            selected = INTL in groups,
                            onClick = { groups = if (INTL in groups) groups - INTL else groups + INTL },
                            label = { Text("Internacional") },
                        )
                    }
                    Spacer(Modifier.height(4.dp))
                }
            }
            if (pageServices) {
                item {
                    StationServicesCard(
                        services.orEmpty(),
                        TimeUtils.niceDate(date),
                        freight = freightDay?.takeIf { it.first == date }?.second,
                    )
                }
                item { StationFacilitiesCard(facilities) }
                item {
                    // "Agora": comboios da próxima hora no quadro e quantos vêm atrasados.
                    val now = (result as? Load.Ok)?.value?.board?.let { b ->
                        val soon = (b.departures + b.arrivals).distinctBy { it.trainNumber }.filter { !it.passed && !it.suppressed }
                        soon.size to soon.count { pt.carril.app.ui.theme.isDelayed((it.delayMinutes ?: 0) * 60) }
                    }
                    StationPunctualityCard(punctuality, now)
                }
                return@LazyColumn
            }

            when (val r = result) {
                is Load.Loading -> item { pt.carril.app.ui.components.SkeletonBoardRows(9) }
                is Load.Error -> item { ErrorState(r.message, onRetry = { vm.load() }) }
                is Load.Ok -> {
                    val board = r.value.board
                    val fallback = r.value.fallback
                    if (board != null) {
                        r.value.error?.let { msg ->
                            item { InfoBanner(msg, modifier = Modifier.padding(horizontal = 16.dp, vertical = 8.dp), icon = Icons.Outlined.Info) }
                        }
                        // Só em "agora" (hoje, hora atual).
                        if (time == null && date == TimeUtils.today()) item {
                            Row(Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 4.dp), horizontalArrangement = Arrangement.Center) {
                                androidx.compose.material3.TextButton(onClick = { vm.earlier() }) {
                                    Text(if (earlier == 0) "Ver comboios anteriores" else "Ver mais 1 hora antes")
                                }
                            }
                        }
                        val entries: List<BoardItem> = when (direction) {
                            BoardDirection.DEPARTURES -> board.departures.map { BoardItem(it, true) }
                            BoardDirection.ARRIVALS -> board.arrivals.map { BoardItem(it, false) }
                            BoardDirection.ALL -> mergeArrivalsDepartures(board.departures, board.arrivals)
                        }.filter { if (it.entry.category == ServiceCategory.INTERNACIONAL) INTL in groups else it.entry.category.group.name in groups }

                        if (entries.isEmpty()) {
                            item {
                                MessageState(
                                    Icons.Outlined.Train,
                                    "Sem comboios neste período",
                                    message = "Experimenta outra hora, outro dia ou outros filtros.",
                                )
                            }
                        }
                        if (panelView && entries.isNotEmpty()) item {
                            IpPanel(
                                entries = entries,
                                departures = direction != BoardDirection.ARRIVALS,
                                platformOf = { e -> e.platform ?: platformOf[e.trainNumber] },
                                onClick = { e -> nav.train(e.trainNumber, e.date?.let(::ipDateToIso) ?: date.toString()) },
                            )
                        }
                        if (!panelView) items(entries) { (e, isDeparture, arrivesAt) ->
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
      }
    }

    if (showDate) DatePickerSheet(date, onDismiss = { showDate = false }, onPick = { vm.setDate(it) })
    if (showTime) TimePickerDialog(time ?: LocalTime.now(TimeUtils.Lisbon), onDismiss = { showTime = false }, onPick = { vm.setTime(it) })
}

/** Filtro "Internacional" (Celta): é de passageiros, mas tem o seu próprio filtro. */
private const val INTL = "INTERNACIONAL"

/** "24-11-2026" -> "2026-11-24" */
private fun ipDateToIso(d: String): String? {
    val p = d.trim().split('-', '/')
    if (p.size != 3) return null
    return if (p[0].length == 4) d else "${p[2]}-${p[1]}-${p[0]}"
}

private fun delayMinOf(e: BoardEntry, live: LiveVehicle?): Int? =
    live?.takeIf { it.status != VehicleStatus.CANCELLED }?.delaySeconds?.let { Math.round(it / 60.0).toInt() } ?: e.delayMinutes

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
            // Atraso pelo comboios.live; o da IP só quando não há dados ao vivo (mercadorias, serviço…).
            val delayMin = live?.takeIf { it.status != VehicleStatus.CANCELLED }?.delaySeconds?.let { Math.round(it / 60.0).toInt() }
                ?: e.delayMinutes
            // Em "Todos", a hora grande é a de chegada; a de partida vai por baixo, pequena, se for diferente.
            val main = arrivesAt ?: e.time
            val departsLater = arrivesAt != null && arrivesAt != e.time
            val expected = delayMin?.takeIf { it > 0 && !e.suppressed }?.let { TimeUtils.plusMinutes(main, it) }?.takeIf { it != main }
            if (expected != null) {
                Text(
                    expected,
                    style = MaterialTheme.typography.titleMedium,
                    fontWeight = FontWeight.SemiBold,
                    color = (pt.carril.app.ui.theme.delayTint(delayMin!! * 60) ?: MaterialTheme.colorScheme.onSurface).copy(alpha = alpha),
                )
                Text(
                    main,
                    style = MaterialTheme.typography.labelMedium,
                    color = MaterialTheme.colorScheme.onSurfaceVariant.copy(alpha = alpha),
                    textDecoration = TextDecoration.LineThrough,
                )
            } else {
                Text(
                    main,
                    style = MaterialTheme.typography.titleMedium,
                    color = MaterialTheme.colorScheme.onSurface.copy(alpha = alpha),
                    textDecoration = if (e.suppressed) TextDecoration.LineThrough else null,
                )
            }
            if (departsLater) {
                // Ícone em vez da palavra "parte": mais curto, deixa espaço para a coluna da direita.
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Icon(
                        Icons.Outlined.NorthEast,
                        contentDescription = "parte às",
                        modifier = Modifier.size(12.dp),
                        tint = MaterialTheme.colorScheme.onSurfaceVariant.copy(alpha = alpha),
                    )
                    Spacer(Modifier.width(2.dp))
                    Text(
                        delayMin?.takeIf { it > 0 && !e.suppressed }?.let { TimeUtils.plusMinutes(e.time, it) } ?: e.time,
                        style = MaterialTheme.typography.labelSmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant.copy(alpha = alpha),
                        maxLines = 1,
                    )
                }
            }
        }
        Spacer(Modifier.width(8.dp))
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
                        arrivesAt != null -> "Chegada e partida"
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
                // Com o atraso final (aproximado pelo atraso em tempo real), ex.: "Partiu +7 min".
                e.passed -> (if (isDeparture) "Partiu" else "Chegou") + (delayMinOf(e, live)?.takeIf { it > 0 }?.let { " +$it min" } ?: "")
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
/**
 * Fotos da estação (até 5): deslizar com pontos por baixo; a legenda que a licença obriga
 * (autor · licença · Wikimedia Commons) muda com a foto. Só se descarrega a foto à vista.
 */
@Composable
private fun StationPhotoCard(
    photos: List<pt.carril.app.data.remote.StationPhoto>,
    load: suspend (pt.carril.app.data.remote.StationPhoto) -> androidx.compose.ui.graphics.ImageBitmap?,
) {
    val context = androidx.compose.ui.platform.LocalContext.current
    val pager = androidx.compose.foundation.pager.rememberPagerState { photos.size }
    Column(Modifier.padding(horizontal = 16.dp).padding(top = 12.dp)) {
        androidx.compose.foundation.pager.HorizontalPager(
            state = pager,
            modifier = Modifier.fillMaxWidth().height(180.dp).clip(MaterialTheme.shapes.medium),
            beyondViewportPageCount = 0,
        ) { page ->
            val p = photos[page]
            val bmp by androidx.compose.runtime.produceState<androidx.compose.ui.graphics.ImageBitmap?>(null, p.thumbUrl) { value = load(p) }
            Box(Modifier.fillMaxSize().background(MaterialTheme.colorScheme.surfaceContainerHigh)) {
                bmp?.let {
                    androidx.compose.foundation.Image(
                        it,
                        contentDescription = "Fotografia da estação (${page + 1} de ${photos.size})",
                        modifier = Modifier.fillMaxSize(),
                        contentScale = androidx.compose.ui.layout.ContentScale.Crop,
                    )
                }
            }
        }
        if (photos.size > 1) Row(Modifier.fillMaxWidth().padding(top = 6.dp), horizontalArrangement = Arrangement.Center) {
            repeat(photos.size) { i ->
                Box(
                    Modifier.padding(horizontal = 3.dp).size(6.dp).background(
                        if (i == pager.currentPage) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.outlineVariant,
                        androidx.compose.foundation.shape.CircleShape,
                    )
                )
            }
        }
        val p = photos[pager.currentPage.coerceIn(0, photos.lastIndex)]
        Text(
            listOfNotNull("Foto: ${p.author ?: "autor desconhecido"}", p.license, "Wikimedia Commons").joinToString(" · "),
            modifier = Modifier.padding(top = 4.dp).clickable { pt.carril.app.ui.more.openUrl(context, p.pageUrl) },
            style = MaterialTheme.typography.labelSmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
            maxLines = 2,
        )
    }
}

/** Sem foto: minimapa da estação (o mesmo mapa base da app) em vez de espaço vazio. */
@Composable
private fun StationMiniMap(station: LiveStation) {
    val lat = station.latitude ?: return
    val lon = station.longitude ?: return
    Box(Modifier.padding(horizontal = 16.dp).padding(top = 12.dp).fillMaxWidth().height(180.dp).clip(MaterialTheme.shapes.medium)) {
        pt.carril.app.ui.map.TrainMap(
            vehicles = emptyList(),
            stations = listOf(station),
            modifier = Modifier.fillMaxSize(),
            gesturesEnabled = false,
            showRailLines = true,
            focus = org.maplibre.android.geometry.LatLng(lat, lon),
        )
    }
}

/** Pontualidade das partidas da estação (7 dias), como no Radar de Trenes, e a próxima hora. */
@Composable
private fun StationPunctualityCard(state: Load<pt.carril.app.data.model.DelayCounts?>?, now: Pair<Int, Int>?) {
    Column(Modifier.padding(horizontal = 16.dp).padding(top = 16.dp)) {
        pt.carril.app.ui.components.SectionHeader("Pontualidade", caption = "Partidas nos últimos 7 dias · até 5 min = a horas")
        pt.carril.app.ui.components.FlatCard(Modifier.fillMaxWidth()) {
            if (now != null && now.first > 0) {
                Text(
                    "Agora: ${now.first} comboio(s) no quadro" + if (now.second > 0) ", ${now.second} com atraso" else ", nenhum com atraso",
                    style = MaterialTheme.typography.bodyMedium,
                )
                Spacer(Modifier.height(12.dp))
            }
            when (state) {
                null, is Load.Loading -> Text("A calcular…", style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
                is Load.Error -> Text(state.message, style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
                is Load.Ok -> {
                    val d = state.value
                    if (d == null) {
                        Text("Ainda sem partidas registadas nesta estação.", style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
                    } else {
                        val pct = d.onTimePct
                        Row(verticalAlignment = Alignment.CenterVertically) {
                            Text(
                                pct?.let { "%.0f %%".format(it) } ?: "—",
                                style = MaterialTheme.typography.headlineMedium,
                                fontWeight = FontWeight.SemiBold,
                                color = pt.carril.app.ui.components.pctColor(pct, MaterialTheme.colorScheme.onSurface),
                            )
                            Spacer(Modifier.width(10.dp))
                            Text(
                                "de ${d.total} partidas a horas · média ${pt.carril.app.ui.components.delayMinutesLabel(d.avgDelay)}" +
                                    (d.maxDelay?.let { " · pior +${it / 60} min" } ?: ""),
                                style = MaterialTheme.typography.bodySmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                            )
                        }
                        Spacer(Modifier.height(12.dp))
                        pt.carril.app.ui.components.DelayDistribution(d)
                    }
                }
            }
        }
    }
}

@Composable
private fun StationServicesCard(list: List<StationService>, dayLabel: String, freight: Load<Pair<Int, Int>>?) {
    val byCat = list.groupBy { it.category }.toList().sortedBy { it.first.ordinal }
    val lines = list.mapNotNull { it.line }.distinct()
    val destinations = list.mapNotNull { it.destinationName }.groupingBy { it }.eachCount()
        .entries.sortedByDescending { it.value }.take(6)
    val times = list.mapNotNull { it.depSeconds ?: it.arrSeconds }.sorted()
    FlatCard(Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 8.dp)) {
        Text("Serviços · ${dayLabel.lowercase()}", style = MaterialTheme.typography.titleSmall)
        Text(
            (if (list.isEmpty()) "Sem comboios de passageiros neste dia" else "${list.size} comboios de passageiros param aqui") +
                if (times.isNotEmpty()) " · primeiro ${gtfsClock(times.first())}, último ${gtfsClock(times.last())}" else "",
            style = MaterialTheme.typography.bodySmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
        )
        Text(
            when (freight) {
                null, is Load.Loading -> "Mercadorias e serviço: a consultar a IP…"
                is Load.Error -> "Mercadorias e serviço: indisponível de momento"
                is Load.Ok -> "Passam também ${freight.value.first} de mercadorias e ${freight.value.second} de serviço"
            },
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


/** Equipamentos da estação (IP): bilheteira, acessibilidade, WC, ligações… */
@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun StationFacilitiesCard(state: Load<pt.carril.app.data.remote.StationFacilities?>?) {
    FlatCard(Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 8.dp)) {
        Text("Na estação", style = MaterialTheme.typography.titleMedium)
        Spacer(Modifier.height(12.dp))
        when (state) {
            null, is Load.Loading -> Text("A carregar…", style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
            is Load.Error -> Text("Informação indisponível de momento.", style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
            is Load.Ok -> {
                val list = state.value?.grouped.orEmpty()
                if (list.isEmpty()) {
                    Text("A IP não tem informação de serviços para esta estação.", style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                } else {
                    // Dois por linha: ícone, título e detalhe (ex.: "Bilheteira" / "05:45 às 21:25").
                    Column(verticalArrangement = Arrangement.spacedBy(16.dp)) {
                        list.chunked(2).forEach { pair ->
                            Row(horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                                pair.forEach { item -> FacilityCell(item, Modifier.weight(1f)) }
                                if (pair.size == 1) Spacer(Modifier.weight(1f))
                            }
                        }
                    }
                    Text(
                        "Fonte: Infraestruturas de Portugal",
                        style = MaterialTheme.typography.labelSmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                        modifier = Modifier.padding(top = 16.dp),
                    )
                }
            }
        }
    }
}

@Composable
private fun FacilityCell(item: pt.carril.app.data.remote.StationFacilities.Item, modifier: Modifier = Modifier) {
    val icon = when (item.kind) {
        pt.carril.app.data.remote.StationFacilities.Kind.TICKETS -> Icons.Outlined.ConfirmationNumber
        pt.carril.app.data.remote.StationFacilities.Kind.ACCESS -> Icons.Outlined.Accessible
        pt.carril.app.data.remote.StationFacilities.Kind.WC -> Icons.Outlined.Wc
        pt.carril.app.data.remote.StationFacilities.Kind.WAITING -> Icons.Outlined.EventSeat
        pt.carril.app.data.remote.StationFacilities.Kind.PARKING -> Icons.Outlined.LocalParking
        pt.carril.app.data.remote.StationFacilities.Kind.LINKS -> Icons.Outlined.DirectionsBus
        pt.carril.app.data.remote.StationFacilities.Kind.SHOPS -> Icons.Outlined.Storefront
        pt.carril.app.data.remote.StationFacilities.Kind.OTHER -> Icons.Outlined.MoreHoriz
    }
    Row(modifier, verticalAlignment = Alignment.Top) {
        Icon(icon, null, Modifier.size(20.dp).padding(top = 1.dp), tint = MaterialTheme.colorScheme.primary)
        Spacer(Modifier.width(10.dp))
        Column {
            Text(item.title, style = MaterialTheme.typography.bodyMedium, fontWeight = FontWeight.SemiBold)
            item.detail?.let { Text(it, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant) }
        }
    }
}


private val PanelBg = Color(0xFF0B0B0C)
private val PanelRow = Color(0xFF17140D)
private val PanelAmber = Color(0xFFFFB238)
private val PanelHead = Color(0xFFF2F2F2)

/** Nome do serviço como nos painéis da IP. */
private fun panelService(c: ServiceCategory): String = when (c) {
    ServiceCategory.ALFA -> "ALFA"
    ServiceCategory.IC -> "IC"
    ServiceCategory.IR -> "IR"
    ServiceCategory.REGIONAL -> "REGIONAL"
    ServiceCategory.URBANO -> "SUBURB"
    ServiceCategory.FERTAGUS -> "FERTAGUS"
    else -> c.label.uppercase()
}

/**
 * Vista de painel: imita os painéis de partidas e chegadas da IP (fundo preto, letras âmbar,
 * maiúsculas). Uma linha por comboio com hora, destino e linha; por baixo o serviço, o número
 * e as observações ("NOVA HORA", "SUPRIMIDO").
 */
@Composable
private fun IpPanel(
    entries: List<BoardItem>,
    departures: Boolean,
    platformOf: (BoardEntry) -> String?,
    onClick: (BoardEntry) -> Unit,
) {
    val mono = androidx.compose.ui.text.font.FontFamily.Monospace
    Column(
        Modifier
            .fillMaxWidth()
            .padding(horizontal = 8.dp, vertical = 8.dp)
            .background(PanelBg, MaterialTheme.shapes.small)
            .padding(vertical = 10.dp),
    ) {
        Row(Modifier.fillMaxWidth().padding(horizontal = 12.dp, vertical = 4.dp)) {
            Text("HORA", Modifier.width(56.dp), color = PanelHead, fontWeight = FontWeight.Bold, style = MaterialTheme.typography.labelMedium)
            Text(if (departures) "DESTINO" else "ORIGEM", Modifier.weight(1f), color = PanelHead, fontWeight = FontWeight.Bold, style = MaterialTheme.typography.labelMedium)
            Text("LINHA", color = PanelHead, fontWeight = FontWeight.Bold, style = MaterialTheme.typography.labelMedium)
        }
        entries.forEach { (e, isDep, _) ->
            val expected = e.expectedTime?.takeIf { it != e.time && !e.suppressed }
            val obs = when {
                e.suppressed -> "SUPRIMIDO"
                expected != null -> "NOVA HORA: $expected"
                e.passed -> if (isDep) "PARTIU" else "CHEGOU"
                else -> null
            }
            Column(
                Modifier
                    .fillMaxWidth()
                    .padding(horizontal = 6.dp, vertical = 2.dp)
                    .background(PanelRow, MaterialTheme.shapes.extraSmall)
                    .clickable { onClick(e) }
                    .padding(horizontal = 6.dp, vertical = 6.dp),
            ) {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Text(e.time, Modifier.width(56.dp), color = PanelAmber, fontFamily = mono, fontWeight = FontWeight.Bold, style = MaterialTheme.typography.titleMedium)
                    Text(
                        (if (isDep) e.destinationName else e.originName).uppercase(),
                        Modifier.weight(1f),
                        color = PanelAmber,
                        fontFamily = mono,
                        fontWeight = FontWeight.Bold,
                        style = MaterialTheme.typography.titleMedium,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                    )
                    Text(platformOf(e) ?: "", color = PanelAmber, fontFamily = mono, fontWeight = FontWeight.Bold, style = MaterialTheme.typography.titleMedium)
                }
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Spacer(Modifier.width(56.dp))
                    Text(
                        "${panelService(e.category)} ${e.trainNumber}",
                        Modifier.weight(1f),
                        color = PanelAmber.copy(alpha = 0.75f),
                        fontFamily = mono,
                        style = MaterialTheme.typography.labelMedium,
                        maxLines = 1,
                    )
                    obs?.let { Text(it, color = PanelAmber, fontFamily = mono, fontWeight = FontWeight.Bold, style = MaterialTheme.typography.labelMedium) }
                }
            }
        }
    }
}
