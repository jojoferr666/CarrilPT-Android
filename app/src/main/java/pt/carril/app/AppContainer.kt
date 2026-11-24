package pt.carril.app

import android.content.Context
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import pt.carril.app.data.local.LocalStore
import pt.carril.app.data.local.SettingsStore
import pt.carril.app.data.remote.ComboiosLiveApi
import pt.carril.app.data.remote.InfraestruturasApi
import pt.carril.app.data.remote.TrainStatusWeb
import pt.carril.app.data.repo.LiveRepository
import pt.carril.app.data.repo.RailRepository

/** Injeção de dependências manual (suficiente para uma app deste tamanho). */
class AppContainer(context: Context) {
    val appScope = CoroutineScope(SupervisorJob() + Dispatchers.Default)

    val settings = SettingsStore(context)
    val local = LocalStore(context, appScope)

    private val liveApi = ComboiosLiveApi()
    private val ipApi = InfraestruturasApi()
    private val web = TrainStatusWeb()

    val live = LiveRepository(liveApi, local, settings, context.cacheDir, appScope)
    val rail = RailRepository(ipApi, liveApi, web, live)
}
