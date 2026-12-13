package pt.carril.app.follow

import android.Manifest
import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.app.Service
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.content.pm.ServiceInfo
import android.os.Build
import android.os.IBinder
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
import org.maplibre.android.geometry.LatLng
import pt.carril.app.CarrilApp
import pt.carril.app.MainActivity
import pt.carril.app.R
import pt.carril.app.data.local.SavedJourney
import pt.carril.app.data.model.LiveVehicle
import pt.carril.app.data.model.StationIds
import pt.carril.app.data.model.ServiceCategory
import pt.carril.app.data.rail.Journey
import pt.carril.app.data.rail.Leg
import pt.carril.app.data.rail.TransferStatus
import pt.carril.app.data.repo.alternativeFrom
import pt.carril.app.data.repo.clock
import pt.carril.app.data.repo.legLive
import pt.carril.app.data.repo.toJourney
import pt.carril.app.data.repo.transfers
import pt.carril.app.ui.navigation.Routes
import pt.carril.app.util.AppJson
import pt.carril.app.data.model.TrainSchedule
import pt.carril.app.data.model.TrainStop
import pt.carril.app.data.model.VehicleStatus
import pt.carril.app.data.model.liveStatusText
import pt.carril.app.data.model.progressOf
import pt.carril.app.util.TimeUtils
import pt.carril.app.widget.WidgetUpdater
import java.time.LocalDate

data class FollowTarget(val trainNumber: Int, val date: String, val journey: SavedJourney? = null) {
    /** Identifica o seguimento: um comboio num dia, ou uma viagem guardada. */
    val key: String get() = journey?.let { "j:${it.key}" } ?: "t:$trainNumber:$date"
}

/** Comboios e viagens seguidos (podem ser vários ao mesmo tempo), visível pela UI. */
object FollowState {
    private val _targets = MutableStateFlow<List<FollowTarget>>(emptyList())
    val targets: StateFlow<List<FollowTarget>> = _targets.asStateFlow()
    internal fun add(t: FollowTarget) { _targets.value = _targets.value.filter { it.key != t.key } + t }
    internal fun remove(key: String) { _targets.value = _targets.value.filter { it.key != key } }
    internal fun clear() { _targets.value = emptyList() }

    /** O comboio [number] está a ser seguido sozinho (não como parte de uma viagem)? */
    fun isFollowingTrain(number: Int) = _targets.value.any { it.journey == null && it.trainNumber == number }

    fun start(context: Context, trainNumber: Int, date: String) {
        val intent = Intent(context, FollowService::class.java)
            .putExtra(FollowService.EXTRA_TRAIN, trainNumber)
            .putExtra(FollowService.EXTRA_DATE, date)
        ContextCompat.startForegroundService(context, intent)
    }

    /** Segue uma viagem (um ou mais comboios, com transbordos). */
    fun startJourney(context: Context, journey: SavedJourney) {
        val intent = Intent(context, FollowService::class.java)
            .putExtra(FollowService.EXTRA_JOURNEY, AppJson.encodeToString(SavedJourney.serializer(), journey))
        ContextCompat.startForegroundService(context, intent)
    }

    /** Deixa de seguir [key] (ou tudo, se for null). */
    fun stop(context: Context, key: String? = null) {
        context.startService(Intent(context, FollowService::class.java).setAction(FollowService.ACTION_STOP).putExtra(FollowService.EXTRA_KEY, key))
    }

    fun stopTrain(context: Context, number: Int) {
        _targets.value.filter { it.journey == null && it.trainNumber == number }.forEach { stop(context, it.key) }
    }
}

/**
 * Serviço em primeiro plano que acompanha um comboio:
 *  - notificação permanente com atraso, estação atual / próxima paragem e progresso;
 *  - notificações quando chega/passa numa estação, quando fica imóvel fora de uma estação,
 *    quando o atraso aumenta, quando chega ao destino ou é suprimido.
 */
