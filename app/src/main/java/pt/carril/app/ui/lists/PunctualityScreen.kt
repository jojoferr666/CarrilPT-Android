package pt.carril.app.ui.lists

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.Insights
import androidx.compose.material.icons.outlined.Route
import androidx.compose.material.icons.automirrored.outlined.TrendingDown
import androidx.compose.material3.FilterChip
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.lifecycle.ViewModel
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.viewModelScope
import kotlinx.coroutines.async
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.launch
import pt.carril.app.AppContainer
import pt.carril.app.data.model.HourPunctuality
import pt.carril.app.data.model.PunctualityTrend
import pt.carril.app.data.model.ServicePunctuality
import pt.carril.app.data.model.StationRank
import pt.carril.app.data.model.TrainGroup
import pt.carril.app.data.model.WeekdayPunctuality
import pt.carril.app.data.model.WeekdayReliability
import pt.carril.app.data.repo.Load
import pt.carril.app.data.repo.loadCatching
import pt.carril.app.ui.appViewModel
import pt.carril.app.ui.components.ErrorState
import pt.carril.app.ui.components.HourBars
import pt.carril.app.ui.components.ListRow
import pt.carril.app.ui.components.LoadingState
import pt.carril.app.ui.components.MessageState
import pt.carril.app.ui.components.RowDivider
import pt.carril.app.ui.components.ScreenScaffold
import pt.carril.app.ui.components.SectionHeader
import pt.carril.app.ui.components.ServiceBadge
import pt.carril.app.ui.components.StatTile
import pt.carril.app.ui.components.WeekdayBars
import pt.carril.app.ui.components.delayMinutesLabel
import pt.carril.app.ui.components.pctColor
import pt.carril.app.ui.navigation.AppNav
import pt.carril.app.ui.navigation.Routes
import pt.carril.app.ui.navigation.Tabs
import pt.carril.app.ui.navigation.rememberScrollToTopOn
import pt.carril.app.ui.theme.BigDelay
import pt.carril.app.ui.theme.delayTint
import pt.carril.app.ui.theme.isDelayed
import pt.carril.app.util.TimeUtils

/** Tudo o que a aba mostra para um período (7, 30 ou 90 dias). */
data class PunctualityData(
    val services: List<ServicePunctuality>,
    val trend: List<PunctualityTrend>,
    val hours: List<HourPunctuality>,
    val weekdays: List<WeekdayPunctuality>,
    val stations: List<StationRank>,
    val daily: List<pt.carril.app.data.model.DayPunctuality> = emptyList(),
)

class PunctualityViewModel(private val c: AppContainer) : ViewModel() {
    val enabled = c.timetable.enabled
    val live = c.live.state
    val cancelledToday = c.timetable.cancelledToday
    private val _days = MutableStateFlow(30)
    val days: StateFlow<Int> = _days.asStateFlow()
    private val _data = MutableStateFlow<Load<PunctualityData>>(Load.Loading)
    val data: StateFlow<Load<PunctualityData>> = _data.asStateFlow()

    init {
        load()
        viewModelScope.launch { c.timetable.refreshCancelled() }
    }

    fun setDays(d: Int) { _days.value = d; load() }

    fun load() {
        if (!enabled) return
        _data.value = Load.Loading
        val d = _days.value
        viewModelScope.launch {
            _data.value = loadCatching {
                val services = async { c.timetable.punctualityByService(d) }
                val trend = async { c.timetable.punctualityTrend() }
                val hours = async { c.timetable.punctualityByHour(d) }
                val weekdays = async { c.timetable.punctualityByWeekday(d) }
                // Estações: sempre os últimos 7 dias (como no Radar de Trenes).
                val stations = async { c.timetable.stationRanking(7) }
                val daily = async { c.timetable.punctualityDaily(d) }
                PunctualityData(services.await(), trend.await(), hours.await(), weekdays.await(), stations.await(), daily.await())
            }
        }
    }
}

/**
 * Aba principal "Pontualidade": agora na rede, por serviço, tendência, por hora, por dia da semana,
 * estações com mais atrasos e atalhos para percursos e piores comboios. Regra única: até 5 min = a horas.
 */
