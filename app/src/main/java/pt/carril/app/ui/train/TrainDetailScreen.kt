package pt.carril.app.ui.train

import android.content.Intent
import androidx.compose.animation.core.FastOutSlowInEasing
import androidx.compose.animation.core.RepeatMode
import androidx.compose.animation.core.animateFloat
import androidx.compose.animation.core.infiniteRepeatable
import androidx.compose.animation.core.rememberInfiniteTransition
import androidx.compose.animation.core.tween
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.heightIn
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.draw.alpha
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
import pt.carril.app.data.model.TrainProgress
import androidx.compose.ui.graphics.PathEffect
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.geometry.Offset
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.foundation.Canvas
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Star
import androidx.compose.material.icons.outlined.CalendarMonth
import androidx.compose.material.icons.outlined.DeleteOutline
import androidx.compose.material.icons.outlined.EditNote
import androidx.compose.material.icons.outlined.FastForward
import androidx.compose.material.icons.outlined.SwapHoriz
import androidx.compose.material.icons.outlined.History
import androidx.compose.material.icons.outlined.MyLocation
import androidx.compose.material.icons.outlined.Refresh
import androidx.compose.material.icons.outlined.SearchOff
import androidx.compose.material.icons.outlined.Share
import androidx.compose.material.icons.outlined.CloudOff
import androidx.compose.material.icons.outlined.Train
import androidx.compose.material.icons.outlined.Speed
import androidx.compose.material.icons.outlined.StarBorder
import androidx.compose.material3.Button
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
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
import kotlinx.coroutines.flow.collectLatest
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.withContext
import kotlinx.coroutines.Dispatchers
import pt.carril.app.data.rail.LatLon
import kotlinx.coroutines.flow.map
import pt.carril.app.data.rail.RailGraph
import pt.carril.app.data.rail.CrossingPredictor
import pt.carril.app.data.model.StationDelay
import pt.carril.app.data.model.TrainReliability
import pt.carril.app.data.model.CandidateStop
import pt.carril.app.data.model.GtfsTripDetail
import pt.carril.app.data.rail.TrainPath
import pt.carril.app.data.rail.TrainRouter
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.isActive
import kotlinx.coroutines.async
import kotlinx.coroutines.launch
import org.maplibre.android.geometry.LatLng
import pt.carril.app.AppContainer
import pt.carril.app.data.local.Contribution
import pt.carril.app.data.local.UnitSighting
import pt.carril.app.data.model.FleetCatalog
import pt.carril.app.data.model.FleetUnit
import pt.carril.app.data.model.LiveStation
import pt.carril.app.data.model.LiveVehicle
import pt.carril.app.data.model.ServiceCategory
import pt.carril.app.data.model.TrainSchedule
import pt.carril.app.data.model.TrainStop
import pt.carril.app.data.model.StationIds
import pt.carril.app.data.model.VehicleStatus
import pt.carril.app.data.model.liveStatusText
import pt.carril.app.data.model.progressOf
import pt.carril.app.data.repo.Crossing
import pt.carril.app.data.repo.Load
import pt.carril.app.data.repo.loadCatching
import pt.carril.app.ui.LocalSettings
import pt.carril.app.ui.appViewModel
import pt.carril.app.ui.components.DatePickerSheet
import pt.carril.app.ui.components.DelayChip
import pt.carril.app.ui.components.ErrorState
import pt.carril.app.ui.components.FlatCard
import pt.carril.app.ui.components.FleetComposition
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
import pt.carril.app.ui.navigation.AppNav
import pt.carril.app.ui.navigation.Routes
import pt.carril.app.ui.theme.BigDelay
import pt.carril.app.ui.theme.OnTime
import pt.carril.app.ui.theme.SmallDelay
import pt.carril.app.ui.theme.delayTint
import pt.carril.app.util.TimeUtils
import java.time.LocalDate

data class TrainLocal(
    val contributions: List<Contribution> = emptyList(),
    val history: List<UnitSighting> = emptyList(),
    val favorite: Boolean = false,
)

/** Horas do horário da IP em segundos desde a meia-noite do dia de partida (passa as 24h se for preciso). */
private fun scheduleSeconds(s: TrainSchedule): List<CrossingPredictor.MyStop> {
    var dayOffset = 0
    var prev = -1
    return s.stops.map { st ->
        val t = TimeUtils.parseHHmm(st.scheduled)
        val sec = t?.let {
            var v = it.toSecondOfDay() + dayOffset
            if (prev >= 0 && v < prev - 6 * 3600) { dayOffset += 86_400; v += 86_400 }
            prev = v
            v
        }
        CrossingPredictor.MyStop(st.stationCode, st.name, sec, sec)
    }
}

class TrainDetailViewModel(private val c: AppContainer, val number: Int, initialDate: LocalDate?) : ViewModel() {
    private val _date = MutableStateFlow(initialDate ?: TimeUtils.today())
    val date: StateFlow<LocalDate> = _date.asStateFlow()

    /** Data de circulação do comboio que está (ou estaria) em viagem agora — pode ser ontem. */
    private val _runningDate = MutableStateFlow(TimeUtils.today())
    val runningDate: StateFlow<LocalDate> = _runningDate.asStateFlow()
    /** O utilizador escolheu uma data: não a mudar automaticamente. */
    private var userPickedDate = initialDate != null

    private val _schedule = MutableStateFlow<Load<TrainSchedule?>>(Load.Loading)
    val schedule: StateFlow<Load<TrainSchedule?>> = _schedule.asStateFlow()

