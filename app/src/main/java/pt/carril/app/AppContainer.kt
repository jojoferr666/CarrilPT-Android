package pt.carril.app

import android.content.Context
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import pt.carril.app.data.local.LocalStore
import pt.carril.app.data.local.SettingsStore
import pt.carril.app.data.remote.AlertsApi
import pt.carril.app.data.remote.ComboiosLiveApi
import pt.carril.app.data.remote.InfraestruturasApi
import pt.carril.app.data.remote.TrainStatusWeb
import pt.carril.app.data.rail.RailNetwork
import pt.carril.app.data.repo.LiveRepository
import pt.carril.app.data.repo.RailRepository
import pt.carril.app.data.repo.TimetableRepository
import pt.carril.app.data.remote.SupabaseApi

/** Injeção de dependências manual (suficiente para uma app deste tamanho). */
class AppContainer(val context: Context) {
    val appScope = CoroutineScope(SupervisorJob() + Dispatchers.Default)

    val settings = SettingsStore(context)
    val local = LocalStore(context, appScope)

    private val liveApi = ComboiosLiveApi()
    val supabase = SupabaseApi(BuildConfig.SUPABASE_URL, BuildConfig.SUPABASE_ANON_KEY)
    val timetable = TimetableRepository(supabase)
    val contrib = pt.carril.app.data.repo.ContribRepository(
        pt.carril.app.data.remote.ContribApi(BuildConfig.SUPABASE_URL, BuildConfig.SUPABASE_ANON_KEY),
        settings,
    )
    private val ipApi = InfraestruturasApi()
    private val web = TrainStatusWeb()

    /** Arquiva as ocorrências e contribuições recentes do trainstatus (só com sessão de contribuidor). */
    suspend fun archiveTrainStatus() = contrib.archiveTrainStatus(web)

    val live = LiveRepository(liveApi, timetable, local, settings, context.cacheDir, appScope)
    val rail = RailRepository(ipApi, liveApi, web, AlertsApi(), live, timetable)
    val railNetwork = RailNetwork(context.filesDir, appScope)
}
