package pt.carril.app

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
import pt.carril.app.data.local.Settings
import pt.carril.app.ui.LocalAppContainer
import pt.carril.app.ui.LocalDarkTheme
import pt.carril.app.ui.LocalSettings
import pt.carril.app.ui.navigation.CarrilNavHost
import pt.carril.app.ui.theme.CarrilTheme
import pt.carril.app.ui.theme.isAppInDarkTheme

class MainActivity : ComponentActivity() {
    override fun onCreate(savedInstanceState: Bundle?) {
        installSplashScreen()
        super.onCreate(savedInstanceState)
        enableEdgeToEdge()
        val container = (application as CarrilApp).container

        setContent {
            val settings by container.settings.settings.collectAsStateWithLifecycle(initialValue = Settings())
            val dark = isAppInDarkTheme(settings.themeMode)

            // Ícones da barra de estado de acordo com o tema da app (não só do sistema).
            DisposableEffect(dark) {
                enableEdgeToEdge(
                    statusBarStyle = SystemBarStyle.auto(Color.TRANSPARENT, Color.TRANSPARENT) { dark },
                    navigationBarStyle = SystemBarStyle.auto(Color.TRANSPARENT, Color.TRANSPARENT) { dark },
                )
                onDispose {}
            }

            CarrilTheme(darkTheme = dark) {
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
}
