package pt.carril.app.ui.map

import androidx.activity.compose.BackHandler
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.slideInVertically
import androidx.compose.animation.slideOutVertically
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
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
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.automirrored.filled.KeyboardArrowRight
import androidx.compose.material.icons.outlined.Close
import androidx.compose.material.icons.outlined.MyLocation
import androidx.compose.material.icons.outlined.Layers
import pt.carril.app.data.local.InfraMode
import org.maplibre.android.geometry.LatLng
import androidx.compose.material.icons.outlined.Palette
import androidx.compose.material.icons.outlined.Place
import androidx.compose.material.icons.outlined.Search
import androidx.compose.material.icons.outlined.Speed
import androidx.compose.material.icons.outlined.Train
import androidx.compose.material3.Button
import androidx.compose.material3.FilledTonalButton
import androidx.compose.material3.FilterChip
import androidx.compose.material3.FilterChipDefaults
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.SegmentedButton
import androidx.compose.material3.SegmentedButtonDefaults
import androidx.compose.material3.SingleChoiceSegmentedButtonRow
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextField
import androidx.compose.material3.TextFieldDefaults
import androidx.compose.runtime.Composable
import androidx.compose.material3.TextButton
import androidx.compose.foundation.verticalScroll
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.gestures.draggable
import androidx.compose.ui.layout.onSizeChanged
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clipToBounds
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.lifecycle.ViewModel
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.viewModelScope
import kotlinx.coroutines.Job
import kotlinx.coroutines.async
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.launch
import pt.carril.app.AppContainer
import pt.carril.app.data.model.LiveArrival
import pt.carril.app.data.model.LiveStation
import pt.carril.app.data.model.LiveVehicle
import pt.carril.app.data.model.VehicleStatus
import pt.carril.app.data.repo.Load
import pt.carril.app.data.repo.LiveState
import pt.carril.app.data.repo.RailRepository
import pt.carril.app.data.repo.loadCatching
import pt.carril.app.ui.LocalSettings
import pt.carril.app.ui.LocalAppContainer
import pt.carril.app.ui.appViewModel
import pt.carril.app.ui.components.DelayChip
import pt.carril.app.ui.components.LiveDot
import pt.carril.app.ui.components.Pill
import pt.carril.app.ui.components.ServiceBadge
import pt.carril.app.ui.navigation.AppNav
import pt.carril.app.util.TimeUtils

class MapViewModel(private val c: AppContainer) : ViewModel() {
    val live: StateFlow<LiveState> = c.live.state
    val stations: StateFlow<List<LiveStation>> = c.live.stations
    val railGraph = c.railNetwork.graph

    private val _freight = MutableStateFlow<List<LiveVehicle>>(emptyList())
    /** Mercadorias e serviço com posição estimada pelo horário da IP (B3). */
    val freight: StateFlow<List<LiveVehicle>> = _freight.asStateFlow()

    init {
        c.railNetwork.ensure()
        viewModelScope.launch {
            while (true) {
                runCatching { c.freight.estimate() }.onSuccess { _freight.value = it }
                kotlinx.coroutines.delay(60_000)
            }
        }
    }

    private val _arrivals = MutableStateFlow<Load<List<LiveArrival>>>(Load.Loading)
    val arrivals: StateFlow<Load<List<LiveArrival>>> = _arrivals.asStateFlow()

    private val _occupancy = MutableStateFlow<Int?>(null)
    val occupancy: StateFlow<Int?> = _occupancy.asStateFlow()

    private var arrivalsJob: Job? = null
    private var occupancyJob: Job? = null

    fun stationName(code: String?): String? = c.live.stationName(code)

    private val _lines = MutableStateFlow<Map<Int, String>>(emptyMap())
    /** Linha de cada comboio da estação (GTFS), para mostrar à direita. */
    val lines: StateFlow<Map<Int, String>> = _lines.asStateFlow()

    fun loadArrivals(code: String) {
        arrivalsJob?.cancel()
        _arrivals.value = Load.Loading
        _lines.value = emptyMap()
        arrivalsJob = viewModelScope.launch {
            val services = async { runCatching { c.timetable.stationServices(code, TimeUtils.today()) }.getOrDefault(emptyList()) }
            launch { _lines.value = services.await().mapNotNull { s -> s.line?.let { s.train to shortLine(it) } }.toMap() }
            _arrivals.value = loadCatching {
                val cp = c.rail.liveArrivals(code).filter { !it.suppressed }
                // O comboios.live não traz a Fertagus: vem do horário (GTFS) com o atraso em tempo real (IP).
                cp + fertagusArrivals(services.await()).filter { f -> cp.none { it.trainNumber == f.trainNumber } }
            }
        }
    }

    /** Próximas 3 h da Fertagus nesta estação, no formato do comboios.live. */
    private fun fertagusArrivals(rows: List<pt.carril.app.data.model.StationService>): List<LiveArrival> {
        val now = TimeUtils.now().toLocalDateTime()
        val live = c.live.state.value.vehicles.filter { it.agencyId.equals("FT", true) }.associateBy { it.trainNumber }
        fun hhmm(sec: Int?) = sec?.let { "%02d:%02d".format((it / 3600) % 24, (it % 3600) / 60) }
        return rows.filter { it.category == pt.carril.app.data.model.ServiceCategory.FERTAGUS }.mapNotNull { s ->
            val at = s.at() ?: return@mapNotNull null
            val v = live[s.train]
            val delayMin = ((v?.delaySeconds ?: 0) / 60).coerceAtLeast(0)
            if (at.plusMinutes(delayMin.toLong()).isBefore(now.minusMinutes(1)) || at.isAfter(now.plusHours(3))) return@mapNotNull null
            fun late(sec: Int?) = sec?.takeIf { delayMin > 0 }?.let { hhmm(it + delayMin * 60) }
            LiveArrival(
                trainNumber = s.train,
                service = pt.carril.app.data.model.Entity("FT", "Fertagus"),
                origin = s.originName?.let { pt.carril.app.data.model.Entity(s.originCode.orEmpty(), it) },
                destination = s.destinationName?.let { pt.carril.app.data.model.Entity(s.destinationCode.orEmpty(), it) },
                arrivalTime = if (s.isOrigin) null else hhmm(s.arrSeconds ?: s.depSeconds),
                departureTime = if (s.isDestination) null else hhmm(s.depSeconds ?: s.arrSeconds),
                platform = s.platform,
                delayMinutes = v?.let { delayMin },
                occupancy = null,
                suppressed = false,
                eta = if (s.isOrigin) null else late(s.arrSeconds ?: s.depSeconds),
                etd = if (s.isDestination) null else late(s.depSeconds ?: s.arrSeconds),
            )
        }
    }

