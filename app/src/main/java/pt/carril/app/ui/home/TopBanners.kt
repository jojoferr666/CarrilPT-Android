package pt.carril.app.ui.home

import android.content.Context
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.CalendarMonth
import androidx.compose.material.icons.outlined.Close
import androidx.compose.material.icons.outlined.Info
import androidx.compose.material.icons.outlined.SystemUpdate
import androidx.compose.material.icons.outlined.Campaign
import androidx.compose.material.icons.outlined.WarningAmber
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import kotlinx.coroutines.launch
import pt.carril.app.CarrilApp
import pt.carril.app.data.remote.AppBanner
import pt.carril.app.follow.NotificationLog
import pt.carril.app.ui.components.FlatCard
import pt.carril.app.ui.navigation.AppNav
import pt.carril.app.ui.navigation.Routes
import pt.carril.app.update.Updater

/** Faixas fechadas pelo utilizador e avisos já postos no sininho (guardados no telemóvel, por id). */
private object BannerPrefs {
    private const val NAME = "faixas"
    fun closed(ctx: Context): Set<String> = ctx.getSharedPreferences(NAME, Context.MODE_PRIVATE).getStringSet("fechadas", emptySet())!!
    fun close(ctx: Context, id: String) {
        val p = ctx.getSharedPreferences(NAME, Context.MODE_PRIVATE)
        // shortcut: a lista cresce sem limite (ids pequenos, poucos por mês); limpar se um dia pesar.
        p.edit().putStringSet("fechadas", p.getStringSet("fechadas", emptySet())!! + id).apply()
    }
    /** Põe no sininho, uma vez, os avisos da app e as ocorrências no topo. */
    fun logOnce(ctx: Context, banners: List<AppBanner>, logIp: Boolean) {
        val p = ctx.getSharedPreferences(NAME, Context.MODE_PRIVATE)
        val logged = p.getStringSet("no_sino", emptySet())!!
        val fresh = banners.filter { it.id !in logged && (it.kind != "ip" || logIp) }
        if (fresh.isEmpty()) return
        fresh.forEach { b ->
            val kind = when (b.kind) { "ocorrencia" -> NotificationLog.Kind.OCCURRENCE; "ip" -> NotificationLog.Kind.IP_ALERT; else -> NotificationLog.Kind.NOTICE }
            val route = when { b.train != null -> Routes.train(b.train); b.kind == "ocorrencia" -> Routes.OCCURRENCES; b.kind == "ip" -> Routes.ALERTS; else -> null }
            NotificationLog.add(ctx, kind, b.title, b.body.orEmpty(), main = true, route = route)
        }
        p.edit().putStringSet("no_sino", (logged + fresh.map { it.id }).toList().takeLast(300).toSet()).apply()
    }
}

