package pt.carril.app.ui.navigation

import android.net.Uri
import androidx.compose.animation.EnterTransition
import androidx.compose.animation.ExitTransition
import androidx.compose.animation.core.tween
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.core.FastOutSlowInEasing
import androidx.compose.animation.slideInHorizontally
import androidx.compose.animation.slideOutHorizontally
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.navigationBars
import androidx.compose.foundation.layout.padding
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Home
import androidx.compose.material.icons.filled.Map
import androidx.compose.material.icons.filled.Menu
import androidx.compose.material.icons.filled.Place
import androidx.compose.material.icons.outlined.Home
import androidx.compose.material.icons.outlined.Map
import androidx.compose.material.icons.outlined.Menu
import androidx.compose.material.icons.outlined.Place
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.NavigationBar
import androidx.compose.material3.NavigationBarItem
import androidx.compose.material3.NavigationBarItemDefaults
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.unit.dp
import androidx.navigation.NavHostController
import androidx.navigation.NavType
import androidx.navigation.compose.NavHost
import androidx.navigation.compose.composable
import androidx.navigation.compose.currentBackStackEntryAsState
import androidx.navigation.compose.rememberNavController
import androidx.navigation.navArgument
import pt.carril.app.ui.alerts.AlertsScreen
import pt.carril.app.ui.home.HomeScreen
import pt.carril.app.ui.lists.OccurrencesScreen
import pt.carril.app.ui.lists.RollingStockScreen
import pt.carril.app.ui.lists.TrainsListScreen
import pt.carril.app.ui.lists.UnitScreen
import pt.carril.app.ui.map.LiveMapScreen
import pt.carril.app.ui.more.AboutScreen
import pt.carril.app.ui.more.ContactScreen
import pt.carril.app.ui.more.MoreScreen
import pt.carril.app.ui.more.PrivacyScreen
import pt.carril.app.ui.more.SettingsScreen
import pt.carril.app.ui.station.StationBoardScreen
import pt.carril.app.ui.train.TrainDetailScreen

/** Ações de navegação partilhadas pelos ecrãs. */
class AppNav(private val nav: NavHostController) {
    fun back() { nav.popBackStack() }
    fun go(route: String) = nav.navigate(route) { launchSingleTop = true }
    fun train(number: Int, date: String? = null) = go(Routes.train(number, date))
    fun station(code: String) = go(Routes.station(code))
    fun unit(unit: String) = go(Routes.unit(unit))
    fun trains(mode: TrainListMode) = go(Routes.trains(mode))
    fun trackOnMap(number: Int) = topLevel(Routes.map(number), restore = false)

    /** Abre o separador Mapa centrado num ponto. */
    fun showOnMap(lat: Double, lon: Double) {
        val current = nav.currentDestination?.route
        if (current != null && current != Routes.MAIN) nav.popBackStack(Routes.MAIN, inclusive = false)
        MainTabs.select(Tabs.MAP, null, lat to lon)
    }

    /** Mostra um separador (Início, Pontualidade, Mapa, Viagens, Mais) no ecrã principal deslizável. */
    @Suppress("UNUSED_PARAMETER")
    fun topLevel(route: String, restore: Boolean = true) {
        val tab = when {
            route.startsWith("map") -> Tabs.MAP
            route == Routes.MORE -> Tabs.MORE
            else -> Tabs.HOME
        }
        val train = Regex("""train=(\d+)""").find(route)?.groupValues?.get(1)?.toIntOrNull()
        val current = nav.currentDestination?.route
        if (current != null && current != Routes.MAIN) nav.popBackStack(Routes.MAIN, inclusive = false)
        MainTabs.select(tab, train)
    }
}