    // ---------- Comboio selecionado: horário e percurso pela via ----------
    private val _trainSched = MutableStateFlow<pt.carril.app.data.model.TrainSchedule?>(null)
    val trainSched: StateFlow<pt.carril.app.data.model.TrainSchedule?> = _trainSched.asStateFlow()
    private val _trainPath = MutableStateFlow<pt.carril.app.data.rail.TrainPath?>(null)
    val trainPath: StateFlow<pt.carril.app.data.rail.TrainPath?> = _trainPath.asStateFlow()
    private var trainJob: Job? = null
    private var trainKey: String? = null

    fun loadTrain(v: LiveVehicle?) {
        if (v?.key == trainKey) return
        trainKey = v?.key
        trainJob?.cancel()
        _trainSched.value = null
        _trainPath.value = null
        if (v == null) return
        trainJob = viewModelScope.launch {
            val d = TimeUtils.parseRunDate(v.runDate) ?: TimeUtils.today()
            // O traçado do GTFS pede-se logo, em paralelo com o horário.
            val gt = async { runCatching { c.timetable.trip(v.trainNumber, d) }.getOrNull() }
            var routedStops = -1
            var routeJob: Job? = null
            fun route(s: pt.carril.app.data.model.TrainSchedule) {
                // O percurso tem um troço por paragem: só se refaz se o n.º de paragens mudar.
                if (s.stops.size < 2 || s.stops.size == routedStops) return
                routedStops = s.stops.size
                routeJob?.cancel()
                routeJob = launch {
                    runCatching {
                        pt.carril.app.ui.train.buildTrainPath(c, s, c.railNetwork.graph.value, c.live.stations.value, gt.await())
                    }.getOrNull()?.let { _trainPath.value = it }
                }
            }
            c.rail.cachedTrain(v.trainNumber, d)?.let { _trainSched.value = it; route(it) }
            // Paragens do GTFS logo (sem esperar pela IP), depois o horário completo.
            val full = runCatching {
                c.rail.train(v.trainNumber, d) { partial -> if (_trainSched.value == null) { _trainSched.value = partial; route(partial) } }
            }.getOrNull() ?: return@launch
            _trainSched.value = full
            route(full)
        }
    }

    fun loadOccupancy(v: LiveVehicle) {
        occupancyJob?.cancel()
        _occupancy.value = null
        if (v.agencyId != "CP") return
        occupancyJob = viewModelScope.launch { _occupancy.value = c.rail.tripOccupancy(v.trainNumber) }
    }