    val vehicle: StateFlow<LiveVehicle?> = c.live.vehicle(number)
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), null)
    val liveUpdatedAt = c.live.state
    val stations: StateFlow<Map<Long, LiveStation>> = c.live.stationsByNode
    val allVehicles = c.live.state

    val railGraph = c.railNetwork.graph
    private val _path = MutableStateFlow<TrainPath?>(null)
    /** Percurso pela via (rede OSM) e estações onde passa sem parar. */
    val path: StateFlow<TrainPath?> = _path.asStateFlow()

    private val _crossings = MutableStateFlow<Load<List<Crossing>>?>(null)
    val crossings: StateFlow<Load<List<Crossing>>?> = _crossings.asStateFlow()

    /** Com o Supabase configurado, os cruzamentos são previstos automaticamente (com atrasos). */
    val predictsCrossings: Boolean get() = c.timetable.enabled

    /** Horário GTFS deste comboio (linha prevista em cada paragem, traçado oficial). */
    private val _gtfs = MutableStateFlow<GtfsTripDetail?>(null)
    val gtfs: StateFlow<GtfsTripDetail?> = _gtfs.asStateFlow()

    private val _candidates = MutableStateFlow<Load<List<CandidateStop>>?>(null)
    private var lastCrossKey: List<Int>? = null
    private var lastCrossAt = 0L

    private val _reliability = MutableStateFlow<Pair<TrainReliability?, List<StationDelay>>?>(null)
    /** Fiabilidade nos últimos 30 dias (null = a carregar / sem Supabase). */
    val reliability: StateFlow<Pair<TrainReliability?, List<StationDelay>>?> = _reliability.asStateFlow()
    private val _punctuality = MutableStateFlow<pt.carril.app.data.model.TrainPunctuality?>(null)
    /** Pontualidade nas paragens, últimos 30 dias (cartão como no Radar de Trenes). */
    val punctuality: StateFlow<pt.carril.app.data.model.TrainPunctuality?> = _punctuality.asStateFlow()
    private val _weekdays = MutableStateFlow<List<pt.carril.app.data.model.WeekdayReliability>>(emptyList())
    /** Pontualidade por dia da semana (últimos 90 dias). */
    val weekdays: StateFlow<List<pt.carril.app.data.model.WeekdayReliability>> = _weekdays.asStateFlow()

    fun loadCrossings(schedule: TrainSchedule, fromIndex: Int) {
        if (predictsCrossings) { loadCandidates(force = true); return }
        _crossings.value = Load.Loading
        viewModelScope.launch {
            _crossings.value = loadCatching { c.rail.crossings(schedule, _date.value, fromIndex) }
        }
    }

    private fun loadCandidates(force: Boolean = false) {
        if (!predictsCrossings) return
        if (!force && _candidates.value is Load.Ok) return
        _candidates.value = Load.Loading
        val d = _date.value
        viewModelScope.launch { _candidates.value = loadCatching { c.timetable.crossingCandidates(number, d) } }
    }

    private val _carrilUnit = MutableStateFlow<Pair<LocalDate, pt.carril.app.data.remote.UnitContribution?>?>(null)
    /** Unidade indicada pelo contribuidor da CarrilPT para a data escolhida. */
    val carrilUnit: StateFlow<Pair<LocalDate, pt.carril.app.data.remote.UnitContribution?>?> = _carrilUnit.asStateFlow()
    private val _carrilOcc = MutableStateFlow<List<pt.carril.app.data.remote.CarrilOccurrence>>(emptyList())
    /** Ocorrências da CarrilPT sobre este comboio. */
    val carrilOcc: StateFlow<List<pt.carril.app.data.remote.CarrilOccurrence>> = _carrilOcc.asStateFlow()

    private fun loadContrib(d: LocalDate, force: Boolean = false) {
        viewModelScope.launch {
            runCatching { c.contrib.units(number, d, force) }.onSuccess {
                _carrilUnit.value = d to it
                // Sem unidade guardada: o Supabase vai ver ao trainstatus e guarda para os próximos.
                if (it == null && !d.isAfter(TimeUtils.today())) runCatching { c.contrib.checkTrainStatusUnit(number, d) }
            }
        }
        viewModelScope.launch {
            // Só as ocorrências do dia que está aberto: a de ontem não aparece no comboio de hoje.
            val all = runCatching { c.contrib.occurrences(number) }.getOrDefault(emptyList())
            val saved = all.filter { it.day == d }
            // + as que o trainstatus mostra agora e o arquivo ainda não tem (ex.: o arquivo só recolhe de 10 em 10 min)
            val live = if (d != TimeUtils.today()) emptyList() else runCatching { c.rail.trainStatusHome().occurrences }.getOrDefault(emptyList())
                .filter { o -> o.trainNumber == number && all.none { it.fromTrainStatus && it.text.trim() == o.text.trim() } }
                .mapIndexed { i, o -> pt.carril.app.data.remote.CarrilOccurrence(-1_000_000L - i, null, number, null, o.text, o.author, "trainstatus") }
            _carrilOcc.value = (live + saved).take(10)
        }
        viewModelScope.launch { runCatching { c.contrib.trainUnitHistory(number) }.onSuccess { _publicHistory.value = it } }
    }

    private val _publicHistory = MutableStateFlow<List<pt.carril.app.data.remote.UnitContribution>>(emptyList())
    /** Unidades que fizeram este comboio, guardadas no Supabase (CarrilPT e trainstatus). */
    val publicHistory: StateFlow<List<pt.carril.app.data.remote.UnitContribution>> = _publicHistory.asStateFlow()

    private val _refreshing = MutableStateFlow(false)
    /** Há um pedido em curso (o botão de atualizar roda). */
    val refreshing: StateFlow<Boolean> = _refreshing.asStateFlow()

    private val _contribError = MutableStateFlow<String?>(null)
    /** Falha ao gravar uma contribuição (a alteração mostrada logo é desfeita). */
    val contribError: StateFlow<String?> = _contribError.asStateFlow()
    fun clearContribError() { _contribError.value = null }

    /**
     * Ações do contribuidor mostradas logo (otimistas): o ecrã muda de imediato e o pedido segue
     * em segundo plano; se falhar, volta ao que estava e aparece o erro. Os dados inválidos são
     * recusados antes de mudar o ecrã (a mensagem aparece no próprio diálogo).
     */
    suspend fun saveUnits(models: List<pt.carril.app.data.model.TrainModel?>, units: List<String>) {
        val names = models.map { it?.name }
        pt.carril.app.data.repo.ContribRepository.validateUnits(units, names)
        val d = _date.value
        val s = (_schedule.value as? Load.Ok)?.value as? TrainSchedule
        val dep = s?.departure?.take(5)
        val before = _carrilUnit.value
        _carrilUnit.value = d to pt.carril.app.data.remote.UnitContribution(
            number, d, units, names.firstOrNull(), c.settings.current.contributorName, dep, models = names,
        )
        viewModelScope.launch {
            runCatching { c.contrib.setUnits(number, d, units, names, dep) }
                .onSuccess {
                    // Também no histórico local: aparece logo em Recentes e Por modelo (G2).
                    c.local.replaceSightings(number, d.toString(), UnitSighting.SOURCE_CONTRIBUTION, units.mapIndexed { i, u ->
                        UnitSighting(
                            unit = pt.carril.app.data.local.LocalStore.normalizeUnit(u), trainNumber = number, date = d.toString(),
                            service = s?.category?.label, origin = s?.origin, destination = s?.destination,
                            source = UnitSighting.SOURCE_CONTRIBUTION, dep = dep, model = names.getOrNull(i),
                        )
                    })
                    loadContrib(d, force = true)
                }
                .onFailure { _carrilUnit.value = before; _contribError.value = "Não foi possível guardar a unidade: ${it.message}" }
        }
    }

    /** Oculta o registo do trainstatus deste dia (mal formatado); a importação não o volta a criar (G6). */
    fun hideTrainStatus() {
        val d = _date.value
        val before = _carrilUnit.value to _tsUnit.value
        if (_carrilUnit.value?.second?.fromTrainStatus == true) _carrilUnit.value = d to null
        _tsUnit.value = d to null
        viewModelScope.launch {
            runCatching { c.contrib.hideTrainStatus(number, d) }
                .onSuccess {
                    c.local.replaceSightings(number, d.toString(), UnitSighting.SOURCE_TRAINSTATUS, emptyList())
                    loadContrib(d, force = true)
                }
                .onFailure { _carrilUnit.value = before.first; _tsUnit.value = before.second; _contribError.value = "Não foi possível ocultar o registo: ${it.message}" }
        }
    }

    suspend fun deleteUnits() {
        val d = _date.value
        val before = _carrilUnit.value
        _carrilUnit.value = d to null
        viewModelScope.launch {
            runCatching { c.contrib.deleteUnits(number, d) }
                .onSuccess {
                    c.local.replaceSightings(number, d.toString(), UnitSighting.SOURCE_CONTRIBUTION, emptyList())
                    loadContrib(d, force = true)
                }
                .onFailure { _carrilUnit.value = before; _contribError.value = "Não foi possível apagar a unidade: ${it.message}" }
        }
    }

    suspend fun addOccurrence(text: String, train: Int?, station: String?, pinHours: Int = 0) {
        pt.carril.app.data.repo.ContribRepository.validateOccurrence(text)
        val before = _carrilOcc.value
        if (train == number) {
            val now = java.time.OffsetDateTime.now(TimeUtils.Lisbon).toString()
            _carrilOcc.value = listOf(pt.carril.app.data.remote.CarrilOccurrence(-System.currentTimeMillis(), now, train, station, text.trim(), c.settings.current.contributorName)) + before
        }
        viewModelScope.launch {
            runCatching { c.contrib.addOccurrence(text, train, station, pinHours) }
                .onSuccess { loadContrib(_date.value) }
                .onFailure { _carrilOcc.value = before; _contribError.value = "Não foi possível publicar a ocorrência: ${it.message}" }
        }
    }

    fun deleteOccurrence(id: Long) {
        val before = _carrilOcc.value
        _carrilOcc.value = before.filter { it.id != id }
        viewModelScope.launch {
            runCatching { c.contrib.deleteOccurrence(id) }
                .onSuccess { loadContrib(_date.value) }
                .onFailure { _carrilOcc.value = before; _contribError.value = "Não foi possível apagar a ocorrência: ${it.message}" }
        }
    }

    private val _tsUnit = MutableStateFlow<Pair<LocalDate, String?>?>(null)
    /** Unidade contribuída no TrainStatus para a data escolhida. */
    val tsUnit: StateFlow<Pair<LocalDate, String?>?> = _tsUnit.asStateFlow()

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
        c.railNetwork.ensure()
        viewModelScope.launch {
            combine(_schedule, c.railNetwork.graph, c.live.stations, _gtfs) { sch, g, st, gt -> listOf(sch, g, st, gt) }
                .collectLatest { list ->
                    val schedule = ((list[0] as? Load<*>) as? Load.Ok<*>)?.value as? TrainSchedule
                    val g = list[1] as? RailGraph
                    @Suppress("UNCHECKED_CAST") val st = list[2] as List<LiveStation>
                    val gt = list[3] as? GtfsTripDetail
                    if (schedule == null || schedule.stops.size < 2) { _path.value = null; return@collectLatest }
                    _path.value = try {
                        buildTrainPath(c, schedule, g, st, gt)
                    } catch (e: kotlinx.coroutines.CancellationException) { throw e } catch (e: Throwable) { null }
                }
        }
        // Cruzamentos previstos: recalculados sempre que mudam os atrasos ou a posição.
        viewModelScope.launch {
            combine(_schedule, _path, c.live.state, _candidates, c.railNetwork.graph) { sch, p, live, cand, g ->
                Triple(Triple(sch, p, live), cand, g)
            }.collectLatest { (a, cand, g) ->
                val (sch, p, live) = a
                if (!predictsCrossings) return@collectLatest
                val schedule = (sch as? Load.Ok)?.value ?: return@collectLatest
                val ok: Load.Ok<List<CandidateStop>> = when (cand) {
                    null -> return@collectLatest
                    is Load.Loading -> { _crossings.value = Load.Loading; return@collectLatest }
                    is Load.Error -> { _crossings.value = Load.Error(cand.message); return@collectLatest }
                    is Load.Ok -> cand
                }
                // Com os mesmos dados de base, só recalcula (por causa dos atrasos) no máximo a cada 60 s.
                val key = listOf(System.identityHashCode(schedule), System.identityHashCode(p), System.identityHashCode(ok.value), System.identityHashCode(g))
                val nowMs = System.currentTimeMillis()
                if (key == lastCrossKey && nowMs - lastCrossAt < 60_000) return@collectLatest
                lastCrossKey = key
                lastCrossAt = nowMs
                val isLive = _date.value == _runningDate.value
                val me = live.vehicles.firstOrNull { it.trainNumber == number && it.status != VehicleStatus.COMPLETED }
                    ?.takeIf { isLive && (TimeUtils.parseRunDate(it.runDate)?.let { d -> d == _date.value } ?: true) }
                val myDelay = me?.delaySeconds?.coerceAtLeast(0) ?: 0
                val fromIndex = if (me != null) progressOf(schedule, me).lastIndex ?: 0 else 0
                val others = live.vehicles.filter { it.status.isRunning }.associate { it.trainNumber to (it.delaySeconds ?: 0).coerceAtLeast(0) }
                _crossings.value = Load.Ok(withContext(Dispatchers.Default) {
                    val myStops = scheduleSeconds(schedule)
                    val planned = CrossingPredictor.predict(myStops, p, g, ok.value, { 0 }, { 0 }, false, fromIndex)
                    if (me == null) planned else CrossingPredictor.compare(
                        planned,
                        CrossingPredictor.predict(myStops, p, g, ok.value, { myDelay }, { others[it] ?: 0 }, true, fromIndex),
                    )
                })
            }
        }
        viewModelScope.launch { c.local.recordTrainSearch(number, number.toString()) }
        if (userPickedDate) load()
        viewModelScope.launch {
            // Comboios que passam a meia-noite: o de "agora" pode ser o que partiu ontem.
            val d = runCatching { c.rail.runningDate(number, c.live.vehicle(number).first()) }.getOrDefault(TimeUtils.today())
            _runningDate.value = d
            if (!userPickedDate) {
                _date.value = d
                load()
            }
            // Se o comboio aparecer em tempo real com outra data de circulação, segue essa.
            c.live.vehicle(number).collect { v ->
                val rd = TimeUtils.parseRunDate(v?.runDate) ?: return@collect
                if (rd != _runningDate.value) {
                    _runningDate.value = rd
                    if (!userPickedDate && rd != _date.value) {
                        _date.value = rd
                        _crossings.value = null
                        load()
                    }
                }
            }
        }
        // Ocupação (comboios.live /api/trips): só existe enquanto o comboio circula, por isso é
        // pedida de novo a cada minuto; mantém-se o último valor conhecido.
        viewModelScope.launch {
            while (isActive) {
                if (_date.value == _runningDate.value || _date.value == TimeUtils.today()) {
                    runCatching { c.rail.tripOccupancy(number) }.getOrNull()?.let { _occupancy.value = it }
                }
                delay(60_000)
            }
        }
        // Atualiza o horário (atrasos previstos) a cada minuto enquanto o ecrã está aberto.
        viewModelScope.launch {
            while (isActive) {
                delay(60_000)
                if (_date.value == _runningDate.value || _date.value == TimeUtils.today()) load(silent = true)
            }
        }
    }

    fun setDate(d: LocalDate) {
        userPickedDate = true
        if (d == _date.value) return
        _date.value = d
        _crossings.value = null
        load()
    }

    fun load(silent: Boolean = false) {
        job?.cancel()
        val d = _date.value
        // Abre logo com a última versão vista (se houver) e atualiza por cima.
        if (!silent || _schedule.value !is Load.Ok) {
            _schedule.value = (c.rail.cachedTrain(number, d) ?: c.local.offlineTrain(number, d.toString()))?.let { Load.Ok(it) } ?: Load.Loading
        }
        job = viewModelScope.launch {
            val result = loadCatching {
                c.rail.train(number, d) { partial ->
                    // Paragens do horário sem esperar pela IP (só se ainda não há nada no ecrã).
                    if (_schedule.value !is Load.Ok) _schedule.value = Load.Ok(partial)
                }
            }
            // Com algo já no ecrã (ou uma cópia de uma viagem guardada), um erro de atualização não o apaga.
            val offline = if (result is Load.Error) c.local.offlineTrain(number, d.toString()) else null
            when {
                result is Load.Error && _schedule.value is Load.Ok -> Unit
                offline != null -> _schedule.value = Load.Ok(offline)
                else -> _schedule.value = result
            }
            // Comboio de uma viagem guardada: a cópia sem rede fica com o horário mais recente.
            val fresh = (result as? Load.Ok)?.value
            if (fresh != null && c.local.data.value.savedJourneys.any { j -> j.legs.any { it.train == number && it.serviceDate == d.toString() } }) {
                c.local.saveOfflineTrain(number, d.toString(), fresh)
            }
        }
        // Só as atualizações pedidas (não as automáticas de cada minuto) fazem rodar o botão.
        if (!silent) {
            _refreshing.value = true
            job?.invokeOnCompletion { if (job?.isActive != true) _refreshing.value = false }
        }
        if (!silent && _tsUnit.value?.first != d) viewModelScope.launch {
            val u = c.rail.contributedUnit(number, d)
            _tsUnit.value = d to u
            // Guarda a unidade do trainstatus no histórico local, para aparecer em Material circulante.
            // As unidades acopladas vêm juntas ("2241+2245"): uma por elemento. Substitui a anterior se mudou.
            val split = pt.carril.app.data.local.LocalStore.splitUnits(u)
            if (split.isNotEmpty() && !d.isAfter(TimeUtils.today())) {
                val s = ((_schedule.value as? Load.Ok)?.value as? TrainSchedule)
                c.local.replaceSightings(number, d.toString(), UnitSighting.SOURCE_TRAINSTATUS, split.map { unit ->
                    UnitSighting(
                        unit = pt.carril.app.data.local.LocalStore.normalizeUnit(unit),
                        trainNumber = number,
                        date = d.toString(),
                        service = s?.category?.label,
                        origin = s?.origin,
                        destination = s?.destination,
                        source = UnitSighting.SOURCE_TRAINSTATUS,
                        dep = s?.departure?.take(5),
                    )
                })
            }
        }
        if (!silent) loadContrib(d)
        if (!silent && c.timetable.enabled) {
            _gtfs.value = null
            _candidates.value = null
            viewModelScope.launch {
                val g = c.timetable.trip(number, d)
                _gtfs.value = g
                // Fiabilidade dos comboios de passageiros: CP, Fertagus e internacionais (Celta, que
                // não está no GTFS: g == null). Mercadorias e serviço ficam de fora no ecrã.
                if (_reliability.value == null && (g == null || g.category.group == pt.carril.app.data.model.TrainGroup.PASSENGERS)) {
                    val r = async { runCatching { c.timetable.trainReliability(number) }.getOrNull() }
                    val s = async { runCatching { c.timetable.trainStationDelays(number) }.getOrDefault(emptyList()) }
                    val w = async { runCatching { c.timetable.trainWeekdays(number) }.getOrDefault(emptyList()) }
                    val p = async { runCatching { c.timetable.trainPunctuality(number) }.getOrNull() }
                    _reliability.value = r.await() to s.await()
                    _punctuality.value = p.await()
                    _weekdays.value = w.await()
                }
            }
            loadCandidates(force = true)
        }
        c.live.refresh()
    }

    fun toggleFavorite() = viewModelScope.launch { c.local.toggleFavoriteTrain(number) }
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
fun TrainDetailScreen(nav: AppNav, number: Int, initialDate: String?) {
    val start = remember(initialDate) { initialDate?.let { runCatching { LocalDate.parse(it) }.getOrNull() } }
    val vm = appViewModel(key = "train-$number") { TrainDetailViewModel(it, number, start) }
    val date by vm.date.collectAsStateWithLifecycle()
    val runningDate by vm.runningDate.collectAsStateWithLifecycle()
    val schedule by vm.schedule.collectAsStateWithLifecycle()
    val vehicle by vm.vehicle.collectAsStateWithLifecycle()
    val liveState by vm.liveUpdatedAt.collectAsStateWithLifecycle()
    val stations by vm.stations.collectAsStateWithLifecycle()
    val crossings by vm.crossings.collectAsStateWithLifecycle()
    val gtfs by vm.gtfs.collectAsStateWithLifecycle()
    val reliability by vm.reliability.collectAsStateWithLifecycle()
    val punctuality by vm.punctuality.collectAsStateWithLifecycle()
    val weekdays by vm.weekdays.collectAsStateWithLifecycle()
    val contribError by vm.contribError.collectAsStateWithLifecycle()
    val refreshing by vm.refreshing.collectAsStateWithLifecycle()
    val online by pt.carril.app.util.NetworkStatus.online.collectAsStateWithLifecycle()
    val toastContext = LocalContext.current
    LaunchedEffect(contribError) {
        contribError?.let { android.widget.Toast.makeText(toastContext, it, android.widget.Toast.LENGTH_LONG).show(); vm.clearContribError() }
    }
    val path by vm.path.collectAsStateWithLifecycle()
    val railGraph by vm.railGraph.collectAsStateWithLifecycle()
    val allLive by vm.allVehicles.collectAsStateWithLifecycle()
    val notify = pt.carril.app.ui.follow.rememberFollowController()
    val occupancy by vm.occupancy.collectAsStateWithLifecycle()
    val tsUnit by vm.tsUnit.collectAsStateWithLifecycle()
    val carrilUnit by vm.carrilUnit.collectAsStateWithLifecycle()
    val carrilOcc by vm.carrilOcc.collectAsStateWithLifecycle()
    val publicHistory by vm.publicHistory.collectAsStateWithLifecycle()
    var editingUnit by rememberSaveable { mutableStateOf(false) }
    var writingOcc by rememberSaveable { mutableStateOf(false) }
    val local by vm.local.collectAsStateWithLifecycle()
    val settings = LocalSettings.current
    val context = LocalContext.current
    var showDate by rememberSaveable { mutableStateOf(false) }
    // Estações onde o comboio passa sem parar (calculadas pela rede ferroviária).
    // Por omissão a lista fica resumida: sem estações sem paragem, sem cruzamentos e, nos
    // comboios com muitas paragens, só a partida, as 2 antes e depois da posição e o destino.
    var showPassing by rememberSaveable { mutableStateOf(false) }
    var showCrossings by rememberSaveable { mutableStateOf(false) }
    var showAllStops by rememberSaveable { mutableStateOf(false) }

    // "isToday" = esta data é a do comboio que circula agora (pode ser ontem, se passar a meia-noite).
    val isToday = date == runningDate
    val sched = (schedule as? Load.Ok)?.value
    val liveVehicle = vehicle?.takeIf { v -> TimeUtils.parseRunDate(v.runDate)?.let { it == date } ?: isToday }
    val category = sched?.category ?: liveVehicle?.category ?: ServiceCategory.OUTRO

    val straightRoute = remember(sched, stations) {
        sched?.stops.orEmpty().mapNotNull { s ->
            val st = s.nodeId?.let { stations[it] }
            if (st?.latitude != null && st.longitude != null) LatLng(st.latitude, st.longitude) else null
        }
    }
    // Percurso pela via quando a rede ferroviária está disponível; senão, linhas retas.
    val route = remember(path, straightRoute) {
        val p = path
        if (p != null && p.routedSegments > 0) p.points.map { LatLng(it.lat, it.lon) } else straightRoute
    }
    // Mapa sem tempo real: troços pela via a cheio e os sem via conhecida a tracejado (nunca linha reta cheia).
    val routedLines = remember(path) {
        path?.takeIf { it.routedSegments > 0 }?.segments?.filterIndexed { i, _ -> i !in path!!.unrouted }
            ?.map { seg -> seg.map { LatLng(it.lat, it.lon) } }.orEmpty()
    }
    val unroutedLines = remember(path, straightRoute) {
        val p = path
        if (p == null || p.routedSegments == 0) listOf(straightRoute)
        else p.segments.filterIndexed { i, _ -> i in p.unrouted }.map { seg -> seg.map { LatLng(it.lat, it.lon) } }
    }

    val stationName: (String?) -> String? = { code -> code?.let { c -> StationIds.codeToNodeId(c)?.let { stations[it]?.name } } }
    val progress = remember(sched, liveVehicle) { progressOf(sched, liveVehicle) }
    var showMyTrip by rememberSaveable { mutableStateOf(false) }
    val myTripStarter = pt.carril.app.ui.mytrip.rememberMyTripStarter(nav)
    if (showMyTrip && sched != null) {
        pt.carril.app.ui.mytrip.StartMyTripSheet(
            schedule = sched,
            date = date,
            defaultFrom = progress.currentIndex ?: progress.nextIndex ?: 0,
            onDismiss = { showMyTrip = false },
            onStart = { t -> showMyTrip = false; myTripStarter.start(t) },
        )
    }
    val compositionLabel = remember(liveVehicle, sched, category) {
        val hint = "${sched?.origin.orEmpty()} ${sched?.destination.orEmpty()}"
        val units = liveVehicle?.units.orEmpty()
        when {
            units.isNotEmpty() -> units.map { FleetCatalog.identify(it, liveVehicle?.agencyId ?: "CP", hint) }
                .joinToString(" + ") { "${it.model.code} ${it.number}" }
            else -> FleetCatalog.typicalFor(category, sched?.origin, sched?.destination)?.firstOrNull()?.model?.name?.let { "$it (habitual)" }
        }
    }
    val liveDelayOf: (Int) -> Int? = { n -> allLive.vehicles.firstOrNull { it.trainNumber == n && it.status.isRunning }?.delaySeconds }

    ScreenScaffold(
        title = "Comboio $number",
        subtitle = listOfNotNull(
            sched?.serviceType?.let { category.label } ?: liveVehicle?.service?.name,
            TimeUtils.niceDate(date),
        ).joinToString(" · "),
        onBack = nav::back,
        actions = {
            if (isToday) pt.carril.app.ui.follow.FollowIconButton(notify, number, date.toString())
            IconButton(onClick = { vm.toggleFavorite() }) {
                Icon(
                    if (local.favorite) Icons.Filled.Star else Icons.Outlined.StarBorder,
                    contentDescription = if (local.favorite) "Remover dos favoritos" else "Adicionar aos favoritos",
                    tint = if (local.favorite) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.onSurface,
                )
            }
            IconButton(onClick = {
                val text = shareText(
                    number = number,
                    date = date,
                    sched = sched,
                    live = liveVehicle,
                    category = category,
                    statusText = liveVehicle?.let { liveStatusText(it, stationName, sched) },
                    nextStop = progress.nextIndex?.let { sched?.stops?.getOrNull(it) },
                    composition = compositionLabel,
                )
                context.startActivity(Intent.createChooser(Intent(Intent.ACTION_SEND).setType("text/plain").putExtra(Intent.EXTRA_TEXT, text), "Partilhar"))
            }) { Icon(Icons.Outlined.Share, contentDescription = "Partilhar") }
            pt.carril.app.ui.components.RefreshButton(refreshing = refreshing, onClick = { vm.load() })
        },
    ) { padding ->
        LazyColumn(
            Modifier.fillMaxSize().padding(padding),
            contentPadding = PaddingValues(start = 16.dp, end = 16.dp, bottom = 32.dp),
        ) {
            if (!online) item {
                pt.carril.app.ui.components.InfoBanner(
                    "Sem rede: a mostrar o último horário guardado. O tempo real volta quando houver rede.",
                    icon = Icons.Outlined.CloudOff,
                    modifier = Modifier.padding(bottom = 12.dp),
                )
            }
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
                if (isToday && date != TimeUtils.today()) {
                    Text(
                        if (date.isBefore(TimeUtils.today())) "Partiu ${TimeUtils.niceDate(date).lowercase()} e ainda está em viagem."
                        else "Comboio de ${TimeUtils.niceDate(date).lowercase()}.",
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.primary,
                        modifier = Modifier.padding(top = 8.dp),
                    )
                }
                Spacer(Modifier.height(16.dp))
            }

            // Cabeçalho
            item {
                when {
                    sched != null -> {
                        ScheduleHeader(sched, category)
                        // "Estou neste comboio": hoje (ou o de ontem ainda em viagem), comboios de passageiros.
                        val tripLive by pt.carril.app.follow.MyTripState.live.collectAsStateWithLifecycle()
                        val onThisTrain = tripLive?.trip?.legs?.any { it.train == number && it.serviceDate == date.toString() } == true
                        if (category.group == pt.carril.app.data.model.TrainGroup.PASSENGERS && sched.stops.size >= 2 &&
                            (date == TimeUtils.today() || isToday) && liveVehicle?.status != pt.carril.app.data.model.VehicleStatus.COMPLETED
                        ) {
                            Spacer(Modifier.height(10.dp))
                            androidx.compose.material3.FilledTonalButton(
                                onClick = { if (onThisTrain) nav.go(pt.carril.app.ui.navigation.Routes.MYTRIP) else showMyTrip = true },
                                modifier = Modifier.fillMaxWidth(),
                            ) {
                                Icon(Icons.Outlined.Train, null, Modifier.size(18.dp))
                                Spacer(Modifier.width(8.dp))
                                Text(if (onThisTrain) "A minha viagem" else "Estou neste comboio")
                            }
                        }
                        if (liveVehicle == null) occupancyLabel(occupancy)?.let { (label, color) ->
                            Spacer(Modifier.height(8.dp))
                            Pill(label, color = color)
                        }
                    }
                    liveVehicle != null -> LiveOnlyHeader(liveVehicle)
                    schedule is Load.Loading -> TrainPageSkeleton()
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

            // Material circulante (desenho animado), sempre que há comboio
            if (sched != null || liveVehicle != null) {
                item {
                    val dateStr = date.toString()
                    val agency = liveVehicle?.agencyId ?: if (category == ServiceCategory.FERTAGUS) "FT" else "CP"
                    val routeHint = "${sched?.origin ?: liveVehicle?.origin?.name.orEmpty()} ${sched?.destination ?: liveVehicle?.destination?.name.orEmpty()}"
                    // Mercadorias sem desenho da série: o padrão do operador (captrain6000_contentores, medway4700_contentores).
                    val opDefault = if (category.group != pt.carril.app.data.model.TrainGroup.PASSENGERS) FleetCatalog.freightDefault(sched?.operator) else null
                    // "isolada" no registo do trainstatus: locomotiva sem vagões.
                    val isolated = (listOfNotNull(tsUnit?.takeIf { it.first == date }?.second) +
                        carrilUnit?.takeIf { it.first == date }?.second?.units.orEmpty()).any { it.contains("isolad", ignoreCase = true) }
                    fun withDefault(list: List<FleetUnit>) = if (opDefault == null) list else list.map { if (it.model.image == null) it.copy(model = opDefault) else it }
                    fun ids(units: List<String>) = withDefault(units.map { FleetCatalog.identify(it, agency, routeHint, sched?.operator, isolated) })
                    val carril = carrilUnit?.takeIf { it.first == date }?.second
                    fun carrilIds(cu: pt.carril.app.data.remote.UnitContribution): List<FleetUnit> = withDefault(
                        cu.units.mapIndexed { i, u ->
                            val m = FleetCatalog.modelNamed(cu.modelOf(i))
                            FleetCatalog.identify(u, agency, routeHint, sched?.operator, isolated).let { f -> if (m != null) f.copy(model = m) else f }
                        })
                    val seenToday = local.history.filter { it.date == dateStr }.map { it.unit }.distinct()
                    val lastDate = local.history.firstOrNull()?.date
                    val lastUnits = lastDate?.let { d -> local.history.filter { it.date == d }.map { it.unit }.distinct() }.orEmpty()
                    val liveUnits = liveVehicle?.units.orEmpty()
                    val tsU = tsUnit?.takeIf { it.first == date }?.second
                    val choice: Pair<List<FleetUnit>, String>? = when {
                        liveUnits.isNotEmpty() -> ids(liveUnits) to "Em tempo real · comboios.live"
                        carril != null -> carrilIds(carril) to
                            if (carril.fromTrainStatus) "Indicado por ${carril.author ?: "?"} · trainstatus.pt"
                            else "Indicado por ${carril.author ?: "CarrilPT"} · CarrilPT"
                        tsU != null && pt.carril.app.data.local.LocalStore.splitUnits(tsU).isNotEmpty() ->
                            ids(pt.carril.app.data.local.LocalStore.splitUnits(tsU)) to "Indicado no trainstatus.pt"
                        seenToday.isNotEmpty() -> ids(seenToday) to "Visto hoje em tempo real"
                        lastDate != null && lastUnits.isNotEmpty() ->
                            ids(lastUnits) to "Última vez visto: ${runCatching { TimeUtils.niceDate(LocalDate.parse(lastDate)) }.getOrDefault(lastDate)}"
                        else -> FleetCatalog.typicalFor(
                            category,
                            sched?.origin ?: liveVehicle?.origin?.name,
                            sched?.destination ?: liveVehicle?.destination?.name,
                        )?.let { it to "Composição típica deste serviço (unidade não indicada)" }
                            ?: opDefault?.let { listOf(FleetUnit("", "", it)) to "Desenho padrão do operador (unidade não indicada)" }
                    }
                    val canEdit = settings.isContributor
                    if ((choice != null && choice.first.any { it.model.image != null }) || canEdit) {
                        SectionHeader(
                            "Material circulante",
                            caption = choice?.second ?: "Unidade não indicada",
                            actionLabel = if (canEdit) (if (carril != null) "Alterar" else "Indicar unidade") else null,
                            onAction = { editingUnit = true },
                        )
                        if (choice != null && choice.first.any { it.model.image != null }) {
                            FlatCard(Modifier.fillMaxWidth()) {
                                FleetComposition(choice.first, category.color, onUnitClick = { nav.unit(it) })
                            }
                        }
                    }
                }
            }

            // Tempo real (comboios.live)
            if (liveVehicle != null) {
                item {
                    SectionHeader("Em tempo real", caption = liveState.updatedAt?.let {
                        "Atualizado ${TimeUtils.relative(it)} · " + if (liveVehicle.agencyId.equals("FT", true)) "Fertagus · IP" + (if (liveVehicle.delaySeconds == null) " · sem tempo real (pelo horário)" else "") else "CP · comboios.live"
                    })
                    val split = remember(path, progress, liveVehicle.latitude, liveVehicle.longitude) {
                        runCatching { splitRoute(path, progress, liveVehicle) }.getOrNull()
                    }
                    val stopStations = remember(sched, stations) {
                        sched?.stops.orEmpty().mapNotNull { st -> st.nodeId?.let { stations[it] } }
                    }
                    LiveCard(
                        v = liveVehicle,
                        split = split,
                        stopStations = stopStations,
                        stationName = stationName,
                        schedule = sched,
                        notify = notify,
                        date = date.toString(),
                        occupancy = occupancy,
                        railLines = railGraph?.lines,
                        showLabels = settings.showTrainLabels,
                        onTrack = { nav.trackOnMap(number) },
                        onUnit = { nav.unit(it) },
                    )
                }
            } else if (isToday && schedule !is Load.Loading) {
                item {
                    Spacer(Modifier.height(12.dp))
                    InfoBanner(
                        if (category.group != pt.carril.app.data.model.TrainGroup.PASSENGERS)
                            "Posição estimada pelo horário da IP: mercadorias e serviço não têm GPS público. No mapa aparecem com o marcador vazado."
                        else "Sem posição em tempo real: o comboio pode ainda não ter partido, já ter terminado, " +
                            "ou não ter posição pública (só a CP publica GPS; a Fertagus é estimada pelo horário).",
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
                            routeDone = routedLines,
                            routeAhead = unroutedLines,
                            fitPoints = route,
                            fitRoute = true,
                            gesturesEnabled = false,
                            railLines = railGraph?.lines,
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
                if (path?.passing?.values?.any { it.isNotEmpty() } == true) item {
                    Row(
                        Modifier.fillMaxWidth().clickable { showPassing = !showPassing }.padding(horizontal = 16.dp, vertical = 4.dp),
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        Text("Mostrar estações sem paragem", Modifier.weight(1f), style = MaterialTheme.typography.bodyMedium)
                        androidx.compose.material3.Switch(checked = showPassing, onCheckedChange = { showPassing = it })
                    }
                }
                item {
                    Row(
                        Modifier.fillMaxWidth().clickable { showCrossings = !showCrossings }.padding(horizontal = 16.dp, vertical = 4.dp),
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        Text("Mostrar cruzamentos", Modifier.weight(1f), style = MaterialTheme.typography.bodyMedium)
                        androidx.compose.material3.Switch(checked = showCrossings, onCheckedChange = { showCrossings = it })
                    }
                }
                if (showCrossings) item {
                    CrossingsHeader(
                        state = crossings,
                        automatic = vm.predictsCrossings,
                        live = liveVehicle != null,
                        onLoad = { vm.loadCrossings(sched, if (isToday) (progress.lastIndex ?: 0) else 0) },
                    )
                }
                val byStop = if (showCrossings) (crossings as? Load.Ok)?.value.orEmpty().groupBy { it.stopIndex } else emptyMap()
                // Suprimido ou ainda não partiu: não há "próxima paragem" nem progresso.
                val trainSuppressed = sched.suppressed || liveVehicle?.status == VehicleStatus.CANCELLED
                val started = !trainSuppressed && (liveVehicle != null || sched.stops.any { it.passed })
                val showProgress = isToday && started
                val lastDone = progress.currentIndex ?: progress.lastIndex ?: -1
                val moving = showProgress && liveVehicle != null &&
                    (liveVehicle.status == VehicleStatus.IN_TRANSIT || liveVehicle.status == VehicleStatus.NEAR_NEXT) &&
                    progress.currentIndex == null && progress.lastIndex != null && progress.nextIndex != null
                // Posição do comboio no troço entre a última paragem e a próxima (para situar
                // o comboio entre as estações onde passa sem parar).
                val trainIdxInSegment: Int? = if (moving && path != null && liveVehicle?.hasPosition == true) {
                    path!!.indexNear(progress.lastIndex!!, LatLon(liveVehicle!!.latitude!!, liveVehicle.longitude!!))
                } else null
                val stoppedAt = if (showProgress && liveVehicle != null) progress.currentIndex else null
                val atOrigin = showProgress && liveVehicle?.status == VehicleStatus.AT_ORIGIN
                // Resumo (só com mais de 8 paragens): grupos escondidos com "Ver mais X paragens".
                val summary = if (showAllStops) null else pt.carril.app.data.model.summarizeStops(
                    sched.stops.size,
                    if (showProgress) progress.currentIndex ?: progress.nextIndex ?: progress.lastIndex else null,
                )
                val hiddenGroups = summary?.filterIsInstance<pt.carril.app.data.model.StopRow.Hidden>().orEmpty()
                val hiddenAt = hiddenGroups.associateBy { it.from }
                val hidden = hiddenGroups.flatMapTo(HashSet()) { it.from..it.to }
                sched.stops.forEachIndexed { i, stop ->
                    hiddenAt[i]?.let { h ->
                        item(key = "more-$i") {
                            androidx.compose.material3.TextButton(onClick = { showAllStops = true }, modifier = Modifier.padding(start = 56.dp)) {
                                Text("Ver mais ${h.count} paragens")
                            }
                        }
                    }
                    if (i in hidden) return@forEachIndexed
                    val state = when {
                        atOrigin && i == 0 -> StopState.AT_ORIGIN
                        atOrigin -> StopState.FUTURE
                        showProgress && i == progress.currentIndex -> StopState.STOPPED_HERE
                        moving && i == progress.lastIndex -> StopState.LAST_PASSED
                        showProgress && i == progress.nextIndex && liveVehicle?.status == VehicleStatus.NEAR_NEXT -> StopState.APPROACHING
                        showProgress && i == progress.nextIndex -> StopState.NEXT
                        !trainSuppressed && (stop.passed || (showProgress && liveVehicle != null && i <= lastDone)) -> StopState.PASSED
                        else -> StopState.FUTURE
                    }
                    // Linha (plataforma): a usada na paragem atual (comboios.live) ou a prevista (GTFS).
                    val actualPlatform = if (isToday && (state == StopState.STOPPED_HERE || state == StopState.AT_ORIGIN)) liveVehicle?.platform else null
                    val gtfsStop = gtfs?.stops?.firstOrNull { StationIds.same(it.code, stop.stationCode) }
                    val plannedPlatform = gtfsStop?.platform
                    // Paragem longa (cruzamento/ultrapassagem): mais de 2 min entre chegada e partida, sem origem nem destino (H3).
                    val dwell = gtfsStop?.takeIf { i != 0 && i != sched.stops.lastIndex }?.let { g ->
                        val a = g.arrSeconds; val d = g.depSeconds
                        if (a != null && d != null && d - a > 120) {
                            pt.carril.app.data.model.gtfsClock(a)?.let { ac -> pt.carril.app.data.model.gtfsClock(d)?.let { dc -> ac to dc } }
                        } else null
                    }
                    item(key = "stop-$i-${stop.nodeId}") {
                        StopRow(
                            stop = stop,
                            state = state,
                            isFirst = i == 0,
                            isLast = i == sched.stops.lastIndex,
                            crossings = byStop[i].orEmpty(),
                            platform = actualPlatform ?: plannedPlatform,
                            platformChanged = actualPlatform != null && plannedPlatform != null && actualPlatform != plannedPlatform,
                            plannedPlatform = plannedPlatform,
                            departsAt = if (state == StopState.AT_ORIGIN) {
                                liveVehicle?.delaySeconds?.let { d -> TimeUtils.parseHHmm(stop.scheduled)?.plusSeconds(d.coerceAtLeast(0).toLong())?.format(TimeUtils.hhmm) }
                                    ?: stop.expected ?: stop.scheduled
                            } else null,
                            myDelaySeconds = liveVehicle?.delaySeconds,
                            liveDelayOf = liveDelayOf,
                            onTrain = { n -> nav.train(n, date.toString()) },
                            onClick = stop.stationCode?.let { code -> { nav.station(code) } },
                            dwell = dwell,
                        )
                    }
                    if (i == sched.stops.lastIndex || i + 1 in hidden) return@forEachIndexed
                    // Troço i → i+1: estações onde passa sem parar e, se for o caso, o comboio em andamento.
                    val passing = if (showPassing) path?.passing?.get(i).orEmpty() else emptyList()
                    val segmentDone = sched.stops[i + 1].passed ||
                        (isToday && liveVehicle != null && (i + 1 <= lastDone || (stoppedAt != null && i < stoppedAt)))
                    val nextName = sched.stops[i + 1].name
                    val movingHere = moving && i == progress.lastIndex
                    // Estações sem paragem já ultrapassadas neste troço.
                    val passedCount = when {
                        segmentDone -> passing.size
                        movingHere && trainIdxInSegment != null -> passing.count { it.index in 0 until trainIdxInSegment }
                        else -> 0
                    }
                    passing.forEachIndexed { k, ps ->
                        if (movingHere && k == passedCount) {
                            item(key = "moving") { MovingItem(liveVehicle, nextName, passing.getOrNull(k - 1)?.name) }
                        }
                        item(key = "pass-$i-$k-${ps.code}") {
                            PassRow(
                                name = ps.name,
                                passed = k < passedCount,
                                // "Sem paragem" está implícito (letra mais pequena); só se assinalam os pontos técnicos.
                                note = if (ps.passengerless) "técnica" else null,
                                onClick = if (ps.code.startsWith("osm:")) null else ({ nav.station(ps.code) }),
                            )
                        }
                    }
                    if (movingHere && passedCount >= passing.size) {
                        item(key = "moving") { MovingItem(liveVehicle, nextName, passing.lastOrNull()?.takeIf { passedCount > 0 }?.name) }
                    }
                }
            }

            // Pontualidade: chegada ao destino (fiabilidade) e todas as paragens, num só cartão.
            if (category.group == pt.carril.app.data.model.TrainGroup.PASSENGERS && (reliability != null || punctuality != null)) {
                item {
                    SectionHeader("Pontualidade", caption = "Últimos 30 dias · dados recolhidos pelo CarrilPT")
                    TrainPunctualityCard(reliability?.first, reliability?.second.orEmpty(), weekdays, punctuality)
                }
            }

            // Ocorrências da CarrilPT sobre este comboio
            if (carrilOcc.isNotEmpty() || settings.isContributor) {
                item {
                    SectionHeader(
                        "Ocorrências",
                        caption = "CarrilPT e trainstatus.pt",
                        actionLabel = if (settings.isContributor) "Escrever" else null,
                        onAction = { writingOcc = true },
                    )
                    if (carrilOcc.isEmpty()) {
                        Text(
                            "Sem ocorrências sobre este comboio.",
                            style = MaterialTheme.typography.bodyMedium,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                        )
                    } else {
                        FlatCard(Modifier.fillMaxWidth(), contentPadding = PaddingValues(0.dp)) {
                            carrilOcc.forEachIndexed { i, o ->
                                pt.carril.app.ui.contrib.CarrilOccurrenceRow(
                                    o,
                                    onClick = null,
                                    trailing = if (settings.isContributor && !o.fromTrainStatus) ({
                                        IconButton(onClick = { vm.deleteOccurrence(o.id) }) {
                                            Icon(Icons.Outlined.DeleteOutline, "Apagar")
                                        }
                                    }) else null,
                                )
                                if (i < carrilOcc.lastIndex) RowDivider()
                            }
                        }
                    }
                }
            }

            // Histórico de material circulante
            item {
                SectionHeader("Histórico", caption = "Material circulante que fez este comboio")
                // Registos públicos (Supabase) + o que este telemóvel viu em tempo real, por dia.
                val byDate = (publicHistory.flatMap { h -> h.units.map { h.date.toString() to it } } +
                    local.history.map { it.date to it.unit })
                    .groupBy({ it.first }, { it.second })
                    .entries.sortedByDescending { it.key }.take(30)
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
                                    list.distinctBy { pt.carril.app.ui.lists.unitKey(it) }.forEach { u -> Pill(u, onClick = { nav.unit(u) }) }
                                }
                            }
                            if (i < byDate.lastIndex) RowDivider()
                        }
                    }
                }
            }

            // Registo do trainstatus mal formatado: o contribuidor oculta-o (G6), no fim da página para não carregar sem querer.
            val carrilToday = carrilUnit?.takeIf { it.first == date }?.second
            val tsToday = tsUnit?.takeIf { it.first == date }?.second
            if (settings.isContributor && liveVehicle?.units.isNullOrEmpty() &&
                (carrilToday?.fromTrainStatus == true || (carrilToday == null && tsToday != null))
            ) {
                item {
                    Spacer(Modifier.height(24.dp))
                    androidx.compose.material3.TextButton(onClick = { vm.hideTrainStatus() }) { Text("Ocultar registo do trainstatus deste dia") }
                }
            }
        }
    }

    if (showDate) {
        DatePickerSheet(initial = date, onDismiss = { showDate = false }, onPick = { vm.setDate(it) })
    }
    if (editingUnit) {
        val cu = carrilUnit?.takeIf { it.first == date }?.second
        pt.carril.app.ui.contrib.UnitContributionDialog(
            train = number,
            dateLabel = TimeUtils.niceDate(date),
            initialUnits = cu?.units.orEmpty(),
            initialModels = cu?.units?.indices?.map { i -> FleetCatalog.modelNamed(cu.modelOf(i)) }.orEmpty(),
            typicalModel = FleetCatalog.typicalFor(category, sched?.origin, sched?.destination)?.firstOrNull()?.model,
            operator = sched?.operator,
            canDelete = cu != null,
            onSave = { m, u -> vm.saveUnits(m, u) },
            onDelete = { vm.deleteUnits() },
            onDismiss = { editingUnit = false },
        )
    }
    if (writingOcc) {
        pt.carril.app.ui.contrib.OccurrenceDialog(
            initialTrain = number,
            onSave = { t, n, st, h -> vm.addOccurrence(t, n, st, h) },
            onDismiss = { writingOcc = false },
        )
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

/** Texto de partilha com a informação relevante do comboio. */
private fun shareText(
    number: Int,
    date: LocalDate,
    sched: TrainSchedule?,
    live: LiveVehicle?,
    category: ServiceCategory,
    statusText: String?,
    nextStop: TrainStop?,
    composition: String?,
): String = buildString {
    val service = live?.service?.name ?: category.label
    append("$service $number")
    val origin = sched?.origin ?: live?.origin?.name
    val destination = sched?.destination ?: live?.destination?.name
    if (origin != null || destination != null) append(" · ${origin ?: "—"} → ${destination ?: "—"}")
    append("\n")
    append(TimeUtils.niceDate(date))
    if (sched?.departure != null || sched?.arrival != null) append(" · ${sched?.departure ?: "--:--"} – ${sched?.arrival ?: "--:--"}")
    sched?.duration?.let { append(" ($it)") }
    live?.let { v ->
        append("\n")
        append(
            when {
                v.status == VehicleStatus.CANCELLED -> "Suprimido"
                (v.delaySeconds ?: 0) <= 60 -> "A horas"
                else -> "Atraso: ${TimeUtils.formatDelaySeconds(v.delaySeconds)}"
            }
        )
        statusText?.let { append(" · $it") }
        v.speedKmh?.takeIf { it > 0 }?.let { append(" · ${it.toInt()} km/h") }
    }
    nextStop?.let { s ->
        val eta = s.expected ?: s.scheduled
        if (eta != null) append("\nPróxima paragem: ${s.name} às $eta")
    }
    sched?.situation?.takeIf { live == null }?.let { append("\nEstado: $it") }
    composition?.let { append("\nMaterial: $it") }
    // Página que se atualiza sozinha (abre na app, se instalada).
    append("\n\nSegue em direto: ${pt.carril.app.Config.SHARE_URL}?t=$number&d=$date")
    append("\nPartilhado com o CarrilPT")
}

private fun situationColor(text: String?): Color? {
    val t = text?.lowercase() ?: return null
    return when {
        "suprim" in t -> BigDelay
        // Regra única: até 5 min normal, 6–15 amarelo, 16–30 laranja, mais de 30 vermelho.
        "atras" in t -> {
            val min = Regex("""(\d+)\s*min""").find(t)?.groupValues?.get(1)?.toIntOrNull()
            if (min == null) pt.carril.app.ui.theme.DelayModerate else delayTint(min * 60)
        }
        "segundo a ip" in t -> SmallDelay
        "realizado" in t || "hora" in t || "circula" in t -> OnTime
        else -> null
    }
}

/**
 * Esqueleto da página do comboio: a mesma estrutura da página (cabeçalho, secções com o título
 * e cartões do tamanho real), à espera dos dados.
 */
@Composable
private fun TrainPageSkeleton() {
    val c = pt.carril.app.ui.components.skeletonColor()
    val block = @Composable { h: androidx.compose.ui.unit.Dp ->
        pt.carril.app.ui.components.SkeletonBlock(height = h, shape = MaterialTheme.shapes.large, color = c)
    }
    Column(Modifier.semantics { contentDescription = "A carregar o comboio" }) {
        FlatCard(Modifier.fillMaxWidth()) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                pt.carril.app.ui.components.SkeletonBlock(width = 30.dp, height = 26.dp, shape = RoundedCornerShape(6.dp), color = c)
                Spacer(Modifier.width(10.dp))
                pt.carril.app.ui.components.SkeletonBlock(width = 120.dp, height = 14.dp, color = c)
            }
            Spacer(Modifier.height(16.dp))
            Row(verticalAlignment = Alignment.Top) {
                Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    pt.carril.app.ui.components.SkeletonBlock(width = 70.dp, height = 26.dp, color = c)
                    pt.carril.app.ui.components.SkeletonBlock(width = 110.dp, height = 14.dp, color = c)
                }
                Column(Modifier.weight(1f), horizontalAlignment = Alignment.End, verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    pt.carril.app.ui.components.SkeletonBlock(width = 70.dp, height = 26.dp, color = c)
                    pt.carril.app.ui.components.SkeletonBlock(width = 110.dp, height = 14.dp, color = c)
                }
            }
        }
        SectionHeader("Material circulante")
        block(110.dp)
        SectionHeader("Em tempo real")
        block(170.dp)
        SectionHeader("Paragens")
        pt.carril.app.ui.components.SkeletonStops(rows = 7, color = c)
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
        // As três colunas alinham pela linha das horas; os nomes crescem para baixo (H1).
        Row(verticalAlignment = Alignment.Top) {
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
                Text(s.destination ?: "—", style = MaterialTheme.typography.bodyMedium, maxLines = 2, textAlign = androidx.compose.ui.text.style.TextAlign.End)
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
    schedule: TrainSchedule?,
    notify: pt.carril.app.ui.follow.FollowController,
    date: String,
    occupancy: Int?,
    split: SplitRoute?,
    stopStations: List<LiveStation>,
    railLines: List<FloatArray>?,
    showLabels: Boolean,
    onTrack: () -> Unit,
    onUnit: (String) -> Unit,
) {
    FlatCard(Modifier.fillMaxWidth(), contentPadding = PaddingValues(0.dp)) {
        if (v.hasPosition && v.status != VehicleStatus.CANCELLED) {
            // 0 = perto do comboio, 1 = percurso completo (feito e por fazer)
            var mode by rememberSaveable { mutableStateOf(1) }
            val routeMode = mode == 1 && split != null
            Box(
                Modifier
                    .fillMaxWidth()
                    .height(240.dp)
            ) {
                TrainMap(
                    vehicles = listOf(v),
                    stations = stopStations,
                    modifier = Modifier.fillMaxSize(),
                    selectedKey = v.key,
                    follow = !routeMode,
                    followZoom = 13.0,
                    showLabels = showLabels,
                    routeDone = split?.done.orEmpty(),
                    routeAhead = split?.ahead.orEmpty(),
                    fitPoints = split?.all,
                    fitRoute = routeMode,
                    gesturesEnabled = false,
                    railLines = railLines,
                    onMapClick = onTrack,
                    onVehicleClick = { onTrack() },
                )
                if (split != null) {
                    MapModeToggle(
                        mode = mode,
                        onMode = { mode = it },
                        modifier = Modifier.align(Alignment.TopEnd).padding(8.dp),
                    )
                    RouteLegend(Modifier.align(Alignment.BottomStart).padding(8.dp))
                }
            }
        }
        Column(Modifier.padding(16.dp)) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                LiveDot(color = if (v.status == VehicleStatus.CANCELLED) BigDelay else OnTime)
                Spacer(Modifier.width(8.dp))
                Text(liveStatusText(v, stationName, schedule), style = MaterialTheme.typography.titleSmall, modifier = Modifier.weight(1f))
            }
            Spacer(Modifier.height(10.dp))
            FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                DelayChip(v.delaySeconds, cancelled = v.status == VehicleStatus.CANCELLED)
                v.speedKmh?.let { Pill("${it.toInt()} km/h", icon = Icons.Outlined.Speed) }
                pt.carril.app.ui.map.occupancyText(occupancy ?: v.occupancy, v.occupancyPlanned && occupancy == null)?.let { (label, color) -> Pill(label, color = color) }
                pt.carril.app.ui.map.compositionLabel(v.carriages)?.let { Pill(it) }
                if (v.hasDisruptions) Pill("Perturbações", color = BigDelay)
            }
            if (v.hasPosition && v.status != VehicleStatus.CANCELLED) {
                Spacer(Modifier.height(14.dp))
                Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                    Button(onClick = onTrack, modifier = Modifier.weight(1f)) {
                        Icon(Icons.Outlined.MyLocation, null, Modifier.size(18.dp))
                        Spacer(Modifier.width(8.dp))
                        Text("No mapa", maxLines = 1)
                    }
                    pt.carril.app.ui.follow.FollowButton(notify, v.trainNumber, date, Modifier.weight(1f))
                }
                Text(
                    "Notificar: avisa quando chega a cada estação, se ficar parado e mantém o atraso numa notificação.",
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    modifier = Modifier.padding(top = 8.dp),
                )
            }
        }
    }
}

