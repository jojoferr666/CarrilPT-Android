package pt.carril.app.data.repo

import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import pt.carril.app.data.local.SettingsStore
import pt.carril.app.data.remote.AuthException
import pt.carril.app.data.remote.CarrilOccurrence
import pt.carril.app.data.remote.ContribApi
import pt.carril.app.data.remote.HttpException
import pt.carril.app.data.remote.UnitContribution
import java.time.LocalDate

/**
 * Contribuições da CarrilPT: unidades por serviço/dia e ocorrências.
 * Toda a gente lê; só a conta de contribuidor (Supabase Auth) escreve.
 */
class ContribRepository(private val api: ContribApi, private val settings: SettingsStore) {
    val enabled: Boolean get() = api.enabled

    private val mutex = Mutex()
    private val unitCache = HashMap<Pair<Int, LocalDate>, Pair<Long, UnitContribution?>>()

    /** Inicia sessão e confirma que a conta está registada como contribuidor. Devolve o nome. */
    suspend fun login(email: String, password: String): String {
        check(enabled) { "Supabase não configurado" }
        val s = api.signIn(email, password)
        val name = runCatching { api.contributorName(s.accessToken) }.getOrNull()
        if (name == null) {
            api.signOut(s.accessToken)
            throw AuthException("Esta conta não está registada como contribuidor da CarrilPT.")
        }
        settings.setSession(s, name)
        return name
    }

    suspend fun logout() {
        settings.session()?.let { api.signOut(it.accessToken) }
        settings.setSession(null)
    }

    /** Token válido (renova-o se estiver a expirar). */
    private suspend fun token(): String = mutex.withLock {
        val s = settings.session() ?: throw AuthException("Inicia sessão como contribuidor.")
        if (s.expiresAt - System.currentTimeMillis() > 60_000) return s.accessToken
        val fresh = try {
            api.refresh(s.refreshToken)
        } catch (e: HttpException) {
            if (e.code in 400..499) { settings.setSession(null); throw AuthException("A sessão terminou. Inicia sessão outra vez.") }
            throw e
        }
        settings.setSession(fresh)
        fresh.accessToken
    }

    suspend fun units(train: Int, date: LocalDate, force: Boolean = false): UnitContribution? {
        if (!enabled) return null
        val key = train to date
        if (!force) synchronized(unitCache) {
            unitCache[key]?.let { (t, v) -> if (System.currentTimeMillis() - t < 2 * 60_000) return v }
        }
        val v = api.units(train, date)
        synchronized(unitCache) { unitCache[key] = System.currentTimeMillis() to v }
        return v
    }

    suspend fun unitsOn(date: LocalDate): List<UnitContribution> = if (enabled) api.unitsOn(date) else emptyList()

    suspend fun unitHistory(unit: String): List<UnitContribution> = if (enabled) api.unitHistory(unit) else emptyList()

    suspend fun trainUnitHistory(train: Int): List<UnitContribution> = if (enabled) api.trainUnitHistory(train) else emptyList()

    /** Só a app do contribuidor arquiva o trainstatus no Supabase (é a única que pode escrever). */
    suspend fun archiveTrainStatus(web: pt.carril.app.data.remote.TrainStatusWeb) {
        if (!enabled || !settings.current.isContributor) return
        val (occ, units) = web.recentActivity()
        if (occ.isNotEmpty() || units.isNotEmpty()) api.archiveTrainStatus(token(), occ, units)
    }

    suspend fun setUnits(train: Int, date: LocalDate, units: List<String>, model: String?, dep: String? = null) {
        api.setUnits(token(), train, date, units, model, dep)
        synchronized(unitCache) { unitCache.remove(train to date) }
    }

    suspend fun deleteUnits(train: Int, date: LocalDate) {
        api.deleteUnits(token(), train, date)
        synchronized(unitCache) { unitCache.remove(train to date) }
    }

    suspend fun occurrences(train: Int? = null): List<CarrilOccurrence> =
        if (enabled) api.occurrences(train = train) else emptyList()

    suspend fun addOccurrence(text: String, train: Int?, station: String?) = api.addOccurrence(token(), text, train, station)

    suspend fun deleteOccurrence(id: Long) = api.deleteOccurrence(token(), id)
}