    fun refresh() = c.live.refresh()
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
fun LiveMapScreen(
    nav: AppNav,
    initialTrain: Int?,
    active: Boolean = true,
    onTrainHandled: () -> Unit = {},
    /** Ponto a mostrar (ex.: estação técnica encontrada na pesquisa de estações). */
    focus: LatLng? = null,
) {
    val vm = appViewModel { MapViewModel(it) }
    val liveState by vm.live.collectAsStateWithLifecycle()
    val freight by vm.freight.collectAsStateWithLifecycle()
    // Tempo real + mercadorias/serviço estimados, como um só conjunto de comboios no mapa.
    val live = remember(liveState, freight) {
        val known = liveState.vehicles.mapTo(HashSet()) { it.trainNumber }
        liveState.copy(vehicles = liveState.vehicles + freight.filter { it.trainNumber !in known })
    }
    val stations by vm.stations.collectAsStateWithLifecycle()
    val arrivals by vm.arrivals.collectAsStateWithLifecycle()
    val occupancy by vm.occupancy.collectAsStateWithLifecycle()
    val stationLines by vm.lines.collectAsStateWithLifecycle()
    val trainSched by vm.trainSched.collectAsStateWithLifecycle()
    val trainPath by vm.trainPath.collectAsStateWithLifecycle()
    // Estação escolhida: o mapa mantém-na ao centro enquanto a vinheta cresce (até o utilizador mexer no mapa).
    var focusTick by remember { mutableStateOf(0) }
    var keepFocus by remember { mutableStateOf(false) }
    // Partes do mapa tapadas pela pesquisa (em cima) e pela vinheta (em baixo).
    var coveredTop by remember { mutableStateOf(0) }
    var coveredBottom by remember { mutableStateOf(0) }
    val railGraph by vm.railGraph.collectAsStateWithLifecycle()
    val settings = LocalSettings.current
    val container = LocalAppContainer.current
    val notifyController = pt.carril.app.ui.follow.rememberFollowController()

    var selectedKey by rememberSaveable { mutableStateOf<String?>(null) }
    var selectedStationCode by rememberSaveable { mutableStateOf<String?>(null) }
    var follow by rememberSaveable { mutableStateOf(false) }
    var colorMode by rememberSaveable { mutableStateOf(MarkerColorMode.SERVICE) }
    var filter by rememberSaveable { mutableStateOf<String?>(null) } // nome da ServiceCategory
    // Âmbito (B1): todos, só os comboios que sigo, ou só os da minha viagem. Muda só quando escolhido.
    var scope by rememberSaveable { mutableStateOf(MapScope.ALL) }
    val followed by pt.carril.app.follow.FollowState.targets.collectAsStateWithLifecycle()
    val myTrip by pt.carril.app.follow.MyTripState.live.collectAsStateWithLifecycle()
    val followedTrains = remember(followed) {
        followed.flatMap { t -> t.journey?.legs?.map { it.train } ?: listOf(t.trainNumber) }.toSet()
    }
    val tripTrains = remember(myTrip?.trip) { myTrip?.trip?.legs?.map { it.train }?.toSet().orEmpty() }
    var searching by rememberSaveable { mutableStateOf(false) }
    var pendingTrain by rememberSaveable { mutableStateOf<Int?>(null) }
    LaunchedEffect(initialTrain) {
        if (initialTrain != null) {
            pendingTrain = initialTrain
            onTrainHandled()
        }
    }
    var notFound by remember { mutableStateOf<Int?>(null) }
    // Ponto onde centrar o mapa: vem de fora (pesquisa de estações) ou de tocar numa estação.
    var camFocus by remember { mutableStateOf<LatLng?>(null) }
    LaunchedEffect(focus) { if (focus != null) camFocus = focus }
    var recenterTick by remember { mutableStateOf(0) }

    val visible = remember(live.vehicles, filter, scope, followedTrains, tripTrains) {
        live.vehicles.filter { v ->
            (filter == null || mapFilterOf(v).key == filter) && when (scope) {
                MapScope.ALL -> true
                MapScope.FOLLOWED -> v.trainNumber in followedTrains
                MapScope.MY_TRIP -> v.trainNumber in tripTrains
            }
        }
    }
    val selected = live.vehicles.firstOrNull { it.key == selectedKey }
    val selectedStation = stations.firstOrNull { it.code == selectedStationCode }

    // Comboio selecionado: horário e percurso (feito esbatido, por fazer forte) com as paragens.
    LaunchedEffect(selected?.key) { vm.loadTrain(selected) }
    val progress = remember(trainSched, selected) { pt.carril.app.data.model.progressOf(trainSched, selected) }
    val split = remember(trainPath, progress, selected?.latitude, selected?.longitude) {
        if (selected != null) pt.carril.app.ui.train.splitRoute(trainPath, progress, selected) else null
    }
    val mapStops = remember(trainPath, trainSched, progress) {
        val segs = trainPath?.segments.orEmpty()
        val stops = trainSched?.stops.orEmpty()
        if (segs.isEmpty() || stops.size < 2) emptyList() else {
            val passedUpTo = progress.currentIndex?.minus(1) ?: progress.lastIndex ?: -1
            stops.indices.mapNotNull { i ->
                val p = (if (i < segs.size) segs[i].firstOrNull() else segs.last().lastOrNull()) ?: return@mapNotNull null
                MapStop(stops[i].name, LatLng(p.lat, p.lon), main = i == 0 || i == stops.lastIndex || i == progress.nextIndex, passed = i <= passedUpTo)
            }
        }
    }

    // Abrir já focado num comboio (vindo do detalhe "Acompanhar no mapa").
    LaunchedEffect(pendingTrain, live.vehicles, live.loading) {
        val n = pendingTrain ?: return@LaunchedEffect
        if (live.loading && live.vehicles.isEmpty()) return@LaunchedEffect
        val v = live.vehicles.firstOrNull { it.trainNumber == n && it.hasPosition }
        if (v != null) {
            selectedKey = v.key
            selectedStationCode = null
            follow = true
            vm.loadOccupancy(v)
        } else {
            notFound = n
        }
        pendingTrain = null
    }

    BackHandler(enabled = active && (searching || selectedKey != null || selectedStationCode != null)) {
        when {
            searching -> searching = false
            selectedKey != null -> { selectedKey = null; follow = false }
            else -> selectedStationCode = null
        }
    }

    fun selectVehicle(v: LiveVehicle) {
        selectedKey = v.key
        selectedStationCode = null
        follow = true
        vm.loadOccupancy(v)
    }

    fun selectStation(s: LiveStation) {
        selectedStationCode = s.code
        selectedKey = null
        follow = false
        // Centrar na estação, como acontece ao escolher um comboio (também se for a mesma de antes).
        if (s.latitude != null && s.longitude != null) { camFocus = LatLng(s.latitude, s.longitude); focusTick++; keepFocus = true }
        vm.loadArrivals(s.code)
    }

    Box(Modifier.fillMaxSize()) {
        TrainMap(
            vehicles = visible,
            stations = stations,
            modifier = Modifier.fillMaxSize(),
            selectedKey = selectedKey,
            follow = follow,
            colorMode = colorMode,
            showLabels = settings.showTrainLabels,
            recenterTick = recenterTick,
            showRailLines = settings.showRailLines,
            smoothMovement = settings.smoothMarkers,
            railLines = railGraph?.lines,
            railMaxspeed = railGraph?.lineMaxspeed,
            railTracks = railGraph?.lineTracks,
            infraMode = settings.infraMode,
            focus = camFocus,
            focusTick = focusTick,
            keepFocus = keepFocus && selectedStation != null,
            routeDone = split?.done.orEmpty(),
            routeAhead = split?.ahead.orEmpty(),
            routeEmphasis = true,
            stops = mapStops,
            coveredTopPx = coveredTop,
            coveredBottomPx = coveredBottom,
            onVehicleClick = { selectVehicle(it) },
            onStationClick = { selectStation(it) },
            onMapClick = {
                selectedKey = null
                selectedStationCode = null
                follow = false
            },
            onUserMovedCamera = { follow = false; keepFocus = false },
        )

        // Barra superior: pesquisa + filtros
        Column(
            Modifier
                .fillMaxWidth()
                .onSizeChanged { coveredTop = it.height }
                .statusBarsPadding()
                .padding(top = 8.dp)
        ) {
            Surface(
                modifier = Modifier
                    .padding(horizontal = 16.dp)
                    .fillMaxWidth()
                    .heightIn(min = 52.dp)
                    .clickable { searching = true },
                shape = RoundedCornerShape(26.dp),
                color = MaterialTheme.colorScheme.surfaceContainerLowest,
                border = BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant),
            ) {
                Row(Modifier.padding(horizontal = 16.dp, vertical = 14.dp), verticalAlignment = Alignment.CenterVertically) {
                    Icon(Icons.Outlined.Search, null, tint = MaterialTheme.colorScheme.onSurfaceVariant)
                    Spacer(Modifier.width(12.dp))
                    Text(
                        "Comboio, origem, destino ou estação",
                        Modifier.weight(1f),
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                    )
                    if (live.loading) {
                        Text("…", color = MaterialTheme.colorScheme.onSurfaceVariant)
                    } else {
                        LiveDot(color = if (live.error == null) pt.carril.app.ui.theme.OnTime else pt.carril.app.ui.theme.BigDelay)
                    }
                }
            }
            Spacer(Modifier.height(8.dp))
            val categories = remember(live.vehicles) {
                live.vehicles.filter { it.hasPosition && it.status.isRunning }.map { mapFilterOf(it) }.distinct().sortedBy { it.order }
            }
            LazyRow(contentPadding = PaddingValues(horizontal = 16.dp), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                item {
                    MapChip("Todos", selected = filter == null && scope == MapScope.ALL) { filter = null; scope = MapScope.ALL }
                }
                if (followedTrains.isNotEmpty()) item {
                    MapChip("Os que sigo", selected = scope == MapScope.FOLLOWED) {
                        scope = if (scope == MapScope.FOLLOWED) MapScope.ALL else MapScope.FOLLOWED
                    }
                }
                if (tripTrains.isNotEmpty()) item {
                    MapChip("A minha viagem", selected = scope == MapScope.MY_TRIP) {
                        scope = if (scope == MapScope.MY_TRIP) MapScope.ALL else MapScope.MY_TRIP
                    }
                }
                items(categories, key = { it.key }) { cat ->
                    MapChip(cat.label, selected = filter == cat.key, dot = cat.color) {
                        filter = if (filter == cat.key) null else cat.key
                    }
                }
            }
        }

        // Botões flutuantes à direita
        Column(
            Modifier
                .align(Alignment.CenterEnd)
                .padding(end = 12.dp),
            verticalArrangement = Arrangement.spacedBy(10.dp),
        ) {
            MapRoundButton(
                icon = Icons.Outlined.Palette,
                description = "Cor dos marcadores: ${colorMode.label}",
            ) { colorMode = if (colorMode == MarkerColorMode.SERVICE) MarkerColorMode.DELAY else MarkerColorMode.SERVICE }
            if (railGraph != null && settings.showRailLines) {
                MapRoundButton(
                    icon = Icons.Outlined.Layers,
                    description = "Infraestrutura: ${settings.infraMode.label}",
                ) {
                    val modes = InfraMode.entries
                    container.settings.setInfraMode(modes[(modes.indexOf(settings.infraMode) + 1) % modes.size])
                }
            }
            MapRoundButton(icon = Icons.Outlined.MyLocation, description = "Ver Portugal inteiro") {
                follow = false
                recenterTick++
            }
        }

        // Cartão inferior
        Column(Modifier.align(Alignment.BottomCenter).fillMaxWidth().onSizeChanged { coveredBottom = it.height }.padding(12.dp)) {
            if (colorMode == MarkerColorMode.DELAY && selected == null && selectedStation == null) {
                DelayLegend()
                Spacer(Modifier.height(8.dp))
            }
            if (settings.infraMode != InfraMode.LINES && railGraph != null && selected == null && selectedStation == null) {
                InfraLegend(settings.infraMode)
                Spacer(Modifier.height(8.dp))
            }
            notFound?.let { n ->
                Surface(shape = MaterialTheme.shapes.medium, color = MaterialTheme.colorScheme.inverseSurface, contentColor = MaterialTheme.colorScheme.inverseOnSurface) {
                    Row(Modifier.padding(start = 16.dp, end = 4.dp, top = 4.dp, bottom = 4.dp), verticalAlignment = Alignment.CenterVertically) {
                        Text("O comboio $n não está em circulação neste momento.", Modifier.weight(1f), style = MaterialTheme.typography.bodyMedium)
                        IconButton(onClick = { notFound = null }) { Icon(Icons.Outlined.Close, "Fechar") }
                    }
                }
                Spacer(Modifier.height(8.dp))
            }
            AnimatedVisibility(
                visible = selected != null,
                enter = slideInVertically { it } + fadeIn(),
                exit = slideOutVertically { it } + fadeOut(),
            ) {
                selected?.let { v ->
                    VehicleCard(
                        v = v,
                        stationName = vm::stationName,
                        schedule = trainSched,
                        progress = progress,
                        occupancy = occupancy,
                        following = follow,
                        onToggleFollow = { follow = !follow },
                        onDetails = { nav.train(v.trainNumber, v.runDate) },
                        onUnit = { nav.unit(it) },
                        onClose = { selectedKey = null; follow = false },
                        notify = notifyController,
                    )
                }
            }
            AnimatedVisibility(
                visible = selectedStation != null,
                enter = slideInVertically { it } + fadeIn(),
                exit = slideOutVertically { it } + fadeOut(),
            ) {
                selectedStation?.let { s ->
                    StationCard(
                        station = s,
                        arrivals = arrivals,
                        lines = stationLines,
                        runningTrains = remember(live.vehicles) { live.vehicles.filter { it.hasPosition && it.status.isRunning }.mapTo(HashSet()) { it.trainNumber } },
                        onOpenBoard = { nav.station(s.code) },
                        onTrain = { n -> nav.train(n) },
                        // Comboio já em andamento: fecha a estação e abre a vinheta do comboio, centrado.
                        onShowTrain = { n -> live.vehicles.firstOrNull { it.trainNumber == n && it.hasPosition }?.let { selectVehicle(it) } },
                        onClose = { selectedStationCode = null },
                    )
                }
            }
            if (selected == null && selectedStation == null) {
                val running = live.vehicles.count { it.hasPosition && it.status.isRunning }
                Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.Center) {
                    Pill(
                        when {
                            live.error != null && live.vehicles.isEmpty() -> live.error ?: ""
                            live.updatedAt == null -> "A obter posições…"
                            else -> "$running comboios em circulação · ${TimeUtils.relative(live.updatedAt!!)}"
                        },
                        icon = Icons.Outlined.Train,
                        onClick = { vm.refresh() },
                    )
                }
            }
        }

