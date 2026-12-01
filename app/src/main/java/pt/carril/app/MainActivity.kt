package pt.carril.app

import android.content.Intent
import android.graphics.Color
import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.SystemBarStyle
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.getValue
import androidx.core.splashscreen.SplashScreen.Companion.installSplashScreen
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import pt.carril.app.ui.LocalAppContainer
import pt.carril.app.ui.LocalDarkTheme
import pt.carril.app.ui.LocalSettings
import pt.carril.app.ui.navigation.CarrilNavHost
import pt.carril.app.ui.navigation.DeepLinks
import pt.carril.app.ui.navigation.Routes
import pt.carril.app.ui.theme.CarrilTheme
import pt.carril.app.ui.theme.isAppInDarkTheme

class MainActivity : ComponentActivity() {
    override fun onCreate(savedInstanceState: Bundle?) {
        installSplashScreen()
        super.onCreate(savedInstanceState)
        enableEdgeToEdge()
        val container = (application as CarrilApp).container
        if (savedInstanceState == null) handleIntent(intent)

        setContent {
            val settings by container.settings.settings.collectAsStateWithLifecycle()
            val dark = isAppInDarkTheme(settings.themeMode)

            // Ícones da barra de estado de acordo com o tema da app (não só do sistema).
            DisposableEffect(dark) {
                enableEdgeToEdge(
                    statusBarStyle = SystemBarStyle.auto(Color.TRANSPARENT, Color.TRANSPARENT) { dark },
                    navigationBarStyle = SystemBarStyle.auto(Color.TRANSPARENT, Color.TRANSPARENT) { dark },
                )
                onDispose {}
            }

            CarrilTheme(darkTheme = dark, accent = settings.accent) {
                CompositionLocalProvider(
                    LocalAppContainer provides container,
                    LocalSettings provides settings,
                    LocalDarkTheme provides dark,
                ) {
                    CarrilNavHost()
                }
            }
        }
    }

    override fun onNewIntent(intent: Intent) {
        super.onNewIntent(intent)
        handleIntent(intent)
    }

    /** Abre o ecrã pedido por uma notificação ou por um widget. */
    private fun handleIntent(intent: Intent?) {
        if (intent == null) return
        val train = intent.getIntExtra(EXTRA_OPEN_TRAIN, -1)
        val station = intent.getStringExtra(EXTRA_OPEN_STATION)
        val mapTrain = intent.getIntExtra(EXTRA_OPEN_TRAIN_ON_MAP, -1)
        val route = when {
            intent.getBooleanExtra(EXTRA_OPEN_MAP, false) -> Routes.map(mapTrain.takeIf { it > 0 })
            train > 0 -> Routes.train(train)
            station != null -> Routes.station(station)
            else -> null
        }
        if (route != null) DeepLinks.open(route)
        intent.removeExtra(EXTRA_OPEN_TRAIN)
        intent.removeExtra(EXTRA_OPEN_STATION)
        intent.removeExtra(EXTRA_OPEN_MAP)
        intent.removeExtra(EXTRA_OPEN_TRAIN_ON_MAP)
    }

    companion object {
        const val EXTRA_OPEN_TRAIN = "open_train"
        const val EXTRA_OPEN_STATION = "open_station"
        const val EXTRA_OPEN_MAP = "open_map"
        const val EXTRA_OPEN_TRAIN_ON_MAP = "open_train_on_map"
    }
}
