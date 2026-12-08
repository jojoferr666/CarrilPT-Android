package pt.carril.app.ui.alerts

import androidx.compose.ui.Alignment
import android.annotation.SuppressLint
import android.graphics.Bitmap
import android.webkit.WebView
import android.webkit.WebViewClient
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.ui.draw.clip
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.outlined.OpenInNew
import androidx.compose.material.icons.outlined.Campaign
import androidx.compose.material.icons.outlined.Info
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.FilterChip
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Tab
import androidx.compose.material3.TabRow
import androidx.compose.material3.Text
import androidx.compose.material3.pulltorefresh.PullToRefreshBox
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.dp
import androidx.compose.ui.viewinterop.AndroidView
import androidx.lifecycle.ViewModel
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.viewModelScope
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.async
import kotlinx.coroutines.launch
import pt.carril.app.AppContainer
import pt.carril.app.data.remote.AlertsApi
import pt.carril.app.data.remote.AlertLevel
import pt.carril.app.data.remote.IpAlert
import pt.carril.app.data.remote.RailAlert
import pt.carril.app.data.repo.Load
import pt.carril.app.data.repo.loadCatching
import pt.carril.app.ui.appViewModel
import pt.carril.app.ui.components.ErrorState
import pt.carril.app.ui.components.InfoBanner
import pt.carril.app.ui.components.ListRow
import pt.carril.app.ui.components.LoadingState
import pt.carril.app.ui.components.MessageState
import pt.carril.app.ui.components.RowDivider
import pt.carril.app.ui.components.ScreenScaffold
import pt.carril.app.ui.more.openUrl
import pt.carril.app.ui.navigation.AppNav
import java.time.format.DateTimeFormatter
import java.util.Locale

class AlertsViewModel(private val c: AppContainer) : ViewModel() {
    private val _ip = MutableStateFlow<Load<List<IpAlert>>>(Load.Loading)
    val ip: StateFlow<Load<List<IpAlert>>> = _ip.asStateFlow()
    private val _rail = MutableStateFlow<Load<List<RailAlert>>>(Load.Loading)
    val rail: StateFlow<Load<List<RailAlert>>> = _rail.asStateFlow()
    private val _refreshing = MutableStateFlow(false)
    val refreshing: StateFlow<Boolean> = _refreshing.asStateFlow()

    init { load(false) }

    fun load(force: Boolean = true) {
        viewModelScope.launch {
            _refreshing.value = force
            val r = async { loadCatching { c.rail.railAlerts(force) } }
            val i = async { loadCatching { c.rail.ipAlerts(force) } }
            // A IP não publica a data dos alertas: mostra-se quando a app os viu pela 1.ª vez.
            _rail.value = r.await().let { res ->
                if (res is Load.Ok) {
                    val seen = runCatching { c.local.markAlertsSeen(res.value.map { it.link }) }.getOrDefault(emptyMap())
                    Load.Ok(res.value.map { it.copy(firstSeen = seen[it.link]) })
                } else res
            }
            _ip.value = i.await()
            _refreshing.value = false
        }
    }
}

private val dateFmt = DateTimeFormatter.ofPattern("d MMM yyyy, HH:mm", Locale("pt", "PT"))

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun AlertsScreen(nav: AppNav) {
    val vm = appViewModel { AlertsViewModel(it) }
    val ip by vm.ip.collectAsStateWithLifecycle()
    val rail by vm.rail.collectAsStateWithLifecycle()
    val refreshing by vm.refreshing.collectAsStateWithLifecycle()
    val context = LocalContext.current
    var tab by rememberSaveable { mutableStateOf(0) }
    var railOnly by rememberSaveable { mutableStateOf(true) }

    ScreenScaffold(
        title = "Avisos",
        subtitle = "Infraestruturas de Portugal e CP",
        onBack = nav::back,
        actions = {
            IconButton(onClick = {
                openUrl(context, if (tab == 0) AlertsApi.RAIL_ALERTS_PAGE else AlertsApi.CP_ALERTS_PAGE)
            }) { Icon(Icons.AutoMirrored.Outlined.OpenInNew, "Abrir no browser") }
        },
    ) { padding ->
        Column(Modifier.fillMaxSize().padding(padding)) {
            TabRow(selectedTabIndex = tab, containerColor = MaterialTheme.colorScheme.background) {
                Tab(selected = tab == 0, onClick = { tab = 0 }, text = { Text("Alertas IP") })
                Tab(selected = tab == 1, onClick = { tab = 1 }, text = { Text("Avisos CP") })
            }
            if (tab == 0) {
                PullToRefreshBox(isRefreshing = refreshing, onRefresh = { vm.load() }, modifier = Modifier.fillMaxSize(), indicator = { if (refreshing) pt.carril.app.ui.components.CarrilLoader(Modifier.align(Alignment.TopCenter).padding(top = 12.dp), size = 44.dp) }) {
                    LazyColumn(Modifier.fillMaxSize(), contentPadding = PaddingValues(bottom = 24.dp)) {
                        item { SectionTitle("Alertas ferroviários") }
                        when (val ra = rail) {
                            is Load.Loading -> item { LoadingState() }
                            is Load.Error -> item { ErrorState(ra.message, onRetry = { vm.load() }) }
                            is Load.Ok -> {
                                if (ra.value.isEmpty()) {
                                    item {
                                        Text(
                                            "Sem alertas ferroviários de momento.",
                                            Modifier.padding(horizontal = 16.dp, vertical = 8.dp),
                                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                                        )
                                    }
                                }
                                items(ra.value, key = { "r-" + it.link }) { a ->
                                    RailAlertRow(a, onClick = { openUrl(context, a.link) }, modifier = Modifier.animateItem())
                                    RowDivider(36.dp)
                                }
                            }
                        }
                        item { SectionTitle("Comunicados da IP") }
                        item {
                            FilterChip(
                                selected = railOnly,
                                onClick = { railOnly = !railOnly },
                                label = { Text("Só ferrovia") },
                                modifier = Modifier.padding(horizontal = 16.dp, vertical = 8.dp),
                            )
                        }
                        when (val r = ip) {
                            is Load.Loading -> item { LoadingState() }
                            is Load.Error -> item { ErrorState(r.message, onRetry = { vm.load() }) }
                            is Load.Ok -> {
                                val list = r.value.filter { !railOnly || it.isRail }
                                if (list.isEmpty()) {
                                    item {
                                        MessageState(
                                            Icons.Outlined.Campaign,
                                            if (railOnly) "Sem constrangimentos ferroviários" else "Sem avisos",
                                            message = "A IP não tem avisos ferroviários recentes nesta categoria.",
                                        )
                                    }
                                }
                                items(list, key = { it.link + it.title }) { a ->
                                    ListRow(
                                        title = a.title,
                                        subtitle = listOfNotNull(a.publishedAt?.format(dateFmt), a.summary).joinToString(" · "),
                                        trailing = { Icon(Icons.AutoMirrored.Outlined.OpenInNew, null, tint = MaterialTheme.colorScheme.outline) },
                                        onClick = { if (a.link.isNotBlank()) openUrl(context, a.link) },
                                        modifier = Modifier.animateItem(),
                                    )
                                    RowDivider()
                                }
                            }
                        }
                        item {
                            InfoBanner(
                                "Fontes: servicos.infraestruturasdeportugal.pt/pt-pt/alertas e o feed \"Alertas / Avisos / Condicionamentos\" da IP.",
                                modifier = Modifier.padding(16.dp),
                                icon = Icons.Outlined.Info,
                            )
                        }
                    }
                }
            } else {
                CpAlertsWeb()
            }
        }
    }
}