        // Pesquisa em ecrã inteiro
        AnimatedVisibility(visible = searching, enter = fadeIn(), exit = fadeOut()) {
            MapSearch(
                vehicles = live.vehicles,
                stations = stations,
                onClose = { searching = false },
                onVehicle = { v ->
                    searching = false
                    if (v.hasPosition && v.status.isRunning) selectVehicle(v) else nav.train(v.trainNumber, v.runDate)
                },
                onStation = { s ->
                    searching = false
                    selectStation(s)
                },
            )
        }
    }
}

@Composable
private fun MapChip(label: String, selected: Boolean, dot: Color? = null, onClick: () -> Unit) {
    FilterChip(
        selected = selected,
        onClick = onClick,
        label = { Text(label) },
        leadingIcon = dot?.let { c -> { Surface(Modifier.size(10.dp), shape = CircleShape, color = c) {} } },
        shape = CircleShape,
        colors = FilterChipDefaults.filterChipColors(
            containerColor = MaterialTheme.colorScheme.surfaceContainerLowest,
            selectedContainerColor = MaterialTheme.colorScheme.primaryContainer,
        ),
        border = FilterChipDefaults.filterChipBorder(
            enabled = true,
            selected = selected,
            borderColor = MaterialTheme.colorScheme.outlineVariant,
            selectedBorderColor = MaterialTheme.colorScheme.primaryContainer,
        ),
    )
}

@Composable
private fun MapRoundButton(icon: androidx.compose.ui.graphics.vector.ImageVector, description: String, onClick: () -> Unit) {
    Surface(
        modifier = Modifier.size(48.dp),
        shape = CircleShape,
        color = MaterialTheme.colorScheme.surfaceContainerLowest,
        border = BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant),
        onClick = onClick,
    ) {
        Box(contentAlignment = Alignment.Center) { Icon(icon, contentDescription = description) }
    }
}

@Composable
private fun DelayLegend() {
    Surface(
        shape = MaterialTheme.shapes.small,
        color = MaterialTheme.colorScheme.surfaceContainerLowest,
        border = BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant),
    ) {
        // Regra única de atrasos: a horas, moderado, elevado, severo (minutos de atraso).
        Row(Modifier.padding(horizontal = 12.dp, vertical = 8.dp), horizontalArrangement = Arrangement.spacedBy(10.dp)) {
            LegendItem(pt.carril.app.ui.theme.delayLevelColor(pt.carril.app.ui.theme.DelayLevel.ON_TIME), "0–5 min")
            LegendItem(pt.carril.app.ui.theme.delayLevelColor(pt.carril.app.ui.theme.DelayLevel.MODERATE), "6–15")
            LegendItem(pt.carril.app.ui.theme.delayLevelColor(pt.carril.app.ui.theme.DelayLevel.HIGH), "16–30")
            LegendItem(pt.carril.app.ui.theme.delayLevelColor(pt.carril.app.ui.theme.DelayLevel.SEVERE), "+30")
            LegendItem(pt.carril.app.ui.theme.Cancelled, "s/ dados")
        }
    }
}

