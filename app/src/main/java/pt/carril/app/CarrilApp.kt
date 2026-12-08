package pt.carril.app

import android.app.Application
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.launch
import org.maplibre.android.MapLibre
import pt.carril.app.follow.FollowService
import pt.carril.app.widget.WidgetWorker

class CarrilApp : Application() {
    lateinit var container: AppContainer
        private set

    override fun onCreate() {
        super.onCreate()
        MapLibre.getInstance(this)
        container = AppContainer(this)
        pt.carril.app.util.NetworkStatus.start(this)
        FollowService.ensureChannels(this)
        pt.carril.app.follow.MyTripService.ensureChannels(this)
        pt.carril.app.follow.TripReminders.ensureChannel(this)
        // Atualiza widgets e regista o material circulante (histórico) a cada 15 min.
        WidgetWorker.schedule(this)
        // Lembretes das viagens guardadas: remarcados sempre que a lista muda (A6).
        container.appScope.launch {
            container.local.awaitLoaded()
            container.local.data.map { it.savedJourneys }.distinctUntilChanged()
                .collect { pt.carril.app.follow.TripReminders.sync(this@CarrilApp, it) }
        }
    }
}
