package pt.carril.app.ui.navigation

import android.net.Uri
import androidx.compose.animation.EnterTransition
import androidx.compose.animation.ExitTransition
import androidx.compose.animation.core.tween
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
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
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.unit.dp
import androidx.navigation.NavDestination.Companion.hierarchy
import androidx.navigation.NavGraph.Companion.findStartDestination
import androidx.navigation.NavHostController
import androidx.navigation.NavType
import androidx.navigation.compose.NavHost
import androidx.navigation.compose.composable
import androidx.navigation.compose.currentBackStackEntryAsState
import androidx.navigation.compose.rememberNavController
import androidx.navigation.navArgument
import pt.carril.app.ui.home.HomeScreen
import pt.carril.app.ui.lists.ContributeScreen
import pt.carril.app.ui.lists.ContributionsScreen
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
import pt.carril.app.ui.station.StationsScreen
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

    fun topLevel(route: String, restore: Boolean = true) {
        nav.navigate(route) {
            popUpTo(nav.graph.findStartDestination().id) { saveState = true }
            launchSingleTop = true
            restoreState = restore
        }
    }
}

private data class Tab(val route: String, val target: String, val label: String, val icon: ImageVector, val selectedIcon: ImageVector)

private val tabs = listOf(
    Tab(Routes.HOME, Routes.HOME, "Início", Icons.Outlined.Home, Icons.Filled.Home),
    Tab(Routes.MAP, Routes.map(), "Mapa", Icons.Outlined.Map, Icons.Filled.Map),
    Tab(Routes.STATIONS, Routes.STATIONS, "Estações", Icons.Outlined.Place, Icons.Filled.Place),
    Tab(Routes.MORE, Routes.MORE, "Mais", Icons.Outlined.Menu, Icons.Filled.Menu),
)

@Composable
fun CarrilNavHost() {
    val navController = rememberNavController()
    val nav = remember(navController) { AppNav(navController) }
    val backStack by navController.currentBackStackEntryAsState()
    val destination = backStack?.destination
    val showBottomBar = destination?.route?.let { it in Routes.topLevel } == true

    Scaffold(
        contentWindowInsets = WindowInsets.navigationBars,
        bottomBar = {
            if (showBottomBar) Column {
                HorizontalDivider(color = MaterialTheme.colorScheme.outlineVariant)
                NavigationBar(containerColor = MaterialTheme.colorScheme.background, tonalElevation = 0.dp) {
                    tabs.forEach { tab ->
                        val selected = destination?.hierarchy?.any { it.route == tab.route } == true
                        NavigationBarItem(
                            selected = selected,
                            onClick = { nav.topLevel(tab.target) },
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
        NavHost(
            navController = navController,
            startDestination = Routes.HOME,
            modifier = Modifier
                .fillMaxSize()
                .padding(bottom = inner.calculateBottomPadding()),
            enterTransition = { fadeIn(tween(180)) },
            exitTransition = { fadeOut(tween(120)) },
            popEnterTransition = { fadeIn(tween(180)) },
            popExitTransition = { fadeOut(tween(120)) },
        ) {
            composable(Routes.HOME) { HomeScreen(nav) }
            composable(
                Routes.MAP,
                arguments = listOf(navArgument("train") { type = NavType.StringType; nullable = true; defaultValue = null }),
                enterTransition = { EnterTransition.None },
                exitTransition = { ExitTransition.None },
            ) { entry ->
                LiveMapScreen(nav, initialTrain = entry.arguments?.getString("train")?.toIntOrNull())
            }
            composable(Routes.STATIONS) { StationsScreen(nav) }
            composable(Routes.MORE) { MoreScreen(nav) }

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
            composable(Routes.CONTRIBUTIONS) { ContributionsScreen(nav) }
            composable(
                Routes.CONTRIBUTE,
                arguments = listOf(
                    navArgument("train") { type = NavType.StringType; nullable = true; defaultValue = null },
                    navArgument("date") { type = NavType.StringType; nullable = true; defaultValue = null },
                ),
            ) { entry ->
                ContributeScreen(
                    nav,
                    initialTrain = entry.arguments?.getString("train")?.toIntOrNull(),
                    initialDate = entry.arguments?.getString("date"),
                )
            }
            composable(Routes.SETTINGS) { SettingsScreen(nav) }
            composable(Routes.ABOUT) { AboutScreen(nav) }
            composable(Routes.PRIVACY) { PrivacyScreen(nav) }
            composable(Routes.CONTACT) { ContactScreen(nav) }
        }
    }
}
