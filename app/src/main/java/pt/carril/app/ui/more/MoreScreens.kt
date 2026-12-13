package pt.carril.app.ui.more

import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.compose.material.icons.outlined.Insights
import androidx.compose.material.icons.outlined.Luggage
import android.content.Context
import android.content.Intent
import android.net.Uri
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.ui.graphics.Color
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.selection.selectable
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.Slideshow
import androidx.compose.material.icons.outlined.School
import androidx.compose.material.icons.automirrored.filled.KeyboardArrowRight
import androidx.compose.material.icons.automirrored.outlined.OpenInNew
import androidx.compose.material.icons.outlined.Block
import androidx.compose.material.icons.outlined.BookmarkBorder
import androidx.compose.material.icons.outlined.Gavel
import androidx.compose.material.icons.outlined.Route
import androidx.compose.material.icons.outlined.Campaign
import androidx.compose.material.icons.outlined.ContactMail
import androidx.compose.material.icons.outlined.Favorite
import androidx.compose.material.icons.outlined.Info
import androidx.compose.material.icons.outlined.Lock
import androidx.compose.material.icons.outlined.LockOpen
import androidx.compose.material.icons.outlined.Policy
import androidx.compose.material.icons.outlined.Settings
import androidx.compose.material.icons.outlined.Star
import androidx.compose.material.icons.outlined.Train
import androidx.compose.material.icons.outlined.ViewModule
import androidx.compose.material.icons.outlined.VolunteerActivism
import androidx.compose.material.icons.outlined.WarningAmber
import androidx.compose.material.icons.outlined.Groups
import androidx.compose.material3.Button
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.RadioButton
import androidx.compose.material3.SegmentedButton
import androidx.compose.material3.SegmentedButtonDefaults
import androidx.compose.material3.SingleChoiceSegmentedButtonRow
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.unit.dp
import kotlinx.coroutines.launch
import pt.carril.app.BuildConfig
import pt.carril.app.Config
import pt.carril.app.data.local.ThemeMode
import pt.carril.app.ui.LocalAppContainer
import pt.carril.app.ui.LocalSettings
import pt.carril.app.ui.components.FlatCard
import pt.carril.app.ui.components.ListRow
import pt.carril.app.ui.components.RowDivider
import pt.carril.app.ui.components.ScreenScaffold
import pt.carril.app.ui.contrib.ContributorDialog
import pt.carril.app.ui.navigation.AppNav
import pt.carril.app.ui.navigation.Routes
import pt.carril.app.ui.navigation.TrainListMode

fun openUrl(context: Context, url: String) {
    runCatching { context.startActivity(Intent(Intent.ACTION_VIEW, Uri.parse(url))) }
}

fun sendEmail(context: Context, to: String, subject: String, body: String) {
    val uri = Uri.parse("mailto:" + Uri.encode(to) + "?subject=" + Uri.encode(subject) + "&body=" + Uri.encode(body))
    runCatching { context.startActivity(Intent(Intent.ACTION_SENDTO, uri)) }
}