@Composable
fun CarrilNavHost() {
    val navController = rememberNavController()
    val nav = remember(navController) { AppNav(navController) }
    val backStack by navController.currentBackStackEntryAsState()
    val destination = backStack?.destination
    val isMain = destination?.route == Routes.MAIN

    val pending by DeepLinks.pending.collectAsState()
    LaunchedEffect(pending) {
        val route = pending ?: return@LaunchedEffect
        DeepLinks.consume()
        if (route.startsWith("map")) nav.topLevel(route, restore = false) else nav.go(route)
    }

    Scaffold(contentWindowInsets = WindowInsets.navigationBars) { inner ->
        NavHost(
            navController = navController,
            startDestination = Routes.MAIN,
            modifier = Modifier
                .fillMaxSize()
                .padding(bottom = if (isMain) 0.dp else inner.calculateBottomPadding()),
            // Sem animação entre páginas: o mapa (vista nativa) não pode ficar visível por baixo.
            enterTransition = { EnterTransition.None },
            exitTransition = { ExitTransition.None },
            popEnterTransition = { EnterTransition.None },
            popExitTransition = { ExitTransition.None },
        ) {
            // Início, Estações, Mapa, Viagens e Mais: um só ecrã com deslize lateral.
            composable(Routes.MAIN) { MainPagerScreen(nav) }

            composable(
                Routes.TRAIN,
                arguments = listOf(
                    navArgument("number") { type = NavType.IntType },
                    navArgument("date") { type = NavType.StringType; nullable = true; defaultValue = null },
                ),
            ) { entry ->
                TrainDetailScreen(
                    nav = nav,
                    number = entry.arguments?.getInt("number") ?: 0,
                    initialDate = entry.arguments?.getString("date"),
                )
            }
            composable(Routes.STATION, arguments = listOf(navArgument("code") { type = NavType.StringType })) { entry ->
                StationBoardScreen(nav, code = Uri.decode(entry.arguments?.getString("code").orEmpty()))
            }
            composable(Routes.TRAINS, arguments = listOf(navArgument("mode") { type = NavType.StringType })) { entry ->
                val mode = runCatching { TrainListMode.valueOf(entry.arguments?.getString("mode").orEmpty()) }.getOrDefault(TrainListMode.ALL)
                TrainsListScreen(nav, mode)
            }
            composable(Routes.OCCURRENCES) { OccurrencesScreen(nav) }
            composable(Routes.ROLLING_STOCK) { RollingStockScreen(nav) }
            composable(Routes.UNIT, arguments = listOf(navArgument("unit") { type = NavType.StringType })) { entry ->
                UnitScreen(nav, unit = Uri.decode(entry.arguments?.getString("unit").orEmpty()))
            }
            composable(Routes.SHARED, arguments = listOf(navArgument("id") { type = NavType.StringType })) { entry ->
                pt.carril.app.ui.mytrip.SharedTripScreen(nav, id = entry.arguments?.getString("id").orEmpty())
            }
            composable(
                Routes.JOURNEYS,
                arguments = listOf(
                    navArgument("from") { type = NavType.StringType; defaultValue = "" },
                    navArgument("to") { type = NavType.StringType; defaultValue = "" },
                    navArgument("date") { type = NavType.StringType; defaultValue = "" },
                    navArgument("time") { type = NavType.IntType; defaultValue = -1 },
                ),
            ) { entry ->
                val a = entry.arguments
                pt.carril.app.ui.journey.JourneyResultsScreen(
                    nav,
                    from = Uri.decode(a?.getString("from").orEmpty()),
                    to = Uri.decode(a?.getString("to").orEmpty()),
                    date = a?.getString("date").orEmpty(),
                    timeMin = a?.getInt("time")?.takeIf { it >= 0 },
                )
            }
            composable(Routes.JOURNEY, arguments = listOf(navArgument("key") { type = NavType.StringType; defaultValue = "" })) { entry ->
                pt.carril.app.ui.journey.JourneyDetailScreen(nav, key = Uri.decode(entry.arguments?.getString("key").orEmpty()))
            }
            composable(Routes.SAVED_JOURNEYS) { pt.carril.app.ui.journey.SavedJourneysScreen(nav, inTab = false) }
            composable(Routes.JOURNEY_SETTINGS) { pt.carril.app.ui.more.JourneySettingsScreen(nav) }
            composable(Routes.FAVORITES) { pt.carril.app.ui.lists.FavoritesScreen(nav) }
            composable(Routes.SETTINGS) { SettingsScreen(nav) }
            composable(Routes.ABOUT) { AboutScreen(nav) }
            composable(Routes.PRIVACY) { PrivacyScreen(nav) }
            composable(Routes.TERMS) { pt.carril.app.ui.more.TermsScreen(nav) }
            composable(Routes.MYTRIP) { pt.carril.app.ui.mytrip.MyTripScreen(nav) }
            composable(Routes.TRIP_STATS) { pt.carril.app.ui.mytrip.TripStatsScreen(nav) }
            composable(Routes.CONTACT) { ContactScreen(nav) }
            composable(Routes.ALERTS) { AlertsScreen(nav) }
            composable(Routes.NOTIFICATIONS) { pt.carril.app.ui.notifications.NotificationsScreen(nav) }
            composable(Routes.RELIABILITY) { pt.carril.app.ui.lists.ReliabilityScreen(nav) }
            composable(Routes.RELIABILITY_ROUTES) { pt.carril.app.ui.lists.RouteReliabilityScreen(nav) }
            composable(
                Routes.RELIABILITY_ROUTE,
                arguments = listOf(
                    navArgument("a") { type = NavType.StringType; defaultValue = "" },
                    navArgument("b") { type = NavType.StringType; defaultValue = "" },
                    navArgument("name") { type = NavType.StringType; defaultValue = "" },
                ),
            ) { entry ->
                val args = entry.arguments
                pt.carril.app.ui.lists.RouteTrainsScreen(
                    nav,
                    a = args?.getString("a").orEmpty(),
                    b = args?.getString("b").orEmpty(),
                    name = args?.getString("name").orEmpty(),
                )
            }
        }
    }
}
