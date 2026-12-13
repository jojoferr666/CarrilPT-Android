package pt.carril.app.follow

import android.Manifest
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.os.Build
import androidx.core.app.NotificationCompat
import androidx.core.app.NotificationManagerCompat
import androidx.core.content.ContextCompat
import androidx.work.CoroutineWorker
import androidx.work.OneTimeWorkRequestBuilder
import androidx.work.WorkManager
import androidx.work.WorkerParameters
import androidx.work.workDataOf
import pt.carril.app.MainActivity
import pt.carril.app.R
import pt.carril.app.data.local.SavedJourney
import pt.carril.app.data.model.ServiceCategory
import pt.carril.app.ui.navigation.Routes
import java.time.Instant
import java.time.ZoneId
import java.time.format.DateTimeFormatter
import java.util.concurrent.TimeUnit

/**
 * Lembretes das viagens guardadas (A6), com o WorkManager (sem a permissão de alarmes exatos):
 *  - na véspera, à hora escolhida nas Definições (por omissão 20:00): "amanhã tens uma viagem";
 *  - N h antes da partida do 1.º comboio (Definições; por omissão 3 h): "tens uma viagem hoje";
 *  - 24 h e 30 min antes, só se a viagem tiver um IC: reservar o lugar na app da CP.
 * A hora pode desviar-se uns minutos (o Android junta tarefas para poupar bateria).
 */
object TripReminders {
    private const val TAG = "lembrete-viagem"
    const val CHANNEL = "trip_reminders"
    const val CHANNEL_NATIVE = "trip_reminders_nativo"

    private data class Plan(val kind: String, val at: Long)

    /** Lembretes de uma viagem: (tipo, quando, em segundos desde 1970). */
    private fun plans(j: SavedJourney, s: pt.carril.app.data.local.Settings): List<Plan> {
        val dep = j.legs.firstOrNull()?.stops?.firstOrNull()?.let { it.dep ?: it.arr } ?: return emptyList()
        val hasIc = j.legs.any { ServiceCategory.from(it.category) == ServiceCategory.IC }
        val eve = Instant.ofEpochSecond(dep).atZone(LISBON).toLocalDate().minusDays(1)
            .atTime(s.reminderDayBeforeHour, 0).atZone(LISBON).toEpochSecond()
        return listOfNotNull(
            if (s.reminderDayBefore) Plan("vespera", eve) else null,
            if (s.reminderHoursBefore > 0) Plan("hoje", dep - s.reminderHoursBefore * 3600L) else null,
            if (hasIc) Plan("reserva24", dep - 24 * 3600) else null,
            if (hasIc) Plan("reserva30", dep - 30 * 60) else null,
        )
    }

    /** Volta a marcar os lembretes de todas as viagens guardadas (chamado sempre que a lista muda). */
    private val LISBON = ZoneId.of("Europe/Lisbon")

    fun sync(context: Context, journeys: List<SavedJourney>, settings: pt.carril.app.data.local.Settings) {
        val wm = WorkManager.getInstance(context)
        wm.cancelAllWorkByTag(TAG)
        val now = System.currentTimeMillis() / 1000
        journeys.forEach { j ->
            plans(j, settings).filter { it.at > now }.forEach { p ->
                val req = OneTimeWorkRequestBuilder<ReminderWorker>()
                    .setInitialDelay(p.at - now, TimeUnit.SECONDS)
                    .setInputData(workDataOf("key" to j.key, "kind" to p.kind))
                    .addTag(TAG)
                    .build()
                wm.enqueue(req)
            }
        }
    }