@Composable
private fun LegendItem(color: Color, label: String) {
    Row(verticalAlignment = Alignment.CenterVertically) {
        Surface(Modifier.size(10.dp), shape = CircleShape, color = color) {}
        Spacer(Modifier.width(6.dp))
        Text(label, style = MaterialTheme.typography.labelMedium)
    }
}

/** Estado em texto. Sem horário, não se sabe a próxima paragem: mostra a última estação. */
fun statusLine(v: LiveVehicle, stationName: (String?) -> String?, nextStop: String? = null): String =
    pt.carril.app.data.model.liveStatusText(v, stationName, nextStop = nextStop)

/** "Composição longa · 8 carruagens" (Fertagus). */
fun compositionLabel(carriages: Int?): String? = when (carriages) {
    null -> null
    8 -> "Composição longa · 8 carruagens"
    4 -> "Composição curta · 4 carruagens"
    else -> "$carriages carruagens"
}

/** Ocupação com a indicação "prevista" quando não é medida agora. */
fun occupancyText(level: Int?, planned: Boolean): Pair<String, Color>? =
    occupancyLabel(level)?.let { (l, c) -> (if (planned) "$l prevista" else l) to c }

fun occupancyLabel(level: Int?): Pair<String, Color>? = when (level) {
    1 -> "Ocupação baixa" to pt.carril.app.ui.theme.OnTime
    2 -> "Ocupação média" to pt.carril.app.ui.theme.SmallDelay
    3 -> "Ocupação alta" to pt.carril.app.ui.theme.BigDelay
    else -> null
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun VehicleCard(
    v: LiveVehicle,
    stationName: (String?) -> String?,
    schedule: pt.carril.app.data.model.TrainSchedule?,
    progress: pt.carril.app.data.model.TrainProgress,
    occupancy: Int?,
    following: Boolean,
    onToggleFollow: () -> Unit,
    onDetails: () -> Unit,
    onUnit: (String) -> Unit,
    onClose: () -> Unit,
    notify: pt.carril.app.ui.follow.FollowController,
) {
    val container = pt.carril.app.ui.LocalAppContainer.current
    // O mapa não carrega o horário: a próxima paragem vem do GTFS (CP) ou dos nós da Fertagus (IP).
    val nextStop by androidx.compose.runtime.produceState<String?>(null, v.key, v.lastStation) {
        value = runCatching { container.live.nextStopName(v) }.getOrNull()
    }
    Surface(
        modifier = Modifier.fillMaxWidth(),
        shape = MaterialTheme.shapes.large,
        color = MaterialTheme.colorScheme.surfaceContainerLowest,
        border = BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant),
    ) {
        val sheet = rememberSheetExtra(v.key, 320.dp)
        Column(Modifier.padding(start = 16.dp, end = 16.dp, bottom = 16.dp)) {
            SheetHandle(sheet)
            Row(Modifier.sheetDrag(sheet), verticalAlignment = Alignment.CenterVertically) {
                ServiceBadge(v.category, large = true)
                Spacer(Modifier.width(10.dp))
                Column(Modifier.weight(1f)) {
                    Text("${v.service?.name ?: v.category.label} ${v.trainNumber}", style = MaterialTheme.typography.titleMedium)
                    Text(
                        "${v.origin?.name ?: "—"} → ${v.destination?.name ?: "—"}",
                        style = MaterialTheme.typography.bodyMedium,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                    )
                    if (v.positionEstimated) {
                        Text(
                            if (v.agencyId == "IP") "Posição estimada pelo horário da IP" else "Posição estimada pelo horário (sem GPS neste momento)",
                            style = MaterialTheme.typography.labelSmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                        )
                    }
                }
                IconButton(onClick = onClose) { Icon(Icons.Outlined.Close, "Fechar") }
            }
            Spacer(Modifier.height(10.dp))
            FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                DelayChip(v.delaySeconds)
                Pill(statusLine(v, stationName, nextStop))
                v.speedKmh?.let { Pill("${it.toInt()} km/h", icon = Icons.Outlined.Speed) }
                occupancyText(occupancy ?: v.occupancy, v.occupancyPlanned && occupancy == null)?.let { (label, color) -> Pill(label, color = color) }
                compositionLabel(v.carriages)?.let { Pill(it) }
            }
            if (v.units.isNotEmpty()) {
                Spacer(Modifier.height(10.dp))
                Text("Material circulante", style = MaterialTheme.typography.labelMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
                Spacer(Modifier.height(4.dp))
                pt.carril.app.ui.components.TrainComposition(
                    units = v.units,
                    agencyId = v.agencyId,
                    accent = v.category.color,
                    routeHint = "${v.origin?.name.orEmpty()} ${v.destination?.name.orEmpty()}",
                    onUnitClick = onUnit,
                )
            }
            Spacer(Modifier.height(14.dp))
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalAlignment = Alignment.CenterVertically) {
                FilledTonalButton(onClick = onToggleFollow, modifier = Modifier.weight(1f), contentPadding = PaddingValues(horizontal = 12.dp)) {
                    Icon(Icons.Outlined.MyLocation, null, Modifier.size(18.dp))
                    Spacer(Modifier.width(6.dp))
                    Text(if (following) "A seguir" else "Seguir", maxLines = 1)
                }
                Button(onClick = onDetails, modifier = Modifier.weight(1f), contentPadding = PaddingValues(horizontal = 12.dp)) { Text("Detalhes", maxLines = 1) }
                pt.carril.app.ui.follow.FollowIconButton(notify, v.trainNumber, v.runDate ?: TimeUtils.today().toString())
            }
            // Horário: a altura acompanha o dedo.
            val extra = with(androidx.compose.ui.platform.LocalDensity.current) { sheet.px.value.toDp() }
            if (sheet.open) Column(Modifier.fillMaxWidth().height(extra).clipToBounds().padding(top = 14.dp)) {
                Text("Horário", style = MaterialTheme.typography.labelMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
                val stops = schedule?.stops.orEmpty()
                if (stops.isEmpty()) {
                    Text(if (schedule == null) "A carregar…" else "Horário indisponível.", Modifier.padding(vertical = 8.dp), color = MaterialTheme.colorScheme.onSurfaceVariant)
                } else {
                    MapStopList(stops, progress, v.delaySeconds, Modifier.fillMaxWidth().weight(1f))
                }
            }
        }
    }
}

