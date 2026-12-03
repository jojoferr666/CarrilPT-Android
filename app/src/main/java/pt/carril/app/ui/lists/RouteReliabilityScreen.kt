package pt.carril.app.ui.lists

import android.net.Uri
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.Insights
import androidx.compose.material.icons.outlined.Search
import androidx.compose.material3.FilterChip
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import androidx.lifecycle.ViewModel
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.viewModelScope
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.launch
import pt.carril.app.AppContainer
import pt.carril.app.data.model.RouteReliability
import pt.carril.app.data.model.RouteTrain
import pt.carril.app.ui.appViewModel
import pt.carril.app.ui.components.ErrorState
import pt.carril.app.ui.components.ListRow
import pt.carril.app.ui.components.LoadingState
import pt.carril.app.ui.components.MessageState
import pt.carril.app.ui.components.RowDivider
import pt.carril.app.ui.components.ScreenScaffold
import pt.carril.app.ui.components.ServiceBadge
import pt.carril.app.ui.navigation.AppNav
import pt.carril.app.ui.theme.BigDelay
import pt.carril.app.ui.theme.OnTime
import pt.carril.app.ui.theme.SmallDelay
import pt.carril.app.data.repo.Load
import pt.carril.app.data.repo.loadCatching

class RouteReliabilityViewModel(private val c: AppContainer) : ViewModel() {
    val enabled = c.timetable.enabled
    private val _days = MutableStateFlow(30)
    val days: StateFlow<Int> = _days.asStateFlow()
    private val _data = MutableStateFlow<Load<List<RouteReliability>>>(Load.Loading)
    val data: StateFlow<Load<List<RouteReliability>>> = _data.asStateFlow()

    init { load() }

    fun setDays(d: Int) { _days.value = d; load() }

    fun load() {
        if (!enabled) return
        _data.value = Load.Loading
        val d = _days.value
        viewModelScope.launch { _data.value = loadCatching { c.timetable.reliabilityByRoute(d) } }
    }
}

private enum class RouteSort(val label: String) { RUNS("Mais viagens"), WORST("Pior primeiro"), BEST("Melhor primeiro"), NAME("Nome") }

/** Pontualidade por rota (origem–destino, as duas direções juntas), com pesquisa e filtros. */
@Composable
fun RouteReliabilityScreen(nav: AppNav) {
    val vm = appViewModel { RouteReliabilityViewModel(it) }
    val days by vm.days.collectAsStateWithLifecycle()
    val data by vm.data.collectAsStateWithLifecycle()
    var query by rememberSaveable { mutableStateOf("") }
    var cat by rememberSaveable { mutableStateOf<String?>(null) }
    var sort by rememberSaveable { mutableStateOf(RouteSort.RUNS) }
    val all = (data as? Load.Ok)?.value.orEmpty()
    val cats = remember(all) { all.flatMap { it.categories }.distinct().sortedBy { it.ordinal } }

    ScreenScaffold(title = "Fiabilidade por rota", subtitle = "Chegada ao destino até 5 min de atraso", onBack = nav::back) { padding ->
        LazyColumn(Modifier.fillMaxSize().padding(padding), contentPadding = PaddingValues(bottom = 32.dp)) {
            if (!vm.enabled) {
                item { MessageState(Icons.Outlined.Insights, "Base de dados não configurada", message = "Vê o README (secção Supabase).") }
                return@LazyColumn
            }
            item {
                OutlinedTextField(
                    value = query,
                    onValueChange = { query = it },
                    modifier = Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 8.dp),
                    placeholder = { Text("Procurar estação (ex.: Caldas)") },
                    leadingIcon = { Icon(Icons.Outlined.Search, null) },
                    singleLine = true,
                    shape = MaterialTheme.shapes.medium,
                )
            }
            item {
                LazyRow(contentPadding = PaddingValues(horizontal = 16.dp, vertical = 4.dp), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    items(listOf(7, 30, 90)) { d -> FilterChip(selected = days == d, onClick = { vm.setDays(d) }, label = { Text("$d dias") }) }
                }
            }
            if (cats.isNotEmpty()) item {
                LazyRow(contentPadding = PaddingValues(horizontal = 16.dp, vertical = 4.dp), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    item { FilterChip(selected = cat == null, onClick = { cat = null }, label = { Text("Todos") }) }
                    items(cats, key = { it.name }) { c ->
                        FilterChip(selected = cat == c.name, onClick = { cat = if (cat == c.name) null else c.name }, label = { Text(c.label) })
                    }
                }
            }
            item {
                LazyRow(contentPadding = PaddingValues(horizontal = 16.dp, vertical = 4.dp), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    items(RouteSort.entries) { s -> FilterChip(selected = sort == s, onClick = { sort = s }, label = { Text(s.label) }) }
                }
            }
            when (val r = data) {
                is Load.Loading -> item { LoadingState(label = "A calcular…") }
                is Load.Error -> item { ErrorState(r.message, onRetry = { vm.load() }) }
                is Load.Ok -> {
                    val q = norm(query)
                    val list = r.value
                        .filter { cat == null || it.categories.any { c -> c.name == cat } }
                        .filter { q.isEmpty() || norm(it.aName).contains(q) || norm(it.bName).contains(q) }
                        .let { l ->
                            when (sort) {
                                RouteSort.RUNS -> l.sortedByDescending { it.runs }
                                RouteSort.WORST -> l.sortedBy { it.onTimePct ?: 101.0 }
                                RouteSort.BEST -> l.sortedByDescending { it.onTimePct ?: -1.0 }
                                RouteSort.NAME -> l.sortedBy { it.aName + it.bName }
                            }
                        }
                    if (list.isEmpty()) {
                        item { MessageState(Icons.Outlined.Insights, "Sem rotas", message = if (r.value.isEmpty()) "Ainda não há dados recolhidos." else "Nenhuma rota com estes filtros.") }
                    }
                    items(list, key = { it.a + "|" + it.b }) { rt ->
                        ListRow(
                            title = "${rt.aName} – ${rt.bName}",
                            subtitle = "${rt.runs} viagens · ${rt.trains} comboios" +
                                (if (rt.cancelled > 0) " · ${rt.cancelled} suprimidas" else "") +
                                (rt.avgFinalDelay?.let { " · atraso médio ${minutes(it)} min" } ?: ""),
                            leading = { rt.categories.firstOrNull()?.let { ServiceBadge(it, large = true) } },
                            trailing = { PctText(rt.onTimePct) },
                            onClick = {
                                nav.go(
                                    "reliability/route?a=${Uri.encode(rt.a)}&b=${Uri.encode(rt.b)}&name=${Uri.encode("${rt.aName} – ${rt.bName}")}"
                                )
                            },
                        )
                        RowDivider(72.dp)
                    }
                }
            }
        }
    }
}