@Composable
fun MoreScreen(nav: AppNav) {
    val context = LocalContext.current
    val settings = LocalSettings.current
    var showLogin by rememberSaveable { mutableStateOf(false) }

    val listState = pt.carril.app.ui.navigation.rememberScrollToTopOn(pt.carril.app.ui.navigation.Tabs.MORE)
    LazyColumn(Modifier.fillMaxSize().statusBarsPadding(), state = listState, contentPadding = PaddingValues(bottom = 24.dp)) {
        item {
            Text("Mais", Modifier.padding(start = 20.dp, top = 12.dp, bottom = 8.dp), style = MaterialTheme.typography.headlineMedium)
        }
        item { Group("Dados") }
        item {
            GroupCard {
                MoreRow(Icons.Outlined.Star, "Favoritos", "Os teus comboios e estações") { nav.go(Routes.FAVORITES) }
                RowDivider(56.dp)
                MoreRow(Icons.Outlined.Luggage, "As minhas viagens", "Quilómetros, estações e pontualidade (só neste telemóvel)") { nav.go(Routes.TRIP_STATS) }
                RowDivider(56.dp)
                MoreRow(Icons.Outlined.Train, "Comboios", "Todos os comboios de hoje") { nav.trains(TrainListMode.ALL) }
                RowDivider(56.dp)
                MoreRow(Icons.Outlined.Block, "Comboios suprimidos") { nav.trains(TrainListMode.CANCELED) }
                RowDivider(56.dp)
                MoreRow(Icons.Outlined.WarningAmber, "Ocorrências", "CarrilPT e trainstatus.pt, com dia e hora") { nav.go(Routes.OCCURRENCES) }
                RowDivider(56.dp)
                MoreRow(Icons.Outlined.Campaign, "Avisos", "Constrangimentos da IP e avisos da CP") { nav.go(Routes.ALERTS) }
                RowDivider(56.dp)
                MoreRow(Icons.Outlined.ViewModule, "Material circulante", "Unidades em serviço e histórico") { nav.go(Routes.ROLLING_STOCK) }

            }
        }
        item { Group("Contribuidor") }
        item {
            GroupCard {
                MoreRow(
                    if (settings.isContributor) Icons.Outlined.LockOpen else Icons.Outlined.Lock,
                    "Contribuidor CarrilPT",
                    if (settings.isContributor) "Sessão iniciada como ${settings.contributorName}" else "Indicar unidades e escrever ocorrências",
                ) { showLogin = true }
            }
        }
        item { Group("App") }
        item {
            GroupCard {
                MoreRow(Icons.Outlined.Settings, "Definições", "Tema, cor dos botões, som de abertura, tempo real, mapa e percursos") { nav.go(Routes.SETTINGS) }
                RowDivider(56.dp)
                MoreRow(Icons.Outlined.School, "Ver tutorial", "Onde está cada coisa na app, em sete passos") { pt.carril.app.ui.intro.Tutorial.start() }
                RowDivider(56.dp)
                MoreRow(Icons.Outlined.Slideshow, "Ver apresentação", "As principais funcionalidades, com ecrãs da app") { pt.carril.app.ui.intro.IntroRequests.showOnboarding() }
                RowDivider(56.dp)
                MoreRow(Icons.Outlined.Info, "Sobre", "Fontes de dados e como se calcula a fiabilidade") { nav.go(Routes.ABOUT) }
                RowDivider(56.dp)
                MoreRow(Icons.Outlined.Policy, "Privacidade", "O que fica no telemóvel e o que é pedido à internet") { nav.go(Routes.PRIVACY) }
                RowDivider(56.dp)
                MoreRow(Icons.Outlined.Gavel, "Termos de utilização", "App independente; horários indicativos") { nav.go(Routes.TERMS) }
                RowDivider(56.dp)
                MoreRow(Icons.Outlined.ContactMail, "Contacto", "Erros e sugestões") { nav.go(Routes.CONTACT) }
                RowDivider(56.dp)
                MoreRow(Icons.Outlined.VolunteerActivism, "Apoiar o trainstatus.pt", external = true) { openUrl(context, Config.TRAINSTATUS_DONATE_URL) }
                RowDivider(56.dp)
                MoreRow(Icons.Outlined.Favorite, "comboios.live no GitHub", external = true) { openUrl(context, Config.COMBOIOS_LIVE_REPO) }
            }
        }
        item {
            Text(
                "CarrilPT ${BuildConfig.VERSION_NAME}",
                Modifier.fillMaxWidth().padding(24.dp),
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
        }
    }

    if (showLogin) ContributorDialog(onDismiss = { showLogin = false })
}

@Composable
private fun Group(title: String) {
    Text(
        title.uppercase(),
        Modifier.padding(start = 20.dp, top = 20.dp, bottom = 8.dp),
        style = MaterialTheme.typography.labelMedium,
        color = MaterialTheme.colorScheme.primary,
    )
}

@Composable
private fun GroupCard(content: @Composable () -> Unit) {
    FlatCard(Modifier.fillMaxWidth().padding(horizontal = 16.dp), contentPadding = PaddingValues(0.dp)) { content() }
}

@Composable
private fun MoreRow(icon: ImageVector, title: String, subtitle: String? = null, external: Boolean = false, onClick: () -> Unit) {
    ListRow(
        title = title,
        subtitle = subtitle,
        leading = { Icon(icon, null, tint = MaterialTheme.colorScheme.onSurfaceVariant) },
        trailing = if (external) ({ Icon(Icons.AutoMirrored.Outlined.OpenInNew, null, tint = MaterialTheme.colorScheme.outline) }) else ListRowDefaultTrailing,
        onClick = onClick,
    )
}

private val ListRowDefaultTrailing: @Composable () -> Unit = {
    Icon(
        Icons.AutoMirrored.Filled.KeyboardArrowRight,
        null,
        tint = MaterialTheme.colorScheme.outline,
    )
}

// ---------- Definições ----------

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun SettingsScreen(nav: AppNav) {
    val container = LocalAppContainer.current
    val settings = LocalSettings.current
    val scope = rememberCoroutineScope()
    val store = container.settings

    ScreenScaffold(title = "Definições", onBack = nav::back) { padding ->
        Column(
            Modifier
                .fillMaxSize()
                .padding(padding)
                .verticalScroll(rememberScrollState())
                .padding(horizontal = 16.dp),
        ) {
            Label("Tema")
            FlatCard(Modifier.fillMaxWidth(), contentPadding = PaddingValues(vertical = 4.dp)) {
                ThemeMode.entries.forEach { mode ->
                    Row(
                        Modifier
                            .fillMaxWidth()
                            .selectable(selected = settings.themeMode == mode, role = Role.RadioButton) { store.setTheme(mode) }
                            .padding(horizontal = 12.dp, vertical = 4.dp),
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        RadioButton(selected = settings.themeMode == mode, onClick = null)
                        Spacer(Modifier.width(12.dp))
                        Text(mode.label, style = MaterialTheme.typography.bodyLarge)
                    }
                }
            }

            Label("Cor dos botões")
            FlatCard(Modifier.fillMaxWidth()) {
                Row(horizontalArrangement = Arrangement.spacedBy(12.dp), modifier = Modifier.fillMaxWidth()) {
                    pt.carril.app.data.local.AccentColor.entries.forEach { a ->
                        val color = when (a) {
                            pt.carril.app.data.local.AccentColor.TEAL -> if (pt.carril.app.ui.LocalDarkTheme.current) Color(0xFF6FD3BF) else Color(0xFF0F766E)
                            pt.carril.app.data.local.AccentColor.BLUE -> if (pt.carril.app.ui.LocalDarkTheme.current) Color(0xFF9CC3FF) else Color(0xFF1E5AA8)
                            pt.carril.app.data.local.AccentColor.VIOLET -> if (pt.carril.app.ui.LocalDarkTheme.current) Color(0xFFCFBDFE) else Color(0xFF5E4AAE)
                            pt.carril.app.data.local.AccentColor.ROSE -> if (pt.carril.app.ui.LocalDarkTheme.current) Color(0xFFFFB0CF) else Color(0xFF9C2F63)
                        }
                        val selected = settings.accent == a
                        Column(
                            Modifier
                                .weight(1f)
                                .selectable(selected = selected, role = Role.RadioButton) { store.setAccent(a) }
                                .padding(vertical = 6.dp),
                            horizontalAlignment = Alignment.CenterHorizontally,
                        ) {
                            Box(
                                Modifier
                                    .size(40.dp)
                                    .border(if (selected) 3.dp else 0.dp, MaterialTheme.colorScheme.onSurface, androidx.compose.foundation.shape.CircleShape)
                                    .padding(if (selected) 5.dp else 0.dp)
                                    .background(color, androidx.compose.foundation.shape.CircleShape),
                            )
                            Spacer(Modifier.height(6.dp))
                            Text(a.label, style = MaterialTheme.typography.labelMedium, maxLines = 1)
                        }
                    }
                }
            }

            Label("Tempo real")
            FlatCard(Modifier.fillMaxWidth()) {
                Text("Atualizar posições a cada", style = MaterialTheme.typography.bodyLarge)
                Spacer(Modifier.height(10.dp))
                Choice(listOf(5, 10, 30), settings.refreshSeconds, { "$it s" }) { store.setRefreshSeconds(it) }
                Spacer(Modifier.height(16.dp))
                SwitchRow(
                    "Incluir Fertagus",
                    "Mostra também os comboios da Fertagus (dados da Infraestruturas de Portugal; posição estimada pelo horário e pelo atraso).",
                    settings.includeFertagus,
                ) { v -> store.setIncludeFertagus(v); container.live.refresh() }
                Spacer(Modifier.height(8.dp))
                Text(
                    if (container.timetable.enabled) "Base de dados (Supabase): ligada — horários GTFS da CP e da Fertagus, suprimidos do dia e fiabilidade (CP, Fertagus e internacionais). Tempo real: comboios.live (CP) e Infraestruturas de Portugal (Fertagus, recolhida pelo Supabase)."
                    else "Base de dados (Supabase): não configurada — vê o README para a ligar.",
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }

            Label("Mapa")
            FlatCard(Modifier.fillMaxWidth(), contentPadding = PaddingValues(16.dp)) {
                SwitchRow("Linhas ferroviárias", "Desenha a rede (infraestrutura) por baixo dos comboios.", settings.showRailLines) { store.setShowRailLines(it) }
                Spacer(Modifier.height(14.dp))
                SwitchRow("Números dos comboios", "Mostra o número junto a cada comboio quando aproximas o mapa.", settings.showTrainLabels) { store.setShowTrainLabels(it) }
                Spacer(Modifier.height(14.dp))
                SwitchRow("Movimento suave", "Anima os comboios entre atualizações em vez de saltarem.", settings.smoothMarkers) { store.setSmoothMarkers(it) }
            }

            Label("Partidas e chegadas")
            FlatCard(Modifier.fillMaxWidth()) {
                Text("Mostrar os comboios das próximas", style = MaterialTheme.typography.bodyLarge)
                Spacer(Modifier.height(10.dp))
                Choice(listOf(1, 2, 3, 4, 6, 12), settings.boardHours, { "$it h" }) { store.setBoardHours(it) }
                Text(
                    "Aplica-se ao abrir uma estação e ao botão \"Ver mais\".",
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    modifier = Modifier.padding(top = 8.dp),
                )
            }

            Label("Abertura")
            FlatCard(Modifier.fillMaxWidth()) {
                SwitchRow(
                    "Som da animação de abertura",
                    "Toca ao abrir a app. Fica sempre em silêncio com o telemóvel em silêncio ou a vibrar.",
                    settings.openingSound,
                ) { store.setOpeningSound(it) }
            }

            Label("Comboio seguido (notificações)")
            FlatCard(Modifier.fillMaxWidth()) {
                SwitchRow(
                    "Avisar em cada estação",
                    "Notificação quando o comboio chega ou passa numa nova estação.",
                    settings.notifyEachStation,
                ) { store.setNotifyEachStation(it) }
                Spacer(Modifier.height(16.dp))
                Text("Avisar se estiver parado fora de uma estação há", style = MaterialTheme.typography.bodyLarge)
                Spacer(Modifier.height(10.dp))
                Choice(listOf(2, 3, 5, 10), settings.stationaryMinutes, { "$it min" }) { store.setStationaryMinutes(it) }
                Spacer(Modifier.height(16.dp))
                Text("Avisar quando o atraso aumentar", style = MaterialTheme.typography.bodyLarge)
                Spacer(Modifier.height(10.dp))
                Choice(listOf(3, 5, 10, 15), settings.delayAlertMinutes, { "+$it min" }) { store.setDelayAlertMinutes(it) }
            }

            Label("Lembretes das viagens guardadas")
            FlatCard(Modifier.fillMaxWidth()) {
                SwitchRow(
                    "Na véspera",
                    "Lembrete no dia antes da viagem.",
                    settings.reminderDayBefore,
                ) { store.setReminderDayBefore(it) }
                if (settings.reminderDayBefore) {
                    Spacer(Modifier.height(10.dp))
                    Choice(listOf(18, 19, 20, 21, 22), settings.reminderDayBeforeHour, { "${it}h" }) { store.setReminderDayBeforeHour(it) }
                }
                Spacer(Modifier.height(16.dp))
                Text("No próprio dia, antes da partida", style = MaterialTheme.typography.bodyLarge)
                Spacer(Modifier.height(10.dp))
                Choice(listOf(0, 1, 2, 3, 6), settings.reminderHoursBefore, { if (it == 0) "Não" else "$it h" }) { store.setReminderHoursBefore(it) }
                Text(
                    "O lembrete para reservar lugar nos Intercidades mantém-se.",
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    modifier = Modifier.padding(top = 8.dp),
                )
            }

            Label("Avisos da Infraestruturas de Portugal")
            FlatCard(Modifier.fillMaxWidth(), contentPadding = PaddingValues(vertical = 4.dp)) {
                pt.carril.app.data.local.IpAlertsMode.entries.forEach { mode ->
                    Row(
                        Modifier
                            .fillMaxWidth()
                            .selectable(selected = settings.ipAlertsMode == mode, role = Role.RadioButton) { store.setIpAlertsMode(mode) }
                            .padding(horizontal = 12.dp, vertical = 4.dp),
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        RadioButton(selected = settings.ipAlertsMode == mode, onClick = null)
                        Spacer(Modifier.width(12.dp))
                        Text(mode.label, style = MaterialTheme.typography.bodyLarge)
                    }
                }
                Column(Modifier.padding(horizontal = 16.dp, vertical = 12.dp)) {
                    SwitchRow(
                        "Guardar no sininho",
                        "Os avisos novos ficam também no histórico de notificações.",
                        settings.ipAlertsInBell,
                    ) { store.setIpAlertsInBell(it) }
                    if (!pt.carril.app.push.Push.available(LocalContext.current)) Text(
                        "As notificações instantâneas ainda não estão ativas nesta versão. Os avisos novos aparecem no topo do Início.",
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                        modifier = Modifier.padding(top = 8.dp),
                    )
                }
            }

            Label("Atualizações")
            val update by pt.carril.app.update.Updater.state.collectAsStateWithLifecycle()
            val ctx = LocalContext.current
            FlatCard(Modifier.fillMaxWidth()) {
                Text("Versão ${BuildConfig.VERSION_NAME}", style = MaterialTheme.typography.bodyLarge)
                Text(
                    when (val u = update) {
                        is pt.carril.app.update.Updater.State.Available -> "Há uma versão nova: ${u.v.versionName}."
                        is pt.carril.app.update.Updater.State.Downloading -> "A descarregar a versão ${u.v.versionName}… ${(u.progress * 100).toInt()}%"
                        is pt.carril.app.update.Updater.State.Failed -> u.message
                        pt.carril.app.update.Updater.State.UpToDate -> "Tens a versão mais recente."
                        pt.carril.app.update.Updater.State.Idle -> "A app procura versões novas uma vez por dia (GitHub)."
                    },
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
                Spacer(Modifier.height(10.dp))
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    val u = update
                    if (u is pt.carril.app.update.Updater.State.Available) {
                        androidx.compose.material3.Button(onClick = { scope.launch { pt.carril.app.update.Updater.downloadAndInstall(ctx, u.v) } }) { Text("Atualizar") }
                    } else {
                        OutlinedButton(
                            enabled = u !is pt.carril.app.update.Updater.State.Downloading,
                            onClick = { scope.launch { pt.carril.app.update.Updater.checkForUpdate(ctx, force = true) } },
                        ) { Text("Procurar atualizações") }
                    }
                }
            }

            SectionTitle("Percursos")
            JourneySettingsContent(settings, store)

            Label("Dados")
            FlatCard(Modifier.fillMaxWidth()) {
                Text("Histórico de pesquisas", style = MaterialTheme.typography.bodyLarge)
                Text(
                    "Usado para os recentes da pesquisa. Fica apenas neste dispositivo.",
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
                Spacer(Modifier.height(10.dp))
                OutlinedButton(onClick = { scope.launch { container.local.clearHistory() } }) { Text("Limpar histórico") }
                Spacer(Modifier.height(16.dp))
                Text("Histórico de viagens", style = MaterialTheme.typography.bodyLarge)
                Text(
                    "As viagens feitas com \"A minha viagem\" (estações, horas e quilómetros aproximados), para as estatísticas. Fica apenas neste dispositivo.",
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
                Spacer(Modifier.height(10.dp))
                OutlinedButton(onClick = { scope.launch { container.local.clearTrips() } }) { Text("Apagar histórico de viagens") }
            }

            Spacer(Modifier.height(32.dp))
        }
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun Choice(options: List<Int>, selected: Int, label: (Int) -> String, onSelect: (Int) -> Unit) {
    SingleChoiceSegmentedButtonRow(Modifier.fillMaxWidth()) {
        options.forEachIndexed { i, v ->
            SegmentedButton(
                selected = selected == v,
                onClick = { onSelect(v) },
                shape = SegmentedButtonDefaults.itemShape(i, options.size),
                label = { Text(label(v), maxLines = 1) },
            )
        }
    }
}

/** Título de um grupo de definições (ex.: "Percursos"). */
@Composable
private fun SectionTitle(text: String) {
    Text(text, Modifier.padding(top = 28.dp), style = MaterialTheme.typography.titleMedium, color = MaterialTheme.colorScheme.primary)
}

@Composable
private fun Label(text: String) {
    Text(
        text,
        Modifier.padding(top = 20.dp, bottom = 8.dp),
        style = MaterialTheme.typography.titleSmall,
        color = MaterialTheme.colorScheme.onSurfaceVariant,
    )
}

/** Percursos: tempos de transbordo e avisos ao seguir uma viagem. */
@Composable
fun JourneySettingsScreen(nav: AppNav) {
    val settings = LocalSettings.current
    val store = LocalAppContainer.current.settings
    ScreenScaffold(title = "Definições de percurso", onBack = nav::back) { padding ->
        Column(
            Modifier
                .fillMaxSize()
                .padding(padding)
                .verticalScroll(rememberScrollState())
                .padding(horizontal = 16.dp),
        ) {
            JourneySettingsContent(settings, store)
            Spacer(Modifier.height(24.dp))
        }
    }
}

/** Secção "Percursos" (nas Definições): transbordos e avisos ao seguir uma viagem. */
@Composable
private fun JourneySettingsContent(settings: pt.carril.app.data.local.Settings, store: pt.carril.app.data.local.SettingsStore) {
    Label("Transbordos")
    FlatCard(Modifier.fillMaxWidth()) {
        MinutesSlider("Tempo mínimo", "Tempo que precisas para mudar de comboio", settings.minTransferMin, 1..30) { store.setMinTransfer(it) }
        Spacer(Modifier.height(16.dp))
        MinutesSlider("Espera máxima", "Ligações com mais espera não aparecem", settings.maxWaitMin, 30..240, step = 5) { store.setMaxWait(it) }
        Spacer(Modifier.height(8.dp))
        OutlinedButton(onClick = { store.setMinTransfer(5); store.setMaxWait(120) }) { Text("Repor 5 e 120 min") }
    }
    Label("Ao seguir uma viagem, avisar quando")
    FlatCard(Modifier.fillMaxWidth()) {
        SwitchRow("Transbordo em risco", "Com a próxima ligação possível, se houver", settings.tripAlertRisk) { store.setTripAlertRisk(it) }
        Spacer(Modifier.height(14.dp))
        SwitchRow("Antes de cada partida", "10 min antes, com a linha e o atraso", settings.tripAlertDeparture) { store.setTripAlertDeparture(it) }
        Spacer(Modifier.height(14.dp))
        SwitchRow("Chegada à estação de transbordo", "Diz a linha e a hora do comboio seguinte", settings.tripAlertTransfer) { store.setTripAlertTransfer(it) }
    }
    Label("A minha viagem")
    FlatCard(Modifier.fillMaxWidth()) {
        MinutesSlider("Aviso de chegada", "\"Chegas a … em N min\" antes do destino e de cada transbordo", settings.myTripApproachMin, 2..30) { store.setMyTripApproach(it) }
        Spacer(Modifier.height(14.dp))
        SwitchRow("Alarme forte", "Som de alarme e vibração repetidos até carregares em \"Acordei\" (para quem adormece)", settings.myTripAlarmOn) { store.setMyTripAlarm(it) }
        Spacer(Modifier.height(14.dp))
        SwitchRow("Sons da CarrilPT", "Anúncio da CP nas notificações e apito no alarme. Desligado: os sons do telemóvel", settings.appSounds) { store.setAppSounds(it) }
        if (settings.myTripAlarmOn) {
            Spacer(Modifier.height(12.dp))
            MinutesSlider("Tocar antes do destino ou transbordo", "Minutos antes da chegada prevista", settings.myTripAlarmMin, 1..30) { store.setMyTripAlarmMin(it) }
        }
        Spacer(Modifier.height(12.dp))
        Text(
            "Durante a viagem a app usa a localização do telemóvel para confirmar que vais a bordo. Não sai do telemóvel e não fica guardada.",
            style = MaterialTheme.typography.bodySmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
        )
    }
}

@Composable
private fun MinutesSlider(title: String, subtitle: String, value: Int, range: IntRange, step: Int = 1, onChange: (Int) -> Unit) {
    var v by remember(value) { mutableStateOf(value.toFloat()) }
    Row(verticalAlignment = Alignment.CenterVertically) {
        Text(title, style = MaterialTheme.typography.bodyLarge, modifier = Modifier.weight(1f))
        Text("${v.toInt()} min", style = MaterialTheme.typography.titleMedium)
    }
    Text(subtitle, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
    androidx.compose.material3.Slider(
        value = v,
        onValueChange = { v = (Math.round(it / step) * step).toFloat().coerceIn(range.first.toFloat(), range.last.toFloat()) },
        onValueChangeFinished = { onChange(v.toInt()) },
        valueRange = range.first.toFloat()..range.last.toFloat(),
        steps = (range.last - range.first) / step - 1,
    )
}

@Composable
private fun SwitchRow(title: String, subtitle: String, checked: Boolean, onChange: (Boolean) -> Unit) {
    Row(
        Modifier.fillMaxWidth().clickable { onChange(!checked) },
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Column(Modifier.weight(1f)) {
            Text(title, style = MaterialTheme.typography.bodyLarge)
            Text(subtitle, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
        }
        Spacer(Modifier.width(12.dp))
        Switch(checked = checked, onCheckedChange = onChange)
    }
}

// ---------- Sobre / Privacidade / Contacto ----------

@Composable
private fun TextPage(nav: AppNav, title: String, content: @Composable () -> Unit) {
    ScreenScaffold(title = title, onBack = nav::back) { padding ->
        Column(
            Modifier
                .fillMaxSize()
                .padding(padding)
                .verticalScroll(rememberScrollState())
                .padding(horizontal = 20.dp, vertical = 8.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp),
        ) { content() }
    }
}

@Composable
private fun Paragraph(text: String) {
    Text(text, style = MaterialTheme.typography.bodyLarge)
}

@Composable
private fun Heading(text: String) {
    Text(text, style = MaterialTheme.typography.titleMedium, modifier = Modifier.padding(top = 8.dp))
}

@Composable
fun AboutScreen(nav: AppNav) {
    val context = LocalContext.current
    TextPage(nav, "Sobre") {
        Paragraph(
            "O CarrilPT junta numa só app os comboios da CP e da Fertagus: onde estão agora, se vêm a horas, " +
                "de que linha partem, os comboios de mercadorias e de serviço e quão pontual cada comboio tem sido."
        )
        Heading("O que faz")
        Paragraph(
            "• Página de cada comboio: paragens com hora prevista e linha, percurso no mapa, cruzamentos previstos, material circulante e fiabilidade.\n" +
                "• Estações: serviços do dia, partidas, chegadas ou todos (também em vista de painel), mercadorias e serviço, e equipamentos da estação.\n" +
                "• Mapa em tempo real com filtros por serviço, velocidade máxima e n.º de vias da rede.\n" +
                "• Seguir um comboio com notificações, e widgets no ecrã inicial.\n" +
                "• Suprimidos, atrasados, ocorrências e avisos da IP.\n" +
                "• Fiabilidade por serviço, por rota e por comboio, recolhida pela própria app."
        )
        Heading("De onde vêm os dados")
        FlatCard(Modifier.fillMaxWidth(), contentPadding = PaddingValues(0.dp)) {
            ListRow("Infraestruturas de Portugal", subtitle = "Horários, partidas e chegadas, mercadorias e serviço, avisos e equipamentos das estações", onClick = { openUrl(context, Config.IP_URL) })
            RowDivider()
            ListRow("GTFS da CP (cp-gtfs-enhanced)", subtitle = "Horário do dia, linhas previstas e traçados; tempo real para a fiabilidade", onClick = { openUrl(context, Config.GTFS_ENHANCED_REPO) })
            RowDivider()
            ListRow("GTFS da Fertagus", subtitle = "Horários da Fertagus", onClick = { openUrl(context, "https://www.fertagus.pt") })
            RowDivider()
            ListRow("comboios.live", subtitle = "Posição, velocidade e ocupação dos comboios da CP", onClick = { openUrl(context, Config.COMBOIOS_LIVE_URL) })
            RowDivider()
            ListRow("LiveTagus (código aberto, MIT)", subtitle = "Números, composição e ocupação prevista dos comboios da Fertagus, e a forma de seguir a Fertagus na IP", onClick = { openUrl(context, "https://github.com/simonsays16/livetagus") })
            RowDivider()
            ListRow("trainstatus.pt", subtitle = "Ocorrências e unidades indicadas pela comunidade (arquivadas pela CarrilPT)", onClick = { openUrl(context, Config.TRAINSTATUS_URL) })
            RowDivider()
            ListRow("OpenStreetMap · OpenFreeMap", subtitle = "Mapa base e rede ferroviária (ODbL)", onClick = { openUrl(context, Config.OSM_COPYRIGHT_URL) })
            RowDivider()
            ListRow("Wikimedia Commons", subtitle = "Fotografias das estações (autor e licença em cada foto)", onClick = { openUrl(context, "https://commons.wikimedia.org") })
        }
        Heading("Como se calcula a fiabilidade")
        Paragraph(
            "A cada minuto o CarrilPT guarda as horas reais de passagem dos comboios de passageiros da CP. De madrugada, " +
                "resume cada comboio de cada dia: atraso à chegada ao destino, atraso máximo e se foi suprimido. Um comboio " +
                "conta como pontual quando chega com 5 minutos de atraso ou menos. A Fertagus e os comboios de mercadorias " +
                "e de serviço não entram."
        )
        Heading("Contribuidor")
        Paragraph(
            "O contribuidor da CarrilPT indica a unidade que fez cada serviço e escreve ocorrências. Toda a gente vê essas " +
                "contribuições, com o dia e a hora."
        )
        Paragraph(
            "As horas, linhas e posições vêm de fontes públicas e podem ter atraso ou erros. Os horários oficiais são da " +
                "responsabilidade da Infraestruturas de Portugal, da CP e da Fertagus."
        )
        Spacer(Modifier.height(4.dp))
        OutlinedButton(onClick = { openUrl(context, Config.REPO_URL) }) { Text("Código-fonte no GitHub") }
        Text("Versão ${BuildConfig.VERSION_NAME}", style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
        Spacer(Modifier.height(24.dp))
    }
}

@Composable
fun PrivacyScreen(nav: AppNav) {
    val context = LocalContext.current
    TextPage(nav, "Privacidade") {
        Paragraph("O CarrilPT não tem publicidade nem ferramentas de análise, e não precisas de conta para o usar.")
        Heading("Responsável")
        Paragraph(
            "O responsável pelo tratamento dos dados é quem publica a CarrilPT. Para qualquer pedido sobre os teus dados, " +
                "escreve para ${Config.CONTACT_EMAIL}."
        )
        Heading("No teu telemóvel")
        Paragraph(
            "Favoritos, pesquisas recentes, comboios que segues, viagens guardadas (com o horário para abrir sem rede), " +
                "o histórico das tuas viagens, definições e o histórico de material circulante ficam só no teu telemóvel " +
                "e são apagados se desinstalares a app. As viagens guardadas que já terminaram há mais de 30 dias são " +
                "apagadas automaticamente ao abrir a app. O histórico das tuas viagens pode ser apagado nas Definições."
        )
        Heading("Pedidos à internet")
        Paragraph(
            "Para mostrar a informação, a app faz pedidos diretos a: infraestruturasdeportugal.pt (horários e alertas), " +
                "comboios.live (tempo real da CP), raw.githubusercontent.com (composição da Fertagus), trainstatus.pt, cp.pt (avisos), " +
                "overpass-api.de e overpass.kumi.systems (rede ferroviária do OpenStreetMap), tiles.openfreemap.org (mapa) " +
                "github.com (versões novas da app), Firebase Cloud Messaging da Google (avisos da IP, se os ativares; por tópico, " +
                "sem a CarrilPT guardar identificadores do telemóvel) " +
                "e à base de dados Supabase do projeto. Como qualquer site, estes serviços recebem o teu endereço IP e podem " +
                "registá-lo segundo as suas próprias regras. A app não envia o teu nome, email nem localização."
        )
        Heading("Base legal")
        Paragraph(
            "O endereço IP é tratado por ser necessário para te mostrar o que pedes (execução do serviço que usas). " +
                "Os dados do contribuidor são tratados com base no seu consentimento, ao criar a conta e publicar."
        )
        Heading("Contribuidor")
        Paragraph(
            "Só o contribuidor da CarrilPT tem conta. A palavra-passe não fica guardada no telemóvel; a sessão fica cifrada e " +
                "fora das cópias de segurança. As unidades e ocorrências que publica ficam visíveis para todos, com o nome " +
                "indicado, o dia e a hora, enquanto o contribuidor não as apagar."
        )
        Heading("Arquivo do trainstatus.pt")
        Paragraph(
            "A base de dados da CarrilPT guarda o que o trainstatus.pt mostra sem login: a ocorrência em destaque na " +
                "página inicial (com o nome do autor e o dia) e a unidade indicada em cada comboio que alguém abre na app. " +
                "É o servidor da CarrilPT que lê o site; a app não usa nenhuma conta do trainstatus. " +
                "Para retirar um registo, usa o Contacto."
        )
        Heading("Quanto tempo se guarda")
        Paragraph(
            "Tempo real em bruto dos comboios: 90 dias. Resumo diário de pontualidade (sem dados pessoais): sem prazo. " +
                "Registo técnico das tarefas do servidor: 7 dias. Unidades e ocorrências publicadas: até serem apagadas."
        )
        Heading("Os teus direitos")
        Paragraph(
            "Podes pedir acesso, retificação ou apagamento dos teus dados, e opor-te ao seu tratamento, escrevendo para " +
                "${Config.CONTACT_EMAIL}. Tens também o direito de apresentar reclamação à Comissão Nacional de Proteção de " +
                "Dados (CNPD, www.cnpd.pt)."
        )
        Heading("Percursos e transbordos")
        Paragraph(
            "As viagens com transbordo são calculadas a partir dos horários planeados. A CarrilPT não vende bilhetes nem " +
                "garante ligações: não é responsável caso, por atrasos, supressões ou outra circunstância, não seja possível " +
                "efetuar o transbordo planeado. Confirma sempre junto da CP ou da Fertagus. As viagens guardadas ficam só no teu telemóvel."
        )
        Heading("Localização (A minha viagem)")
        Paragraph(
            "A app só usa a localização do telemóvel enquanto \"A minha viagem\" está ativa e depois de a autorizares. " +
                "Serve para confirmar que vais a bordo e acertar a posição entre estações. É tratada apenas no telemóvel: " +
                "não é enviada para a CarrilPT nem para outros serviços, e o percurso não fica guardado (o histórico só " +
                "guarda as estações e as horas). A base legal é o teu consentimento, que podes retirar a qualquer momento " +
                "nas definições do Android; sem localização, o modo continua a funcionar pelos dados do comboio."
        )
        Heading("Notificações")
        Paragraph(
            "As notificações só aparecem para os comboios e as viagens que escolhes seguir ou em que dizes que vais."
        )
        Spacer(Modifier.height(12.dp))
        OutlinedButton(onClick = { openUrl(context, Config.PRIVACY_URL) }) { Text("Política de privacidade completa") }
        Spacer(Modifier.height(24.dp))
    }
}

/** Termos de utilização curtos (a versão publicada está em [Config.TERMS_URL]). */
@Composable
fun TermsScreen(nav: AppNav) {
    val context = LocalContext.current
    TextPage(nav, "Termos de utilização") {
        Paragraph(
            "A CarrilPT é uma app independente e gratuita. Não é afiliada, patrocinada nem aprovada pela CP, pela " +
                "Infraestruturas de Portugal, pela Fertagus nem por nenhum dos sites de onde vêm os dados."
        )
        Heading("Horários e tempo real")
        Paragraph(
            "Os horários, atrasos, posições e previsões são indicativos e podem estar errados, incompletos ou atrasados. " +
                "Confirma sempre junto da CP, da Fertagus ou nas estações antes de viajar. A CarrilPT não vende bilhetes."
        )
        Heading("Responsabilidade")
        Paragraph(
            "A app é fornecida tal como está. Não nos responsabilizamos por perdas de ligação, atrasos ou outros prejuízos " +
                "resultantes do uso da informação mostrada."
        )
        Heading("Avisos e alarme")
        Paragraph(
            "Os avisos de chegada, de transbordo e o alarme de \"A minha viagem\" são uma ajuda: dependem dos dados em tempo " +
                "real, do GPS, da rede e das definições do telemóvel, e podem falhar ou chegar atrasados. Não garantem que " +
                "acordas nem que sais na paragem certa."
        )
        Heading("Contribuições")
        Paragraph(
            "Quem publica unidades ou ocorrências é responsável pelo que escreve e deve escrever apenas informação verdadeira " +
                "e sem dados pessoais de terceiros."
        )
        Spacer(Modifier.height(12.dp))
        OutlinedButton(onClick = { openUrl(context, Config.TERMS_URL) }) { Text("Ver versão publicada") }
        Spacer(Modifier.height(24.dp))
    }
}

@Composable
fun ContactScreen(nav: AppNav) {
    val context = LocalContext.current
    var subject by rememberSaveable { mutableStateOf("") }
    var message by rememberSaveable { mutableStateOf("") }
    ScreenScaffold(title = "Contacto", onBack = nav::back) { padding ->
        Column(
            Modifier
                .fillMaxSize()
                .padding(padding)
                .imePadding()
                .verticalScroll(rememberScrollState())
                .padding(horizontal = 20.dp, vertical = 8.dp),
        ) {
            Text(
                "Encontraste um erro ou tens uma sugestão? Escreve-nos.",
                style = MaterialTheme.typography.bodyLarge,
            )
            Spacer(Modifier.height(16.dp))
            OutlinedTextField(
                value = subject,
                onValueChange = { subject = it.take(100) },
                label = { Text("Assunto") },
                singleLine = true,
                modifier = Modifier.fillMaxWidth(),
                shape = MaterialTheme.shapes.small,
            )
            Spacer(Modifier.height(12.dp))
            OutlinedTextField(
                value = message,
                onValueChange = { message = it.take(2000) },
                label = { Text("Mensagem") },
                minLines = 6,
                modifier = Modifier.fillMaxWidth(),
                shape = MaterialTheme.shapes.small,
            )
            Spacer(Modifier.height(16.dp))
            Button(
                onClick = { sendEmail(context, Config.CONTACT_EMAIL, subject.ifBlank { "CarrilPT" }, message + "\n\n— CarrilPT ${BuildConfig.VERSION_NAME}") },
                enabled = message.isNotBlank(),
                modifier = Modifier.fillMaxWidth(),
            ) { Text("Enviar por email") }
            Spacer(Modifier.height(24.dp))
            Text("Contactos dos projetos de origem", style = MaterialTheme.typography.titleSmall)
            Spacer(Modifier.height(8.dp))
            FlatCard(Modifier.fillMaxWidth(), contentPadding = PaddingValues(0.dp)) {
                ListRow("trainstatus.pt", subtitle = "info@trainstatus.pt", onClick = { sendEmail(context, "info@trainstatus.pt", "", "") })
                RowDivider()
                ListRow("comboios.live", subtitle = "Issues no GitHub", onClick = { openUrl(context, "${Config.COMBOIOS_LIVE_REPO}/issues") })
            }
        }
    }
}
