package pt.carril.app.ui.home

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.CalendarMonth
import androidx.compose.material.icons.outlined.Close
import androidx.compose.material.icons.outlined.Place
import androidx.compose.material.icons.outlined.RadioButtonUnchecked
import androidx.compose.material.icons.outlined.Schedule
import androidx.compose.material.icons.outlined.SwapVert
import androidx.compose.material3.Button
import androidx.compose.material3.FilledTonalIconButton
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.LocalFocusManager
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import pt.carril.app.data.local.RouteSearch
import pt.carril.app.data.repo.StationResult
import pt.carril.app.ui.LocalAppContainer
import pt.carril.app.ui.components.DatePickerSheet
import pt.carril.app.ui.components.ListRow
import pt.carril.app.ui.components.Pill
import pt.carril.app.ui.components.TimePickerDialog
import pt.carril.app.ui.navigation.AppNav
import pt.carril.app.ui.navigation.Routes
import pt.carril.app.util.TimeUtils
import java.time.LocalDate
import java.time.LocalTime

/** Pesquisa de percurso: origem, destino (com inverter), dia e hora de partida. */
@OptIn(ExperimentalLayoutApi::class)
@Composable
fun RouteSearchForm(nav: AppNav) {
    val container = LocalAppContainer.current
    val focus = LocalFocusManager.current
    val scope = rememberCoroutineScope()
    var fromCode by rememberSaveable { mutableStateOf<String?>(null) }
    var fromName by rememberSaveable { mutableStateOf("") }
    var toCode by rememberSaveable { mutableStateOf<String?>(null) }
    var toName by rememberSaveable { mutableStateOf("") }
    var dateIso by rememberSaveable { mutableStateOf(TimeUtils.today().toString()) }
    var timeMin by rememberSaveable { mutableStateOf<Int?>(null) } // nulo = agora (ou o início do dia)
    var showDate by rememberSaveable { mutableStateOf(false) }
    var showTime by rememberSaveable { mutableStateOf(false) }
    val date = LocalDate.parse(dateIso)
    val recent by container.local.data.collectAsStateWithLifecycle()

    fun search(fc: String, fn: String, tc: String, tn: String) {
        focus.clearFocus()
        scope.launch { container.local.recordRouteSearch(RouteSearch(fc, fn, tc, tn)) }
        nav.go(Routes.journeys(fc, tc, dateIso, timeMin))
    }

    Column {
        Row(verticalAlignment = Alignment.CenterVertically) {
            Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                StationField("Origem", Icons.Outlined.RadioButtonUnchecked, fromName, fromCode != null, { fromName = it; fromCode = null }) { r ->
                    fromCode = r.code; fromName = r.name
                }
                StationField("Destino", Icons.Outlined.Place, toName, toCode != null, { toName = it; toCode = null }) { r ->
                    toCode = r.code; toName = r.name
                }
            }
            Spacer(Modifier.width(8.dp))
            FilledTonalIconButton(
                onClick = {
                    val c = fromCode; val n = fromName
                    fromCode = toCode; fromName = toName; toCode = c; toName = n
                },
                modifier = Modifier.size(48.dp),
            ) { Icon(Icons.Outlined.SwapVert, contentDescription = "Inverter sentido") }
        }
        Spacer(Modifier.height(12.dp))
        FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
            OutlinedButton(onClick = { showDate = true }, contentPadding = PaddingValues(horizontal = 14.dp)) {
                Icon(Icons.Outlined.CalendarMonth, null, Modifier.size(18.dp))
                Spacer(Modifier.width(8.dp))
                Text(TimeUtils.niceDate(date))
            }
            OutlinedButton(onClick = { showTime = true }, contentPadding = PaddingValues(horizontal = 14.dp)) {
                Icon(Icons.Outlined.Schedule, null, Modifier.size(18.dp))
                Spacer(Modifier.width(8.dp))
                Text(
                    when {
                        timeMin != null -> "Partir depois das %02d:%02d".format(timeMin!! / 60, timeMin!! % 60)
                        date == TimeUtils.today() -> "Partir: agora"
                        else -> "Partir: todo o dia"
                    },
                )
            }
            if (timeMin != null) {
                IconButton(onClick = { timeMin = null }) { Icon(Icons.Outlined.Close, "Tirar a hora") }
            }
        }
        Spacer(Modifier.height(12.dp))
        Button(
            onClick = { search(fromCode!!, fromName, toCode!!, toName) },
            enabled = fromCode != null && toCode != null && fromCode != toCode,
            modifier = Modifier.fillMaxWidth(),
        ) { Text("Pesquisar viagens") }
        if (fromCode != null && fromCode == toCode) {
            Spacer(Modifier.height(6.dp))
            Text("A origem e o destino são a mesma estação.", style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.error)
        }

        val routes = recent.routeSearches
        if (routes.isNotEmpty()) {
            Spacer(Modifier.height(14.dp))
            Text("Recentes", style = MaterialTheme.typography.labelMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
            Spacer(Modifier.height(6.dp))
            FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                routes.forEach { r ->
                    Pill("${r.fromName} → ${r.toName}", onClick = {
                        fromCode = r.from; fromName = r.fromName; toCode = r.to; toName = r.toName
                        search(r.from, r.fromName, r.to, r.toName)
                    })
                }
            }
        }
    }

    if (showDate) DatePickerSheet(initial = date, onDismiss = { showDate = false }, onPick = { dateIso = it.toString() })
    if (showTime) {
        TimePickerDialog(
            initial = timeMin?.let { LocalTime.of(it / 60, it % 60) } ?: TimeUtils.now().toLocalTime(),
            title = "Partir depois das",
            onDismiss = { showTime = false },
            onPick = { timeMin = it.hour * 60 + it.minute },
        )
    }
}

/** Campo de estação com sugestões por baixo enquanto se escreve. */
@Composable
private fun StationField(label: String, icon: ImageVector, text: String, selected: Boolean, onText: (String) -> Unit, onPick: (StationResult) -> Unit) {
    val container = LocalAppContainer.current
    var results by remember { mutableStateOf<List<StationResult>>(emptyList()) }
    LaunchedEffect(text, selected) {
        if (selected || text.trim().length < 2) { results = emptyList(); return@LaunchedEffect }
        delay(180)
        results = runCatching { container.rail.searchStations(text) }.getOrDefault(emptyList()).take(5)
    }
    Column {
        OutlinedTextField(
            value = text,
            onValueChange = onText,
            modifier = Modifier.fillMaxWidth(),
            label = { Text(label) },
            leadingIcon = { Icon(icon, null, tint = MaterialTheme.colorScheme.primary) },
            trailingIcon = { if (text.isNotEmpty()) IconButton(onClick = { onText("") }) { Icon(Icons.Outlined.Close, "Limpar") } },
            singleLine = true,
            keyboardOptions = KeyboardOptions(imeAction = ImeAction.Next),
            shape = MaterialTheme.shapes.small,
        )
        results.forEach { r ->
            ListRow(
                title = r.name,
                leading = { Icon(Icons.Outlined.Place, null, tint = MaterialTheme.colorScheme.onSurfaceVariant) },
                trailing = null,
                onClick = { results = emptyList(); onPick(r) },
            )
        }
    }
}