@Composable
fun PunctualityScreen(nav: AppNav) {
    val vm = appViewModel { PunctualityViewModel(it) }
    val live by vm.live.collectAsStateWithLifecycle()
    val cancelledToday by vm.cancelledToday.collectAsStateWithLifecycle()
    val days by vm.days.collectAsStateWithLifecycle()
    val data by vm.data.collectAsStateWithLifecycle()
    val pad = Modifier.padding(horizontal = 16.dp)

    ScreenScaffold(title = "Pontualidade", subtitle = "Até 5 min de atraso conta como a horas") { padding ->
        LazyColumn(
            Modifier.fillMaxSize().padding(padding),
            state = rememberScrollToTopOn(Tabs.PUNCTUALITY),
            contentPadding = PaddingValues(bottom = 32.dp),
        ) {
            // a) Agora na rede (a partir da lista em direto que o mapa usa).
            item {
                val running = live.vehicles.filter { it.status.isRunning && it.delaySeconds != null }
                val onTimePct = if (running.isEmpty()) null else 100.0 * running.count { !isDelayed(it.delaySeconds) } / running.size
                val worst = running.maxOfOrNull { it.delaySeconds ?: 0 }
                val cancelled = cancelledToday?.let { list -> (list.map { it.train } + live.cancelled.map { it.trainNumber }).distinct().size }
                    ?: live.cancelled.size
                val loaded = live.updatedAt != null
                SectionHeader("Agora na rede", pad, large = true, caption = live.updatedAt?.let { "Atualizado ${TimeUtils.relative(it)}" } ?: "A carregar…")
                Column(pad, verticalArrangement = Arrangement.spacedBy(10.dp)) {
                    Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                        StatTile(if (loaded) running.size.toString() else "—", "Em marcha", Modifier.weight(1f), valueColor = MaterialTheme.colorScheme.primary)
                        StatTile(
                            onTimePct?.let { "%.0f %%".format(it) } ?: "—", "A horas agora", Modifier.weight(1f),
                            valueColor = pctColor(onTimePct, MaterialTheme.colorScheme.onSurface),
                        )
                    }
                    Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                        StatTile(
                            worst?.let { TimeUtils.formatDelaySeconds(it.coerceAtLeast(0))?.removePrefix("+") ?: "0 min" } ?: "—", "Pior atraso",
                            Modifier.weight(1f), valueColor = delayTint(worst) ?: MaterialTheme.colorScheme.onSurface,
                        )
                        StatTile(
                            if (loaded) cancelled.toString() else "—", "Suprimidos hoje", Modifier.weight(1f),
                            valueColor = if (cancelled > 0) BigDelay else MaterialTheme.colorScheme.onSurface,
                        )
                    }
                }
            }
            // b) Comboios mais atrasados agora.
            val delayedNow = live.vehicles.filter { it.status.isRunning && isDelayed(it.delaySeconds) }
                .sortedByDescending { it.delaySeconds }.take(15)
            if (delayedNow.isNotEmpty()) {
                item { SectionHeader("Mais atrasados agora", pad) }
                items(delayedNow, key = { "now-${it.key}" }) { v ->
                    ListRow(
                        title = "Comboio ${v.trainNumber}",
                        subtitle = listOfNotNull(v.origin?.name, v.destination?.name).joinToString(" → ").ifEmpty { null },
                        leading = { ServiceBadge(v.category, large = true) },
                        trailing = {
                            Text(
                                TimeUtils.formatDelaySeconds(v.delaySeconds) ?: "",
                                style = MaterialTheme.typography.titleSmall,
                                fontWeight = FontWeight.SemiBold,
                                color = delayTint(v.delaySeconds) ?: MaterialTheme.colorScheme.onSurface,
                            )
                        },
                        onClick = { nav.train(v.trainNumber) },
                    )
                    RowDivider(72.dp)
                }
            }

            if (!vm.enabled) {
                item {
                    MessageState(
                        Icons.Outlined.Insights,
                        "Histórico não disponível",
                        message = "As estatísticas são recolhidas no teu Supabase. Vê o README (secção Supabase).",
                    )
                }
                return@LazyColumn
            }

            item {
                SectionHeader("Histórico", pad, large = true, caption = "Paragens observadas em tempo real (só passageiros)")
                LazyRow(contentPadding = PaddingValues(horizontal = 16.dp, vertical = 4.dp), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    items(listOf(7, 30, 90)) { d -> FilterChip(selected = days == d, onClick = { vm.setDays(d) }, label = { Text("$d dias") }) }
                }
            }
            when (val r = data) {
                is Load.Loading -> item { LoadingState(label = "A calcular…") }
                is Load.Error -> item { ErrorState(r.message, onRetry = { vm.load() }) }
                is Load.Ok -> {
                    val p = r.value
                    if (p.services.isEmpty()) {
                        item {
                            MessageState(Icons.Outlined.Insights, "Ainda sem dados", message = "O resumo é feito todas as noites; o primeiro aparece no dia seguinte.")
                        }
                    } else {
                        // d) Tendência.
                        if (p.trend.isNotEmpty()) item { TrendRow(p.trend, pad) }
                        // Um ponto por dia (% de paragens a horas).
                        if (p.daily.size >= 2) item {
                            SectionHeader("Dia a dia", pad, caption = "% de paragens a horas em cada dia")
                            pt.carril.app.ui.components.DailyPunctualityChart(p.daily, pad)
                        }
                        // c) Por tipo de serviço (mínimo de 100 paragens).
                        item { SectionHeader("Por serviço", pad, caption = "% a horas · atraso médio · % com atraso elevado ou severo") }
                        items(p.services.filter { it.departures >= 100 && it.category.group == TrainGroup.PASSENGERS }, key = { "s-${it.category.name}" }) { s ->
                            ListRow(
                                title = s.category.label,
                                subtitle = "${s.departures} paragens · ${s.trains} comboios · média ${delayMinutesLabel(s.avgDelay)}" +
                                    (s.highPct?.let { " · %.1f %% ≥ 16 min".format(it) } ?: ""),
                                leading = { ServiceBadge(s.category, large = true) },
                                trailing = { PctText(s.onTimePct) },
                            )
                            RowDivider(72.dp)
                        }
                        // e) Por hora e por dia da semana.
                        item {
                            SectionHeader("Por hora prevista", pad, caption = "% a horas em cada hora do dia")
                            HourBars(p.hours, pad)
                            Spacer(Modifier.height(16.dp))
                            WeekdayBars(
                                p.weekdays.map { WeekdayReliability(it.dow, it.departures, 0, it.onTimePct, it.avgDelay) },
                                pad,
                                unit = "paragens",
                                note = "Percentagem de paragens até 5 min de atraso · feriados contam como domingo",
                            )
                        }
                        // g) Estações com mais atrasos (7 dias).
                        if (p.stations.isNotEmpty()) {
                            item { SectionHeader("Estações com mais atrasos", pad, caption = "Últimos 7 dias · mínimo de 30 partidas") }
                            items(p.stations, key = { "st-${it.code}" }) { s ->
                                ListRow(
                                    title = s.name,
                                    subtitle = "${s.departures} partidas · média ${delayMinutesLabel(s.avgDelay)}" +
                                        (s.maxDelay?.let { " · pior ${delayMinutesLabel(it)}" } ?: ""),
                                    trailing = { PctText(s.onTimePct) },
                                    onClick = { nav.station(s.code) },
                                )
                                RowDivider(16.dp)
                            }
                        }
                    }
                }
            }
            // f) Percursos e piores comboios (ecrãs que já existiam em "Mais → Fiabilidade").
            item {
                SectionHeader("Mais detalhe", pad)
                ListRow(
                    title = "Por percurso",
                    subtitle = "Pesquisa por estação e vê cada comboio do percurso",
                    leading = { Icon(Icons.Outlined.Route, null, tint = MaterialTheme.colorScheme.primary) },
                    onClick = { nav.go(Routes.RELIABILITY_ROUTES) },
                )
                RowDivider(72.dp)
                ListRow(
                    title = "Comboios com pior pontualidade",
                    subtitle = "Chegada ao destino, por serviço",
                    leading = { Icon(Icons.AutoMirrored.Outlined.TrendingDown, null, tint = MaterialTheme.colorScheme.primary) },
                    onClick = { nav.go(Routes.RELIABILITY) },
                )
            }
            // h) Nota de método.
            item {
                Text(
                    "Cálculo próprio com dados públicos (comboios.live, Infraestruturas de Portugal e horários da CP e da Fertagus); não são números oficiais. " +
                        "Conta cada paragem observada em tempo real: até 5 min de atraso é a horas, 6–15 moderado, 16–30 elevado, " +
                        "mais de 30 severo. Mercadorias e comboios sem dados em tempo real não entram.",
                    Modifier.padding(16.dp),
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }
        }
    }
}

@Composable
private fun PctText(v: Double?) {
    Text(
        v?.let { "%.0f%%".format(it) } ?: "—",
        style = MaterialTheme.typography.titleMedium,
        color = pctColor(v, MaterialTheme.colorScheme.onSurfaceVariant),
    )
}

/** Últimos 7 e 30 dias contra os períodos anteriores (pontos percentuais e minutos). */
@Composable
private fun TrendRow(trend: List<PunctualityTrend>, modifier: Modifier) {
    Row(modifier.fillMaxWidth().padding(vertical = 8.dp), horizontalArrangement = Arrangement.spacedBy(10.dp)) {
        trend.forEach { t ->
            val diff = if (t.curPct != null && t.prevPct != null) t.curPct - t.prevPct else null
            val value = t.curPct?.let { "%.0f %%".format(it) } ?: "—"
            val change = diff?.let { (if (it >= 0) "+" else "−") + "%.1f pp".format(kotlin.math.abs(it)) } ?: "sem comparação"
            StatTile(value, "Últimos ${t.windowDays} dias · $change", Modifier.weight(1f), valueColor = pctColor(t.curPct, MaterialTheme.colorScheme.onSurface))
        }
    }
}
