package pt.carril.app.ui.home

import androidx.compose.animation.AnimatedContent
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.expandVertically
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.shrinkVertically
import androidx.compose.animation.togetherWith
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.CalendarMonth
import androidx.compose.material.icons.outlined.Close
import androidx.compose.material.icons.outlined.Place
import androidx.compose.material.icons.outlined.Star
import androidx.compose.material.icons.outlined.Train
import androidx.compose.material3.Button
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.SegmentedButton
import androidx.compose.material3.SegmentedButtonDefaults
import androidx.compose.material3.SingleChoiceSegmentedButtonRow
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalFocusManager
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.unit.dp
import kotlinx.coroutines.delay
import pt.carril.app.data.repo.StationResult
import pt.carril.app.ui.LocalAppContainer
import pt.carril.app.ui.components.DatePickerSheet
import pt.carril.app.ui.components.FlatCard
import pt.carril.app.ui.components.ListRow
import pt.carril.app.ui.components.Pill
import pt.carril.app.ui.navigation.AppNav
import pt.carril.app.util.TimeUtils
import androidx.compose.runtime.collectAsState
import java.time.LocalDate

/** Pedido para abrir a pesquisa do Início num modo (2 = Percurso), vindo de outro ecrã. */
object SearchModeRequest {
    val mode = kotlinx.coroutines.flow.MutableStateFlow<Int?>(null)
}

