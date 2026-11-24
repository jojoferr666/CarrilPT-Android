package pt.carril.app

import android.app.Application
import org.maplibre.android.MapLibre

class CarrilApp : Application() {
    lateinit var container: AppContainer
        private set

    override fun onCreate() {
        super.onCreate()
        MapLibre.getInstance(this)
        container = AppContainer(this)
    }
}
