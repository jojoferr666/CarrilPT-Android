package pt.carril.app.ui.navigation

import androidx.activity.compose.BackHandler
import androidx.compose.foundation.gestures.detectHorizontalDragGestures
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.navigationBars
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.pager.HorizontalPager
import androidx.compose.foundation.pager.rememberPagerState
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Bookmark
import androidx.compose.material.icons.filled.Home
import androidx.compose.material.icons.filled.Map
import androidx.compose.material.icons.filled.Menu
import androidx.compose.material.icons.filled.Insights
import androidx.compose.material.icons.outlined.BookmarkBorder
import androidx.compose.material.icons.outlined.Home
import androidx.compose.material.icons.outlined.Map
import androidx.compose.material.icons.outlined.Menu
import androidx.compose.material.icons.outlined.Insights
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.NavigationBar
import androidx.compose.material3.NavigationBarItem
import androidx.compose.material3.NavigationBarItemDefaults
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import pt.carril.app.ui.intro.tutorialTarget
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.launch
import pt.carril.app.ui.home.HomeScreen
import pt.carril.app.ui.map.LiveMapScreen
import pt.carril.app.ui.more.MoreScreen
import kotlin.math.abs

private data class TabItem(val label: String, val icon: ImageVector, val selectedIcon: ImageVector)

private val tabItems = listOf(
    TabItem("Início", Icons.Outlined.Home, Icons.Filled.Home),
    TabItem("Pontualidade", Icons.Outlined.Insights, Icons.Filled.Insights),
    TabItem("Mapa", Icons.Outlined.Map, Icons.Filled.Map),
    TabItem("Viagens", Icons.Outlined.BookmarkBorder, Icons.Filled.Bookmark),
    TabItem("Mais", Icons.Outlined.Menu, Icons.Filled.Menu),
)

private const val MAP_PAGE = Tabs.MAP

/**
 * Ecrã principal: Início, Pontualidade, Mapa, Viagens e Mais lado a lado, com deslize lateral.
 * No Mapa o deslize do conteúdo fica desligado (para mexer no mapa); aí troca-se de
 * separador deslizando sobre a barra de baixo, que também funciona em todos os outros.
 */
@Composable
fun MainPagerScreen(nav: AppNav) {
    val pager = rememberPagerState(pageCount = { tabItems.size })
    val scope = rememberCoroutineScope()
    val density = LocalDensity.current
    var mapTrain by rememberSaveable { mutableStateOf<Int?>(null) }
    var mapFocus by remember { mutableStateOf<org.maplibre.android.geometry.LatLng?>(null) }

    val request by MainTabs.request.collectAsStateWithLifecycle()
    LaunchedEffect(request) {
        val r = request ?: return@LaunchedEffect
        if (r.train != null) mapTrain = r.train
        r.focus?.let { (la, lo) -> mapFocus = org.maplibre.android.geometry.LatLng(la, lo) }
        // Espera que o pager esteja medido (ao voltar de uma página, o ecrã principal acabou de
        // ser recomposto e a animação podia ser cancelada, deixando-o no Início). Só depois consome.
        androidx.compose.runtime.snapshotFlow { pager.layoutInfo.visiblePagesInfo.isNotEmpty() }.first { it }
        pager.scrollToPage(r.tab)
        MainTabs.consume(r)
    }

    // Voltar atrás num separador que não é o Início leva ao Início.
    BackHandler(enabled = pager.currentPage != 0) {
        scope.launch { pager.animateScrollToPage(0) }
    }

    fun go(page: Int) {
        scope.launch { pager.animateScrollToPage(page.coerceIn(0, tabItems.lastIndex)) }
    }

    Scaffold(
        contentWindowInsets = WindowInsets(0, 0, 0, 0),
        bottomBar = {
            val threshold = with(density) { 48.dp.toPx() }
            var dragged by remember { mutableStateOf(0f) }
            Column(
                Modifier.pointerInput(Unit) {
                    detectHorizontalDragGestures(
                        onDragStart = { dragged = 0f },
                        onDragEnd = {
                            when {
                                dragged < -threshold -> go(pager.currentPage + 1)
                                dragged > threshold -> go(pager.currentPage - 1)
                            }
                            dragged = 0f
                        },
                        onDragCancel = { dragged = 0f },
                        onHorizontalDrag = { change, amount ->
                            change.consume()
                            dragged += amount
                        },
                    )
                }
            ) {
                HorizontalDivider(color = MaterialTheme.colorScheme.outlineVariant)
                NavigationBar(
                    containerColor = MaterialTheme.colorScheme.background,
                    tonalElevation = 0.dp,
                    windowInsets = WindowInsets.navigationBars,
                ) {
                    tabItems.forEachIndexed { i, tab ->
                        // targetPage: o indicador da barra acompanha o deslize.
                        val selected = pager.targetPage == i
                        NavigationBarItem(
                            modifier = Modifier.tutorialTarget("nav_$i"),
                            selected = selected,
                            onClick = { if (pager.currentPage == i) TabReselect.emit(i) else go(i) },
                            icon = { Icon(if (selected) tab.selectedIcon else tab.icon, contentDescription = null) },
                            label = { Text(tab.label) },
                            colors = NavigationBarItemDefaults.colors(
                                indicatorColor = MaterialTheme.colorScheme.primaryContainer,
                                selectedIconColor = MaterialTheme.colorScheme.onPrimaryContainer,
                                selectedTextColor = MaterialTheme.colorScheme.onSurface,
                            ),
                        )
                    }
                }
            }
        },
    ) { inner ->
        HorizontalPager(
            state = pager,
            modifier = Modifier.fillMaxSize().padding(bottom = inner.calculateBottomPadding()),
            // No mapa, o arrasto horizontal é para o mapa (troca-se de separador pela barra).
            userScrollEnabled = pager.currentPage != MAP_PAGE || abs(pager.currentPageOffsetFraction) > 0.01f,
            beyondViewportPageCount = tabItems.size - 1,
            key = { it },
        ) { page ->
            when (page) {
                Tabs.HOME -> HomeScreen(nav)
                Tabs.PUNCTUALITY -> pt.carril.app.ui.lists.PunctualityScreen(nav)
                Tabs.MAP -> LiveMapScreen(
                    nav,
                    initialTrain = mapTrain,
                    active = pager.currentPage == MAP_PAGE,
                    onTrainHandled = { mapTrain = null },
                    focus = mapFocus,
                )
                Tabs.TRIPS -> pt.carril.app.ui.journey.SavedJourneysScreen(nav, inTab = true)
                else -> MoreScreen(nav)
            }
        }
    }
}

/** Volta ao topo quando se toca no separador [tab] que já está aberto. */
@androidx.compose.runtime.Composable
fun rememberScrollToTopOn(tab: Int): androidx.compose.foundation.lazy.LazyListState {
    val state = androidx.compose.foundation.lazy.rememberLazyListState()
    androidx.compose.runtime.LaunchedEffect(state) {
        TabReselect.events.collect { if (it == tab) state.animateScrollToItem(0) }
    }
    return state
}
