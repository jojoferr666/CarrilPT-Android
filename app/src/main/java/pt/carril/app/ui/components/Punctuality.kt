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
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import pt.carril.app.data.model.DayDelay
import pt.carril.app.data.model.DelayCounts
import pt.carril.app.data.model.HourPunctuality
import pt.carril.app.ui.theme.BigDelay
import pt.carril.app.ui.theme.DelayLevel
import pt.carril.app.ui.theme.OnTime
import pt.carril.app.ui.theme.SmallDelay
import pt.carril.app.ui.theme.delayLevel
import pt.carril.app.ui.theme.delayLevelColor

/** Cor de uma percentagem de pontualidade (igual às listas de fiabilidade). */
fun pctColor(v: Double?, fallback: Color): Color = when {
    v == null -> fallback
    v >= 90 -> OnTime
    v >= 75 -> SmallDelay
    else -> BigDelay
}

/** Atraso médio em minutos, para texto ("4 min"). */
fun delayMinutesLabel(seconds: Int?): String = seconds?.let { "${it.coerceAtLeast(0) / 60} min" } ?: "—"

/** Barra empilhada + legenda com as quatro categorias da regra única (como no Radar de Trenes). */
@Composable
fun DelayDistribution(counts: DelayCounts, modifier: Modifier = Modifier) {
    val rows = listOf(
        DelayLevel.ON_TIME to counts.onTime,
        DelayLevel.MODERATE to counts.moderate,
        DelayLevel.HIGH to counts.high,
        DelayLevel.SEVERE to counts.severe,
    )
    val total = counts.total.coerceAtLeast(1)
    Column(modifier.fillMaxWidth()) {
        Row(
            Modifier.fillMaxWidth().height(10.dp).clip(RoundedCornerShape(5.dp))
                .semantics { contentDescription = "Distribuição dos atrasos" },
            horizontalArrangement = Arrangement.spacedBy(2.dp),
        ) {
            rows.filter { it.second > 0 }.forEach { (level, n) ->
                Box(Modifier.weight(n.toFloat()).fillMaxHeight().background(delayLevelColor(level)))
            }
        }
        Spacer(Modifier.height(10.dp))
        rows.forEach { (level, n) ->
            Row(Modifier.fillMaxWidth().padding(vertical = 3.dp), verticalAlignment = Alignment.CenterVertically) {
                Box(Modifier.size(10.dp).clip(CircleShape).background(delayLevelColor(level)))
                Spacer(Modifier.width(8.dp))
                Text("${level.label} (${level.range})", Modifier.weight(1f), style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
                Text("%.1f %% (%d)".format(100.0 * n / total, n), style = MaterialTheme.typography.bodyMedium, fontWeight = FontWeight.SemiBold)
            }
        }
    }
}

/** Atraso médio por dia (barras), com a cor da categoria de cada dia. */
@Composable
fun DayDelayBars(days: List<DayDelay>, modifier: Modifier = Modifier) {
    val max = days.maxOfOrNull { it.avgDelay ?: 0 }?.coerceAtLeast(60) ?: 60
    Column(modifier.fillMaxWidth()) {
        Row(
            Modifier.fillMaxWidth().height(88.dp).semantics { contentDescription = "Atraso médio por dia" },
            horizontalArrangement = Arrangement.spacedBy(3.dp),
            verticalAlignment = Alignment.Bottom,
        ) {
            days.forEach { d ->
                val v = (d.avgDelay ?: 0).coerceAtLeast(0)
                Box(
                    Modifier.weight(1f).fillMaxHeight((v.toFloat() / max).coerceIn(0.03f, 1f))
                        .clip(RoundedCornerShape(topStart = 2.dp, topEnd = 2.dp))
                        .background(delayLevelColor(delayLevel(v) ?: DelayLevel.ON_TIME)),
                )
            }
        }
        if (days.isNotEmpty()) {
            Spacer(Modifier.height(4.dp))
            Row(Modifier.fillMaxWidth()) {
                Text(shortDate(days.first().date), style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                Spacer(Modifier.weight(1f))
                Text(shortDate(days.last().date), style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
            }
        }
    }
}

/** % a horas por hora prevista (0–23), barras com a cor da percentagem. */
@Composable
fun HourBars(hours: List<HourPunctuality>, modifier: Modifier = Modifier) {
    val byHour = hours.associateBy { it.hour }
    val fallback = MaterialTheme.colorScheme.outlineVariant
    Column(modifier.fillMaxWidth()) {
        Row(
            Modifier.fillMaxWidth().height(88.dp).semantics { contentDescription = "Pontualidade por hora do dia" },
            horizontalArrangement = Arrangement.spacedBy(2.dp),
            verticalAlignment = Alignment.Bottom,
        ) {
            (0..23).forEach { h ->
                val p = byHour[h]?.takeIf { it.departures >= 20 }?.onTimePct
                Box(
                    Modifier.weight(1f).fillMaxHeight(((p ?: 0.0) / 100).toFloat().coerceIn(0.03f, 1f))
                        .clip(RoundedCornerShape(topStart = 2.dp, topEnd = 2.dp))
                        .background(if (p == null) fallback else pctColor(p, fallback)),
                )
            }
        }
        Spacer(Modifier.height(4.dp))
        Row(Modifier.fillMaxWidth()) {
            listOf("0h", "6h", "12h", "18h", "23h").forEachIndexed { i, l ->
                if (i > 0) Spacer(Modifier.weight(1f))
                Text(l, style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
            }
        }
    }
}

private fun shortDate(iso: String): String =
    runCatching { java.time.LocalDate.parse(iso).let { "${it.dayOfMonth}/${it.monthValue}" } }.getOrDefault(iso)