/** Todas as paragens, com a hora prevista (atraso em tempo real) nas que faltam; abre na posição atual. */
@Composable
private fun MapStopList(
    stops: List<pt.carril.app.data.model.TrainStop>,
    progress: pt.carril.app.data.model.TrainProgress,
    delaySeconds: Int?,
    modifier: Modifier = Modifier,
) {
    val anchor = progress.currentIndex ?: progress.nextIndex ?: progress.lastIndex ?: 0
    val list = androidx.compose.foundation.lazy.rememberLazyListState(initialFirstVisibleItemIndex = (anchor - 1).coerceAtLeast(0))
    val passedUpTo = progress.currentIndex?.minus(1) ?: progress.lastIndex ?: -1
    val delayMin = ((delaySeconds ?: 0) / 60).coerceAtLeast(0)
    LazyColumn(modifier, state = list) {
        items(stops.size) { i ->
            val st = stops[i]
            val passed = i <= passedUpTo
            val here = i == progress.currentIndex || (progress.currentIndex == null && i == progress.nextIndex)
            val fade = if (passed) 0.5f else 1f
            val sched = st.scheduled?.take(5)
            // Hora prevista: a da IP, ou a do horário mais o atraso atual (paragens que faltam).
            val expected = (st.expected ?: if (!passed && delayMin > 0) sched?.let { TimeUtils.plusMinutes(it, delayMin) } else null)
                ?.takeIf { it != sched }
            Row(Modifier.fillMaxWidth().padding(vertical = 5.dp), verticalAlignment = Alignment.CenterVertically) {
                Text(
                    sched ?: "--:--",
                    Modifier.width(52.dp),
                    style = MaterialTheme.typography.bodyMedium,
                    color = MaterialTheme.colorScheme.onSurface.copy(alpha = fade),
                )
                Box(
                    Modifier.size(8.dp).background(
                        if (here) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.outline.copy(alpha = fade),
                        CircleShape,
                    )
                )
                Spacer(Modifier.width(10.dp))
                Text(
                    st.name,
                    Modifier.weight(1f),
                    style = MaterialTheme.typography.bodyMedium,
                    fontWeight = if (here) FontWeight.SemiBold else FontWeight.Normal,
                    color = if (st.suppressed) MaterialTheme.colorScheme.error else MaterialTheme.colorScheme.onSurface.copy(alpha = fade),
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                )
                if (st.suppressed) Text("suprimida", style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.error)
                else expected?.let {
                    Text(
                        it,
                        style = MaterialTheme.typography.labelMedium,
                        fontWeight = FontWeight.SemiBold,
                        color = pt.carril.app.ui.theme.delayTint((delaySeconds ?: 0).coerceAtLeast(60)) ?: pt.carril.app.ui.theme.DelayModerate,
                    )
                }
            }
        }
    }
}

/** Parte de baixo da vinheta (0 = encolhida, [maxPx] = aberta), que acompanha o dedo. */
@androidx.compose.runtime.Stable
private class SheetExtra(val maxPx: Float) {
    val px = androidx.compose.animation.core.Animatable(0f)
    val open: Boolean get() = px.value > 1f
    suspend fun settle(velocity: Float) {
        val target = when {
            velocity < -600f -> maxPx
            velocity > 600f -> 0f
            px.value > maxPx / 2 -> maxPx
            else -> 0f
        }
        px.animateTo(target, androidx.compose.animation.core.spring(stiffness = androidx.compose.animation.core.Spring.StiffnessMediumLow), initialVelocity = -velocity)
    }
}

@Composable
private fun rememberSheetExtra(key: Any?, max: androidx.compose.ui.unit.Dp): SheetExtra {
    val maxPx = with(androidx.compose.ui.platform.LocalDensity.current) { max.toPx() }
    return remember(key, maxPx) { SheetExtra(maxPx) }
}

/** Pega para deslizar a vinheta; tocar abre ou fecha. */
@Composable
private fun SheetHandle(sheet: SheetExtra) {
    val scope = rememberCoroutineScope()
    Box(
        Modifier
            .fillMaxWidth()
            .sheetDrag(sheet)
            .clickable(onClickLabel = if (sheet.open) "Encolher" else "Ver mais") {
                scope.launch { sheet.px.animateTo(if (sheet.open) 0f else sheet.maxPx) }
            }
            .padding(top = 8.dp, bottom = 6.dp),
        contentAlignment = Alignment.Center,
    ) {
        Box(Modifier.size(width = 32.dp, height = 4.dp).background(MaterialTheme.colorScheme.outlineVariant, RoundedCornerShape(2.dp)))
    }
}

/** A vinheta segue o dedo; ao largar fica aberta ou fechada (conforme a velocidade e a posição). */
@Composable
private fun Modifier.sheetDrag(sheet: SheetExtra): Modifier {
    val scope = rememberCoroutineScope()
    return this.draggable(
        orientation = androidx.compose.foundation.gestures.Orientation.Vertical,
        state = androidx.compose.foundation.gestures.rememberDraggableState { delta ->
            scope.launch { sheet.px.snapTo((sheet.px.value - delta).coerceIn(0f, sheet.maxPx)) }
        },
        onDragStopped = { velocity -> sheet.settle(velocity) },
    )
}

/** Formato de frota igual ao comboios.live (ex.: 592xxx -> 592-xxx; Fertagus -> UQE). */
fun formatUnit(unit: String, agencyId: String = "CP"): String = when {
    unit.length == 6 && unit.startsWith("592") -> "${unit.take(3)}-${unit.drop(3)}"
    agencyId == "FT" && !unit.startsWith("UQE") -> "UQE $unit"
    else -> unit
}

