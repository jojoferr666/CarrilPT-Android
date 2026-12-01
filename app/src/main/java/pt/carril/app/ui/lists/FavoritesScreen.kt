package pt.carril.app.ui.lists

import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.Place
import androidx.compose.material.icons.outlined.Star
import androidx.compose.material.icons.outlined.Train
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import kotlinx.coroutines.launch
import pt.carril.app.ui.LocalAppContainer
import pt.carril.app.ui.components.ListRow
import pt.carril.app.ui.components.MessageState
import pt.carril.app.ui.components.RowDivider
import pt.carril.app.ui.components.ScreenScaffold
import pt.carril.app.ui.navigation.AppNav
import pt.carril.app.util.TimeUtils

/** Comboios e estações favoritos (marcados com a estrela na página do comboio ou da estação). */
@Composable
fun FavoritesScreen(nav: AppNav) {
    val c = LocalAppContainer.current
    val scope = rememberCoroutineScope()
    val local by c.local.data.collectAsStateWithLifecycle()
    val live by c.live.state.collectAsStateWithLifecycle()
    val stations by c.live.stations.collectAsStateWithLifecycle()

    ScreenScaffold(title = "Favoritos", subtitle = "Toca na estrela para retirar", onBack = nav::back) { padding ->
        LazyColumn(Modifier.fillMaxSize().padding(padding), contentPadding = PaddingValues(bottom = 24.dp)) {
            if (local.favoriteTrains.isEmpty() && local.favoriteStations.isEmpty()) {
                item {
                    MessageState(
                        Icons.Outlined.Star,
                        "Sem favoritos",
                        message = "Na página de um comboio ou de uma estação, toca na estrela para a guardares aqui.",
                    )
                }
            }
            if (local.favoriteTrains.isNotEmpty()) {
                item { FavHeader("Comboios") }
                items(local.favoriteTrains, key = { "t$it" }) { n ->
                    val v = live.vehicles.firstOrNull { it.trainNumber == n && it.status.isRunning }
                    ListRow(
                        title = "Comboio $n",
                        subtitle = v?.let {
                            listOfNotNull(
                                it.status.label,
                                it.destination?.name?.let { d -> "para $d" },
                                it.delaySeconds?.takeIf { s -> s >= 60 }?.let { s -> "+${s / 60} min" },
                            ).joinToString(" · ")
                        } ?: "Sem posição em tempo real agora",
                        leading = { Icon(Icons.Outlined.Train, null, tint = MaterialTheme.colorScheme.onSurfaceVariant) },
                        trailing = {
                            IconButton(onClick = { scope.launch { c.local.toggleFavoriteTrain(n) } }) {
                                Icon(Icons.Outlined.Star, "Retirar dos favoritos", tint = MaterialTheme.colorScheme.primary)
                            }
                        },
                        onClick = { nav.train(n, TimeUtils.today().toString()) },
                    )
                    RowDivider(56.dp)
                }
            }
            if (local.favoriteStations.isNotEmpty()) {
                item { FavHeader("Estações") }
                items(local.favoriteStations, key = { "s$it" }) { code ->
                    ListRow(
                        title = stations.firstOrNull { it.code == code }?.name ?: code,
                        leading = { Icon(Icons.Outlined.Place, null, tint = MaterialTheme.colorScheme.onSurfaceVariant) },
                        trailing = {
                            IconButton(onClick = { scope.launch { c.local.toggleFavoriteStation(code) } }) {
                                Icon(Icons.Outlined.Star, "Retirar dos favoritos", tint = MaterialTheme.colorScheme.primary)
                            }
                        },
                        onClick = { nav.station(code) },
                    )
                    RowDivider(56.dp)
                }
            }
        }
    }
}

@Composable
private fun FavHeader(text: String) {
    Text(
        text.uppercase(),
        Modifier.padding(start = 16.dp, top = 20.dp, bottom = 6.dp),
        style = MaterialTheme.typography.labelMedium,
        color = MaterialTheme.colorScheme.primary,
    )
}