@Composable
private fun SectionTitle(text: String) {
    Text(
        text.uppercase(),
        Modifier.padding(start = 16.dp, top = 18.dp, bottom = 4.dp),
        style = MaterialTheme.typography.labelMedium,
        color = MaterialTheme.colorScheme.primary,
    )
}

fun alertColor(level: AlertLevel): androidx.compose.ui.graphics.Color = when (level) {
    AlertLevel.SUSPENDED -> pt.carril.app.ui.theme.BigDelay
    AlertLevel.CONDITIONED -> pt.carril.app.ui.theme.SmallDelay
    AlertLevel.NORMALIZED -> pt.carril.app.ui.theme.OnTime
    AlertLevel.INFO -> pt.carril.app.ui.theme.Cancelled
}

@Composable
fun RailAlertRow(a: RailAlert, onClick: () -> Unit, modifier: Modifier = Modifier) {
    androidx.compose.foundation.layout.Row(
        modifier
            .fillMaxWidth()
            .clickable(onClick = onClick)
            .padding(horizontal = 16.dp, vertical = 12.dp),
    ) {
        Box(
            Modifier
                .padding(top = 6.dp)
                .size(10.dp)
                .clip(CircleShape)
                .background(alertColor(a.level))
        )
        androidx.compose.foundation.layout.Spacer(Modifier.width(10.dp))
        Column(Modifier.weight(1f)) {
            Text(a.title, style = MaterialTheme.typography.bodyLarge)
            a.firstSeen?.let { t ->
                Text(
                    "Visto desde " + java.time.Instant.ofEpochMilli(t).atZone(pt.carril.app.util.TimeUtils.Lisbon).format(dateFmt),
                    style = MaterialTheme.typography.labelSmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }
            a.summary?.let {
                Text(it, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant, maxLines = 3)
            }
        }
    }
}

/** Os avisos da CP são carregados por JavaScript no site, por isso são mostrados numa vista web. */
@SuppressLint("SetJavaScriptEnabled")
@Composable
private fun CpAlertsWeb() {
    var loading by remember { mutableStateOf(true) }
    Box(Modifier.fillMaxSize()) {
        AndroidView(
            modifier = Modifier.fillMaxSize(),
            factory = { ctx ->
                WebView(ctx).apply {
                    settings.javaScriptEnabled = true
                    settings.domStorageEnabled = true
                    settings.allowFileAccess = false
                    settings.allowContentAccess = false
                    webViewClient = object : WebViewClient() {
                        override fun onPageStarted(view: WebView?, url: String?, favicon: Bitmap?) { loading = true }
                        override fun onPageFinished(view: WebView?, url: String?) { loading = false }

                        /** Só páginas da CP (https) ficam aqui; o resto abre no browser. */
                        override fun shouldOverrideUrlLoading(view: WebView?, request: android.webkit.WebResourceRequest?): Boolean {
                            val uri = request?.url ?: return true
                            val host = uri.host.orEmpty().lowercase()
                            if (uri.scheme == "https" && (host == "cp.pt" || host.endsWith(".cp.pt"))) return false
                            if (uri.scheme == "https" || uri.scheme == "http") {
                                runCatching { ctx.startActivity(android.content.Intent(android.content.Intent.ACTION_VIEW, uri).addFlags(android.content.Intent.FLAG_ACTIVITY_NEW_TASK)) }
                            }
                            return true
                        }
                    }
                    loadUrl(AlertsApi.CP_ALERTS_PAGE)
                }
            },
            onRelease = { it.destroy() },
        )
        AnimatedVisibility(visible = loading) {
            LinearProgressIndicator(Modifier.fillMaxWidth())
        }
    }
}