class RouteTrainsViewModel(private val c: AppContainer, private val a: String, private val b: String) : ViewModel() {
    private val _days = MutableStateFlow(30)
    val days: StateFlow<Int> = _days.asStateFlow()
    private val _data = MutableStateFlow<Load<List<RouteTrain>>>(Load.Loading)
    val data: StateFlow<Load<List<RouteTrain>>> = _data.asStateFlow()
    private val _weekdays = MutableStateFlow<List<pt.carril.app.data.model.WeekdayReliability>?>(null)
    /** Por dia da semana (sempre 90 dias, independente do filtro de dias). */
    val weekdays: StateFlow<List<pt.carril.app.data.model.WeekdayReliability>?> = _weekdays.asStateFlow()

    init {
        load()
        viewModelScope.launch { _weekdays.value = runCatching { c.timetable.routeWeekdays(a, b) }.getOrDefault(emptyList()) }
    }

    fun setDays(d: Int) { _days.value = d; load() }

    fun load() {
        _data.value = Load.Loading
        val d = _days.value
        viewModelScope.launch { _data.value = loadCatching { c.timetable.routeTrains(a, b, d) } }
    }
}

/** Comboios de uma rota com a pontualidade de cada um. */
@Composable
fun RouteTrainsScreen(nav: AppNav, a: String, b: String, name: String) {
    val vm = appViewModel(key = "route-$a-$b") { RouteTrainsViewModel(it, a, b) }
    val days by vm.days.collectAsStateWithLifecycle()
    val data by vm.data.collectAsStateWithLifecycle()
    val weekdays by vm.weekdays.collectAsStateWithLifecycle()
    ScreenScaffold(title = name, subtitle = "Pontualidade de cada comboio", onBack = nav::back) { padding ->
        LazyColumn(Modifier.fillMaxSize().padding(padding), contentPadding = PaddingValues(bottom = 32.dp)) {
            weekdays?.let { w ->
                item {
                    pt.carril.app.ui.components.FlatCard(Modifier.fillMaxWidth().padding(start = 16.dp, end = 16.dp, top = 8.dp)) {
                        pt.carril.app.ui.components.WeekdayBars(w)
                    }
                }
            }
            item {
                LazyRow(contentPadding = PaddingValues(horizontal = 16.dp, vertical = 8.dp), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    items(listOf(7, 30, 90)) { d -> FilterChip(selected = days == d, onClick = { vm.setDays(d) }, label = { Text("$d dias") }) }
                }
            }
            when (val r = data) {
                is Load.Loading -> item { LoadingState(label = "A calcular…") }
                is Load.Error -> item { ErrorState(r.message, onRetry = { vm.load() }) }
                is Load.Ok -> items(r.value, key = { it.train }) { t ->
                    ListRow(
                        title = "Comboio ${t.train}",
                        subtitle = listOfNotNull(
                            if (t.originName != null && t.destinationName != null) "${t.originName} → ${t.destinationName}" else null,
                            "${t.runs} viagens" + (if (t.cancelled > 0) ", ${t.cancelled} suprimidas" else ""),
                            t.avgFinalDelay?.let { "atraso médio ${minutes(it)} min" },
                        ).joinToString(" · "),
                        leading = { ServiceBadge(t.category, large = true) },
                        trailing = { PctText(t.onTimePct) },
                        onClick = { nav.train(t.train) },
                    )
                    RowDivider(72.dp)
                }
            }
        }
    }
}

private fun minutes(seconds: Int) = (seconds.coerceAtLeast(0) + 30) / 60

private fun norm(s: String): String =
    java.text.Normalizer.normalize(s.lowercase().trim(), java.text.Normalizer.Form.NFD).replace(Regex("\\p{M}+"), "")

@Composable
private fun PctText(v: Double?) {
    Row(verticalAlignment = Alignment.CenterVertically) {
        Text(
            v?.let { "%.0f%%".format(it) } ?: "—",
            style = MaterialTheme.typography.titleMedium,
            color = when {
                v == null -> MaterialTheme.colorScheme.onSurfaceVariant
                v >= 90 -> OnTime
                v >= 75 -> SmallDelay
                else -> BigDelay
            },
        )
    }
}
