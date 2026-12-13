package pt.carril.app.follow

import android.Manifest
import android.annotation.SuppressLint
import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.app.Service
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.content.pm.ServiceInfo
import android.location.Location
import android.location.LocationListener
import android.location.LocationManager
import android.media.AudioAttributes
import android.media.RingtoneManager
import android.os.Build
import android.os.IBinder
import android.os.Looper
import android.os.PowerManager
import androidx.core.app.NotificationCompat
import androidx.core.app.NotificationManagerCompat
import androidx.core.app.ServiceCompat
import androidx.core.content.ContextCompat
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch
import pt.carril.app.CarrilApp
import pt.carril.app.MainActivity
import pt.carril.app.R
import pt.carril.app.data.local.MyTrip
import pt.carril.app.data.local.SavedJourney
import pt.carril.app.data.local.SavedLeg
import pt.carril.app.data.local.SavedStop
import pt.carril.app.data.local.TripRecord
import pt.carril.app.data.model.LiveVehicle
import pt.carril.app.data.model.ServiceCategory
import pt.carril.app.data.model.TrainSchedule
import pt.carril.app.data.model.VehicleStatus
import pt.carril.app.data.rail.TransferStatus
import pt.carril.app.data.rail.TripMath
import pt.carril.app.data.rail.TripPosition
import pt.carril.app.data.rail.TripStop
import pt.carril.app.data.rail.serviceBase
import pt.carril.app.data.repo.alternativeFrom
import pt.carril.app.data.repo.clock
import pt.carril.app.data.repo.legLive
import pt.carril.app.data.repo.toJourney
import pt.carril.app.data.repo.transfers
import pt.carril.app.util.AppJson
import pt.carril.app.util.TimeUtils
import java.time.LocalDate

/** Estado do GPS em "A minha viagem". */
enum class GpsState { DENIED, SEARCHING, ON_BOARD, NOT_ON_BOARD }

/** O que o ecrã "A minha viagem" mostra (calculado pelo serviço). */
data class MyTripLive(
    val trip: MyTrip,
    val legIndex: Int,
    val position: TripPosition,
    /** Paragens do troço atual, com horas planeadas. */
    val stops: List<TripStop>,
    val delaySec: Int?,
    val destName: String,
    /** Chegada prevista ao destino final (segundos desde 1970). */
    val destEta: Long,
    val arrivalPlatform: String?,
    /** Transbordo em risco, com a alternativa (se houver). */
    val risk: String?,
    val offline: Boolean,
    val gps: GpsState,
    val cancelled: Boolean,
    val updatedAt: Long,
    /** À espera do comboio deste troço (ainda não partiu com o utilizador a bordo) (D1). */
    val waiting: Boolean = false,
    /** Ocupação do comboio atual (1 baixa, 2 média, 3 alta). */
    val occupancy: Int? = null,
    /** "Transbordo em X → IR 862 às 10:55 · sobram 7 min" (só quando há troço seguinte). */
    val transfer: String? = null,
) {
    val minutesToDest: Int get() = (((destEta - System.currentTimeMillis() / 1000).coerceAtLeast(0) + 59) / 60).toInt()
    val nextStop: TripStop? get() = position.nextIndex?.let { stops.getOrNull(it) }
    val leg: SavedLeg get() = trip.legs[legIndex]
}

object MyTripState {
    private val _live = MutableStateFlow<MyTripLive?>(null)
    /** Viagem em curso (null se não houver). */
    val live: StateFlow<MyTripLive?> = _live.asStateFlow()
    internal fun set(v: MyTripLive?) { _live.value = v }

    fun start(context: Context, trip: MyTrip) {
        val intent = Intent(context, MyTripService::class.java).putExtra(MyTripService.EXTRA_TRIP, AppJson.encodeToString(MyTrip.serializer(), trip))
        ContextCompat.startForegroundService(context, intent)
    }

    fun stop(context: Context) {
        context.startService(Intent(context, MyTripService::class.java).setAction(MyTripService.ACTION_STOP))
    }

    /** "Saí do comboio": o troço atual fica feito (A2). */
    fun leftTrain(context: Context) {
        context.startService(Intent(context, MyTripService::class.java).setAction(MyTripService.ACTION_LEFT))
    }

    /** "Entrei no <comboio>": o troço em espera começa já (A2). */
    fun boarded(context: Context) {
        context.startService(Intent(context, MyTripService::class.java).setAction(MyTripService.ACTION_BOARDED))
    }

    /** Troço de um comboio entre as paragens [from] e [to] (índices em [s].stops), com horas em segundos. */
    fun legFromSchedule(s: TrainSchedule, date: LocalDate, from: Int, to: Int): SavedLeg {
        val base = serviceBase(date)
        var prev = -1
        var add = 0
        val all = s.stops.map { st ->
            val t = TimeUtils.parseHHmm(st.scheduled)?.let { it.hour * 3600 + it.minute * 60 }
            val sec = t?.let {
                var v = it + add
                if (prev >= 0 && v < prev - 6 * 3600) { add += 86_400; v += 86_400 }
                prev = v
                v
            }
            SavedStop(st.stationCode ?: "ip-${st.nodeId}", st.name, null, sec?.let { base + it }, sec?.let { base + it })
        }
        return SavedLeg(s.trainNumber, s.category.short, s.destination, date.toString(), all.subList(from, to + 1))
    }
}

