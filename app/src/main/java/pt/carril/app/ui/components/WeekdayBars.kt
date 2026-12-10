package pt.carril.app.ui.components

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.dp
import pt.carril.app.data.model.WeekdayReliability
import pt.carril.app.ui.theme.BigDelay
import pt.carril.app.ui.theme.OnTime
import pt.carril.app.ui.theme.SmallDelay

private val DAY = listOf("Seg", "Ter", "Qua", "Qui", "Sex", "Sáb", "Dom")
private val DAY_LONG = listOf("segunda", "terça", "quarta", "quinta", "sexta", "sábado", "domingo")

/** Mínimo de dias observados para um dia da semana ter barra. */
const val WEEKDAY_MIN_RUNS = 3

/**
 * Pontualidade (até 5 min) por dia da semana. Só há barra para os dias em que o comboio
 * circula e com pelo menos [WEEKDAY_MIN_RUNS] dias observados; feriados contam como domingo.
 */
@Composable
fun WeekdayBars(
    data: List<WeekdayReliability>,
    modifier: Modifier = Modifier,
    unit: String = "viagens",
    note: String = "Percentagem de viagens até 5 min de atraso · últimos 90 dias · feriados contam como domingo",
) {
    val shown = data.filter { it.dow in 1..7 && it.runs >= WEEKDAY_MIN_RUNS && it.onTimePct != null }.sortedBy { it.dow }
    var sel by remember(data) { mutableStateOf<Int?>(null) }
    Column(modifier.fillMaxWidth()) {
        Text("Por dia da semana", style = MaterialTheme.typography.labelLarge)
        Spacer(Modifier.height(8.dp))
        if (shown.isEmpty()) {
            Text(
                "Ainda sem dias suficientes: cada dia da semana precisa de pelo menos $WEEKDAY_MIN_RUNS viagens observadas.",
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
            return@Column
        }
        Row(Modifier.fillMaxWidth().height(120.dp), horizontalArrangement = Arrangement.spacedBy(8.dp), verticalAlignment = Alignment.Bottom) {
            shown.forEach { d ->
                val pct = d.onTimePct!!
                val color = when {
                    pct >= 90 -> OnTime
                    pct >= 75 -> SmallDelay
                    else -> BigDelay
                }
                Column(
                    Modifier.weight(1f).fillMaxHeight().semantics {
                        contentDescription = "${DAY_LONG[d.dow - 1]}: ${"%.0f".format(pct)}% até 5 minutos, ${d.runs} viagens"
                    }.pointerInput(d.dow) { detectTapGestures { sel = if (sel == d.dow) null else d.dow } },
                    horizontalAlignment = Alignment.CenterHorizontally,
                    verticalArrangement = Arrangement.Bottom,
                ) {
                    Text("%.0f%%".format(pct), style = MaterialTheme.typography.labelSmall, color = color)
                    Spacer(Modifier.height(4.dp))
                    Box(Modifier.weight(1f, fill = false).fillMaxWidth(), contentAlignment = Alignment.BottomCenter) {
                        Box(
                            Modifier.width(22.dp).fillMaxHeight((pct / 100.0).toFloat().coerceIn(0.04f, 1f))
                                .background(if (sel == null || sel == d.dow) color else color.copy(alpha = 0.35f), RoundedCornerShape(topStart = 4.dp, topEnd = 4.dp)),
                        )
                    }
                    Spacer(Modifier.height(4.dp))
                    Text(DAY[d.dow - 1], style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                }
            }
        }
        ChartDetail(shown.firstOrNull { it.dow == sel }?.let { d ->
            DAY_LONG[d.dow - 1].replaceFirstChar { it.uppercase() } + " · ${"%.0f".format(d.onTimePct)} % a horas · ${d.runs} $unit" +
                (if (d.cancelled > 0) " · ${d.cancelled} suprimida(s)" else "") + " · média ${delayText(d.avgFinalDelay)}"
        })
        Spacer(Modifier.height(6.dp))
        Text(
            note,
            style = MaterialTheme.typography.bodySmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
        )
    }
}