class FollowService : Service() {

    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Default)
    /** Cada seguimento tem o seu ciclo e a sua notificação permanente. */
    private val loops = HashMap<String, Job>()
    private val ids = HashMap<String, Int>()
    private val lastOngoing = HashMap<String, Notification>()
    /** O seguimento cuja notificação mantém o serviço em primeiro plano. */
    private var foregroundKey: String? = null
    private var nextId = ONGOING_ID

    override fun onBind(intent: Intent?): IBinder? = null

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        if (intent?.action == ACTION_STOP) {
            val key = intent.getStringExtra(EXTRA_KEY)
            if (key == null) stopAll() else stopTarget(key)
            return START_NOT_STICKY
        }
        intent?.getStringExtra(EXTRA_JOURNEY)?.let { raw ->
            val j = runCatching { AppJson.decodeFromString(SavedJourney.serializer(), raw) }.getOrNull()
            if (j == null || j.legs.isEmpty()) { stopIfIdle(); return START_NOT_STICKY }
            val first = j.legs.first()
            val target = FollowTarget(first.train, first.serviceDate, j)
            begin(target, baseBuilder(first.train, Routes.journey(j.key), target.key)
                .setContentTitle("Viagem ${first.stops.first().name} → ${j.legs.last().stops.last().name}")
                .setContentText("A obter o tempo real…")
                .build()) { id -> followJourney(j, target.key, id) }
            return START_REDELIVER_INTENT
        }
        val number = intent?.getIntExtra(EXTRA_TRAIN, -1) ?: -1
        if (number <= 0) {
            stopIfIdle()
            return START_NOT_STICKY
        }
        val date = intent?.getStringExtra(EXTRA_DATE) ?: TimeUtils.today().toString()
        val target = FollowTarget(number, date)
        begin(target, baseBuilder(number, null, target.key)
            .setContentTitle("Comboio $number")
            .setContentText("A obter posição…")
            .build()) { id -> follow(number, date, target.key, id) }
        return START_REDELIVER_INTENT
    }

    /** Começa um seguimento (se ainda não estiver a decorrer), com a sua notificação. */
    private fun begin(target: FollowTarget, initial: Notification, run: suspend (Int) -> Unit) {
        ensureChannels(this)
        synchronized(this) {
            if (loops[target.key]?.isActive == true) return
            val id = ids.getOrPut(target.key) { nextId++ }
            lastOngoing[target.key] = initial
            if (foregroundKey == null) {
                val type = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) ServiceInfo.FOREGROUND_SERVICE_TYPE_DATA_SYNC else 0
                ServiceCompat.startForeground(this, id, initial, type)
                foregroundKey = target.key
            } else {
                notify(id, initial)
            }
            FollowState.add(target)
            loops[target.key] = scope.launch { run(id) }
        }
    }

    override fun onTimeout(startId: Int, fgsType: Int) {
        // Android 15+: limite de tempo dos serviços dataSync.
        notifyEvent(0, "Seguimento terminado", "O Android limitou o tempo de seguimento. Volta a ativar se precisares.")
        stopAll()
    }

    override fun onDestroy() {
        scope.cancel()
        FollowState.clear()
        super.onDestroy()
    }

    /** Termina um seguimento; os outros continuam (passa outro para primeiro plano se for preciso). */
    private fun stopTarget(key: String) {
        synchronized(this) {
            loops.remove(key)?.cancel()
            val id = ids.remove(key)
            lastOngoing.remove(key)
            FollowState.remove(key)
            if (key == foregroundKey) {
                val other = loops.keys.firstOrNull()
                if (other != null) {
                    val n = lastOngoing[other]
                    val oid = ids[other]
                    if (n != null && oid != null) {
                        val type = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) ServiceInfo.FOREGROUND_SERVICE_TYPE_DATA_SYNC else 0
                        ServiceCompat.startForeground(this, oid, n, type)
                    }
                    foregroundKey = other
                } else {
                    foregroundKey = null
                }
            }
            id?.let { NotificationManagerCompat.from(this).cancel(it) }
        }
        stopIfIdle()
    }

    private fun stopAll() {
        synchronized(this) { loops.keys.toList() }.forEach { stopTarget(it) }
        stopIfIdle()
    }

    private fun stopIfIdle() {
        if (synchronized(this) { loops.isEmpty() }) {
            FollowState.clear()
            ServiceCompat.stopForeground(this, ServiceCompat.STOP_FOREGROUND_REMOVE)
            stopSelf()
        }
    }

    /** Atualiza a notificação permanente de um seguimento (e guarda-a para o caso de passar a primeiro plano). */
    private fun notifyOngoing(key: String, id: Int, n: Notification) {
        synchronized(this) { if (key in loops) lastOngoing[key] = n else return }
        notify(id, n)
    }

    // ---------- lógica ----------

    private suspend fun follow(number: Int, date: String, key: String, id: Int) {
        val container = (application as CarrilApp).container
        val settings = container.settings
        var schedule: TrainSchedule? = null
        var scheduleAt = 0L
        var lastStation: String? = null
        var lastPos: LatLng? = null
        var stillSince: Long? = null
        var stillNotified = false
        var notifiedDelayMin = Int.MIN_VALUE
        var lastSeenAt = System.currentTimeMillis()
        var everSeen = false
        // Último estado visto: o tempo real costuma desaparecer pouco antes do destino.
        var lastVehicle: LiveVehicle? = null
        var nearEnd = false

        /** Chegou ao destino: avisa que a viagem terminou e deixa de seguir. */
        fun arrived(v: LiveVehicle?) {
            val dest = v?.destination?.name ?: schedule?.destination ?: "destino"
            notifyEvent(
                number,
                "${shortName(number, v, schedule)} chegou a $dest",
                "Viagem terminada · ${delayLine(v?.delaySeconds)}",
                kind = EventKind.STATION, main = true,
            )
        }

        while (scope.isActive) {
            val s = settings.current
            try {
                if (schedule == null || System.currentTimeMillis() - scheduleAt > 3 * 60_000) {
                    schedule = runCatching { container.rail.train(number, LocalDate.parse(date)) }.getOrNull() ?: schedule
                    scheduleAt = System.currentTimeMillis()
                }
                val vehicles = container.live.fetchNow()
                val v = vehicles.firstOrNull { it.trainNumber == number && it.status != VehicleStatus.COMPLETED }
                    ?: vehicles.firstOrNull { it.trainNumber == number }
                val now = System.currentTimeMillis()

                if (v == null) {
                    // Desapareceu já a chegar ao destino (última paragem a seguir): conta como chegada.
                    if (everSeen && nearEnd && now - lastSeenAt > 2 * 60_000) {
                        arrived(lastVehicle)
                        stopTarget(key); return
                    }
                    if (everSeen && now - lastSeenAt > 10 * 60_000) {
                        notifyEvent(number, "Comboio $number sem tempo real", "Deixou de haver dados há 10 min. O seguimento terminou.", kind = EventKind.ALERT)
                        stopTarget(key); return
                    }
                    updateOngoing(key, id, number, null, schedule, "Sem posição em tempo real (ainda não partiu?)")
                } else {
                    everSeen = true
                    lastSeenAt = now
                    lastVehicle = v
                    val lastIdx = schedule?.stops?.lastIndex
                    val atDestination = lastIdx != null && lastIdx > 0 &&
                        StationIds.same(v.lastStation, schedule?.stops?.get(lastIdx)?.stationCode) && v.status == VehicleStatus.AT_STATION
                    nearEnd = lastIdx != null && progressOf(schedule, v).nextIndex.let { it == null || it == lastIdx }
                    val name: (String?) -> String? = { code -> container.live.stationName(code) }
                    val delayMin = (v.delaySeconds ?: 0) / 60

                    // Chegada / passagem numa nova estação
                    if (v.lastStation != null && v.lastStation != lastStation) {
                        if (lastStation != null && s.notifyEachStation && !atDestination) {
                            val st = name(v.lastStation) ?: v.lastStation
                            val verb = if (v.status == VehicleStatus.AT_STATION) "chegou a" else "passou em"
                            val nextStop = progressOf(schedule, v).nextIndex?.let { schedule?.stops?.getOrNull(it) }
                            notifyEvent(
                                number,
                                "${shortName(number, v, schedule)} $verb $st",
                                listOfNotNull(
                                    delayLine(v.delaySeconds),
                                    v.platform?.let { "linha $it" },
                                    nextStop?.let { "a seguir ${it.name} às ${expectedAt(it, v.delaySeconds) ?: "--:--"}" },
                                ).joinToString(" · ").replaceFirstChar { it.uppercase() },
                                kind = EventKind.STATION,
                            )
                        }
                        lastStation = v.lastStation
                    }

                    // Imóvel fora de uma estação
                    val pos = if (v.hasPosition) LatLng(v.latitude!!, v.longitude!!) else null
                    val moved = pos != null && lastPos != null && pos.distanceTo(lastPos!!) > 40
                    val stoppedHere = (v.speedKmh ?: 1.0) < 1.0 || (pos != null && lastPos != null && !moved)
                    val atStation = v.status == VehicleStatus.AT_STATION || v.status == VehicleStatus.AT_ORIGIN
                    if (stoppedHere && !atStation && v.status.isRunning) {
                        if (stillSince == null) stillSince = now
                        val minutes = ((now - stillSince!!) / 60_000).toInt()
                        if (!stillNotified && minutes >= s.stationaryMinutes) {
                            stillNotified = true
                            val near = name(v.lastStation)?.let { " depois de $it" } ?: ""
                            notifyEvent(number, "${shortName(number, v, schedule)} parado há $minutes min", "Fora de uma estação$near · ${delayLine(v.delaySeconds)}", kind = EventKind.ALERT)
                        }
                    } else {
                        stillSince = null
                        stillNotified = false
                    }
                    if (pos != null) lastPos = pos

                    // Aumento do atraso
                    if (notifiedDelayMin == Int.MIN_VALUE) notifiedDelayMin = delayMin
                    if (delayMin - notifiedDelayMin >= s.delayAlertMinutes) {
                        notifyEvent(number, "${shortName(number, v, schedule)} com $delayMin min de atraso", "O atraso aumentou · ${liveStatusText(v, name, schedule)}", kind = EventKind.ALERT, main = false)
                        notifiedDelayMin = delayMin
                    } else if (delayMin < notifiedDelayMin) {
                        notifiedDelayMin = delayMin
                    }

                    when {
                        v.status == VehicleStatus.COMPLETED || atDestination -> {
                            arrived(v)
                            stopTarget(key); return
                        }
                        v.status == VehicleStatus.CANCELLED -> {
                            notifyEvent(number, "${shortName(number, v, schedule)} suprimido", "O comboio não vai realizar o resto do percurso.", kind = EventKind.ALERT)
                            stopTarget(key); return
                        }
                        else -> updateOngoing(key, id, number, v, schedule, liveStatusText(v, name, schedule))
                    }
                    WidgetUpdater.updateTrainWidgets(this, number, v, schedule)
                }
            } catch (e: CancellationException) {
                throw e
            } catch (_: Throwable) {
                // Falha de rede: mantém a notificação e tenta de novo.
            }
            delay(s.refreshSeconds.coerceAtLeast(10) * 1_000L)
        }
    }

    /**
     * Viagem seguida: avisa antes de cada partida, à chegada a cada estação de transbordo e quando um
     * transbordo deixa de dar com os atrasos atuais (com a próxima ligação possível).
     */
    private suspend fun followJourney(saved: SavedJourney, key: String, id: Int) {
        val c = (application as CarrilApp).container
        val j = saved.toJourney()
        val route = Routes.journey(saved.key)
        val ref = j.legs.first().serviceDate
        val departed = HashSet<Int>()
        val arrived = HashSet<Int>()
        val risky = HashSet<Int>()
        val cancelledSeen = HashSet<Int>()
        fun name(l: Leg) = "${ServiceCategory.from(l.category).short} ${l.train}"

        while (scope.isActive) {
            val s = c.settings.current
            try {
                // Sem rede, os avisos continuam pelo horário planeado (sem atrasos).
                runCatching { c.timetable.refreshCancelled() }
                val cancelled = c.timetable.cancelledToday.value.orEmpty().map { it.train }.toSet()
                val vehicles = runCatching { c.live.fetchNow() }.getOrDefault(emptyList())
                val live = j.legs.map { legLive(it, vehicles, cancelled) }
                val now = System.currentTimeMillis() / 1000
                fun delayOf(i: Int) = (live[i].delaySeconds ?: 0).coerceAtLeast(0)
                fun estDep(i: Int) = j.legs[i].dep + delayOf(i)
                fun estArr(i: Int) = j.legs[i].arr + delayOf(i)

                val cur = j.legs.indices.firstOrNull { !live[it].done && now < estArr(it) + 60 }
                if (cur == null) {
                    notifyEvent(j.legs.last().train, "Chegaste a ${j.legs.last().to.name}", "Fim da viagem seguida.", EventKind.STATION, route, main = true)
                    stopTarget(key); return
                }
                val leg = j.legs[cur]

                // Chegada à estação de transbordo: diz o comboio seguinte
                if (cur > 0 && cur - 1 !in arrived && now < estDep(cur)) {
                    arrived += cur - 1
                    if (s.tripAlertTransfer) {
                        val plat = (live[cur].platform ?: leg.from.platform)?.let { " da linha $it" } ?: ""
                        notifyEvent(leg.train, "Transbordo em ${leg.from.name}", "${name(leg)} parte às ${clock(estDep(cur), ref)}$plat.", EventKind.STATION, route, main = true)
                    }
                }
                // Antes de cada partida
                if (cur !in departed && now >= estDep(cur) - 600 && now < estDep(cur)) {
                    departed += cur
                    if (s.tripAlertDeparture) {
                        val plat = (live[cur].platform ?: leg.from.platform)?.let { ", linha $it" } ?: ""
                        val late = delayOf(cur).takeIf { it >= 60 }?.let { " · ${TimeUtils.formatDelaySeconds(it)}" } ?: ""
                        notifyEvent(leg.train, "${name(leg)} parte às ${clock(estDep(cur), ref)}", "De ${leg.from.name}$plat$late", EventKind.STATION, route, main = true)
                    }
                }
                // Comboio suprimido
                j.legs.indices.filter { it >= cur && live[it].cancelled && it !in cancelledSeen }.forEach { i ->
                    cancelledSeen += i
                    val from = if (i == 0) j.legs[0].from else j.legs[i - 1].to
                    val after = if (i == 0) now else estArr(i - 1)
                    val alt = runCatching { alternativeFrom(c.timetable, j, from.code, after, s) }.getOrNull()
                    notifyEvent(j.legs[i].train, "${name(j.legs[i])} suprimido", "Não dá para seguir a viagem planeada." + altText(alt, ref), EventKind.ALERT, route)
                }
                // Transbordos em risco (só os que ainda estão para vir)
                transfers(j, live, s.minTransferMin * 60).forEachIndexed { i, t ->
                    if (i + 1 < cur) return@forEachIndexed
                    if (t.status == TransferStatus.AT_RISK) {
                        if (s.tripAlertRisk && risky.add(i)) {
                            val a = j.legs[i]
                            val b = j.legs[i + 1]
                            val alt = runCatching { alternativeFrom(c.timetable, j, a.to.code, estArr(i), s) }.getOrNull()
                            notifyEvent(
                                a.train, "Transbordo em risco em ${a.to.name}",
                                "${name(a)} ${TimeUtils.formatDelaySeconds(delayOf(i)) ?: "atrasado"}: chega às ${clock(estArr(i), ref)} e o ${name(b)} parte às ${clock(estDep(i + 1), ref)}." + altText(alt, ref),
                                EventKind.ALERT, route,
                            )
                        }
                    } else {
                        risky.remove(i)
                    }
                }

                val status = when {
                    live[cur].running -> "${name(leg)} até ${leg.to.name}, chegada às ${clock(estArr(cur), ref)}"
                    else -> "Próximo: ${name(leg)} às ${clock(estDep(cur), ref)} de ${leg.from.name}"
                }
                val delayText = live[cur].delaySeconds?.let { if (it <= 60) "a horas" else TimeUtils.formatDelaySeconds(it) }
                notifyOngoing(
                    key, id,
                    baseBuilder(leg.train, route, key)
                        .setContentTitle("Viagem ${j.legs.first().from.name} → ${j.legs.last().to.name}")
                        .setContentText(status)
                        .setSubText(delayText)
                        .setProgress(j.legs.size, cur, false)
                        .build(),
                )
            } catch (e: CancellationException) {
                throw e
            } catch (_: Throwable) {
                // Falha de rede: tenta de novo.
            }
            delay(s.refreshSeconds.coerceAtLeast(15) * 1_000L)
        }
    }

    private fun altText(alt: Journey?, ref: LocalDate): String = alt?.let { a ->
        val first = a.legs.first()
        " Alternativa: ${ServiceCategory.from(first.category).short} ${first.train} às ${clock(a.dep, ref)}, chegada às ${clock(a.arr, ref)}."
    } ?: ""

    private fun delayLine(seconds: Int?): String = when {
        seconds == null -> "Sem informação de atraso"
        seconds <= 60 -> "a horas"
        else -> "${TimeUtils.formatDelaySeconds(seconds)?.removePrefix("+")} de atraso"
    }

    private enum class EventKind { STATION, ALERT }

    /** "IC 520" */
    private fun shortName(number: Int, v: LiveVehicle?, schedule: TrainSchedule?): String {
        val cat = v?.category ?: schedule?.category
        val code = cat?.short?.takeIf { it != "?" }
        return if (code != null) "$code $number" else "Comboio $number"
    }

    /** Hora esperada de chegada à paragem: prevista pela IP, ou programada + atraso atual. */
    private fun expectedAt(stop: TrainStop?, delaySeconds: Int?): String? {
        if (stop == null) return null
        stop.expected?.let { return it }
        val t = TimeUtils.parseHHmm(stop.scheduled) ?: return stop.scheduled
        val d = ((delaySeconds ?: 0).coerceAtLeast(0) + 30) / 60
        return t.plusMinutes(d.toLong()).format(TimeUtils.hhmm)
    }

    /**
     * Notificação permanente de um comboio seguido. Fechada: destino, próxima paragem e atraso numa
     * linha. Aberta: até três linhas (agora, próxima, destino) e a barra de progresso das paragens.
     */
    private fun updateOngoing(key: String, id: Int, number: Int, v: LiveVehicle?, schedule: TrainSchedule?, status: String) {
        val delay = v?.delaySeconds
        val dest = v?.destination?.name ?: schedule?.destination
        val title = shortName(number, v, schedule) + (dest?.let { " → $it" } ?: "")
        val p = progressOf(schedule, v)
        val stops = schedule?.stops.orEmpty()
        val next = p.nextIndex?.let { stops.getOrNull(it) }
        val last = stops.lastOrNull()
        val delayText = when {
            v == null -> null
            delay == null || delay <= 60 -> "a horas"
            else -> TimeUtils.formatDelaySeconds(delay)
        }
        val nextLine = next?.let { "Próxima: ${it.name} às ${expectedAt(it, delay) ?: "--:--"}" }
        val collapsed = when {
            v == null -> status
            nextLine != null -> listOfNotNull(nextLine, delayText).joinToString(" · ")
            else -> status
        }
        val lines = listOfNotNull(
            if (v != null) status + (v.speedKmh?.takeIf { it >= 1 }?.let { " · ${it.toInt()} km/h" } ?: "") else status,
            nextLine,
            last?.takeIf { it != next }?.let { "Chegada a ${it.name} às ${expectedAt(it, delay) ?: "--:--"}" },
        ).distinct().take(3)
        val builder = baseBuilder(number, null, key)
            .setContentTitle(title)
            .setContentText(collapsed)
            .setSubText(delayText)
            .setStyle(NotificationCompat.InboxStyle().also { st -> lines.forEach { st.addLine(it) } })
        if (stops.size >= 2) {
            val done = (p.currentIndex ?: p.lastIndex ?: -1) + 1
            builder.setProgress(stops.size, done.coerceIn(0, stops.size), false)
        }
        notifyOngoing(key, id, builder.build())
    }

    private fun baseBuilder(number: Int, route: String?, key: String): NotificationCompat.Builder {
        val open = PendingIntent.getActivity(
            this, number,
            Intent(this, MainActivity::class.java)
                .apply { if (route != null) putExtra(MainActivity.EXTRA_OPEN_ROUTE, route) else putExtra(MainActivity.EXTRA_OPEN_TRAIN, number) }
                .addFlags(Intent.FLAG_ACTIVITY_SINGLE_TOP or Intent.FLAG_ACTIVITY_CLEAR_TOP),
            PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT,
        )
        val stop = PendingIntent.getService(
            this, key.hashCode(), Intent(this, FollowService::class.java).setAction(ACTION_STOP).putExtra(EXTRA_KEY, key),
            PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT,
        )
        return NotificationCompat.Builder(this, CHANNEL_ONGOING)
            .setSmallIcon(R.drawable.ic_stat_carril)
            .setOngoing(true)
            .setOnlyAlertOnce(true)
            .setSilent(true)
            .setShowWhen(false)
            .setCategory(NotificationCompat.CATEGORY_STATUS)
            .setColor(0xFF0F766E.toInt())
            .setContentIntent(open)
            .addAction(0, "Deixar de seguir", stop)
            .setForegroundServiceBehavior(NotificationCompat.FOREGROUND_SERVICE_IMMEDIATE)
    }

    /** [main] = notificação principal (fica à vista no sininho); as outras vão para o pormenor. */
    private fun notifyEvent(
        number: Int, title: String, text: String, kind: EventKind = EventKind.ALERT, route: String? = null,
        main: Boolean = kind == EventKind.ALERT,
    ) {
        NotificationLog.add(
            this, if (route != null) NotificationLog.Kind.TRIP else NotificationLog.Kind.FOLLOW, title, text, main,
            group = if (number > 0) "train:$number:${pt.carril.app.util.TimeUtils.today()}" else null,
            route = route ?: number.takeIf { it > 0 }?.let { pt.carril.app.ui.navigation.Routes.train(it) },
        )
        val open = PendingIntent.getActivity(
            this, 10_000 + number,
            Intent(this, MainActivity::class.java)
                .apply { if (route != null) putExtra(MainActivity.EXTRA_OPEN_ROUTE, route) else putExtra(MainActivity.EXTRA_OPEN_TRAIN, number) },
            PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT,
        )
        val n = NotificationCompat.Builder(this, eventsChannel(this))
            .setSmallIcon(R.drawable.ic_stat_carril)
            .setContentTitle(title)
            .setContentText(text)
            .setStyle(NotificationCompat.BigTextStyle().bigText(text))
            .setAutoCancel(true)
            .setColor(0xFF0F766E.toInt())
            .setGroup("train-$number")
            .setTimeoutAfter(if (kind == EventKind.STATION) 30 * 60_000L else 0L)
            .setPriority(if (kind == EventKind.ALERT) NotificationCompat.PRIORITY_HIGH else NotificationCompat.PRIORITY_DEFAULT)
            .apply { if (appSounds(this@FollowService)) setSound(soundUri(this@FollowService)) } // Android 7 e anteriores (no 8+ vem do canal)
            .setContentIntent(open)
            .build()
        // Passagens em estações substituem a anterior (uma só por comboio); alertas ficam até serem vistos.
        val id = when (kind) {
            EventKind.STATION -> EVENT_BASE_ID + number % 1000
            EventKind.ALERT -> EVENT_BASE_ID + 1000 + (System.currentTimeMillis() % 1000).toInt()
        }
        notify(id, n)
    }

    private fun notify(id: Int, n: Notification) {
        if (Build.VERSION.SDK_INT >= 33 &&
            ContextCompat.checkSelfPermission(this, Manifest.permission.POST_NOTIFICATIONS) != PackageManager.PERMISSION_GRANTED
        ) return
        runCatching { NotificationManagerCompat.from(this).notify(id, n) }
    }

    companion object {
        const val EXTRA_TRAIN = "train"
        const val EXTRA_DATE = "date"
        const val EXTRA_JOURNEY = "journey"
        const val EXTRA_KEY = "key"
        const val ACTION_STOP = "pt.carril.app.follow.STOP"
        const val CHANNEL_ONGOING = "follow_ongoing"
        // v3: canal novo com o anúncio da CP como som (o som de um canal não muda depois de criado)
        const val CHANNEL_EVENTS = "follow_events_v3"
        private const val ONGOING_ID = 4100
        private const val EVENT_BASE_ID = 5000

        /** Canal dos alertas com os sons do telemóvel (escolha em Definições → Sons). */
        const val CHANNEL_EVENTS_NATIVE = "follow_events_nativo"

        /** Sons da CarrilPT ligados nas definições? (o som de cada canal é fixo, por isso há dois canais) */
        fun appSounds(context: Context): Boolean =
            (context.applicationContext as? pt.carril.app.CarrilApp)?.container?.settings?.current?.appSounds ?: true

        /** Canal dos alertas conforme a escolha de sons. */
        fun eventsChannel(context: Context): String = if (appSounds(context)) CHANNEL_EVENTS else CHANNEL_EVENTS_NATIVE

        /** Som standard das notificações da CarrilPT: o anúncio da CP (res/raw/cp_anuncio.mp3). */
        fun soundUri(context: Context): android.net.Uri = android.net.Uri.parse("android.resource://${context.packageName}/${R.raw.cp_anuncio}")

        fun ensureChannels(context: Context) {
            if (Build.VERSION.SDK_INT < Build.VERSION_CODES.O) return
            val nm = context.getSystemService(NotificationManager::class.java) ?: return
            nm.createNotificationChannel(
                NotificationChannel(CHANNEL_ONGOING, "Comboio seguido", NotificationManager.IMPORTANCE_LOW).apply {
                    description = "Notificação permanente com o atraso e a próxima paragem"
                    setShowBadge(false)
                }
            )
            nm.deleteNotificationChannel("follow_events")
            nm.deleteNotificationChannel("follow_events_v2")
            nm.createNotificationChannel(
                NotificationChannel(CHANNEL_EVENTS, "Alertas do comboio seguido", NotificationManager.IMPORTANCE_HIGH).apply {
                    description = "Chegada a estações, comboio imóvel, aumento do atraso"
                    setSound(soundUri(context), android.media.AudioAttributes.Builder()
                        .setUsage(android.media.AudioAttributes.USAGE_NOTIFICATION)
                        .setContentType(android.media.AudioAttributes.CONTENT_TYPE_SONIFICATION).build())
                }
            )
            nm.createNotificationChannel(
                NotificationChannel(CHANNEL_EVENTS_NATIVE, "Alertas do comboio seguido (sons do telemóvel)", NotificationManager.IMPORTANCE_HIGH).apply {
                    description = "Igual aos alertas, com o som de notificação do telemóvel"
                }
            )
        }
    }
}
