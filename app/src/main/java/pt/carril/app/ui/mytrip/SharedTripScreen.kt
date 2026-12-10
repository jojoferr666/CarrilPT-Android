package pt.carril.app.ui.mytrip

import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.Share
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.produceState
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import kotlinx.coroutines.delay
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.jsonArray
import kotlinx.serialization.json.jsonObject
import pt.carril.app.ui.LocalAppContainer
import pt.carril.app.ui.components.FlatCard
import pt.carril.app.ui.components.ListRow
import pt.carril.app.ui.components.LoadingState
import pt.carril.app.ui.components.MessageState
import pt.carril.app.ui.components.ScreenScaffold
import pt.carril.app.ui.components.SectionHeader
import pt.carril.app.ui.navigation.AppNav
import pt.carril.app.ui.theme.delayTint
import pt.carril.app.util.TimeUtils
import pt.carril.app.util.int
import pt.carril.app.util.long
import pt.carril.app.util.str

private sealed interface Shared {
    data object Loading : Shared
    data object Missing : Shared
    data class Ok(val payload: JsonObject, val updated: Long, val ended: Boolean) : Shared
}

/** Viagem que outra pessoa partilhou em direto (o mesmo que a página web docs/v/ mostra). */
@Composable
fun SharedTripScreen(nav: AppNav, id: String) {
    val c = LocalAppContainer.current
    val state by produceState<Shared>(Shared.Loading, id) {
        while (true) {
            val r = runCatching { c.supabase.shareGet(id) }
            value = r.getOrNull()?.let { (p, u, ended) -> Shared.Ok(p, u, ended) } ?: if (r.isSuccess) Shared.Missing else value
            if ((value as? Shared.Ok)?.ended == true || value == Shared.Missing) break
            delay(30_000)
        }
    }
    ScreenScaffold(title = "Viagem partilhada", onBack = nav::back) { padding ->
        when (val s = state) {
            Shared.Loading -> LoadingState(Modifier.padding(padding), label = "A abrir…")
            Shared.Missing -> MessageState(Icons.Outlined.Share, "Partilha não encontrada", Modifier.padding(padding), message = "O link pode estar errado ou a partilha já foi apagada.")
            is Shared.Ok -> SharedTripContent(s, Modifier.padding(padding))
        }
    }
}

@Composable
private fun SharedTripContent(s: Shared.Ok, modifier: Modifier) {
    val p = s.payload
    val delaySec = p.int("delay")
    val legIndex = p.int("leg") ?: 0
    val legs = runCatching { p["legs"]!!.jsonArray.map { it.jsonObject } }.getOrDefault(emptyList())
    val leg = legs.getOrNull(legIndex)
    Column(modifier.fillMaxSize().verticalScroll(rememberScrollState()).padding(16.dp)) {
        if (s.ended) {
            Text("Viagem terminada", style = MaterialTheme.typography.titleMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
            Spacer(Modifier.height(8.dp))
        }
        Text("A caminho de", style = MaterialTheme.typography.labelLarge, color = MaterialTheme.colorScheme.onSurfaceVariant)
        Text(p.str("dest") ?: "—", style = MaterialTheme.typography.headlineMedium, fontWeight = FontWeight.Medium)
        p.long("eta")?.let { eta ->
            Text("Chegada prevista às ${clockOf(eta)}", style = MaterialTheme.typography.titleMedium)
        }
        Text(
            when {
                p["cancelled"]?.toString() == "true" -> "Comboio suprimido"
                delaySec == null -> "Sem informação de atraso"
                delaySec < 60 -> "A horas"
                else -> "Atraso ${TimeUtils.formatDelaySeconds(delaySec)}"
            },
            style = MaterialTheme.typography.titleMedium,
            color = delayTint(delaySec) ?: MaterialTheme.colorScheme.onSurface,
        )
        Spacer(Modifier.height(12.dp))
        FlatCard(Modifier.fillMaxWidth()) {
            leg?.let { l ->
                Text(
                    (if (p["waiting"]?.toString() == "true") "À espera do " else "No ") + "${l.str("cat") ?: ""} ${l.int("train") ?: ""}",
                    style = MaterialTheme.typography.titleSmall,
                )
                Text("${l.str("from") ?: ""} → ${l.str("to") ?: ""}", style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
            }
            p.str("at")?.let { Text("Parado em $it", style = MaterialTheme.typography.bodyMedium) }
            (p["next"] as? JsonObject)?.let { n ->
                Text("Próxima paragem: ${n.str("name") ?: ""}" + (n.long("time")?.let { " (${clockOf(it)})" } ?: ""), style = MaterialTheme.typography.bodyMedium)
            }
            Spacer(Modifier.height(6.dp))
            Text("Atualizado ${TimeUtils.relative(s.updated * 1000)}", style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
        }
        if (legs.size > 1) {
            SectionHeader("Viagem")
            legs.forEachIndexed { i, l ->
                ListRow(
                    title = "${l.str("cat") ?: ""} ${l.int("train") ?: ""}" + if (i == legIndex && !s.ended) " · agora" else "",
                    subtitle = "${l.str("from") ?: ""} ${l.long("dep")?.let { clockOf(it) } ?: ""} → ${l.str("to") ?: ""} ${l.long("arr")?.let { clockOf(it) } ?: ""}",
                    trailing = null,
                )
            }
        }
        Spacer(Modifier.height(12.dp))
        Text(
            "Mostra o comboio, não a localização de quem partilhou. Horas com o atraso conhecido.",
            style = MaterialTheme.typography.bodySmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
        )
    }
}

private fun clockOf(epoch: Long): String =
    java.time.Instant.ofEpochSecond(epoch).atZone(TimeUtils.Lisbon).toLocalTime().format(TimeUtils.hhmm)
