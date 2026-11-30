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
import pt.carril.app.ui.navigation.AppNav
import pt.carril.app.util.TimeUtils
import java.time.LocalDate

/** Pesquisa na página inicial: por número de comboio (com data) ou por estação. */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun HomeSearchCard(nav: AppNav) {
    val container = LocalAppContainer.current
    val focus = LocalFocusManager.current
    var mode by rememberSaveable { mutableStateOf(0) } // 0 = comboio, 1 = estação
    var number by rememberSaveable { mutableStateOf("") }
    var dateIso by rememberSaveable { mutableStateOf(TimeUtils.today().toString()) }
    var showDate by rememberSaveable { mutableStateOf(false) }
    var query by rememberSaveable { mutableStateOf("") }
    var results by remember { mutableStateOf<List<StationResult>>(emptyList()) }
    val date = LocalDate.parse(dateIso)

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
        Row(verticalAlignment = Alignment.CenterVertically) {
            Text("Pesquisar", style = MaterialTheme.typography.titleMedium, modifier = Modifier.weight(1f))
            SingleChoiceSegmentedButtonRow {
                listOf("Comboio", "Estação").forEachIndexed { i, label ->
                    SegmentedButton(
                        selected = mode == i,
                        onClick = { mode = i },
                        shape = SegmentedButtonDefaults.itemShape(i, 2),
                        label = { Text(label) },
                    )
                }
            }
        }
        Spacer(Modifier.height(12.dp))
        AnimatedContent(
            targetState = mode,
            transitionSpec = { fadeIn() togetherWith fadeOut() },
            label = "searchMode",
        ) { m ->
            if (m == 0) {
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
                    }
                }
            }
        }
    }

    if (showDate) {
        DatePickerSheet(initial = date, onDismiss = { showDate = false }, onPick = { dateIso = it.toString() })
    }
}
