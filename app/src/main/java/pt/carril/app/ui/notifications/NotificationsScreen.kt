package pt.carril.app.ui.notifications

import android.Manifest
import android.content.pm.PackageManager
import android.os.Build
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.Campaign
import androidx.compose.material.icons.outlined.ExpandLess
import androidx.compose.material.icons.outlined.ExpandMore
import androidx.compose.material.icons.outlined.Info
import androidx.compose.material.icons.outlined.Luggage
import androidx.compose.material.icons.outlined.Notifications
import androidx.compose.material.icons.outlined.NotificationsOff
import androidx.compose.material.icons.outlined.Train
import androidx.compose.material.icons.outlined.WarningAmber
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.dp
import androidx.core.content.ContextCompat
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import pt.carril.app.follow.NotificationLog
import pt.carril.app.follow.NotificationLog.Entry
import pt.carril.app.ui.components.ListRow
import pt.carril.app.ui.components.MessageState
import pt.carril.app.ui.components.RowDivider
import pt.carril.app.ui.components.ScreenScaffold
import pt.carril.app.ui.components.SectionHeader
import pt.carril.app.ui.navigation.AppNav
import pt.carril.app.util.TimeUtils
import java.time.Instant
import java.time.LocalDate
import java.time.format.DateTimeFormatter
import java.util.Locale

/** Uma linha do histórico: uma notificação solta, ou um grupo (comboio seguido num dia) com o pormenor. */
private data class Item(val key: String, val head: Entry, val details: List<Entry>)

/** Agrupa: as do mesmo grupo numa linha (a principal mais recente à vista); as outras uma a uma. */
private fun group(entries: List<Entry>): List<Item> {
    val out = ArrayList<Item>()
    val seen = HashSet<String>()
    for (e in entries) {
        val g = e.group
        if (g == null) { out += Item("e${e.id}", e, emptyList()); continue }
        if (!seen.add(g)) continue
        val all = entries.filter { it.group == g }
        out += Item(g, all.firstOrNull { it.main } ?: all.first(), all)
    }
    return out
}

private val TIME = DateTimeFormatter.ofPattern("HH:mm")
private val DAY = DateTimeFormatter.ofPattern("EEEE, d 'de' MMMM", Locale.forLanguageTag("pt-PT"))

private fun dayOf(e: Entry): LocalDate = Instant.ofEpochMilli(e.at).atZone(TimeUtils.Lisbon).toLocalDate()
private fun timeOf(e: Entry): String = Instant.ofEpochMilli(e.at).atZone(TimeUtils.Lisbon).format(TIME)

private fun dayLabel(d: LocalDate): String {
    val today = TimeUtils.today()
    return when (d) {
        today -> "Hoje"
        today.minusDays(1) -> "Ontem"
        else -> d.format(DAY).replaceFirstChar { it.uppercase() }
    }
}

private fun iconOf(k: NotificationLog.Kind): ImageVector = when (k) {
    NotificationLog.Kind.FOLLOW -> Icons.Outlined.Train
    NotificationLog.Kind.TRIP -> Icons.Outlined.Luggage
    NotificationLog.Kind.OCCURRENCE -> Icons.Outlined.WarningAmber
    NotificationLog.Kind.IP_ALERT -> Icons.Outlined.Campaign
    NotificationLog.Kind.NOTICE -> Icons.Outlined.Info
}

@Composable
fun NotificationsScreen(nav: AppNav) {
    val ctx = LocalContext.current
    val entries by NotificationLog.entries.collectAsStateWithLifecycle()
    var expanded by rememberSaveable { mutableStateOf(setOf<String>()) }
    // Ao sair, as que estavam à vista ficam vistas (o ponto no sininho desaparece).
    DisposableEffect(Unit) { onDispose { NotificationLog.markSeen(ctx) } }

    val allowed = Build.VERSION.SDK_INT < 33 ||
        ContextCompat.checkSelfPermission(ctx, Manifest.permission.POST_NOTIFICATIONS) == PackageManager.PERMISSION_GRANTED

    ScreenScaffold(
        title = "Notificações",
        subtitle = "Últimos 30 dias, guardadas só no telemóvel",
        onBack = nav::back,
        actions = { if (entries.isNotEmpty()) TextButton(onClick = { NotificationLog.clear(ctx) }) { Text("Limpar") } },
    ) { padding ->
        val items = group(entries)
        LazyColumn(Modifier.fillMaxSize().padding(padding), contentPadding = PaddingValues(bottom = 32.dp)) {
            if (!allowed) item {
                ListRow(
                    title = "Notificações desligadas",
                    subtitle = "O histórico continua a ser registado aqui. Para receberes os avisos, ativa as notificações da CarrilPT nas definições do Android.",
                    leading = { Icon(Icons.Outlined.NotificationsOff, null, tint = MaterialTheme.colorScheme.onSurfaceVariant) },
                    onClick = {
                        ctx.startActivity(
                            android.content.Intent(android.provider.Settings.ACTION_APP_NOTIFICATION_SETTINGS)
                                .putExtra(android.provider.Settings.EXTRA_APP_PACKAGE, ctx.packageName)
                        )
                    },
                )
                RowDivider(56.dp)
            }
            if (items.isEmpty()) item {
                MessageState(Icons.Outlined.Notifications, "Sem notificações", message = "Aqui aparecem os avisos dos comboios que segues, os lembretes das viagens, as ocorrências e os avisos da IP.")
            }
            var lastDay: LocalDate? = null
            items.forEach { g ->
                val d = dayOf(g.head)
                if (d != lastDay) {
                    lastDay = d
                    item(key = "d$d") { SectionHeader(dayLabel(d), modifier = Modifier.padding(horizontal = 20.dp)) }
                }
                item(key = g.key) {
                    val open = g.key in expanded
                    val more = g.details.size - 1
                    Column(Modifier.fillMaxWidth()) {
                        ListRow(
                            title = g.head.title,
                            subtitle = listOfNotNull(g.head.text.ifBlank { null }, timeOf(g.head)).joinToString(" · "),
                            leading = { Icon(iconOf(g.head.kind), null, tint = MaterialTheme.colorScheme.primary) },
                            trailing = if (more > 0) ({
                                IconButton(onClick = { expanded = if (open) expanded - g.key else expanded + g.key }) {
                                    Icon(if (open) Icons.Outlined.ExpandLess else Icons.Outlined.ExpandMore, if (open) "Esconder pormenor" else "Ver pormenor ($more)")
                                }
                            }) else null,
                            onClick = g.head.route?.let { r -> { nav.go(r) } },
                        )
                        AnimatedVisibility(open) {
                            Column(Modifier.padding(start = 40.dp)) {
                                g.details.filter { e -> e.id != g.head.id }.forEach { e ->
                                    ListRow(
                                        title = e.title,
                                        subtitle = listOfNotNull(e.text.ifBlank { null }, timeOf(e)).joinToString(" · "),
                                        trailing = null,
                                    )
                                }
                            }
                        }
                        RowDivider(56.dp)
                    }
                }
            }
        }
    }
}
