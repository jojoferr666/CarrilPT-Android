package pt.carril.app.ui.more

import android.content.Context
import android.content.Intent
import android.net.Uri
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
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
import androidx.compose.material.icons.automirrored.filled.KeyboardArrowRight
import androidx.compose.material.icons.automirrored.outlined.OpenInNew
import androidx.compose.material.icons.outlined.Block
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
import pt.carril.app.ui.lists.ContributorDialog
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

    LazyColumn(Modifier.fillMaxSize().statusBarsPadding(), contentPadding = PaddingValues(bottom = 24.dp)) {
        item {
            Text("Mais", Modifier.padding(start = 20.dp, top = 12.dp, bottom = 8.dp), style = MaterialTheme.typography.headlineMedium)
        }
        item { Group("Dados") }
        item {
            GroupCard {
                MoreRow(Icons.Outlined.Train, "Comboios", "Todos os comboios de hoje") { nav.trains(TrainListMode.ALL) }
                RowDivider(56.dp)
                MoreRow(Icons.Outlined.Block, "Comboios suprimidos") { nav.trains(TrainListMode.CANCELED) }
                RowDivider(56.dp)
                MoreRow(Icons.Outlined.Star, "Comboios especiais") { nav.trains(TrainListMode.SPECIAL) }
                RowDivider(56.dp)
                MoreRow(Icons.Outlined.WarningAmber, "Ocorrências") { nav.go(Routes.OCCURRENCES) }
                RowDivider(56.dp)
                MoreRow(Icons.Outlined.ViewModule, "Material circulante", "Unidades em serviço e histórico") { nav.go(Routes.ROLLING_STOCK) }
                RowDivider(56.dp)
                MoreRow(Icons.Outlined.Groups, "Contribuições") { nav.go(Routes.CONTRIBUTIONS) }
            }
        }
        item { Group("Comunidade") }
        item {
            GroupCard {
                MoreRow(
                    if (settings.isContributor) Icons.Outlined.LockOpen else Icons.Outlined.Lock,
                    "Contribuidor",
                    if (settings.isContributor) "Sessão iniciada como ${settings.contributorName ?: "contribuidor"}" else "Acesso reservado a contribuidores",
                ) { showLogin = true }
            }
        }
        item { Group("App") }
        item {
            GroupCard {
                MoreRow(Icons.Outlined.Settings, "Definições", "Tema, atualização e mapa") { nav.go(Routes.SETTINGS) }
                RowDivider(56.dp)
                MoreRow(Icons.Outlined.Info, "Sobre") { nav.go(Routes.ABOUT) }
                RowDivider(56.dp)
                MoreRow(Icons.Outlined.Policy, "Privacidade") { nav.go(Routes.PRIVACY) }
                RowDivider(56.dp)
                MoreRow(Icons.Outlined.ContactMail, "Contacto") { nav.go(Routes.CONTACT) }
                RowDivider(56.dp)
                MoreRow(Icons.Outlined.VolunteerActivism, "Apoiar o trainstatus.pt", external = true) { openUrl(context, Config.TRAINSTATUS_DONATE_URL) }
                RowDivider(56.dp)
                MoreRow(Icons.Outlined.Favorite, "comboios.live no GitHub", external = true) { openUrl(context, Config.COMBOIOS_LIVE_REPO) }
            }
        }
        item {
            Text(
                "Carril ${BuildConfig.VERSION_NAME}",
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
                            .selectable(selected = settings.themeMode == mode, role = Role.RadioButton) {
                                scope.launch { container.settings.setTheme(mode) }
                            }
                            .padding(horizontal = 12.dp, vertical = 4.dp),
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        RadioButton(selected = settings.themeMode == mode, onClick = null)
                        Spacer(Modifier.width(12.dp))
                        Text(mode.label, style = MaterialTheme.typography.bodyLarge)
                    }
                }
            }

            Label("Tempo real")
            FlatCard(Modifier.fillMaxWidth()) {
                Text("Atualizar posições a cada", style = MaterialTheme.typography.bodyLarge)
                Spacer(Modifier.height(10.dp))
                val options = listOf(5, 10, 30)
                SingleChoiceSegmentedButtonRow(Modifier.fillMaxWidth()) {
                    options.forEachIndexed { i, s ->
                        SegmentedButton(
                            selected = settings.refreshSeconds == s,
                            onClick = { scope.launch { container.settings.setRefreshSeconds(s) } },
                            shape = SegmentedButtonDefaults.itemShape(i, options.size),
                            label = { Text("$s s") },
                        )
                    }
                }
                Spacer(Modifier.height(16.dp))
                SwitchRow(
                    "Incluir Fertagus",
                    "Mostra também os comboios da Fertagus (Eixo Norte-Sul).",
                    settings.includeFertagus,
                ) { v -> scope.launch { container.settings.setIncludeFertagus(v); container.live.refresh() } }
            }

            Label("Mapa")
            FlatCard(Modifier.fillMaxWidth()) {
                SwitchRow(
                    "Números dos comboios",
                    "Mostra o número junto a cada comboio quando aproximas o mapa.",
                    settings.showTrainLabels,
                ) { v -> scope.launch { container.settings.setShowTrainLabels(v) } }
            }

            Label("Dados")
            FlatCard(Modifier.fillMaxWidth()) {
                Text("Histórico de pesquisas", style = MaterialTheme.typography.bodyLarge)
                Text(
                    "Usado para \"mais pesquisados\" e recentes. Fica apenas neste dispositivo.",
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
                Spacer(Modifier.height(10.dp))
                OutlinedButton(onClick = { scope.launch { container.local.clearHistory() } }) { Text("Limpar histórico") }
            }
            Spacer(Modifier.height(32.dp))
        }
    }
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
            "O Carril junta numa só app o estado da ferrovia portuguesa em tempo real: horários, partidas e chegadas, " +
                "comboios suprimidos, ocorrências e material circulante — e a posição de cada comboio num mapa."
        )
        Heading("De onde vêm os dados")
        FlatCard(Modifier.fillMaxWidth(), contentPadding = PaddingValues(0.dp)) {
            ListRow("Infraestruturas de Portugal", subtitle = "Horários, percursos, partidas e chegadas", onClick = { openUrl(context, Config.IP_URL) })
            RowDivider()
            ListRow("comboios.live", subtitle = "Posição em tempo real, atrasos, velocidade e material circulante (CP e Fertagus)", onClick = { openUrl(context, Config.COMBOIOS_LIVE_URL) })
            RowDivider()
            ListRow("trainstatus.pt", subtitle = "Ocorrências e contribuições da comunidade", onClick = { openUrl(context, Config.TRAINSTATUS_URL) })
            RowDivider()
            ListRow("OpenFreeMap · © OpenStreetMap", subtitle = "Mapa base", onClick = { openUrl(context, Config.OSM_COPYRIGHT_URL) })
        }
        Paragraph(
            "A informação de horários é da exclusiva responsabilidade da Infraestruturas de Portugal. " +
                "As posições são estimadas a partir de dados públicos e podem ter atraso ou imprecisões."
        )
        Heading("Funcionalidades")
        Paragraph(
            "• Estado de um comboio por número e data, com todas as paragens e horas previstas.\n" +
                "• Partidas, chegadas ou ambas numa estação, a partir da hora que escolheres.\n" +
                "• Mapa em tempo real de todos os comboios, com modo \"seguir\" para acompanhar um comboio.\n" +
                "• Comboios suprimidos, especiais e atrasados.\n" +
                "• Ocorrências recentes e contribuições.\n" +
                "• Histórico do material circulante por comboio e por unidade.\n" +
                "• Tema claro, escuro ou automático."
        )
        Heading("Contribuições")
        Paragraph(
            "Os contribuidores, com um código pessoal de 10 caracteres, podem registar o material circulante de um comboio " +
                "e definir um estado personalizado. Só o primeiro grupo de quatro dígitos é lido como número da unidade; " +
                "unidades de três dígitos levam um zero à esquerda (ex.: 0365)."
        )
        Spacer(Modifier.height(4.dp))
        OutlinedButton(onClick = { openUrl(context, Config.REPO_URL) }) { Text("Código-fonte no GitHub") }
        Text("Versão ${BuildConfig.VERSION_NAME}", style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
        Spacer(Modifier.height(24.dp))
    }
}

@Composable
fun PrivacyScreen(nav: AppNav) {
    TextPage(nav, "Privacidade") {
        Paragraph("O Carril não tem contas de utilizador, publicidade nem ferramentas de análise.")
        Heading("O que fica no teu dispositivo")
        Paragraph(
            "Favoritos, pesquisas recentes, contribuições, histórico de material circulante e definições são guardados " +
                "apenas localmente e são apagados se desinstalares a app."
        )
        Heading("Pedidos à internet")
        Paragraph(
            "Para mostrar informação, a app faz pedidos diretos a infraestruturasdeportugal.pt, comboios.live, trainstatus.pt " +
                "e tiles.openfreemap.org. Estes serviços podem registar o teu endereço IP como qualquer site."
        )
        Heading("Localização")
        Paragraph("A app não pede nem usa a tua localização.")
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
                onClick = { sendEmail(context, Config.CONTACT_EMAIL, subject.ifBlank { "Carril" }, message + "\n\n— Carril ${BuildConfig.VERSION_NAME}") },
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