enum class StopState { PASSED, LAST_PASSED, STOPPED_HERE, AT_ORIGIN, APPROACHING, NEXT, FUTURE }

@Composable
private fun StopRow(
    stop: TrainStop,
    state: StopState,
    isFirst: Boolean,
    isLast: Boolean,
    crossings: List<Crossing>,
    platform: String?,
    platformChanged: Boolean,
    plannedPlatform: String?,
    departsAt: String?,
    myDelaySeconds: Int?,
    liveDelayOf: (Int) -> Int?,
    onTrain: (Int) -> Unit,
    onClick: (() -> Unit)?,
    /** Paragem longa (GTFS): chegada e partida ("HH:mm") quando diferem mais de 2 min (H3). */
    dwell: Pair<String, String>? = null,
) {
    val primary = MaterialTheme.colorScheme.primary
    val future = MaterialTheme.colorScheme.outlineVariant
    val reached = state == StopState.PASSED || state == StopState.LAST_PASSED || state == StopState.STOPPED_HERE || state == StopState.AT_ORIGIN
    val topColor = if (reached || state == StopState.APPROACHING) primary else future
    val bottomColor = if (state == StopState.PASSED || state == StopState.LAST_PASSED) primary else future
    // Atraso das próximas paragens pelo comboios.live; o da IP só sem dados ao vivo (e nas já passadas).
    val liveMin = myDelaySeconds?.takeIf { !reached && !stop.suppressed }?.let { Math.round(it / 60.0).toInt() }
    val expected = if (liveMin != null) TimeUtils.plusMinutes(stop.scheduled, liveMin)?.takeIf { liveMin > 0 } else stop.expected
    val delay = liveMin ?: run {
        val exp = TimeUtils.parseHHmm(stop.expected) ?: return@run null
        val sch = TimeUtils.parseHHmm(stop.scheduled) ?: return@run null
        TimeUtils.minutesBetween(sch, exp)
    }
    val dim = state == StopState.PASSED || state == StopState.LAST_PASSED
    val textAlpha = if (dim) 0.6f else 1f
    val pulse = rememberInfiniteTransition(label = "stop")
    val pulseAlpha by pulse.animateFloat(
        initialValue = 1f, targetValue = 0.35f,
        animationSpec = infiniteRepeatable(tween(800), RepeatMode.Reverse), label = "pulse",
    )

    // Hora, ponto e nome da estação alinhados pela mesma linha: a 1.ª linha de texto tem a
    // altura da linha do nome e o ponto fica centrado nela.
    val lineH = with(LocalDensity.current) { MaterialTheme.typography.bodyLarge.lineHeight.toDp() }
    // Paragem longa: a chegada vai pequena por cima da partida; tudo desce essa altura para alinhar.
    val smallH = with(LocalDensity.current) { MaterialTheme.typography.labelSmall.lineHeight.toDp() }
    val topPad = 10.dp + if (dwell != null) smallH else 0.dp
    val anchor = topPad + lineH / 2
    Row(
        Modifier
            .fillMaxWidth()
            .height(IntrinsicSize.Min)
            .then(if (onClick != null) Modifier.clickable(onClick = onClick) else Modifier)
            .padding(horizontal = 4.dp),
    ) {
        // Horas
        Column(Modifier.width(60.dp).padding(top = topPad - (if (dwell != null) smallH else 0.dp), bottom = 10.dp), horizontalAlignment = Alignment.End) {
            if (dwell != null) {
                Text(
                    dwell.first,
                    Modifier.height(smallH),
                    style = MaterialTheme.typography.labelSmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant.copy(alpha = textAlpha),
                    maxLines = 1,
                )
            }
            Box(Modifier.height(lineH), contentAlignment = Alignment.CenterEnd) {
                Text(
                    dwell?.second ?: stop.scheduled ?: "",
                    style = MaterialTheme.typography.titleSmall,
                    maxLines = 1,
                    color = MaterialTheme.colorScheme.onSurface.copy(alpha = textAlpha),
                    textDecoration = if (delay != null && delay > 0 || stop.suppressed) TextDecoration.LineThrough else null,
                )
            }
            if (expected != null && expected != stop.scheduled) {
                Text(
                    expected,
                    style = MaterialTheme.typography.labelMedium,
                    fontWeight = FontWeight.SemiBold,
                    color = pt.carril.app.ui.theme.delayTint((delay ?: 0) * 60) ?: MaterialTheme.colorScheme.onSurface,
                )
            }
        }
        // Linha + ponto (o ponto fica à altura da 1.ª linha, não ao centro da linha toda)
        Box(Modifier.width(36.dp).fillMaxHeight(), contentAlignment = Alignment.TopCenter) {
            Column(Modifier.fillMaxHeight(), horizontalAlignment = Alignment.CenterHorizontally) {
                Box(Modifier.width(3.dp).height(anchor).background(if (isFirst) Color.Transparent else topColor))
                if (dwell != null && !isLast) {
                    // Espera na estação: troço tracejado.
                    Box(Modifier.width(3.dp).weight(1f).drawBehind {
                        drawLine(
                            bottomColor, Offset(size.width / 2, 0f), Offset(size.width / 2, size.height),
                            strokeWidth = size.width, pathEffect = PathEffect.dashPathEffect(floatArrayOf(10f, 8f)),
                        )
                    })
                } else {
                    Box(Modifier.width(3.dp).weight(1f).background(if (isLast) Color.Transparent else bottomColor))
                }
            }
            val dotSize = when (state) {
                StopState.STOPPED_HERE, StopState.AT_ORIGIN -> 22.dp
                StopState.APPROACHING -> 18.dp
                StopState.NEXT -> 16.dp
                else -> if (isFirst || isLast) 14.dp else 12.dp
            }
            Box(Modifier.offset(y = anchor - dotSize / 2).size(dotSize), contentAlignment = Alignment.Center) {
                when (state) {
                    // Círculo cheio: parado na estação ou já passou.
                    StopState.STOPPED_HERE, StopState.AT_ORIGIN -> Box(
                        Modifier.fillMaxSize().clip(CircleShape).background(primary.copy(alpha = 0.18f)),
                        contentAlignment = Alignment.Center,
                    ) { Box(Modifier.size(14.dp).clip(CircleShape).background(primary)) }
                    StopState.PASSED, StopState.LAST_PASSED -> Box(
                        Modifier.fillMaxSize().clip(CircleShape).background(primary)
                    )
                    // Circunferência: em aproximação (a pulsar) ou próxima paragem.
                    StopState.APPROACHING -> Box(
                        Modifier
                            .fillMaxSize()
                            .alpha(pulseAlpha)
                            .clip(CircleShape)
                            .background(MaterialTheme.colorScheme.background)
                            .border(3.dp, primary, CircleShape)
                    )
                    StopState.NEXT -> Box(
                        Modifier.fillMaxSize().clip(CircleShape)
                            .background(MaterialTheme.colorScheme.background)
                            .border(2.5.dp, primary, CircleShape)
                    )
                    StopState.FUTURE -> Box(
                        Modifier.fillMaxSize().clip(CircleShape)
                            .background(MaterialTheme.colorScheme.background)
                            .border(2.dp, MaterialTheme.colorScheme.outline, CircleShape)
                    )
                }
            }
        }
        // Estação
        Column(Modifier.weight(1f).padding(top = topPad, bottom = 10.dp, end = 12.dp)) {
            // Nome à esquerda e linha (plataforma) alinhada à direita, na mesma linha.
            Row(Modifier.fillMaxWidth().height(lineH), verticalAlignment = Alignment.CenterVertically) {
                Text(
                    stop.name,
                    style = MaterialTheme.typography.bodyLarge,
                    fontWeight = if (isFirst || isLast || state == StopState.NEXT || state == StopState.APPROACHING || state == StopState.STOPPED_HERE || state == StopState.AT_ORIGIN) FontWeight.SemiBold else FontWeight.Normal,
                    color = MaterialTheme.colorScheme.onSurface.copy(alpha = textAlpha),
                    textDecoration = if (stop.suppressed) TextDecoration.LineThrough else null,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                    modifier = Modifier.weight(1f),
                )
                if (platform != null) {
                    Text(
                        "Linha $platform",
                        style = MaterialTheme.typography.labelMedium,
                        color = when {
                            platformChanged -> SmallDelay
                            else -> MaterialTheme.colorScheme.onSurfaceVariant.copy(alpha = textAlpha)
                        },
                        fontWeight = if (platformChanged) FontWeight.SemiBold else FontWeight.Normal,
                        maxLines = 1,
                        modifier = Modifier.padding(start = 12.dp),
                    )
                }
            }
            val note = when {
                stop.suppressed -> "Paragem suprimida"
                state == StopState.AT_ORIGIN -> "Na estação de partida" + (departsAt?.let { " · parte às $it" } ?: "")
                state == StopState.STOPPED_HERE -> "Parado nesta estação"
                state == StopState.APPROACHING -> "A aproximar-se"
                state == StopState.NEXT -> "Próxima paragem"
                platformChanged -> "Mudança de linha (prevista $plannedPlatform)"
                else -> null
            }
            if (note != null) {
                Text(
                    note,
                    style = MaterialTheme.typography.bodySmall,
                    fontWeight = if (state == StopState.LAST_PASSED || state == StopState.NEXT || state == StopState.APPROACHING) FontWeight.SemiBold else FontWeight.Normal,
                    color = when {
                        stop.suppressed -> BigDelay
                        state == StopState.PASSED -> MaterialTheme.colorScheme.onSurfaceVariant
                        else -> primary
                    },
                )
            }
            if (dwell != null) {
                val waitMin = TimeUtils.parseHHmm(dwell.first)?.let { a -> TimeUtils.parseHHmm(dwell.second)?.let { d -> TimeUtils.minutesBetween(a, d) } }
                if (waitMin != null && waitMin > 0) {
                    androidx.compose.material3.Surface(
                        color = MaterialTheme.colorScheme.primaryContainer.copy(alpha = 0.6f),
                        contentColor = MaterialTheme.colorScheme.onPrimaryContainer,
                        shape = RoundedCornerShape(6.dp),
                        modifier = Modifier.padding(top = 4.dp),
                    ) {
                        Text(
                            "aguarda $waitMin min" + if (crossings.isNotEmpty()) " · cruzamento" else "",
                            Modifier.padding(horizontal = 8.dp, vertical = 2.dp),
                            style = MaterialTheme.typography.labelSmall,
                        )
                    }
                }
            }
            crossings.forEach { cr ->
                CrossingLine(cr, liveDelayOf(cr.otherTrain), myDelaySeconds, onClick = { onTrain(cr.otherTrain) })
            }
        }
    }
}

