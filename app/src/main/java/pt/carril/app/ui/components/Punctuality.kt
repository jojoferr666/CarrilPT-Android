package pt.carril.app.ui.components

import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.gestures.detectTapGestures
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
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import pt.carril.app.data.model.DayDelay
import pt.carril.app.data.model.DayPunctuality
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

/** Linha por baixo de um gráfico: o detalhe do que se tocou, ou a dica para tocar. */
@Composable
fun ChartDetail(text: String?, modifier: Modifier = Modifier) {
    Text(
        text ?: "Toca no gráfico para ver o detalhe.",
        modifier.fillMaxWidth().padding(top = 6.dp),
        style = if (text != null) MaterialTheme.typography.bodyMedium else MaterialTheme.typography.bodySmall,
        color = if (text != null) MaterialTheme.colorScheme.onSurface else MaterialTheme.colorScheme.onSurfaceVariant,
    )
}

/** Índice da coluna tocada numa fila de [n] colunas iguais (null = toque repetido desliga). */
private fun Modifier.tapColumn(n: Int, onTap: (Int) -> Unit): Modifier =
    if (n == 0) this else pointerInput(n) {
        detectTapGestures { o -> onTap((o.x / size.width * n).toInt().coerceIn(0, n - 1)) }
    }

/** Barra empilhada + legenda com as quatro categorias da regra única; tocar numa parte destaca-a. */
@Composable
fun DelayDistribution(counts: DelayCounts, modifier: Modifier = Modifier) {
    val rows = listOf(
        DelayLevel.ON_TIME to counts.onTime,
        DelayLevel.MODERATE to counts.moderate,
        DelayLevel.HIGH to counts.high,
        DelayLevel.SEVERE to counts.severe,
    )
    val total = counts.total.coerceAtLeast(1)
    var sel by remember(counts) { mutableStateOf<DelayLevel?>(null) }
    Column(modifier.fillMaxWidth()) {
        Row(
            Modifier.fillMaxWidth().height(14.dp).clip(RoundedCornerShape(5.dp))
                .semantics { contentDescription = "Distribuição dos atrasos" },
            horizontalArrangement = Arrangement.spacedBy(2.dp),
        ) {
            rows.filter { it.second > 0 }.forEach { (level, n) ->
                Box(
                    Modifier.weight(n.toFloat()).fillMaxHeight()
                        .background(delayLevelColor(level).copy(alpha = if (sel == null || sel == level) 1f else 0.35f))
                        .pointerInput(level) { detectTapGestures { sel = if (sel == level) null else level } },
                )
            }
        }
        Spacer(Modifier.height(10.dp))
        rows.forEach { (level, n) ->
            Row(
                Modifier.fillMaxWidth().clip(RoundedCornerShape(6.dp))
                    .background(if (sel == level) MaterialTheme.colorScheme.surfaceContainerHigh else Color.Transparent)
                    .pointerInput(level) { detectTapGestures { sel = if (sel == level) null else level } }
                    .padding(vertical = 3.dp, horizontal = 4.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Box(Modifier.size(10.dp).clip(CircleShape).background(delayLevelColor(level)))
                Spacer(Modifier.width(8.dp))
                Text("${level.label} (${level.range})", Modifier.weight(1f), style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
                Text("%.1f %% (%d)".format(100.0 * n / total, n), style = MaterialTheme.typography.bodyMedium, fontWeight = FontWeight.SemiBold)
            }
        }
    }
}

/**
 * Atraso de cada dia (barras com a cor da categoria). [value] escolhe o que a barra mede
 * (média nas paragens ou chegada ao destino); dias suprimidos ficam a vermelho claro.
 * Tocar numa barra mostra [detail] desse dia.
 */
@Composable
fun DayDelayBars(
    days: List<DayDelay>,
    modifier: Modifier = Modifier,
    value: (DayDelay) -> Int? = { it.avgDelay },
    detail: (DayDelay) -> String = { d ->
        "${dayLabel(d.date)} · " + if (d.cancelled) "suprimido" else
            "média ${delayText(d.avgDelay)} nas paragens" + (d.maxDelay?.let { " · pior ${delayText(it)}" } ?: "")
    },
) {
    val max = days.maxOfOrNull { value(it) ?: 0 }?.coerceAtLeast(60) ?: 60
    var sel by remember(days) { mutableStateOf<Int?>(null) }
    Column(modifier.fillMaxWidth()) {
        Row(
            Modifier.fillMaxWidth().height(88.dp).semantics { contentDescription = "Atraso por dia" }
                .tapColumn(days.size) { i -> sel = if (sel == i) null else i },
            horizontalArrangement = Arrangement.spacedBy(3.dp),
            verticalAlignment = Alignment.Bottom,
        ) {
            days.forEachIndexed { i, d ->
                val v = (value(d) ?: 0).coerceAtLeast(0)
                val color = if (d.cancelled) BigDelay.copy(alpha = 0.3f) else delayLevelColor(delayLevel(v) ?: DelayLevel.ON_TIME)
                Box(
                    Modifier.weight(1f)
                        .fillMaxHeight(if (d.cancelled) 1f else (v.toFloat() / max).coerceIn(0.03f, 1f))
                        .clip(RoundedCornerShape(topStart = 2.dp, topEnd = 2.dp))
                        .background(color.copy(alpha = if (sel == null || sel == i) color.alpha else color.alpha * 0.35f)),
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
        ChartDetail(sel?.let { days.getOrNull(it) }?.let(detail))
    }
}

/** % a horas por hora prevista (0–23), barras com a cor da percentagem; tocar mostra a hora. */
@Composable
fun HourBars(hours: List<HourPunctuality>, modifier: Modifier = Modifier) {
    val byHour = hours.associateBy { it.hour }
    val fallback = MaterialTheme.colorScheme.outlineVariant
    var sel by remember(hours) { mutableStateOf<Int?>(null) }
    Column(modifier.fillMaxWidth()) {
        Row(
            Modifier.fillMaxWidth().height(88.dp).semantics { contentDescription = "Pontualidade por hora do dia" }
                .tapColumn(24) { h -> sel = if (sel == h) null else h },
            horizontalArrangement = Arrangement.spacedBy(2.dp),
            verticalAlignment = Alignment.Bottom,
        ) {
            (0..23).forEach { h ->
                val p = byHour[h]?.takeIf { it.departures >= 20 }?.onTimePct
                val color = if (p == null) fallback else pctColor(p, fallback)
                Box(
                    Modifier.weight(1f).fillMaxHeight(((p ?: 0.0) / 100).toFloat().coerceIn(0.03f, 1f))
                        .clip(RoundedCornerShape(topStart = 2.dp, topEnd = 2.dp))
                        .background(if (sel == null || sel == h) color else color.copy(alpha = 0.35f)),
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
        ChartDetail(sel?.let { h ->
            val x = byHour[h]
            if (x == null || x.departures < 20) "${h}h–${h + 1}h · poucas partidas para contar"
            else "${h}h–${h + 1}h · ${"%.0f".format(x.onTimePct ?: 0.0)} % a horas · média ${delayText(x.avgDelay)} · ${x.departures} partidas"
        })
    }
}

/** Pontualidade da rede dia a dia: um ponto por dia, ligado por uma linha; tocar mostra o dia. */
@Composable
fun DailyPunctualityChart(days: List<DayPunctuality>, modifier: Modifier = Modifier) {
    val pts = days.filter { it.onTimePct != null }
    if (pts.size < 2) return
    var sel by remember(pts) { mutableStateOf<Int?>(null) }
    val lo = (pts.minOf { it.onTimePct!! } - 5).coerceIn(0.0, 90.0).let { kotlin.math.floor(it / 10) * 10 }
    val line = MaterialTheme.colorScheme.outline
    val grid = MaterialTheme.colorScheme.outlineVariant
    val fallback = MaterialTheme.colorScheme.onSurface
    val ring = MaterialTheme.colorScheme.onSurface
    Column(modifier.fillMaxWidth()) {
        Row(Modifier.fillMaxWidth().height(120.dp)) {
            Column(Modifier.fillMaxHeight().padding(end = 6.dp), verticalArrangement = Arrangement.SpaceBetween) {
                Text("100%", style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                Text("${lo.toInt()}%", style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
            }
            Canvas(
                Modifier.weight(1f).fillMaxHeight()
                    .semantics { contentDescription = "Pontualidade por dia" }
                    .pointerInput(pts) {
                        detectTapGestures { o ->
                            val i = ((o.x / size.width) * (pts.size - 1) + 0.5f).toInt().coerceIn(0, pts.size - 1)
                            sel = if (sel == i) null else i
                        }
                    },
            ) {
                val r = 4.dp.toPx()
                fun at(i: Int) = Offset(
                    r + (size.width - 2 * r) * i / (pts.size - 1),
                    r + (size.height - 2 * r) * (1 - ((pts[i].onTimePct!! - lo) / (100 - lo)).toFloat().coerceIn(0f, 1f)),
                )
                listOf(0f, 0.5f, 1f).forEach { f ->
                    val y = r + (size.height - 2 * r) * f
                    drawLine(grid, Offset(0f, y), Offset(size.width, y), strokeWidth = 1f)
                }
                val path = Path().apply { pts.indices.forEach { i -> at(i).let { if (i == 0) moveTo(it.x, it.y) else lineTo(it.x, it.y) } } }
                drawPath(path, line, style = Stroke(width = 1.5.dp.toPx()))
                pts.indices.forEach { i ->
                    drawCircle(pctColor(pts[i].onTimePct, fallback), radius = if (sel == i) r * 1.6f else r, center = at(i))
                    if (sel == i) drawCircle(ring, radius = r * 1.6f, center = at(i), style = Stroke(width = 1.dp.toPx()))
                }
            }
        }
        Spacer(Modifier.height(4.dp))
        Row(Modifier.fillMaxWidth().padding(start = 34.dp)) {
            Text(shortDate(pts.first().date), style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
            Spacer(Modifier.weight(1f))
            Text(shortDate(pts.last().date), style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
        }
        ChartDetail(sel?.let { pts.getOrNull(it) }?.let { d ->
            "${dayLabel(d.date)} · ${"%.0f".format(d.onTimePct)} % a horas · média ${delayText(d.avgDelay)} · ${d.departures} paragens"
        })
    }
}

/** "+7 min", "a horas" ou "—" (atraso em segundos, como a app mostra). */
fun delayText(seconds: Int?): String = when {
    seconds == null -> "—"
    seconds / 60 <= 0 -> "a horas"
    else -> "+${seconds / 60} min"
}

private val WEEKDAY_SHORT = listOf("seg", "ter", "qua", "qui", "sex", "sáb", "dom")

/** "ter 2/12" a partir de "2026-12-02". */
fun dayLabel(iso: String): String =
    runCatching { java.time.LocalDate.parse(iso).let { "${WEEKDAY_SHORT[it.dayOfWeek.value - 1]} ${it.dayOfMonth}/${it.monthValue}" } }.getOrDefault(iso)

private fun shortDate(iso: String): String =
    runCatching { java.time.LocalDate.parse(iso).let { "${it.dayOfMonth}/${it.monthValue}" } }.getOrDefault(iso)