@OptIn(androidx.compose.material3.ExperimentalMaterial3Api::class)
@Composable
private fun StationCard(
    station: LiveStation,
    arrivals: Load<List<LiveArrival>>,
    lines: Map<Int, String>,
    runningTrains: Set<Int>,
    onOpenBoard: () -> Unit,
    onTrain: (Int) -> Unit,
    onShowTrain: (Int) -> Unit,
    onClose: () -> Unit,
) {
    // 0 = Partidas, 1 = Chegadas
    var tab by rememberSaveable(station.code) { mutableStateOf(0) }
    Surface(
        modifier = Modifier.fillMaxWidth(),
        shape = MaterialTheme.shapes.large,
        color = MaterialTheme.colorScheme.surfaceContainerLowest,
        border = BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant),
    ) {
        val sheet = rememberSheetExtra(station.code, 240.dp)
        Column(Modifier.padding(bottom = 4.dp)) {
            SheetHandle(sheet)
            Row(Modifier.sheetDrag(sheet).padding(start = 16.dp, end = 4.dp), verticalAlignment = Alignment.CenterVertically) {
                // Tocar no nome abre as partidas e chegadas da estação.
                Row(
                    Modifier.weight(1f).clickable(onClickLabel = "Abrir partidas e chegadas", onClick = onOpenBoard).padding(vertical = 8.dp),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    Icon(Icons.Outlined.Place, null, tint = MaterialTheme.colorScheme.primary)
                    Spacer(Modifier.width(10.dp))
                    Text(station.name, Modifier.weight(1f, fill = false), style = MaterialTheme.typography.titleMedium, color = MaterialTheme.colorScheme.primary)
                    Icon(Icons.AutoMirrored.Filled.KeyboardArrowRight, null, tint = MaterialTheme.colorScheme.primary)
                }
                IconButton(onClick = onClose) { Icon(Icons.Outlined.Close, "Fechar") }
            }
            SingleChoiceSegmentedButtonRow(Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 6.dp)) {
                listOf("Partidas", "Chegadas").forEachIndexed { i, label ->
                    SegmentedButton(
                        selected = tab == i,
                        onClick = { tab = i },
                        shape = SegmentedButtonDefaults.itemShape(i, 2),
                        label = { Text(label, maxLines = 1) },
                    )
                }
            }
            when (arrivals) {
                is Load.Loading -> Text("A carregar…", Modifier.padding(16.dp), color = MaterialTheme.colorScheme.onSurfaceVariant)
                is Load.Error -> Text(arrivals.message, Modifier.padding(16.dp), color = MaterialTheme.colorScheme.onSurfaceVariant)
                is Load.Ok -> {
                    val list = remember(arrivals.value, tab) {
                        arrivals.value
                            .filter { if (tab == 0) it.departureTime != null else it.arrivalTime != null }
                            .sortedBy { (if (tab == 0) it.departureTime else it.arrivalTime).orEmpty() }
                    }
                    if (list.isEmpty()) {
                        Text(if (tab == 0) "Sem partidas nas próximas horas." else "Sem chegadas nas próximas horas.", Modifier.padding(16.dp), color = MaterialTheme.colorScheme.onSurfaceVariant)
                    }
                    // Encolhida: cerca de 4 comboios; ao deslizar para cima a lista cresce com o dedo.
                    val extra = with(androidx.compose.ui.platform.LocalDensity.current) { sheet.px.value.toDp() }
                    LazyColumn(Modifier.heightIn(max = 240.dp + extra)) {
                        items(list) { a ->
                            ArrivalRow(
                                a,
                                onClick = { onTrain(a.trainNumber) },
                                arrivals = tab == 1,
                                line = lines[a.trainNumber],
                                onShowOnMap = if (a.trainNumber in runningTrains) ({ onShowTrain(a.trainNumber) }) else null,
                            )
                        }
                    }
                }
            }
        }
    }
}

