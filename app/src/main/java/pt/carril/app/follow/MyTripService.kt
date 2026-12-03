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

    override fun onBind(intent: Intent?): IBinder? = null

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        when (intent?.action) {
            ACTION_STOP -> { finish(arrived = false); return START_NOT_STICKY }
            ACTION_ALARM_OFF -> { NotificationManagerCompat.from(this).cancel(ALARM_ID); return START_STICKY }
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
                val positions = t.legs.indices.map { i ->
                    val v = vehicleOf(i)
                    v?.delaySeconds?.let { lastDelay[i] = it }
                    TripMath.indexOf(legStops[i], v?.lastStation)?.let { lastLiveIndex[i] = it }
                    val fresh = v != null && (v.status.isRunning || v.status == VehicleStatus.COMPLETED)
                    val pos = TripMath.estimate(
                        legStops[i], lastDelay[i] ?: 0, now,
                        liveIndex = if (v?.status == VehicleStatus.COMPLETED) legStops[i].lastIndex else lastLiveIndex[i],
                        liveFresh = fresh, gpsIndex = gpsPassed[i],
                    )
                    pos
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

                val live = MyTripLive(
                    trip = t, legIndex = cur, position = pos, stops = stops, delaySec = delay,
                    destName = t.legs.last().stops.last().name, destEta = destEta,
                    arrivalPlatform = arrivalPlatform, risk = riskText, offline = !online, gps = gps,
                    cancelled = lives[cur].cancelled, updatedAt = System.currentTimeMillis(),
                )
                MyTripState.set(live)
                ongoing(live)
            } catch (e: CancellationException) {
                throw e
            } catch (_: Throwable) {
                // Qualquer falha: tenta de novo no ciclo seguinte.
            }
            // Mais frequente perto do fim do troço.
            val near = MyTripState.live.value?.position?.secondsToEnd?.let { it < 15 * 60 } == true
            delay(if (near) 10_000L else 20_000L)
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

    private fun basic(t: MyTrip, text: String) = NotificationCompat.Builder(this, CHANNEL_TRIP)
        .setSmallIcon(R.drawable.ic_stat_carril)
        .setContentTitle("A minha viagem · ${t.legs.last().stops.last().name}")
        .setContentText(text)
        .setOngoing(true)
        .setOnlyAlertOnce(true)
        .setSilent(true)
        .setCategory(NotificationCompat.CATEGORY_NAVIGATION)
        .setVisibility(NotificationCompat.VISIBILITY_PUBLIC)
        .setContentIntent(openIntent())
        .addAction(0, "Terminar viagem", stopIntent())
        .setForegroundServiceBehavior(NotificationCompat.FOREGROUND_SERVICE_IMMEDIATE)

    /**
     * Notificação fixa da viagem (ecrã bloqueado). No Android 16+ é uma "atualização em direto"
     * (barra de progresso com os troços e resumo na barra de estado). Só é reenviada quando muda.
     */
    private fun ongoing(l: MyTripLive) {
        val min = l.minutesToDest
        val next = l.nextStop
        val ref = LocalDate.parse(l.trip.legs.first().serviceDate)
        val nextLine = next?.let { st -> "Próxima: ${st.name} às ${clock((st.arr ?: st.dep ?: 0L) + (l.delaySec ?: 0).coerceAtLeast(0), ref)}" }
        val text = listOfNotNull(nextLine, delayText(l.delaySec), l.arrivalPlatform?.let { "Linha $it" }, if (l.offline) "sem rede" else null).joinToString(" · ")
        val title = if (l.cancelled) "Comboio suprimido" else "${l.destName} em $min min"
        val overall = overallProgress(l)
        val signature = "$title|$text|${(overall * 100).toInt()}"
        if (signature == lastSignature) return
        lastSignature = signature

        val n: Notification = if (Build.VERSION.SDK_INT >= 36) {
            liveUpdate(l, title, text, overall, "$min min")
        } else {
            basic(l.trip, text)
                .setContentTitle(title)
                .setStyle(NotificationCompat.BigTextStyle().bigText(listOfNotNull(text, l.risk).joinToString("\n")))
                .setProgress(1000, (overall * 1000).toInt(), false)
                .build()
        }
        notify(ONGOING_ID, n)
    }

    /** Progresso total (0..1) pelo tempo planeado de toda a viagem. */
    private fun overallProgress(l: MyTripLive): Float {
        val legs = l.trip.legs
        val start = legs.first().stops.first().dep ?: return 0f
        val end = legs.last().stops.last().arr ?: return 0f
        val now = System.currentTimeMillis() / 1000 - (l.delaySec ?: 0).coerceAtLeast(0)
        return if (end <= start) 1f else ((now - start).toFloat() / (end - start)).coerceIn(0f, 1f)
    }

    @androidx.annotation.RequiresApi(36)
    private fun liveUpdate(l: MyTripLive, title: String, text: String, overall: Float, short: String): Notification {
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
            .setContentTitle(title)
            .setContentText(text)
            .setOngoing(true)
            .setOnlyAlertOnce(true)
            .setCategory(Notification.CATEGORY_NAVIGATION)
            .setVisibility(Notification.VISIBILITY_PUBLIC)
            .setContentIntent(openIntent())
            .setStyle(style)
            .addAction(Notification.Action.Builder(null, "Terminar viagem", stopIntent()).build())
            .setForegroundServiceBehavior(Notification.FOREGROUND_SERVICE_IMMEDIATE)
        // Pedido de "atualização em direto" e texto curto para a barra de estado (Android 16).
        b.extras.putBoolean("android.requestPromotedOngoing", true)
        b.extras.putString("android.shortCriticalText", short)
        return b.build()
    }

    private fun event(title: String, text: String, alert: Boolean) {
        val n = NotificationCompat.Builder(this, FollowService.CHANNEL_EVENTS)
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
        val n = NotificationCompat.Builder(this, CHANNEL_ALARM)
            .setSmallIcon(R.drawable.ic_stat_carril)
            .setContentTitle(title)
            .setContentText(text)
            .setCategory(NotificationCompat.CATEGORY_ALARM)
            .setPriority(NotificationCompat.PRIORITY_MAX)
            .setVisibility(NotificationCompat.VISIBILITY_PUBLIC)
            .setSound(RingtoneManager.getDefaultUri(RingtoneManager.TYPE_ALARM))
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
        /** Ecrã "A minha viagem" (também na lista de ecrãs que as notificações podem abrir). */
        const val ROUTE = "mytrip"
        const val CHANNEL_TRIP = "my_trip"
        const val CHANNEL_ALARM = "my_trip_alarm"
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
            nm.createNotificationChannel(
                NotificationChannel(CHANNEL_ALARM, "Alarme de chegada", NotificationManager.IMPORTANCE_HIGH).apply {
                    description = "Toca e vibra até carregares em \"Acordei\" (para quem adormece)"
                    setSound(
                        RingtoneManager.getDefaultUri(RingtoneManager.TYPE_ALARM),
                        AudioAttributes.Builder().setUsage(AudioAttributes.USAGE_ALARM).setContentType(AudioAttributes.CONTENT_TYPE_SONIFICATION).build(),
                    )
                    enableVibration(true)
                    vibrationPattern = VIBRATION
                    lockscreenVisibility = Notification.VISIBILITY_PUBLIC
                    setBypassDnd(false)
                }
            )
        }
    }
}
