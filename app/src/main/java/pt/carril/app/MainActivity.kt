package pt.carril.app

import android.content.Intent
import android.graphics.Color
import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.SystemBarStyle
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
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
        // Aberta por uma notificação ou um widget: vai direta ao ecrã pedido, sem animação.
        val fromLink = intent?.let { it.hasExtra(EXTRA_OPEN_TRAIN) || it.hasExtra(EXTRA_OPEN_STATION) || it.hasExtra(EXTRA_OPEN_MAP) || it.hasExtra(EXTRA_OPEN_ROUTE) } == true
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
                    // 0 = animação de abertura, 1 = apresentação (primeira vez), 2 = app
                    var phase by rememberSaveable { mutableIntStateOf(if (savedInstanceState == null && !fromLink) 0 else 2) }
                    val showIntro by pt.carril.app.ui.intro.IntroRequests.onboarding.collectAsStateWithLifecycle()
                    LaunchedEffect(showIntro) { if (showIntro) { pt.carril.app.ui.intro.IntroRequests.consume(); phase = 1 } }
                    Box(Modifier.fillMaxSize()) {
                        // A app monta-se logo: os pedidos do Início correm enquanto a animação passa.
                        CarrilNavHost()
                        pt.carril.app.ui.intro.TutorialOverlay()
                        if (phase == 1) pt.carril.app.ui.intro.Onboarding { tutorial ->
                            container.settings.setOnboardingDone(true)
                            phase = 2
                            if (tutorial) pt.carril.app.ui.intro.Tutorial.start()
                        }
                        if (phase == 0) pt.carril.app.ui.intro.OpeningVideo(settings.openingSound) {
                            phase = if (container.settings.current.onboardingDone) 2 else 1
                        }
                    }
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
        // Links partilhados (…/CarrilPT-Android/v/): viagem (?id=…) ou comboio (?t=521&d=2026-12-10).
        val link = intent.data?.takeIf { intent.action == Intent.ACTION_VIEW && it.host == "jojoferr666.github.io" && it.path.orEmpty().startsWith("/CarrilPT-Android/v") }
        val sharedId = link?.getQueryParameter("id")?.takeIf { Regex("^[A-Za-z0-9]{8,32}$").matches(it) }
        val sharedTrain = link?.getQueryParameter("t")?.takeIf { Regex("^[0-9]{1,6}$").matches(it) }?.toInt()
        val sharedDate = link?.getQueryParameter("d")?.takeIf { Regex("^[0-9]{4}-[0-9]{2}-[0-9]{2}$").matches(it) }
        val route = when {
            sharedId != null -> Routes.shared(sharedId)
            sharedTrain != null -> Routes.train(sharedTrain, sharedDate)
            // Só ecrãs de viagem guardada (as notificações do seguimento): outra app não pode abrir ecrãs arbitrários.
            intent.getStringExtra(EXTRA_OPEN_ROUTE)?.takeIf { isAllowedRoute(it) } != null -> intent.getStringExtra(EXTRA_OPEN_ROUTE)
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
        intent.removeExtra(EXTRA_OPEN_ROUTE)
        if (link != null) intent.data = null // não voltar a abrir ao rodar o ecrã
    }

    companion object {
        const val EXTRA_OPEN_TRAIN = "open_train"
        const val EXTRA_OPEN_STATION = "open_station"
        const val EXTRA_OPEN_MAP = "open_map"
        const val EXTRA_OPEN_TRAIN_ON_MAP = "open_train_on_map"
        /** Rota da app a abrir (ex.: a viagem seguida). */
        const val EXTRA_OPEN_ROUTE = "open_route"

        /** "journey?key=…" com uma chave de viagem (ver Journey.key): mais nada. */
        fun isAllowedRoute(route: String): Boolean {
            if (route == pt.carril.app.follow.MyTripService.ROUTE) return true
            if (route == Routes.ALERTS || route == Routes.NOTIFICATIONS) return true
            if (!route.startsWith("journey?key=") || route.length > 600) return false
            val key = android.net.Uri.decode(route.removePrefix("journey?key="))
            return Regex("""^[0-9]+@\d{4}-\d{2}-\d{2}:[0-9A-Za-z_:-]+-[0-9A-Za-z_:-]+(\|[0-9]+@\d{4}-\d{2}-\d{2}:[0-9A-Za-z_:-]+-[0-9A-Za-z_:-]+)*$""").matches(key)
        }
    }
}