/** Faixas do topo do Início: atualização da app, avisos (horários, greves), ocorrências no topo, aviso da IP. */
@Composable
fun TopBanners(nav: AppNav) {
    val ctx = LocalContext.current
    val app = ctx.applicationContext as CarrilApp
    val settings = pt.carril.app.ui.LocalSettings.current
    var banners by remember { mutableStateOf<List<AppBanner>>(emptyList()) }
    var closed by remember { mutableStateOf(BannerPrefs.closed(ctx)) }
    val update by Updater.state.collectAsStateWithLifecycle()
    val scope = rememberCoroutineScope()

    LaunchedEffect(Unit) {
        val list = runCatching { app.container.supabase.appBanners() }.getOrNull() ?: return@LaunchedEffect
        // O aviso da IP só aparece a quem não escolheu "Não notificar"; só ferroviários vêm do servidor.
        banners = list.filter { it.kind != "ip" || settings.ipAlertsMode != pt.carril.app.data.local.IpAlertsMode.OFF }
        // Com push configurado, os avisos da IP já chegam ao sininho pela notificação.
        BannerPrefs.logOnce(ctx, banners, logIp = settings.ipAlertsInBell && !pt.carril.app.push.Push.available(ctx))
    }

    val visible = banners.filter { it.id !in closed }.sortedBy { it.priority }
    val close = { id: String -> BannerPrefs.close(ctx, id); closed = closed + id }

    Column(verticalArrangement = Arrangement.spacedBy(10.dp), modifier = Modifier.padding(bottom = if (visible.isNotEmpty() || update is Updater.State.Available || update is Updater.State.Downloading) 16.dp else 0.dp)) {
        when (val u = update) {
            is Updater.State.Available -> if ("upd:${u.v.versionCode}" !in closed) Banner(
                icon = Icons.Outlined.SystemUpdate,
                title = "Nova versão ${u.v.versionName}",
                body = u.v.notes.firstOrNull() ?: "Há uma versão nova da CarrilPT.",
                action = "Atualizar",
                onAction = { scope.launch { Updater.downloadAndInstall(ctx, u.v) } },
                onClose = { close("upd:${u.v.versionCode}") },
            )
            is Updater.State.Downloading -> FlatCard(Modifier.fillMaxWidth()) {
                Text("A descarregar a versão ${u.v.versionName}…", style = MaterialTheme.typography.titleSmall)
                LinearProgressIndicator(progress = { u.progress }, modifier = Modifier.fillMaxWidth().padding(top = 10.dp))
            }
            is Updater.State.Failed -> if (u.v != null) Banner(
                icon = Icons.Outlined.SystemUpdate,
                title = "Atualização falhou",
                body = u.message,
                action = "Tentar outra vez",
                onAction = { scope.launch { Updater.downloadAndInstall(ctx, u.v) } },
                onClose = { close("upd:${u.v.versionCode}") },
            )
            else -> Unit
        }
        visible.forEach { b ->
            val openLink: () -> Unit = { b.url?.let { pt.carril.app.ui.more.openUrl(ctx, it) } }
            val (icon, action, onAction) = when (b.kind) {
                "ocorrencia" -> Triple<ImageVector, String?, () -> Unit>(Icons.Outlined.WarningAmber, if (b.train != null) "Ver comboio" else "Ver ocorrências", { b.train?.let { nav.train(it) } ?: nav.go(Routes.OCCURRENCES) })
                "ip" -> Triple(Icons.Outlined.Campaign, "Ver alertas", { nav.go(Routes.ALERTS) })
                "horarios" -> Triple(Icons.Outlined.CalendarMonth, b.url?.let { "Ver horários na CP" }, openLink)
                "greve" -> Triple(Icons.Outlined.WarningAmber, b.url?.let { "Saber mais" }, openLink)
                else -> Triple(Icons.Outlined.Info, b.url?.let { "Saber mais" }, openLink)
            }
            val sub = listOfNotNull(b.train?.let { "Comboio $it" }, b.station).joinToString(" · ").ifBlank { null }
            Banner(
                icon = icon,
                title = b.title,
                body = listOfNotNull(b.body, sub).joinToString("\n").ifBlank { null },
                action = action,
                onAction = { onAction() },
                onClose = { close(b.id) },
                strong = b.kind == "greve",
            )
        }
    }
}

@Composable
private fun Banner(
    icon: ImageVector,
    title: String,
    body: String?,
    action: String?,
    onAction: () -> Unit,
    onClose: () -> Unit,
    strong: Boolean = false,
) {
    FlatCard(Modifier.fillMaxWidth(), contentPadding = PaddingValues(start = 16.dp, top = 12.dp, end = 4.dp, bottom = if (action != null) 4.dp else 12.dp)) {
        Row(verticalAlignment = Alignment.Top) {
            Icon(
                icon, null,
                Modifier.padding(top = 2.dp).size(22.dp),
                tint = if (strong) pt.carril.app.ui.theme.BigDelay else MaterialTheme.colorScheme.primary,
            )
            Column(Modifier.weight(1f).padding(start = 12.dp, end = 4.dp)) {
                Text(title, style = MaterialTheme.typography.titleSmall, maxLines = 2, overflow = TextOverflow.Ellipsis)
                body?.let { Text(it, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant, maxLines = 4, overflow = TextOverflow.Ellipsis, modifier = Modifier.padding(top = 2.dp)) }
                action?.let { TextButton(onClick = onAction, contentPadding = PaddingValues(horizontal = 0.dp)) { Text(it) } }
            }
            IconButton(onClick = onClose, modifier = Modifier.size(36.dp)) { Icon(Icons.Outlined.Close, "Fechar", Modifier.size(18.dp)) }
        }
    }
}