    fun ensureChannel(context: Context) {
        if (Build.VERSION.SDK_INT < Build.VERSION_CODES.O) return
        val nm = context.getSystemService(NotificationManager::class.java) ?: return
        nm.createNotificationChannel(
            NotificationChannel(CHANNEL, "Lembretes de viagens", NotificationManager.IMPORTANCE_HIGH).apply {
                description = "Viagem hoje e reserva do IC (viagens guardadas)"
                setSound(FollowService.soundUri(context), android.media.AudioAttributes.Builder()
                    .setUsage(android.media.AudioAttributes.USAGE_NOTIFICATION)
                    .setContentType(android.media.AudioAttributes.CONTENT_TYPE_SONIFICATION).build())
            }
        )
        nm.createNotificationChannel(
            NotificationChannel(CHANNEL_NATIVE, "Lembretes de viagens (sons do telemóvel)", NotificationManager.IMPORTANCE_HIGH).apply {
                description = "Viagem hoje e reserva do IC, com o som de notificação do telemóvel"
            }
        )
    }

    class ReminderWorker(context: Context, params: WorkerParameters) : CoroutineWorker(context, params) {
        override suspend fun doWork(): Result {
            val key = inputData.getString("key") ?: return Result.success()
            val kind = inputData.getString("kind") ?: return Result.success()
            val app = applicationContext as pt.carril.app.CarrilApp
            // A viagem pode ter sido apagada entretanto.
            app.container.local.awaitLoaded()
            val j = app.container.local.data.value.savedJourneys.firstOrNull { it.key == key } ?: return Result.success()
            val first = j.legs.first()
            val start = first.stops.first()
            val dep = start.dep ?: start.arr ?: return Result.success()
            val time = Instant.ofEpochSecond(dep).atZone(ZoneId.of("Europe/Lisbon")).format(DateTimeFormatter.ofPattern("HH:mm"))
            val from = start.name
            val to = j.legs.last().stops.last().name
            val ic = j.legs.firstOrNull { ServiceCategory.from(it.category) == ServiceCategory.IC }
            val (title, text) = when (kind) {
                "vespera" -> "Amanhã tens uma viagem" to "Às $time, $from → $to."
                "hoje" -> "Não te esqueças: tens uma viagem hoje" to "Às $time, $from → $to."
                else -> "Não te esqueças de reservar o IC ${ic?.train ?: ""}".trim() to
                    "Reserva o lugar na app da CP (ex.: com o passe verde). Partida às $time de $from."
            }
            notify(applicationContext, key, kind, title, text)
            return Result.success()
        }

        private fun notify(context: Context, key: String, kind: String, title: String, text: String) {
            NotificationLog.add(context, NotificationLog.Kind.TRIP, title, text, main = true, route = pt.carril.app.ui.navigation.Routes.journey(key))
            if (Build.VERSION.SDK_INT >= 33 &&
                ContextCompat.checkSelfPermission(context, Manifest.permission.POST_NOTIFICATIONS) != PackageManager.PERMISSION_GRANTED
            ) return
            ensureChannel(context)
            val open = PendingIntent.getActivity(
                context, (key + kind).hashCode(),
                Intent(context, MainActivity::class.java).putExtra(MainActivity.EXTRA_OPEN_ROUTE, Routes.journey(key))
                    .addFlags(Intent.FLAG_ACTIVITY_SINGLE_TOP or Intent.FLAG_ACTIVITY_CLEAR_TOP),
                PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT,
            )
            val appSounds = FollowService.appSounds(context)
            val n = NotificationCompat.Builder(context, if (appSounds) CHANNEL else CHANNEL_NATIVE)
                .setSmallIcon(R.drawable.ic_stat_carril)
                .setContentTitle(title)
                .setContentText(text)
                .setStyle(NotificationCompat.BigTextStyle().bigText(text))
                .setAutoCancel(true)
                .setColor(0xFF0F766E.toInt())
                .setPriority(NotificationCompat.PRIORITY_HIGH)
                .apply { if (appSounds) setSound(FollowService.soundUri(context)) } // Android 7 e anteriores (no 8+ vem do canal)
                .setContentIntent(open)
                .build()
            runCatching { NotificationManagerCompat.from(context).notify(9_000 + (key + kind).hashCode() % 1000, n) }
        }
    }
}