/** Pesquisa na página inicial: por número de comboio (com data) ou por estação. */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun HomeSearchCard(nav: AppNav) {
    val container = LocalAppContainer.current
    val focus = LocalFocusManager.current
    var mode by rememberSaveable { mutableStateOf(0) } // 0 = comboio, 1 = estação, 2 = percurso
    val modeRequest by SearchModeRequest.mode.collectAsState()
    LaunchedEffect(modeRequest) { modeRequest?.let { mode = it; SearchModeRequest.mode.value = null } }
    var number by rememberSaveable { mutableStateOf("") }
    var dateIso by rememberSaveable { mutableStateOf(TimeUtils.today().toString()) }
    var showDate by rememberSaveable { mutableStateOf(false) }
    var query by rememberSaveable { mutableStateOf("") }
    var results by remember { mutableStateOf<List<StationResult>>(emptyList()) }
    val date = LocalDate.parse(dateIso)
    val recent by container.local.data.collectAsState()
    val stationNames by container.live.stationsByCode.collectAsState()

    LaunchedEffect(query) {
        if (query.trim().length < 2) { results = emptyList(); return@LaunchedEffect }
        delay(180)
        results = runCatching { container.rail.searchStations(query) }.getOrDefault(emptyList()).take(6)
    }

    fun searchTrain() {
        val n = number.trim().toIntOrNull() ?: return
        focus.clearFocus()
        nav.train(n, dateIso.takeIf { it != TimeUtils.today().toString() })
    }

    FlatCard(Modifier.fillMaxWidth()) {
        Text("Pesquisar", style = MaterialTheme.typography.titleLarge)
        Spacer(Modifier.height(12.dp))
        // Os três botões ocupam uma linha própria, a toda a largura: ao lado do título não cabiam.
        SingleChoiceSegmentedButtonRow(Modifier.fillMaxWidth()) {
            listOf("Comboio", "Estação", "Percurso").forEachIndexed { i, label ->
                SegmentedButton(
                    selected = mode == i,
                    onClick = { mode = i },
                    shape = SegmentedButtonDefaults.itemShape(i, 3),
                    icon = {}, // sem o visto: com três botões o texto não cabia em ecrãs estreitos
                    label = { Text(label, maxLines = 1) },
                    // Escolhido: preenchido na cor da app.
                    colors = SegmentedButtonDefaults.colors(
                        activeContainerColor = MaterialTheme.colorScheme.primary,
                        activeContentColor = MaterialTheme.colorScheme.onPrimary,
                    ),
                )
            }
        }
        Spacer(Modifier.height(12.dp))
        AnimatedContent(
            targetState = mode,
            transitionSpec = { fadeIn() togetherWith fadeOut() },
            label = "searchMode",
        ) { m ->
            if (m == 2) {
                RouteSearchForm(nav)
            } else if (m == 0) {
                Column {
                    OutlinedTextField(
                        value = number,
                        onValueChange = { v -> number = v.filter { it.isDigit() }.take(6) },
                        modifier = Modifier.fillMaxWidth(),
                        label = { Text("Número do comboio") },
                        placeholder = { Text("ex.: 510") },
                        leadingIcon = { Icon(Icons.Outlined.Train, null) },
                        singleLine = true,
                        keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number, imeAction = ImeAction.Search),
                        keyboardActions = KeyboardActions(onSearch = { searchTrain() }),
                        shape = MaterialTheme.shapes.small,
                    )
                    Spacer(Modifier.height(12.dp))
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        OutlinedButton(onClick = { showDate = true }, contentPadding = PaddingValues(horizontal = 14.dp)) {
                            Icon(Icons.Outlined.CalendarMonth, null, Modifier.size(18.dp))
                            Spacer(Modifier.width(8.dp))
                            Text(TimeUtils.niceDate(date))
                        }
                        Spacer(Modifier.weight(1f))
                        Button(onClick = { searchTrain() }, enabled = number.isNotBlank()) { Text("Pesquisar") }
                    }
                    val trains = recent.trainSearches.sortedByDescending { it.lastAt }.distinctBy { it.key }.take(RECENT_MAX)
                    if (trains.isNotEmpty()) RecentRow {
                        trains.forEach { e ->
                            val n = e.key.toIntOrNull() ?: return@forEach
                            Pill("Comboio $n", icon = Icons.Outlined.Train, onClick = { focus.clearFocus(); nav.train(n) })
                        }
                    }
                    // Favoritos (estrela na página do comboio), por baixo dos recentes.
                    if (recent.favoriteTrains.isNotEmpty()) RecentRow("Favoritos") {
                        recent.favoriteTrains.forEach { n ->
                            Pill("Comboio $n", icon = Icons.Outlined.Star, onClick = { focus.clearFocus(); nav.train(n) })
                        }
                    }
                }
            } else {
                Column {
                    OutlinedTextField(
                        value = query,
                        onValueChange = { query = it },
                        modifier = Modifier.fillMaxWidth(),
                        label = { Text("Estação ou apeadeiro") },
                        placeholder = { Text("ex.: Aveiro") },
                        leadingIcon = { Icon(Icons.Outlined.Place, null) },
                        trailingIcon = {
                            if (query.isNotEmpty()) IconButton(onClick = { query = "" }) { Icon(Icons.Outlined.Close, "Limpar") }
                        },
                        singleLine = true,
                        keyboardOptions = KeyboardOptions(imeAction = ImeAction.Search),
                        keyboardActions = KeyboardActions(onSearch = {
                            results.firstOrNull()?.let { focus.clearFocus(); nav.station(it.code) }
                        }),
                        shape = MaterialTheme.shapes.small,
                    )
                    AnimatedVisibility(
                        visible = results.isNotEmpty(),
                        enter = expandVertically() + fadeIn(),
                        exit = shrinkVertically() + fadeOut(),
                    ) {
                        Column(Modifier.fillMaxWidth()) {
                            Spacer(Modifier.height(6.dp))
                            results.forEach { r ->
                                ListRow(
                                    title = r.name,
                                    leading = { Icon(Icons.Outlined.Place, null, tint = MaterialTheme.colorScheme.onSurfaceVariant) },
                                    onClick = { focus.clearFocus(); nav.station(r.code) },
                                )
                            }
                        }
                    }
                    if (query.trim().length < 2) {
                        Spacer(Modifier.height(8.dp))
                        Text(
                            "Mostra as partidas e chegadas da estação escolhida.",
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                        )
                        val stations = recent.stationSearches.sortedByDescending { it.lastAt }.distinctBy { it.key }.take(RECENT_MAX)
                        if (stations.isNotEmpty()) RecentRow {
                            stations.forEach { e ->
                                Pill(stationNames[e.key]?.name ?: e.label, icon = Icons.Outlined.Place, onClick = { focus.clearFocus(); nav.station(e.key) })
                            }
                        }
                        if (recent.favoriteStations.isNotEmpty()) RecentRow("Favoritos") {
                            recent.favoriteStations.forEach { code ->
                                Pill(stationNames[code]?.name ?: code, icon = Icons.Outlined.Star, onClick = { focus.clearFocus(); nav.station(code) })
                            }
                        }
                    }
                }
            }
        }
    }

    if (showDate) {
        DatePickerSheet(initial = date, onDismiss = { showDate = false }, onPick = { dateIso = it.toString() })
    }
}

private const val RECENT_MAX = 6

/** Atalhos "Recentes" (ou "Favoritos") por baixo da pesquisa (como no Percurso). */
@OptIn(androidx.compose.foundation.layout.ExperimentalLayoutApi::class)
@Composable
private fun RecentRow(title: String = "Recentes", content: @Composable () -> Unit) {
    Spacer(Modifier.height(14.dp))
    Text(title, style = MaterialTheme.typography.labelMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
    Spacer(Modifier.height(6.dp))
    androidx.compose.foundation.layout.FlowRow(
        horizontalArrangement = androidx.compose.foundation.layout.Arrangement.spacedBy(8.dp),
        verticalArrangement = androidx.compose.foundation.layout.Arrangement.spacedBy(8.dp),
    ) { content() }
}