@Composable
fun ArrivalRow(
    a: LiveArrival,
    onClick: () -> Unit,
    /** Lista de chegadas: hora de chegada e origem em vez de partida e destino. */
    arrivals: Boolean = false,
    /** Linha (ex.: "L. Norte"), alinhada à direita. */
    line: String? = null,
    /** Comboio em andamento: mostra-o no mapa. */
    onShowOnMap: (() -> Unit)? = null,
) {
    val time = if (arrivals) a.arrivalTime ?: a.departureTime else a.departureTime ?: a.arrivalTime
    val live = a.etd ?: a.eta
    val mins = TimeUtils.minutesUntil(live ?: time)?.let { m -> if (live == null && a.delayMinutes != null) m + a.delayMinutes else m }
    Row(
        Modifier
            .fillMaxWidth()
            .clickable(onClick = onClick)
            .padding(horizontal = 16.dp, vertical = 10.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Column(Modifier.width(56.dp)) {
            Text(time ?: "--:--", style = MaterialTheme.typography.titleMedium)
            if (live != null && live != time) {
                Text(live, style = MaterialTheme.typography.labelMedium, color = pt.carril.app.ui.theme.delayTint((a.delayMinutes ?: 0) * 60) ?: MaterialTheme.colorScheme.onSurface, fontWeight = FontWeight.SemiBold)
            }
        }
        ServiceBadge(a.category)
        Spacer(Modifier.width(10.dp))
        Column(Modifier.weight(1f)) {
            Text((if (arrivals) a.origin else a.destination)?.name ?: "—", style = MaterialTheme.typography.bodyLarge, maxLines = 1, overflow = TextOverflow.Ellipsis)
            Text(
                listOfNotNull("${a.trainNumber}", a.platform?.let { "Linha $it" }).joinToString(" · "),
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
        }
        Column(horizontalAlignment = Alignment.End) {
            if (mins != null && mins in 0..120) {
                Text(if (mins == 0) "agora" else "$mins min", style = MaterialTheme.typography.labelLarge, color = MaterialTheme.colorScheme.primary)
            }
            line?.let { Text(it, style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.onSurfaceVariant, maxLines = 1) }
        }
        if (onShowOnMap != null) {
            IconButton(onClick = onShowOnMap, modifier = Modifier.size(36.dp)) {
                Icon(Icons.Outlined.MyLocation, "Ver o comboio ${a.trainNumber} no mapa", Modifier.size(18.dp), tint = MaterialTheme.colorScheme.primary)
            }
        }
    }
}

@Composable
private fun MapSearch(
    vehicles: List<LiveVehicle>,
    stations: List<LiveStation>,
    onClose: () -> Unit,
    onVehicle: (LiveVehicle) -> Unit,
    onStation: (LiveStation) -> Unit,
) {
    var query by rememberSaveable { mutableStateOf("") }
    val focus = remember { FocusRequester() }
    LaunchedEffect(Unit) { runCatching { focus.requestFocus() } }

    val q = RailRepository.normalize(query)
    val vehicleResults = remember(q, vehicles) {
        if (q.isEmpty()) vehicles.filter { it.status.isRunning && it.hasPosition }.sortedBy { it.trainNumber }.take(30)
        else vehicles.filter { v ->
            v.trainNumber.toString().startsWith(q) ||
                RailRepository.normalize(v.origin?.name.orEmpty()).contains(q) ||
                RailRepository.normalize(v.destination?.name.orEmpty()).contains(q) ||
                v.units.any { it.contains(q) }
        }.sortedWith(compareBy({ !it.status.isRunning }, { it.trainNumber })).take(40)
    }
    val stationResults = remember(q, stations) {
        if (q.length < 2) emptyList() else stations.filter { RailRepository.normalize(it.name).contains(q) }.take(15)
    }

    Surface(Modifier.fillMaxSize(), color = MaterialTheme.colorScheme.background) {
        Column(Modifier.fillMaxSize().statusBarsPadding().imePadding()) {
            Row(Modifier.padding(horizontal = 4.dp, vertical = 4.dp), verticalAlignment = Alignment.CenterVertically) {
                IconButton(onClick = onClose) { Icon(Icons.AutoMirrored.Filled.ArrowBack, "Voltar") }
                TextField(
                    value = query,
                    onValueChange = { query = it },
                    modifier = Modifier.weight(1f).focusRequester(focus),
                    placeholder = { Text("Comboio, origem, destino ou estação") },
                    singleLine = true,
                    colors = TextFieldDefaults.colors(
                        focusedContainerColor = Color.Transparent,
                        unfocusedContainerColor = Color.Transparent,
                        focusedIndicatorColor = Color.Transparent,
                        unfocusedIndicatorColor = Color.Transparent,
                    ),
                )
                if (query.isNotEmpty()) IconButton(onClick = { query = "" }) { Icon(Icons.Outlined.Close, "Limpar") }
            }
            HorizontalDivider(color = MaterialTheme.colorScheme.outlineVariant)
            LazyColumn(Modifier.fillMaxSize()) {
                if (stationResults.isNotEmpty()) {
                    item { SearchHeader("Estações") }
                    items(stationResults, key = { "s-" + it.code }) { s ->
                        pt.carril.app.ui.components.ListRow(
                            title = s.name,
                            leading = { Icon(Icons.Outlined.Place, null, tint = MaterialTheme.colorScheme.onSurfaceVariant) },
                            onClick = { onStation(s) },
                        )
                    }
                }
                item { SearchHeader(if (q.isEmpty()) "Em circulação" else "Comboios") }
                if (vehicleResults.isEmpty()) {
                    item {
                        Text(
                            "Nenhum comboio encontrado.",
                            Modifier.padding(16.dp),
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                        )
                    }
                }
                items(vehicleResults, key = { "v-" + it.key }) { v ->
                    pt.carril.app.ui.components.ListRow(
                        title = "${v.trainNumber} · ${v.destination?.name ?: "—"}",
                        subtitle = "${v.origin?.name ?: "—"} → ${v.destination?.name ?: "—"} · ${v.status.label}",
                        leading = { ServiceBadge(v.category, large = true) },
                        trailing = { DelayChip(v.delaySeconds, cancelled = v.status == VehicleStatus.CANCELLED) },
                        onClick = { onVehicle(v) },
                    )
                }
            }
        }
    }
}

@Composable
private fun SearchHeader(text: String) {
    Text(
        text.uppercase(),
        Modifier.padding(start = 16.dp, top = 16.dp, bottom = 4.dp),
        style = MaterialTheme.typography.labelMedium,
        color = MaterialTheme.colorScheme.primary,
    )
}

/** Legenda dos modos "Velocidade máxima" e "N.º de vias" (dados do OpenStreetMap / OpenRailwayMap). */
@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun InfraLegend(mode: InfraMode) {
    val (colors, labels) = when (mode) {
        InfraMode.SPEED -> SpeedColors to SpeedLabels
        else -> TrackColors to TrackLabels
    }
    Surface(
        shape = MaterialTheme.shapes.medium,
        color = MaterialTheme.colorScheme.surfaceContainerLowest,
        border = BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant),
    ) {
        Column(Modifier.padding(horizontal = 12.dp, vertical = 8.dp)) {
            Text(mode.label, style = MaterialTheme.typography.labelLarge)
            Spacer(Modifier.height(4.dp))
            FlowRow(horizontalArrangement = Arrangement.spacedBy(10.dp), verticalArrangement = Arrangement.spacedBy(4.dp)) {
                labels.forEachIndexed { i, label ->
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        Box(Modifier.width(14.dp).height(4.dp).background(androidx.compose.ui.graphics.Color(colors[i]), RoundedCornerShape(2.dp)))
                        Spacer(Modifier.width(4.dp))
                        Text(label, style = MaterialTheme.typography.labelSmall)
                    }
                }
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Box(Modifier.width(14.dp).height(4.dp).background(MaterialTheme.colorScheme.outline, RoundedCornerShape(2.dp)))
                    Spacer(Modifier.width(4.dp))
                    Text("sem dados", style = MaterialTheme.typography.labelSmall)
                }
            }
            Text("Dados do OpenStreetMap (OpenRailwayMap); podem estar incompletos.", style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
        }
    }
}


/** Filtro do mapa: a categoria do serviço, com os urbanos separados por área (Porto, Coimbra, Lisboa). */
/** Âmbito do mapa (B1). */
private enum class MapScope { ALL, FOLLOWED, MY_TRIP }

private data class MapFilter(val key: String, val label: String, val color: androidx.compose.ui.graphics.Color, val order: Int)

private fun mapFilterOf(v: pt.carril.app.data.model.LiveVehicle): MapFilter {
    val cat = v.category
    if (cat != pt.carril.app.data.model.ServiceCategory.URBANO) return MapFilter(cat.name, cat.label, cat.color, cat.ordinal * 10)
    // Pela numeração da CP (15xxx/35xxx Porto, 168xx/368xx Coimbra, restantes Lisboa): a latitude
    // falhava nos urbanos do Porto que vão até Aveiro, que fica mais a sul do que parece.
    val n = if (v.trainNumber >= 30_000) v.trainNumber - 20_000 else v.trainNumber
    val lat = v.latitude ?: 0.0
    val (key, label, sub) = when {
        n in 15_000..15_999 -> Triple("URBANO_PORTO", "Urbanos Porto", 0)
        n in 16_800..16_899 -> Triple("URBANO_COIMBRA", "Urbanos Coimbra", 1)
        n in 16_000..19_999 -> Triple("URBANO_LISBOA", "Urbanos Lisboa", 2)
        lat >= 40.5 -> Triple("URBANO_PORTO", "Urbanos Porto", 0)
        lat >= 39.75 -> Triple("URBANO_COIMBRA", "Urbanos Coimbra", 1)
        else -> Triple("URBANO_LISBOA", "Urbanos Lisboa", 2)
    }
    return MapFilter(key, label, cat.color, cat.ordinal * 10 + sub)
}

/** "Linha do Norte" -> "L. Norte"; nomes curtos (ex.: "Sintra") ficam iguais. */
internal fun shortLine(name: String): String =
    name.trim().replace(Regex("^Linha d[aoe]s? ", RegexOption.IGNORE_CASE), "L. ").replace(Regex("^Ramal d[aoe]s? ", RegexOption.IGNORE_CASE), "R. ")
