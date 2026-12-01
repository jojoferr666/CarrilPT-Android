package pt.carril.app

import android.app.Application
import org.maplibre.android.MapLibre
import pt.carril.app.follow.FollowService
import pt.carril.app.widget.WidgetWorker

class CarrilApp : Application() {
    lateinit var container: AppContainer
        private set

    override fun onCreate() {
        super.onCreate()
        pt.carril.app.util.CrashLog.install(this, "${BuildConfig.VERSION_NAME} (${BuildConfig.VERSION_CODE})")
        MapLibre.getInstance(this)
        container = AppContainer(this)
        FollowService.ensureChannels(this)
        // Atualiza widgets e regista o material circulante (histórico) a cada 15 min.
        WidgetWorker.schedule(this)
    }
}
