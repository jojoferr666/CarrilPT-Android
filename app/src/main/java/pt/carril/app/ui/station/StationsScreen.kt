package pt.carril.app.ui.station

import androidx.compose.material.icons.outlined.Map
import kotlinx.coroutines.flow.combine
import pt.carril.app.data.repo.RailRepository
import pt.carril.app.data.rail.OpPoint
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Star
import androidx.compose.material.icons.outlined.Close
import androidx.compose.material.icons.outlined.History
import androidx.compose.material.icons.outlined.Place
import androidx.compose.material.icons.outlined.Search
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.ui.unit.dp
import androidx.lifecycle.ViewModel
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.viewModelScope
import kotlinx.coroutines.FlowPreview
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.debounce
import kotlinx.coroutines.flow.mapLatest
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.ExperimentalCoroutinesApi
import pt.carril.app.AppContainer
import pt.carril.app.data.local.LocalData
import pt.carril.app.data.model.LiveStation
import pt.carril.app.data.repo.StationResult
import pt.carril.app.ui.appViewModel
import pt.carril.app.ui.components.ListRow
import pt.carril.app.ui.components.LoadingState
import pt.carril.app.ui.components.MessageState
import pt.carril.app.ui.components.RowDivider
import pt.carril.app.ui.navigation.AppNav

@OptIn(FlowPreview::class, ExperimentalCoroutinesApi::class)
class StationsViewModel(private val c: AppContainer) : ViewModel() {
    private val _query = MutableStateFlow("")
    val query: StateFlow<String> = _query.asStateFlow()

    val results: StateFlow<List<StationResult>?> = _query
        .debounce(250)
        .mapLatest { q -> if (q.trim().length < 2) null else c.rail.searchStations(q) }
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), null)

    /** Pontos do OpenStreetMap (estações técnicas, apeadeiros…) que não aparecem nas outras listas. */
    val osmResults: StateFlow<List<OpPoint>> = combine(_query.debounce(250), c.railNetwork.graph, results) { q, g, r ->
        val n = RailRepository.normalize(q)
        if (n.length < 2 || g == null) emptyList()
        else {
            val known = r.orEmpty().map { RailRepository.normalize(it.name) }.toSet()
            g.points.filter { p ->
                val pn = RailRepository.normalize(p.name)
                pn.contains(n) && pn !in known
            }.distinctBy { RailRepository.normalize(it.name) }.take(10)
        }
    }.stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), emptyList())

    init { c.railNetwork.ensure() }

    val stations: StateFlow<List<LiveStation>> = c.live.stations
    val local: StateFlow<LocalData> = c.local.data

    fun setQuery(q: String) { _query.value = q }
}

@Composable
fun StationsScreen(nav: AppNav) {
    val vm = appViewModel { StationsViewModel(it) }
    val query by vm.query.collectAsStateWithLifecycle()
    val results by vm.results.collectAsStateWithLifecycle()
    val osmResults by vm.osmResults.collectAsStateWithLifecycle()
    val stations by vm.stations.collectAsStateWithLifecycle()
    val local by vm.local.collectAsStateWithLifecycle()
    val byCode = stations.associateBy { it.code }

    Column(Modifier.fillMaxSize().statusBarsPadding().imePadding()) {
        Column(Modifier.padding(start = 20.dp, end = 20.dp, top = 12.dp, bottom = 8.dp)) {
            Text("Partidas e chegadas", style = MaterialTheme.typography.headlineMedium)
            Text(
                "Escolhe uma estação ou apeadeiro para ver o quadro de partidas e chegadas.",
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
            androidx.compose.foundation.layout.Spacer(Modifier.padding(top = 12.dp))
            OutlinedTextField(
                value = query,
                onValueChange = vm::setQuery,
                modifier = Modifier.fillMaxWidth(),
                placeholder = { Text("Pesquisar estação") },
                leadingIcon = { Icon(Icons.Outlined.Search, null) },
                trailingIcon = {
                    if (query.isNotEmpty()) IconButton(onClick = { vm.setQuery("") }) { Icon(Icons.Outlined.Close, "Limpar") }
                },
                singleLine = true,
                shape = MaterialTheme.shapes.small,
                keyboardOptions = KeyboardOptions(imeAction = ImeAction.Search),
            )
        }

        LazyColumn(Modifier.fillMaxSize(), state = pt.carril.app.ui.navigation.rememberScrollToTopOn(pt.carril.app.ui.navigation.Tabs.STATIONS), contentPadding = PaddingValues(bottom = 24.dp)) {
            val r = results
            if (query.trim().length >= 2) {
                if (r == null) {
                    item { LoadingState() }
                } else if (r.isEmpty() && osmResults.isEmpty()) {
                    item { MessageState(Icons.Outlined.Search, "Nenhuma estação encontrada", message = "Tenta outro nome, por exemplo \"Coimbra\" ou \"Oriente\".") }
                } else {
                    items(r, key = { "r-" + it.code }) { s ->
                        ListRow(
                            title = s.name,
                            leading = { Icon(Icons.Outlined.Place, null, tint = MaterialTheme.colorScheme.onSurfaceVariant) },
                            onClick = { nav.station(s.code) },
                        )
                        RowDivider(56.dp)
                    }
                    if (osmResults.isNotEmpty()) {
                        item { Header("Outros pontos da rede (OpenStreetMap)") }
                        items(osmResults, key = { "o-" + it.name + it.lat }) { p ->
                            ListRow(
                                title = p.name,
                                subtitle = when (p.kind) {
                                    "service_station" -> "Estação técnica, sem passageiros · ver no mapa"
                                    "halt" -> "Apeadeiro · ver no mapa"
                                    else -> "Estação · ver no mapa"
                                },
                                leading = { Icon(Icons.Outlined.Map, null, tint = MaterialTheme.colorScheme.onSurfaceVariant) },
                                onClick = { nav.showOnMap(p.lat, p.lon) },
                            )
                            RowDivider(56.dp)
                        }
                    }
                }
            } else {
                if (local.favoriteStations.isNotEmpty()) {
                    item { Header("Favoritas") }
                    items(local.favoriteStations, key = { "f-$it" }) { code ->
                        ListRow(
                            title = byCode[code]?.name ?: code,
                            leading = { Icon(Icons.Filled.Star, null, tint = MaterialTheme.colorScheme.primary) },
                            onClick = { nav.station(code) },
                        )
                        RowDivider(56.dp)
                    }
                }
                val recent = local.stationSearches.sortedByDescending { it.lastAt }.distinctBy { it.key }.take(6)
                if (recent.isNotEmpty()) {
                    item { Header("Recentes") }
                    items(recent, key = { "h-" + it.key }) { e ->
                        ListRow(
                            title = byCode[e.key]?.name ?: e.label,
                            leading = { Icon(Icons.Outlined.History, null, tint = MaterialTheme.colorScheme.onSurfaceVariant) },
                            onClick = { nav.station(e.key) },
                        )
                        RowDivider(56.dp)
                    }
                }
                item { Header("Todas as estações") }
                if (stations.isEmpty()) item { LoadingState(label = "A carregar estações…") }
                items(stations, key = { "a-" + it.code }) { s ->
                    ListRow(title = s.name, onClick = { nav.station(s.code) }, trailing = null)
                    RowDivider()
                }
            }
        }
    }
}

@Composable
private fun Header(text: String) {
    Text(
        text.uppercase(),
        Modifier.padding(start = 20.dp, top = 20.dp, bottom = 6.dp),
        style = MaterialTheme.typography.labelMedium,
        color = MaterialTheme.colorScheme.primary,
    )
}