/** Percurso pela via dividido em já percorrido e por percorrer (sem linhas retas entre paragens). */
data class SplitRoute(val done: List<List<LatLng>>, val ahead: List<List<LatLng>>, val all: List<LatLng>)

/**
 * Divide o percurso (traçado do GTFS ou rede OSM) num único traço contínuo "já percorrido" e
 * noutro "por percorrer", cortado na posição do comboio projetada sobre o traçado.
 * Os troços sem via conhecida são ligados em linha reta para não deixar falhas.
 */
internal fun splitRoute(path: TrainPath?, progress: TrainProgress, v: LiveVehicle?): SplitRoute? {
    val p = path ?: return null
    if (p.routedSegments == 0) return null
    val all = ArrayList<LatLng>()
    val start = IntArray(p.segments.size)
    p.segments.forEachIndexed { i, seg ->
        val pts = seg.map { LatLng(it.lat, it.lon) }
        val first = pts.firstOrNull()
        start[i] = if (first != null && all.isNotEmpty() && all.last() == first) all.lastIndex else all.size
        pts.forEach { if (all.lastOrNull() != it) all += it }
    }
    if (all.size < 2) return null
    fun end(i: Int) = if (i + 1 < start.size) start[i + 1] else all.lastIndex
    val pos = v?.takeIf { it.hasPosition }?.let { LatLng(it.latitude!!, it.longitude!!) }
    val cur = progress.currentIndex
    val last = progress.lastIndex
    var here: LatLng? = null
    val cut: Int = when {
        cur != null -> if (cur < start.size) start[cur] else all.lastIndex
        last != null && last >= start.size -> all.lastIndex
        last != null -> {
            val a = start[last]
            val b = end(last).coerceAtLeast(a)
            if (pos == null) a else {
                var best = a
                var bestD = Double.MAX_VALUE
                for (k in a..b) {
                    val d = RailGraph.distance(pos.latitude, pos.longitude, all[k].latitude, all[k].longitude)
                    if (d < bestD) { bestD = d; best = k }
                }
                if (bestD < 2_000) here = pos
                best
            }
        }
        else -> 0
    }
    val c = cut.coerceIn(0, all.lastIndex)
    val done = all.subList(0, c + 1).toMutableList().apply { here?.let { add(it) } }
    val ahead = (listOfNotNull(here) + all.subList(c, all.size))
    return SplitRoute(
        listOf(done).filter { it.size >= 2 },
        listOf(ahead).filter { it.size >= 2 },
        all,
    )
}

