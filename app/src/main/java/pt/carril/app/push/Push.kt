package pt.carril.app.push

import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.content.Context
import android.content.Intent
import android.os.Build
import androidx.core.app.NotificationCompat
import androidx.core.app.NotificationManagerCompat
import com.google.firebase.FirebaseApp
import com.google.firebase.messaging.FirebaseMessaging
import com.google.firebase.messaging.FirebaseMessagingService
import com.google.firebase.messaging.RemoteMessage
import pt.carril.app.CarrilApp
import pt.carril.app.MainActivity
import pt.carril.app.R
import pt.carril.app.data.local.IpAlertsMode
import pt.carril.app.follow.NotificationLog
import pt.carril.app.ui.navigation.Routes

/**
 * Notificações push (Firebase Cloud Messaging) dos avisos novos da Infraestruturas de Portugal.
 * O servidor envia por TÓPICO (supabase/functions/push-avisos): a app só se inscreve no tópico
 * que corresponde às Definições, e nenhum identificador do telemóvel é guardado pela CarrilPT.
 * Sem o app/google-services.json (Firebase por configurar) nada disto corre.
 */
object Push {
    const val CHANNEL = "avisos_ip"
    private const val TOPIC_RAIL = "avisos-ip-ferrovia"
    private const val TOPIC_ALL = "avisos-ip-todos"

    fun available(context: Context): Boolean = FirebaseApp.getApps(context).isNotEmpty()

    /** Inscreve-se no tópico das Definições (e sai do outro). */
    fun syncTopics(context: Context, mode: IpAlertsMode) {
        if (!available(context)) return
        val fm = FirebaseMessaging.getInstance()
        when (mode) {
            IpAlertsMode.OFF -> { fm.unsubscribeFromTopic(TOPIC_RAIL); fm.unsubscribeFromTopic(TOPIC_ALL) }
            IpAlertsMode.RAIL -> { fm.unsubscribeFromTopic(TOPIC_ALL); fm.subscribeToTopic(TOPIC_RAIL) }
            IpAlertsMode.ALL -> { fm.unsubscribeFromTopic(TOPIC_RAIL); fm.subscribeToTopic(TOPIC_ALL) }
        }
    }

    fun ensureChannel(context: Context) {
        if (Build.VERSION.SDK_INT < Build.VERSION_CODES.O) return
        context.getSystemService(NotificationManager::class.java)?.createNotificationChannel(
            NotificationChannel(CHANNEL, "Alertas da Infraestruturas de Portugal", NotificationManager.IMPORTANCE_DEFAULT).apply {
                description = "Alertas ferroviários novos da IP (obras, condicionamentos, supressões)"
            }
        )
    }
}

class PushService : FirebaseMessagingService() {
    // Envio por tópico: o token não é enviado para lado nenhum.
    override fun onNewToken(token: String) = Unit

    override fun onMessageReceived(message: RemoteMessage) {
        val d = message.data
        if (d["type"] != "ip_alert") return
        val title = d["title"]?.takeIf { it.isNotBlank() } ?: return
        val text = d["text"].orEmpty()
        val link = d["link"]?.takeIf { it.startsWith("https://") }
        val settings = (application as CarrilApp).container.settings.current
        // As Definições podem ter mudado depois de o aviso sair do servidor.
        if (settings.ipAlertsMode == IpAlertsMode.OFF) return
        if (settings.ipAlertsMode == IpAlertsMode.RAIL && d["rail"] != "1") return
        if (settings.ipAlertsInBell) NotificationLog.add(this, NotificationLog.Kind.IP_ALERT, title, text, main = true, route = Routes.ALERTS)

        val open = PendingIntent.getActivity(
            this, 20_000,
            Intent(this, MainActivity::class.java).putExtra(MainActivity.EXTRA_OPEN_ROUTE, Routes.ALERTS),
            PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT,
        )
        val n = NotificationCompat.Builder(this, Push.CHANNEL)
            .setSmallIcon(R.drawable.ic_stat_carril)
            .setContentTitle(title)
            .setContentText(text.ifBlank { "Alerta ferroviário da Infraestruturas de Portugal" })
            .setStyle(NotificationCompat.BigTextStyle().bigText(text.ifBlank { title }))
            .setSubText("Infraestruturas de Portugal")
            .setColor(0xFF0F766E.toInt())
            .setAutoCancel(true)
            .setContentIntent(open)
            .build()
        runCatching { NotificationManagerCompat.from(this).notify(21_000 + ((d["id"] ?: link ?: title).hashCode() and 0x3ff), n) }
    }
}