/**
 * "A minha viagem": acompanha uma viagem em que o utilizador vai a bordo, até ao destino.
 * Usa o tempo real do comboio e, como complemento, o GPS (para confirmar que vai a bordo e afinar a
 * posição). Sem rede, continua pelo horário e pelo último atraso conhecido, e os avisos disparam na mesma.
 */
class MyTripService : Service() {

    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Default)
    private var loop: Job? = null
    private var trip: MyTrip? = null
    private var location: LocationManager? = null
    private var listener: LocationListener? = null
    @Volatile private var lastFix: Location? = null
    private var wakeLock: PowerManager.WakeLock? = null
    private var lastSignature: String? = null
    /** Confirmações manuais (A2): passam à frente da estimativa. */
    private val manualLeft = java.util.concurrent.ConcurrentHashMap.newKeySet<Int>()
    private val manualBoarded = java.util.concurrent.ConcurrentHashMap.newKeySet<Int>()
    /** Acorda o ciclo logo a seguir a uma confirmação manual. */
    private val wake = kotlinx.coroutines.channels.Channel<Unit>(kotlinx.coroutines.channels.Channel.CONFLATED)

    override fun onBind(intent: Intent?): IBinder? = null

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        when (intent?.action) {
            ACTION_STOP -> { finish(arrived = false); return START_NOT_STICKY }
            ACTION_ALARM_OFF -> { NotificationManagerCompat.from(this).cancel(ALARM_ID); return START_STICKY }
            ACTION_LEFT -> {
                MyTripState.live.value?.let { l -> if (!l.waiting) manualLeft += l.legIndex }
                wake.trySend(Unit)
                return START_STICKY
            }
            ACTION_BOARDED -> {
                MyTripState.live.value?.let { l -> if (l.waiting) manualBoarded += l.legIndex }
                wake.trySend(Unit)
                return START_STICKY
            }
        }
        val t = intent?.getStringExtra(EXTRA_TRIP)?.let { runCatching { AppJson.decodeFromString(MyTrip.serializer(), it) }.getOrNull() }
        if (t == null || t.legs.isEmpty() || t.legs.any { it.stops.size < 2 }) {
            if (trip == null) stopSelf()
            return START_NOT_STICKY
        }
        ensureChannels(this)
        FollowService.ensureChannels(this)
        val hasLocation = hasLocationPermission()
        val first = basic(t, "A iniciar a tua viagem…").build()
        val type = when {
            Build.VERSION.SDK_INT < Build.VERSION_CODES.Q -> 0
            hasLocation -> ServiceInfo.FOREGROUND_SERVICE_TYPE_LOCATION
            else -> ServiceInfo.FOREGROUND_SERVICE_TYPE_DATA_SYNC
        }
        ServiceCompat.startForeground(this, ONGOING_ID, first, type)
        if (trip?.key != t.key) { manualLeft.clear(); manualBoarded.clear() }
        trip = t
        if (hasLocation) startGps()
        loop?.cancel()
        loop = scope.launch { run(t) }
        return START_REDELIVER_INTENT
    }

    override fun onTimeout(startId: Int, fgsType: Int) {
        // Android 15+: limite dos serviços dataSync (sem GPS). Fecha a viagem e avisa.
        event("A minha viagem terminou", "O Android limitou o tempo em segundo plano. Volta a ativar se precisares.", alert = true)
        finish(arrived = false)
    }

    override fun onDestroy() {
        stopGps()
        wakeLock?.takeIf { it.isHeld }?.release()
        scope.cancel()
        MyTripState.set(null)
        super.onDestroy()
    }

    // ---------- GPS ----------

    private fun hasLocationPermission() =
        ContextCompat.checkSelfPermission(this, Manifest.permission.ACCESS_FINE_LOCATION) == PackageManager.PERMISSION_GRANTED ||
            ContextCompat.checkSelfPermission(this, Manifest.permission.ACCESS_COARSE_LOCATION) == PackageManager.PERMISSION_GRANTED

    @SuppressLint("MissingPermission")
    private fun startGps() {
        val lm = getSystemService(LocationManager::class.java) ?: return
        val l = LocationListener { fix -> lastFix = fix }
        // Um ponto a cada 30 s (ou 50 m): chega para confirmar que vais a bordo sem gastar muita bateria.
        listOf(LocationManager.GPS_PROVIDER, LocationManager.NETWORK_PROVIDER).forEach { p ->
            runCatching { if (lm.isProviderEnabled(p)) lm.requestLocationUpdates(p, 30_000L, 50f, l, Looper.getMainLooper()) }
        }
        location = lm
        listener = l
    }

    private fun stopGps() {
        listener?.let { l -> runCatching { location?.removeUpdates(l) } }
        listener = null
        lastFix = null
    }

    // ---------- ciclo ----------

    private suspend fun run(t: MyTrip) {
        val c = (application as CarrilApp).container
        val j = SavedJourney(t.key, t.legs).toJourney()
        val fired = HashSet<String>()
        val lastDelay = HashMap<Int, Int>()
        val lastLiveIndex = HashMap<Int, Int>()
        val gpsPassed = HashMap<Int, Int>()
        val knownPlatform = HashMap<Int, String>()
        val riskLegs = HashSet<Int>()
        val riskAlt = HashMap<Int, pt.carril.app.data.rail.Journey?>()
        /** Troços já começados: não voltam a "à espera" se o GPS passar outra vez perto da estação. */
        val startedLegs = HashSet<Int>()
        var stillSince: Long? = null
        var lastPos: Pair<Double, Double>? = null
        var scheduleCheckedAt = 0L
        var riskText: String? = null
        val ref = j.legs.first().serviceDate

        fun stopsOf(i: Int): List<TripStop> = t.legs[i].stops.map { st ->
            val ls = c.live.station(st.code)
            TripStop(st.code, st.name, st.arr, st.dep, ls?.latitude, ls?.longitude)
        }
        val legStops = t.legs.indices.map { stopsOf(it) }

        while (scope.isActive) {
            val s = c.settings.current
            val now = System.currentTimeMillis() / 1000
            try {
                val vehicles = runCatching { c.live.fetchNow() }.getOrNull()
                val online = vehicles != null
                runCatching { c.timetable.refreshCancelled() }
                val cancelledToday = c.timetable.cancelledToday.value.orEmpty().map { it.train }.toSet()
                val lives = j.legs.map { legLive(it, vehicles.orEmpty(), cancelledToday) }
                fun vehicleOf(i: Int): LiveVehicle? = vehicles?.firstOrNull {
                    it.trainNumber == t.legs[i].train &&
                        (TimeUtils.parseRunDate(it.runDate)?.let { d -> d.toString() == t.legs[i].serviceDate } ?: true)
                }

                // GPS: estação por onde passaste em cada troço.
                val fix = lastFix?.takeIf { System.currentTimeMillis() - it.time < 5 * 60_000 }
                if (fix != null) t.legs.indices.forEach { i ->
                    TripMath.nearestStop(legStops[i], fix.latitude, fix.longitude)?.let { k -> gpsPassed[i] = maxOf(gpsPassed[i] ?: -1, k) }
                }

                // Posição em cada troço; o troço atual é o primeiro que ainda não chegou ao fim.
                val waitingLegs = HashSet<Int>()
                val positions = ArrayList<TripPosition>()
                for (i in t.legs.indices) positions += run {
                    val v = vehicleOf(i)
                    v?.delaySeconds?.let { lastDelay[i] = it }
                    TripMath.indexOf(legStops[i], v?.lastStation)?.let { lastLiveIndex[i] = it }
                    val st = legStops[i]
                    val endIn = { (st.last().arr ?: st.last().dep ?: now) + (lastDelay[i] ?: 0) - now }
                    if (i in manualLeft) return@run TripPosition(st.lastIndex, null, null, 0, 1f)
                    // À espera na estação (ex.: no transbordo): só parte com a hora E com o GPS a andar (D1).
                    val first = st.first()
                    val movedAway = fix?.let { f ->
                        if (first.lat == null || first.lon == null) null
                        else TripMath.haversineKm(f.latitude, f.longitude, first.lat, first.lon) > 1.0
                    }
                    // Só se avalia a partida depois de acabado o troço anterior (no transbordo).
                    val prevDone = i == 0 || positions[i - 1].passedIndex >= legStops[i - 1].lastIndex
                    if (i !in startedLegs && i !in manualBoarded && (!prevDone || !TripMath.departed(st, lastDelay[i] ?: 0, now, gpsPassed[i], movedAway))) {
                        waitingLegs += i
                        return@run TripPosition(-1, 0, 1, endIn().coerceAtLeast(0), 0f)
                    }
                    startedLegs += i
                    val fresh = v != null && (v.status.isRunning || v.status == VehicleStatus.COMPLETED)
                    TripMath.estimate(
                        st, lastDelay[i] ?: 0, now,
                        liveIndex = if (v?.status == VehicleStatus.COMPLETED) st.lastIndex else lastLiveIndex[i],
                        liveFresh = fresh, gpsIndex = gpsPassed[i],
                    )
                }
                val cur = t.legs.indices.firstOrNull { positions[it].passedIndex < legStops[it].lastIndex }
                if (cur == null) {
                    event("Chegaste a ${t.legs.last().stops.last().name}", "Fim da tua viagem.", alert = false)
                    finish(arrived = true, positions = positions, lastDelay = lastDelay, riskLegs = riskLegs)
                    return
                }
                val leg = t.legs[cur]
                val stops = legStops[cur]
                val pos = positions[cur]
                val v = vehicleOf(cur)
                val delay = lastDelay[cur]
                val name = "${ServiceCategory.from(leg.category).short} ${leg.train}"
                val isLastLeg = cur == t.legs.lastIndex
                val legEnd = stops.last()
                val destEta = (t.legs.last().stops.last().arr ?: 0L) + (lastDelay[t.legs.lastIndex] ?: if (isLastLeg) delay ?: 0 else 0)

                // GPS: vais mesmo neste comboio?
                val gps = when {
                    !hasLocationPermission() -> GpsState.DENIED
                    fix == null -> GpsState.SEARCHING
                    v != null && v.hasPosition && !v.positionEstimated -> {
                        val km = TripMath.haversineKm(fix.latitude, fix.longitude, v.latitude!!, v.longitude!!)
                        if (km <= 2.0) GpsState.ON_BOARD else if (km >= 6.0) GpsState.NOT_ON_BOARD else GpsState.SEARCHING
                    }
                    else -> GpsState.SEARCHING
                }

                // Comboio suprimido
                if (lives[cur].cancelled && fired.add("cancel-$cur")) {
                    val from = stops.getOrNull(pos.passedIndex.coerceAtLeast(0)) ?: stops.first()
                    val alt = runCatching { alternativeFrom(c.timetable, j, from.code, now, s) }.getOrNull()
                    event("$name suprimido", "O comboio não vai fazer o resto do percurso." + altText(alt, ref), alert = true)
                }

                // Mudança de percurso (de 3 em 3 min, com rede): o comboio deixou de parar no teu destino?
                if (online && System.currentTimeMillis() - scheduleCheckedAt > 3 * 60_000) {
                    scheduleCheckedAt = System.currentTimeMillis()
                    val sched = runCatching { c.rail.train(leg.train, LocalDate.parse(leg.serviceDate)) }.getOrNull()
                    if (sched != null && sched.stops.isNotEmpty()) {
                        val target = sched.stops.firstOrNull { TripMath.normCode(it.stationCode) == TripMath.normCode(legEnd.code) }
                        if ((target == null || target.suppressed) && fired.add("route-$cur")) {
                            event("$name já não para em ${legEnd.name}", sched.situation ?: "O percurso foi alterado. Confirma na estação.", alert = true)
                        }
                    }
                }

                // Linha de chegada: a do tempo real quando a próxima paragem é a do fim do troço.
                val approachingEnd = pos.nextIndex == stops.lastIndex
                val livePlatform = v?.platform?.takeIf { approachingEnd }
                val planned = leg.stops.last().platform
                val known = knownPlatform[cur] ?: planned
                if (livePlatform != null) {
                    if (known != null && known != livePlatform && fired.add("plat-$cur-$livePlatform")) {
                        event("Mudança de linha em ${legEnd.name}", "$name chega à linha $livePlatform (era a $known).", alert = true)
                    }
                    knownPlatform[cur] = livePlatform
                }
                val arrivalPlatform = knownPlatform[cur] ?: planned

                // Parado muito tempo entre estações
                val vp = v?.takeIf { it.hasPosition && !it.positionEstimated }?.let { it.latitude!! to it.longitude!! }
                val moved = vp != null && lastPos != null && TripMath.haversineKm(vp.first, vp.second, lastPos!!.first, lastPos!!.second) > 0.04
                val stopped = v != null && v.status.isRunning && v.status != VehicleStatus.AT_STATION && v.status != VehicleStatus.AT_ORIGIN &&
                    ((v.speedKmh ?: 1.0) < 1.0 || (vp != null && lastPos != null && !moved))
                if (stopped) {
                    if (stillSince == null) stillSince = System.currentTimeMillis()
                    val min = ((System.currentTimeMillis() - stillSince!!) / 60_000).toInt()
                    if (min >= s.stationaryMinutes && fired.add("still-$cur-${stillSince}")) {
                        val after = stops.getOrNull(pos.passedIndex)?.name?.let { " depois de $it" } ?: ""
                        event("$name parado há $min min", "Fora de uma estação$after.", alert = true)
                    }
                } else {
                    stillSince = null
                }
                if (vp != null) lastPos = vp

                // Transbordos em risco (com a alternativa)
                riskText = null
                transfers(j, lives, s.minTransferMin * 60).forEachIndexed { i, tr ->
                    if (i < cur) return@forEachIndexed
                    if (tr.status == TransferStatus.AT_RISK) {
                        riskLegs += i
                        val a = j.legs[i]
                        val b = j.legs[i + 1]
                        val d = (lastDelay[i] ?: 0).coerceAtLeast(0)
                        // A alternativa calcula-se uma vez por transbordo (o planeador é pesado).
                        val alt = if (riskAlt.containsKey(i)) riskAlt[i] else runCatching { alternativeFrom(c.timetable, j, a.to.code, a.arr + d, s) }.getOrNull().also { riskAlt[i] = it }
                        val text = "Com ${d / 60} min de atraso, perdes o ${ServiceCategory.from(b.category).short} ${b.train} das ${clock(b.dep, ref)} em ${a.to.name}." + altText(alt, ref)
                        riskText = text
                        if (fired.add("risk-$i")) event("Transbordo em risco em ${a.to.name}", text, alert = true)
                    }
                }

                // Avisos de chegada (destino e transbordos)
                val endLabel = if (isLastLeg) legEnd.name else "${legEnd.name} (transbordo)"
                if (pos.secondsToEnd <= s.myTripApproachMin * 60 && pos.passedIndex >= 0 && fired.add("approach-$cur")) {
                    event("Chegas a $endLabel em ${(pos.secondsToEnd + 59) / 60} min", listOfNotNull(arrivalPlatform?.let { "Linha $it" }, delayText(delay)).joinToString(" · "), alert = false)
                }
                if (approachingEnd && pos.passedIndex == stops.lastIndex - 1 && fired.add("next-$cur")) {
                    event("Próxima paragem: a tua", "$endLabel${arrivalPlatform?.let { " · linha $it" } ?: ""}", alert = true)
                }
                if (s.myTripAlarmOn && pos.passedIndex >= 0 && pos.secondsToEnd <= s.myTripAlarmMin * 60 && fired.add("alarm-$cur")) {
                    alarm("Acorda: ${legEnd.name} em ${(pos.secondsToEnd + 59) / 60} min", if (isLastLeg) "Estás a chegar ao teu destino." else "Estás a chegar ao transbordo.")
                }
                // Perto de um aviso: garante que o telemóvel não adormece o temporizador.
                holdWake(pos.secondsToEnd <= (maxOf(s.myTripApproachMin, if (s.myTripAlarmOn) s.myTripAlarmMin else 0) + 10) * 60L)

                // Linha de transbordo: comboio seguinte e minutos que sobram com o atraso atual.
                val transferText = if (isLastLeg) null else {
                    val nextLeg = t.legs[cur + 1]
                    val nextDep = nextLeg.stops.first().dep ?: nextLeg.stops.first().arr
                    val arrive = (legEnd.arr ?: legEnd.dep ?: 0L) + (delay ?: 0).coerceAtLeast(0)
                    val margin = nextDep?.let { ((it + (lastDelay[cur + 1] ?: 0).coerceAtLeast(0) - arrive) / 60).toInt() }
                    "Transbordo em ${legEnd.name} → ${ServiceCategory.from(nextLeg.category).short} ${nextLeg.train}" +
                        (nextDep?.let { " às ${clock(it, ref)}" } ?: "") +
                        (margin?.let { if (it >= 0) " · sobram $it min" else " · em risco" } ?: "")
                }
                val live = MyTripLive(
                    trip = t, legIndex = cur, position = pos, stops = stops, delaySec = delay,
                    destName = t.legs.last().stops.last().name, destEta = destEta,
                    arrivalPlatform = arrivalPlatform, risk = riskText, offline = !online, gps = gps,
                    cancelled = lives[cur].cancelled, updatedAt = System.currentTimeMillis(),
                    waiting = cur in waitingLegs, occupancy = v?.occupancy, transfer = transferText,
                )
                MyTripState.set(live)
                ongoing(live)
                // Partilha em direto (se estiver ligada): no máximo uma vez por minuto.
                TripShare.push(this@MyTripService, c, live, v?.latitude, v?.longitude)
            } catch (e: CancellationException) {
                throw e
            } catch (_: Throwable) {
                // Qualquer falha: tenta de novo no ciclo seguinte.
            }
            // Mais frequente perto do fim do troço.
            val near = MyTripState.live.value?.position?.secondsToEnd?.let { it < 15 * 60 } == true
            kotlinx.coroutines.withTimeoutOrNull(if (near) 10_000L else 20_000L) { wake.receive() }
        }
    }

    private fun holdWake(on: Boolean) {
        if (on) {
            val wl = wakeLock ?: (getSystemService(PowerManager::class.java))
                ?.newWakeLock(PowerManager.PARTIAL_WAKE_LOCK, "CarrilPT:minhaviagem")?.also { wakeLock = it }
            if (wl != null && !wl.isHeld) wl.acquire(25 * 60_000L)
        } else {
            wakeLock?.takeIf { it.isHeld }?.release()
        }
    }

    /** Termina a viagem e guarda no histórico o que foi feito. */
    private fun finish(
        arrived: Boolean,
        positions: List<TripPosition>? = null,
        lastDelay: Map<Int, Int> = emptyMap(),
        riskLegs: Set<Int> = emptySet(),
    ) {
        val t = trip
        val live = MyTripState.live.value
        if (t != null) {
            val c = (application as CarrilApp).container
            val records = t.legs.indices.mapNotNull { i ->
                val leg = t.legs[i]
                // Até onde foste neste troço: tudo se chegaste; senão, a última paragem feita.
                val upTo = when {
                    arrived -> leg.stops.lastIndex
                    positions != null -> positions[i].passedIndex
                    live != null && i < live.legIndex -> leg.stops.lastIndex
                    live != null && i == live.legIndex -> live.position.passedIndex
                    else -> -1
                }
                if (upTo < 1) return@mapNotNull null
                val part = leg.stops.subList(0, upTo + 1)
                val km = TripMath.distanceKm(part.map { st -> c.live.station(st.code).let { TripStop(st.code, st.name, st.arr, st.dep, it?.latitude, it?.longitude) } })
                TripRecord(
                    train = leg.train, category = leg.category, date = leg.serviceDate,
                    fromCode = part.first().code, fromName = part.first().name,
                    toCode = part.last().code, toName = part.last().name,
                    depPlanned = part.first().dep ?: part.first().arr ?: 0L, arrPlanned = part.last().arr ?: part.last().dep ?: 0L,
                    arrDelaySec = (lastDelay[i] ?: live?.delaySec?.takeIf { live.legIndex == i }),
                    km = km, journeyKey = t.journeyKey, transferAtRisk = i in riskLegs,
                )
            }
            if (records.isNotEmpty()) (application as CarrilApp).container.appScope.launch { c.local.addTrips(records) }
        }
        trip = null
        TripShare.stop(this, (application as CarrilApp).container)
        loop?.cancel()
        stopGps()
        wakeLock?.takeIf { it.isHeld }?.release()
        MyTripState.set(null)
        ServiceCompat.stopForeground(this, ServiceCompat.STOP_FOREGROUND_REMOVE)
        stopSelf()
    }

    // ---------- notificações ----------

    private fun openIntent(): PendingIntent = PendingIntent.getActivity(
        this, 7_700,
        Intent(this, MainActivity::class.java).putExtra(MainActivity.EXTRA_OPEN_ROUTE, ROUTE)
            .addFlags(Intent.FLAG_ACTIVITY_SINGLE_TOP or Intent.FLAG_ACTIVITY_CLEAR_TOP),
        PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT,
    )

    private fun stopIntent(): PendingIntent = PendingIntent.getService(
        this, 7_701, Intent(this, MyTripService::class.java).setAction(ACTION_STOP),
        PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT,
    )

    private fun actionIntent(action: String, code: Int): PendingIntent = PendingIntent.getService(
        this, code, Intent(this, MyTripService::class.java).setAction(action),
        PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT,
    )

    /** Botões da notificação (A2): "Saí do comboio" a bordo, "Entrei no …" à espera, e "Parar viagem". */
    private fun actions(l: MyTripLive?): List<Pair<String, PendingIntent>> = listOfNotNull(
        l?.takeIf { !it.waiting }?.let { "Saí do comboio" to actionIntent(ACTION_LEFT, 7_703) },
        l?.takeIf { it.waiting }?.let { "Entrei no ${ServiceCategory.from(it.leg.category).short} ${it.leg.train}" to actionIntent(ACTION_BOARDED, 7_704) },
        "Parar viagem" to stopIntent(),
    )

    private fun basic(t: MyTrip, text: String, l: MyTripLive? = null) = NotificationCompat.Builder(this, CHANNEL_TRIP)
        .setSmallIcon(R.drawable.ic_stat_carril)
        .setContentTitle("A minha viagem · ${t.legs.last().stops.last().name}")
        .setContentText(text)
        .setOngoing(true)
        .setOnlyAlertOnce(true)
        .setSilent(true)
        .setShowWhen(false)
        .setColor(0xFF0F766E.toInt())
        .setCategory(NotificationCompat.CATEGORY_NAVIGATION)
        .setVisibility(NotificationCompat.VISIBILITY_PUBLIC)
        .setContentIntent(openIntent())
        .setForegroundServiceBehavior(NotificationCompat.FOREGROUND_SERVICE_IMMEDIATE)
        .also { b -> actions(l).forEach { (label, pi) -> b.addAction(0, label, pi) } }

    /** Texto da notificação: igual ao de seguir o comboio atual, com a linha do transbordo (A1). */
    private data class TripText(val title: String, val collapsed: String, val lines: List<String>, val subText: String?, val short: String)

    private fun tripText(l: MyTripLive): TripText {
        val ref = LocalDate.parse(l.trip.legs.first().serviceDate)
        val leg = l.leg
        val n = l.trip.legs.size
        val name = "${ServiceCategory.from(leg.category).short} ${leg.train}"
        val title = name + (if (n > 1) " · troço ${l.legIndex + 1} de $n" else "")
        val d = (l.delaySec ?: 0).coerceAtLeast(0)
        val delayTxt = delayText(l.delaySec)
        if (l.waiting) {
            val first = leg.stops.first()
            val dep = (first.dep ?: first.arr)?.let { clock(it + d, ref) } ?: "--:--"
            val wait = "À espera do $name, sai às $dep" + (first.platform?.let { " da linha $it" } ?: "")
            return TripText(
                title = title,
                collapsed = wait,
                lines = listOfNotNull(wait, "${first.name} → ${leg.stops.last().name}", delayTxt?.let { "Atraso: $it" }),
                subText = delayTxt,
                short = dep,
            )
        }
        val next = l.nextStop
        val nextLine = next?.let { st -> "Próxima: ${st.name} às ${clock((st.arr ?: st.dep ?: 0L) + d, ref)}" + (delayTxt?.let { " · $it" } ?: "") }
        val end = leg.stops.last()
        val planned = (end.arr ?: end.dep)?.let { clock(it, ref) }
        val eta = (end.arr ?: end.dep)?.let { clock(it + d, ref) }
        val arrival = eta?.let { "Chegada a ${end.name} às $it" + (if (d > 60 && planned != null && planned != eta) " (planeada $planned)" else "") }
        val occupancy = when (l.occupancy) { 1 -> "Ocupação baixa"; 2 -> "Ocupação média"; 3 -> "Ocupação alta"; else -> null }
        val lines = listOfNotNull(
            if (l.cancelled) "Comboio suprimido" else nextLine,
            "${leg.stops.first().name} → ${end.name}" + (l.arrivalPlatform?.let { " · linha $it" } ?: ""),
            occupancy,
            arrival,
            l.transfer,
            l.risk,
            if (l.offline) "Sem rede: estimado pelo horário" else null,
        )
        return TripText(
            title = title,
            collapsed = listOfNotNull(if (l.cancelled) "Comboio suprimido" else nextLine ?: arrival).joinToString(" · "),
            lines = lines,
            subText = delayTxt,
            short = "${l.minutesToDest} min",
        )
    }

    /**
     * Notificação fixa da viagem (ecrã bloqueado): o mesmo conteúdo da de seguir o comboio atual,
     * mais o transbordo. No Android 16+ é uma "atualização em direto". Só é reenviada quando muda.
     */
    private fun ongoing(l: MyTripLive) {
        val tt = tripText(l)
        val overall = overallProgress(l)
        val legDone = if (l.waiting) 0 else (l.position.atIndex ?: l.position.passedIndex) + 1
        val signature = "${tt.title}|${tt.lines}|${l.waiting}|$legDone|${(overall * 100).toInt()}"
        if (signature == lastSignature) return
        lastSignature = signature

        val n: Notification = if (Build.VERSION.SDK_INT >= 36) {
            liveUpdate(l, tt, overall)
        } else {
            basic(l.trip, tt.collapsed, l)
                .setContentTitle(tt.title)
                .setSubText(tt.subText)
                .setStyle(NotificationCompat.InboxStyle().also { st -> tt.lines.forEach { st.addLine(it) } })
                .setProgress(l.stops.size, legDone.coerceIn(0, l.stops.size), false)
                .build()
        }
        notify(ONGOING_ID, n)
    }

    /**
     * Progresso total (0..1) pelo tempo planeado de toda a viagem. À espera de um comboio, fica
     * parado no ponto onde o anterior chegou (o ponto do transbordo), em vez de avançar com o relógio.
     */
    private fun overallProgress(l: MyTripLive): Float {
        val legs = l.trip.legs
        val start = legs.first().stops.first().dep ?: return 0f
        val end = legs.last().stops.last().arr ?: return 0f
        val now = if (l.waiting) legs.getOrNull(l.legIndex - 1)?.stops?.last()?.arr ?: start
            else System.currentTimeMillis() / 1000 - (l.delaySec ?: 0).coerceAtLeast(0)
        return if (end <= start) 1f else ((now - start).toFloat() / (end - start)).coerceIn(0f, 1f)
    }

    @androidx.annotation.RequiresApi(36)
    private fun liveUpdate(l: MyTripLive, tt: TripText, overall: Float): Notification {
        val legs = l.trip.legs
        val total = ((legs.last().stops.last().arr ?: 0L) - (legs.first().stops.first().dep ?: 0L)).coerceAtLeast(1L)
        val mint = 0xFF6FD3BF.toInt()
        val style = Notification.ProgressStyle()
            .setStyledByProgress(true)
            .setProgressSegments(legs.map { leg ->
                val len = ((leg.stops.last().arr ?: 0L) - (leg.stops.first().dep ?: 0L)).coerceAtLeast(60L)
                Notification.ProgressStyle.Segment((len * 1000 / total).toInt().coerceAtLeast(1)).setColor(mint)
            })
            .setProgressPoints(legs.dropLast(1).map { leg ->
                Notification.ProgressStyle.Point(((((leg.stops.last().arr ?: 0L) - (legs.first().stops.first().dep ?: 0L)) * 1000 / total).toInt()).coerceIn(1, 999))
            })
            .setProgress((overall * 1000).toInt())
        val b = Notification.Builder(this, CHANNEL_TRIP)
            .setSmallIcon(R.drawable.ic_stat_carril)
            .setContentTitle(tt.title)
            .setContentText(tt.lines.joinToString("\n").ifBlank { tt.collapsed })
            .setSubText(tt.subText)
            .setOngoing(true)
            .setOnlyAlertOnce(true)
            .setCategory(Notification.CATEGORY_NAVIGATION)
            .setVisibility(Notification.VISIBILITY_PUBLIC)
            .setContentIntent(openIntent())
            .setStyle(style)
            .setForegroundServiceBehavior(Notification.FOREGROUND_SERVICE_IMMEDIATE)
        actions(l).forEach { (label, pi) -> b.addAction(Notification.Action.Builder(null, label, pi).build()) }
        // Pedido de "atualização em direto" e texto curto para a barra de estado (Android 16).
        b.extras.putBoolean("android.requestPromotedOngoing", true)
        b.extras.putString("android.shortCriticalText", tt.short)
        return b.build()
    }

    private fun event(title: String, text: String, alert: Boolean) {
        NotificationLog.add(this, NotificationLog.Kind.TRIP, title, text, main = alert, group = "mytrip:${pt.carril.app.util.TimeUtils.today()}", route = ROUTE)
        val n = NotificationCompat.Builder(this, FollowService.eventsChannel(this))
            .setSmallIcon(R.drawable.ic_stat_carril)
            .setContentTitle(title)
            .setContentText(text)
            .setStyle(NotificationCompat.BigTextStyle().bigText(text))
            .setAutoCancel(true)
            .setVisibility(NotificationCompat.VISIBILITY_PUBLIC)
            .setPriority(if (alert) NotificationCompat.PRIORITY_HIGH else NotificationCompat.PRIORITY_DEFAULT)
            .setContentIntent(openIntent())
            .build()
        notify(EVENT_ID + (System.currentTimeMillis() % 500).toInt(), n)
    }

    /** Alarme forte: som de alarme e vibração repetidos até carregares em "Acordei". */
    private fun alarm(title: String, text: String) {
        val off = PendingIntent.getService(
            this, 7_702, Intent(this, MyTripService::class.java).setAction(ACTION_ALARM_OFF),
            PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT,
        )
        val native = !FollowService.appSounds(this)
        val n = NotificationCompat.Builder(this, if (native) CHANNEL_ALARM_NATIVE else CHANNEL_ALARM)
            .setSmallIcon(R.drawable.ic_stat_carril)
            .setContentTitle(title)
            .setContentText(text)
            .setCategory(NotificationCompat.CATEGORY_ALARM)
            .setPriority(NotificationCompat.PRIORITY_MAX)
            .setVisibility(NotificationCompat.VISIBILITY_PUBLIC)
            .setSound(if (native) RingtoneManager.getDefaultUri(RingtoneManager.TYPE_ALARM) else whistleUri(this)) // Android 7 e anteriores (no 8+ vem do canal)
            .setVibrate(VIBRATION)
            .setContentIntent(openIntent())
            .setDeleteIntent(off)
            .addAction(0, "Acordei", off)
            .build()
        n.flags = n.flags or Notification.FLAG_INSISTENT
        notify(ALARM_ID, n)
    }

    private fun notify(id: Int, n: Notification) {
        if (Build.VERSION.SDK_INT >= 33 &&
            ContextCompat.checkSelfPermission(this, Manifest.permission.POST_NOTIFICATIONS) != PackageManager.PERMISSION_GRANTED
        ) return
        runCatching { NotificationManagerCompat.from(this).notify(id, n) }
    }

    private fun delayText(sec: Int?): String? = when {
        sec == null -> null
        sec <= 60 -> "a horas"
        else -> TimeUtils.formatDelaySeconds(sec)
    }

    private fun altText(alt: pt.carril.app.data.rail.Journey?, ref: LocalDate): String = alt?.let { a ->
        val first = a.legs.first()
        " Alternativa: ${ServiceCategory.from(first.category).short} ${first.train} às ${clock(a.dep, ref)}, chegada às ${clock(a.arr, ref)}."
    } ?: ""

    companion object {
        const val EXTRA_TRIP = "trip"
        const val ACTION_STOP = "pt.carril.app.mytrip.STOP"
        const val ACTION_ALARM_OFF = "pt.carril.app.mytrip.ALARM_OFF"
        const val ACTION_LEFT = "pt.carril.app.mytrip.LEFT"
        const val ACTION_BOARDED = "pt.carril.app.mytrip.BOARDED"
        /** Ecrã "A minha viagem" (também na lista de ecrãs que as notificações podem abrir). */
        const val ROUTE = "mytrip"
        const val CHANNEL_TRIP = "my_trip"
        // v2: canal novo com o apito como som (o som de um canal não muda depois de criado)
        const val CHANNEL_ALARM = "my_trip_alarm_v2"
        const val CHANNEL_ALARM_NATIVE = "my_trip_alarm_nativo"

        /** Som do alarme insistente: apito do comboio (res/raw/apito.mp3). */
        fun whistleUri(context: Context): android.net.Uri = android.net.Uri.parse("android.resource://${context.packageName}/${R.raw.apito}")
        private const val ONGOING_ID = 7100
        private const val ALARM_ID = 7200
        private const val EVENT_ID = 7300
        private val VIBRATION = longArrayOf(0, 800, 400, 800, 400, 800)

        fun ensureChannels(context: Context) {
            if (Build.VERSION.SDK_INT < Build.VERSION_CODES.O) return
            val nm = context.getSystemService(NotificationManager::class.java) ?: return
            nm.createNotificationChannel(
                NotificationChannel(CHANNEL_TRIP, "A minha viagem", NotificationManager.IMPORTANCE_LOW).apply {
                    description = "Próxima paragem, minutos até ao destino e atraso, no ecrã bloqueado"
                    setShowBadge(false)
                    lockscreenVisibility = Notification.VISIBILITY_PUBLIC
                }
            )
            nm.deleteNotificationChannel("my_trip_alarm")
            nm.createNotificationChannel(
                NotificationChannel(CHANNEL_ALARM, "Alarme de chegada", NotificationManager.IMPORTANCE_HIGH).apply {
                    description = "Apita e vibra até carregares em \"Acordei\" (para quem adormece)"
                    setSound(
                        whistleUri(context),
                        AudioAttributes.Builder().setUsage(AudioAttributes.USAGE_ALARM).setContentType(AudioAttributes.CONTENT_TYPE_SONIFICATION).build(),
                    )
                    enableVibration(true)
                    vibrationPattern = VIBRATION
                    lockscreenVisibility = Notification.VISIBILITY_PUBLIC
                    setBypassDnd(false)
                }
            )
            nm.createNotificationChannel(
                NotificationChannel(CHANNEL_ALARM_NATIVE, "Alarme de chegada (sons do telemóvel)", NotificationManager.IMPORTANCE_HIGH).apply {
                    description = "Toca o alarme do telemóvel e vibra até carregares em \"Acordei\""
                    setSound(
                        RingtoneManager.getDefaultUri(RingtoneManager.TYPE_ALARM),
                        AudioAttributes.Builder().setUsage(AudioAttributes.USAGE_ALARM).setContentType(AudioAttributes.CONTENT_TYPE_SONIFICATION).build(),
                    )
                    enableVibration(true)
                    vibrationPattern = VIBRATION
                    lockscreenVisibility = Notification.VISIBILITY_PUBLIC
                }
            )
        }
    }
}