@Composable
private fun MapModeToggle(mode: Int, onMode: (Int) -> Unit, modifier: Modifier = Modifier) {
    val shape = RoundedCornerShape(50)
    Row(
        modifier
            .clip(shape)
            .background(MaterialTheme.colorScheme.surface.copy(alpha = 0.94f))
            .border(1.dp, MaterialTheme.colorScheme.outlineVariant, shape)
            .padding(2.dp)
    ) {
        listOf("Comboio" to 0, "Percurso" to 1).forEach { (label, m) ->
            val sel = mode == m
            Text(
                label,
                style = MaterialTheme.typography.labelMedium,
                color = if (sel) MaterialTheme.colorScheme.onPrimary else MaterialTheme.colorScheme.onSurface,
                modifier = Modifier
                    .clip(shape)
                    .background(if (sel) MaterialTheme.colorScheme.primary else Color.Transparent)
                    .clickable { onMode(m) }
                    .padding(horizontal = 12.dp, vertical = 6.dp),
            )
        }
    }
}

@Composable
private fun RouteLegend(modifier: Modifier = Modifier) {
    val primary = MaterialTheme.colorScheme.primary
    val shape = RoundedCornerShape(8.dp)
    Row(
        modifier
            .clip(shape)
            .background(MaterialTheme.colorScheme.surface.copy(alpha = 0.94f))
            .padding(horizontal = 8.dp, vertical = 4.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Canvas(Modifier.width(16.dp).height(4.dp)) {
            drawLine(primary, Offset(0f, size.height / 2), Offset(size.width, size.height / 2), strokeWidth = size.height, cap = StrokeCap.Round)
        }
        Text(" Percorrido   ", style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.onSurface)
        Canvas(Modifier.width(16.dp).height(4.dp)) {
            drawLine(
                primary.copy(alpha = 0.55f), Offset(0f, size.height / 2), Offset(size.width, size.height / 2),
                strokeWidth = size.height, cap = StrokeCap.Round,
                pathEffect = PathEffect.dashPathEffect(floatArrayOf(5f, 6f)),
            )
        }
        Text(" Por percorrer", style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.onSurface)
    }
}

/**
 * Pontualidade do comboio: primeiro a chegada ao destino (a "fiabilidade": cada dia conta uma vez),
 * depois o dia a dia, os dias da semana e o pormenor de todas as paragens. Regra única: até 5 min = a horas.
 */
@Composable
private fun TrainPunctualityCard(
    rel: TrainReliability?,
    perStation: List<StationDelay>,
    weekdays: List<pt.carril.app.data.model.WeekdayReliability>,
    p: pt.carril.app.data.model.TrainPunctuality?,
) {
    val observed = rel?.daysObserved ?: 0
    FlatCard(Modifier.fillMaxWidth()) {
        if (observed == 0) {
            Text(
                if (rel != null && rel.daysCancelled > 0) "Suprimido em ${rel.daysCancelled} dia(s); ainda sem viagens registadas."
                else "Ainda sem dados suficientes. A recolha é automática: volta daqui a uns dias.",
                style = MaterialTheme.typography.bodyMedium,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
            if (weekdays.isNotEmpty()) {
                Spacer(Modifier.height(14.dp))
                pt.carril.app.ui.components.WeekdayBars(weekdays)
            }
            return@FlatCard
        }
        // 1. Chegada ao destino.
        val pct = rel?.onTimePct
        val color = pt.carril.app.ui.components.pctColor(pct, MaterialTheme.colorScheme.onSurface)
        Row(verticalAlignment = Alignment.CenterVertically) {
            Text(pct?.let { "%.0f %%".format(it) } ?: "—", style = MaterialTheme.typography.displaySmall, fontWeight = FontWeight.SemiBold, color = color)
            Spacer(Modifier.width(12.dp))
            Text("dos dias chegou ao destino a horas (até 5 min)", style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
        }
        val verdict = when {
            pct == null -> null
            pct >= 90 -> "Muito pontual"
            pct >= 75 -> "Pontual"
            pct >= 50 -> "Irregular"
            else -> "Pouco pontual"
        }
        verdict?.let { Spacer(Modifier.height(6.dp)); Pill(it, color = color) }
        Spacer(Modifier.height(12.dp))
        Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            MetricTile(pt.carril.app.ui.components.delayMinutesLabel(rel?.avgFinalDelay), "Atraso médio à chegada", Modifier.weight(1f))
            MetricTile(pt.carril.app.ui.components.delayMinutesLabel(rel?.p90FinalDelay), "9 em 10 dias até", Modifier.weight(1f))
            MetricTile(p?.counts?.onTimePct?.let { "%.0f %%".format(it) } ?: "—", "Paragens a horas", Modifier.weight(1f))
        }
        Spacer(Modifier.height(10.dp))
        Text(
            buildString {
                append("$observed dia(s) observado(s)")
                if ((rel?.daysCancelled ?: 0) > 0) append(" · suprimido em ${rel?.daysCancelled}")
                rel?.maxFinalDelay?.takeIf { pt.carril.app.ui.theme.isDelayed(it) }?.let { append(" · pior chegada: +${it / 60} min") }
                if (observed < 5) append(" · poucos dados")
            },
            style = MaterialTheme.typography.bodySmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
        )
        // 2. Dia a dia (a barra é a chegada ao destino; o toque mostra também as paragens).
        val days = p?.days.orEmpty()
        if (days.size >= 2) {
            Spacer(Modifier.height(14.dp))
            Text("Chegada ao destino, dia a dia", style = MaterialTheme.typography.labelLarge)
            Spacer(Modifier.height(8.dp))
            pt.carril.app.ui.components.DayDelayBars(
                days,
                value = { it.finalDelay },
                detail = { d ->
                    pt.carril.app.ui.components.dayLabel(d.date) + " · " + if (d.cancelled) "suprimido" else
                        "chegou ${pt.carril.app.ui.components.delayText(d.finalDelay)}" +
                            (if (d.stops > 0) " · média ${pt.carril.app.ui.components.delayText(d.avgDelay)} em ${d.stops} paragens" else "") +
                            (d.maxDelay?.takeIf { pt.carril.app.ui.theme.isDelayed(it) }?.let { " · pior ${pt.carril.app.ui.components.delayText(it)}" } ?: "")
                },
            )
        }
        // 3. Dia da semana (90 dias).
        Spacer(Modifier.height(14.dp))
        pt.carril.app.ui.components.WeekdayBars(weekdays)
        // 4. Todas as paragens.
        if (p != null && p.counts.total > 0) {
            Spacer(Modifier.height(14.dp))
            Text("Em todas as paragens", style = MaterialTheme.typography.labelLarge)
            Text(
                "${p.counts.total} paragens · mediana ${pt.carril.app.ui.components.delayText(p.medianDelay)} · " +
                    "média ${pt.carril.app.ui.components.delayText(p.counts.avgDelay)} · pior ${pt.carril.app.ui.components.delayText(p.counts.maxDelay)}",
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
            Spacer(Modifier.height(8.dp))
            pt.carril.app.ui.components.DelayDistribution(p.counts)
        }
        // 5. Onde mais atrasa.
        val worst = perStation.filter { it.samples >= 3 && (it.avgDelay ?: 0) > 60 }.sortedByDescending { it.avgDelay }.take(3)
        if (worst.isNotEmpty()) {
            Spacer(Modifier.height(10.dp))
            Text("Onde mais atrasa (90 dias)", style = MaterialTheme.typography.labelLarge)
            worst.forEach { st ->
                Row(Modifier.fillMaxWidth().padding(top = 4.dp)) {
                    Text(st.name, style = MaterialTheme.typography.bodyMedium, modifier = Modifier.weight(1f))
                    Text(
                        "+${((st.avgDelay ?: 0) + 30) / 60} min em média",
                        style = MaterialTheme.typography.bodyMedium,
                        color = pt.carril.app.ui.theme.delayTint(st.avgDelay) ?: MaterialTheme.colorScheme.onSurface,
                    )
                }
            }
        }
        Spacer(Modifier.height(12.dp))
        Text(
            "A horas = até 5 min. A chegada ao destino conta uma vez por dia; quando o tempo real para antes da " +
                "última estação, conta o último atraso conhecido. As paragens contam cada estação onde o comboio foi visto.",
            style = MaterialTheme.typography.bodySmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
        )
    }
}

@Composable
private fun MetricTile(value: String, label: String, modifier: Modifier = Modifier) {
    Column(
        modifier
            .clip(MaterialTheme.shapes.small)
            .background(MaterialTheme.colorScheme.surfaceContainerLow)
            .padding(horizontal = 10.dp, vertical = 8.dp)
    ) {
        Text(value, style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.SemiBold)
        Text(label, style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
    }
}

/** Estação onde o comboio passa sem parar: linha própria, ponto mais pequeno, sem hora. */
@Composable
private fun PassRow(name: String, passed: Boolean, note: String?, onClick: (() -> Unit)?) {
    val primary = MaterialTheme.colorScheme.primary
    val line = if (passed) primary else MaterialTheme.colorScheme.outlineVariant
    Row(
        Modifier
            .fillMaxWidth()
            .height(30.dp)
            .then(if (onClick != null) Modifier.clickable(onClick = onClick) else Modifier)
            .padding(horizontal = 4.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Spacer(Modifier.width(60.dp))
        Box(Modifier.width(36.dp).fillMaxHeight(), contentAlignment = Alignment.Center) {
            Box(Modifier.width(3.dp).fillMaxHeight().background(line))
            Box(
                Modifier
                    .size(7.dp)
                    .clip(CircleShape)
                    .background(if (passed) primary else MaterialTheme.colorScheme.background)
                    .then(if (passed) Modifier else Modifier.border(1.5.dp, MaterialTheme.colorScheme.outline, CircleShape))
            )
        }
        Text(
            name,
            style = MaterialTheme.typography.bodyMedium,
            color = MaterialTheme.colorScheme.onSurfaceVariant.copy(alpha = if (passed) 0.6f else 0.9f),
            maxLines = 1,
            overflow = TextOverflow.Ellipsis,
            modifier = Modifier.weight(1f),
        )
        if (note != null) Text(
            note,
            style = MaterialTheme.typography.labelSmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant.copy(alpha = 0.6f),
            modifier = Modifier.padding(start = 8.dp, end = 12.dp),
        )
    }
}

@Composable
private fun MovingItem(v: LiveVehicle?, nextName: String, passedName: String?) {
    val approaching = v?.status == VehicleStatus.NEAR_NEXT
    MovingRow(
        text = buildString {
            if (passedName != null && !approaching) append("Passou $passedName · ")
            append(if (approaching) "A aproximar-se de $nextName" else "Em andamento para $nextName")
            v?.speedKmh?.takeIf { it > 0 }?.let { append(" · ${it.toInt()} km/h") }
        },
        approaching = approaching,
    )
}

/** Linha entre a última estação e a próxima, com o comboio "em andamento". */
@Composable
private fun MovingRow(text: String, approaching: Boolean) {
    val primary = MaterialTheme.colorScheme.primary
    val future = MaterialTheme.colorScheme.outlineVariant
    val t = rememberInfiniteTransition(label = "moving")
    val offset by t.animateFloat(
        initialValue = 0.2f, targetValue = 0.8f,
        animationSpec = infiniteRepeatable(tween(1600, easing = FastOutSlowInEasing), RepeatMode.Reverse), label = "offset",
    )
    val bg = MaterialTheme.colorScheme.background
    Row(Modifier.fillMaxWidth().heightIn(min = 44.dp).height(IntrinsicSize.Min).padding(horizontal = 4.dp)) {
        Spacer(Modifier.width(60.dp))
        // Desenhado em Canvas: não pode haver BoxWithConstraints dentro de IntrinsicSize (fecha a app).
        Canvas(Modifier.width(36.dp).fillMaxHeight()) {
            val f = if (approaching) 0.8f else offset
            val x = size.width / 2
            val y = size.height * f
            val w = 3.dp.toPx()
            drawLine(primary, Offset(x, 0f), Offset(x, y), strokeWidth = w)
            drawLine(future, Offset(x, y), Offset(x, size.height), strokeWidth = w)
            drawCircle(bg, radius = 7.dp.toPx(), center = Offset(x, y))
            drawCircle(primary, radius = 5.dp.toPx(), center = Offset(x, y))
        }
        Text(
            text,
            style = MaterialTheme.typography.labelMedium,
            color = primary,
            fontWeight = FontWeight.SemiBold,
            modifier = Modifier.align(Alignment.CenterVertically).weight(1f).padding(vertical = 6.dp),
        )
    }
}

@Composable
private fun CrossingsHeader(state: Load<List<Crossing>>?, automatic: Boolean, live: Boolean, onLoad: () -> Unit) {
    Row(Modifier.fillMaxWidth().padding(bottom = 8.dp), verticalAlignment = Alignment.CenterVertically) {
        Column(Modifier.weight(1f)) {
            Text(
                when (state) {
                    null -> "Cruzamentos e ultrapassagens"
                    is Load.Loading -> "A procurar cruzamentos…"
                    is Load.Error -> "Não foi possível calcular"
                    is Load.Ok -> if (state.value.isEmpty()) "Sem cruzamentos previstos" else "${state.value.size} cruzamento(s) / ultrapassagem(ns)"
                },
                style = MaterialTheme.typography.bodyMedium,
            )
            if (automatic && state is Load.Ok && state.value.isNotEmpty()) {
                Text(
                    if (live) "Previstos com os atrasos atuais (estimativa)" else "Pelo horário",
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }
        }
        when {
            state is Load.Loading -> pt.carril.app.ui.components.CarrilLoader(size = 32.dp)
            !automatic || state is Load.Error ->
                androidx.compose.material3.TextButton(onClick = onLoad) { Text(if (state == null) "Ver" else "Atualizar") }
        }
    }
}

@Composable
private fun CrossingLine(cr: Crossing, otherDelay: Int?, myDelay: Int?, onClick: () -> Unit) {
    val dependsLate = otherDelay != null && otherDelay - (myDelay ?: 0) > 120 && otherDelay > 180
    val color = if (dependsLate) SmallDelay else MaterialTheme.colorScheme.onSurfaceVariant
    Row(
        Modifier
            .padding(top = 4.dp)
            .clip(MaterialTheme.shapes.extraSmall)
            .background(color.copy(alpha = 0.10f))
            .clickable(onClick = onClick)
            .padding(horizontal = 8.dp, vertical = 4.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Icon(
            if (cr.opposite) Icons.Outlined.SwapHoriz else Icons.Outlined.FastForward,
            null,
            Modifier.size(14.dp),
            tint = color,
        )
        Spacer(Modifier.width(6.dp))
        Text(
            buildString {
                append(if (cr.opposite) "Cruza com " else "Ultrapassagem com ")
                append(cr.otherTrain)
                append(" (").append(cr.category.short).append(")")
                if (cr.atPassing || cr.plannedStation != null) append(" em ").append(cr.stationName)
                append(" · ").append(cr.otherTime)
                if (otherDelay != null && otherDelay > 60) append(" · ").append(TimeUtils.formatDelaySeconds(otherDelay))
                when {
                    cr.tracks >= 4 -> append(" · via quádrupla")
                    cr.tracks >= 2 -> append(" · via dupla")
                    cr.waitMinutes != null && cr.waitMinutes >= 1 -> append(" · espera ~${cr.waitMinutes} min")
                }
                if (cr.plannedStation != null) append(" · pelo horário seria em ${cr.plannedStation}")
                if (dependsLate) append(" · pode atrasar este comboio")
            },
            style = MaterialTheme.typography.labelMedium,
            color = color,
        )
    }
}


/** Percurso do comboio pela via: traçado oficial do GTFS, quando existe (mais fiável); senão, encaminhamento pela rede OSM. */
internal suspend fun buildTrainPath(
    c: pt.carril.app.AppContainer,
    schedule: TrainSchedule,
    g: RailGraph?,
    st: List<LiveStation>,
    gt: GtfsTripDetail?,
): TrainPath? {
    // Traçado oficial do GTFS, quando existe (mais fiável); senão, encaminhamento pela rede OSM.
    val shape = gt?.shapeId?.let { c.timetable.shape(it) }.orEmpty()
    return withContext(Dispatchers.Default) {
        fun key(n: String) = java.text.Normalizer.normalize(n.lowercase(), java.text.Normalizer.Form.NFD)
            .replace(Regex("\\p{M}+"), "").replace(Regex("[^a-z0-9]+"), " ").trim()
        val byName = st.filter { it.latitude != null && it.longitude != null }.associateBy { key(it.name) }
        val stops = schedule.stops.map { stop ->
            val byCode = c.live.station(stop.nodeId)
            val station = byCode ?: byName[key(stop.name)]
            TrainRouter.Stop(
                stop.stationCode,
                // Estação de passageiros (pelo código ou pelo nome) ou, para mercadorias/serviço,
                // o ponto do OSM com o mesmo nome (terminais, bifurcações…).
                if (station?.latitude != null && station.longitude != null) LatLon(station.latitude, station.longitude)
                else g?.pointNamed(stop.name),
                station?.railways.orEmpty(),
                approx = byCode?.latitude == null,
            )
        }
        val points = st.mapNotNull { s ->
            if (s.latitude != null && s.longitude != null) TrainRouter.StationPoint(s.code, s.name, LatLon(s.latitude, s.longitude), s.railways) else null
        }
        (if (shape.size >= 2) TrainRouter.fromShape(shape, stops, points, g) else null)
            ?: TrainRouter.route(g, stops, points)
    }
}
