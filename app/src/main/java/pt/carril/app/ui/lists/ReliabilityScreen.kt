package pt.carril.app.ui.lists

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.Insights
import androidx.compose.material3.FilterChip
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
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
import pt.carril.app.data.model.CategoryReliability
import pt.carril.app.data.model.WorstTrain
import pt.carril.app.data.repo.Load
import pt.carril.app.data.repo.loadCatching
import pt.carril.app.ui.appViewModel
import pt.carril.app.ui.components.ErrorState
import pt.carril.app.ui.components.ListRow
import pt.carril.app.ui.components.LoadingState
import pt.carril.app.ui.components.MessageState
import pt.carril.app.ui.components.RowDivider
import pt.carril.app.ui.components.ScreenScaffold
import pt.carril.app.ui.components.SectionHeader
import pt.carril.app.ui.components.ServiceBadge
import pt.carril.app.ui.navigation.AppNav
import pt.carril.app.ui.theme.BigDelay
import pt.carril.app.ui.theme.OnTime
import pt.carril.app.ui.theme.SmallDelay

class ReliabilityViewModel(private val c: AppContainer) : ViewModel() {
    val enabled = c.timetable.enabled
    private val _days = MutableStateFlow(30)
    val days: StateFlow<Int> = _days.asStateFlow()
    private val _data = MutableStateFlow<Load<Pair<List<CategoryReliability>, List<WorstTrain>>>>(Load.Loading)
    val data: StateFlow<Load<Pair<List<CategoryReliability>, List<WorstTrain>>>> = _data.asStateFlow()

    init { load() }

    fun setDays(d: Int) { _days.value = d; load() }

    fun load() {
        if (!enabled) return
        _data.value = Load.Loading
        val d = _days.value
        viewModelScope.launch { _data.value = loadCatching { c.timetable.overview(d) to c.timetable.worst(d) } }
    }
}

/** Pontualidade por categoria e comboios com pior desempenho (dados recolhidos no Supabase). */
@Composable
fun ReliabilityScreen(nav: AppNav) {
    val vm = appViewModel { ReliabilityViewModel(it) }
    val days by vm.days.collectAsStateWithLifecycle()
    val data by vm.data.collectAsStateWithLifecycle()

    ScreenScaffold(title = "Fiabilidade", subtitle = "Chegada ao destino até 5 min de atraso", onBack = nav::back) { padding ->
        LazyColumn(Modifier.fillMaxSize().padding(padding), contentPadding = PaddingValues(bottom = 32.dp)) {
            if (!vm.enabled) {
                item {
                    MessageState(
                        Icons.Outlined.Insights,
                        "Base de dados não configurada",
                        message = "As métricas de fiabilidade são recolhidas no teu Supabase. Vê o README (secção Supabase).",
                    )
                }
                return@LazyColumn
            }
            item {
                LazyRow(contentPadding = PaddingValues(horizontal = 16.dp, vertical = 8.dp), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    items(listOf(7, 30, 90)) { d ->
                        FilterChip(selected = days == d, onClick = { vm.setDays(d) }, label = { Text("$d dias") })
                    }
                }
            }
            when (val r = data) {
                is Load.Loading -> item { LoadingState(label = "A calcular…") }
                is Load.Error -> item { ErrorState(r.message, onRetry = { vm.load() }) }
                is Load.Ok -> {
                    val (cats, worst) = r.value
                    if (cats.isEmpty()) {
                        item {
                            MessageState(
                                Icons.Outlined.Insights,
                                "Ainda sem dados",
                                message = "A recolha é automática (a cada minuto). O primeiro resumo aparece no dia seguinte.",
                            )
                        }
                    } else {
                        item {
                            ListRow(
                                title = "Por rota",
                                subtitle = "Pesquisa por estação, filtra por serviço e vê cada comboio da rota",
                                leading = { Icon(Icons.Outlined.Insights, null, tint = MaterialTheme.colorScheme.primary) },
                                onClick = { nav.go(pt.carril.app.ui.navigation.Routes.RELIABILITY_ROUTES) },
                            )
                            RowDivider(72.dp)
                        }
                        item { SectionHeader("Por serviço", modifier = Modifier.padding(horizontal = 16.dp)) }
                        // Mercadorias e serviço não entram (não são recolhidos).
                        items(cats.filter { it.category.group == pt.carril.app.data.model.TrainGroup.PASSENGERS }, key = { it.category.name }) { c ->
                            ListRow(
                                title = c.category.label,
                                subtitle = "${c.runs} viagens · ${c.trains} comboios" +
                                    (if (c.cancelled > 0) " · ${c.cancelled} suprimidas" else "") +
                                    (c.avgFinalDelay?.let { " · atraso médio ${(it.coerceAtLeast(0) + 30) / 60} min" } ?: ""),
                                leading = { ServiceBadge(c.category, large = true) },
                                trailing = { Pct(c.onTimePct) },
                            )
                            RowDivider(72.dp)
                        }
                        if (worst.isNotEmpty()) {
                            item { SectionHeader("Comboios com pior pontualidade", caption = "Mínimo de 5 viagens", modifier = Modifier.padding(horizontal = 16.dp)) }
                            items(worst, key = { "w-${it.train}" }) { w ->
                                ListRow(
                                    title = "Comboio ${w.train}",
                                    subtitle = "${w.runs} viagens" + (w.avgFinalDelay?.let { " · atraso médio ${(it.coerceAtLeast(0) + 30) / 60} min" } ?: ""),
                                    leading = { ServiceBadge(w.category, large = true) },
                                    trailing = { Pct(w.onTimePct) },
                                    onClick = { nav.train(w.train) },
                                )
                                RowDivider(72.dp)
                            }
                        }
                    }
                }
            }
        }
    }
}

@Composable
private fun Pct(v: Double?) {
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
        Spacer(Modifier.width(4.dp))
    }
}
