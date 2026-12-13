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

    suspend fun checkTrainStatusUnit(train: Int, date: LocalDate) { if (enabled) api.checkTrainStatusUnit(train, date) }

    suspend fun setUnits(train: Int, date: LocalDate, units: List<String>, models: List<String?>, dep: String? = null) {
        validateUnits(units, models)
        api.setUnits(token(), train, date, units, models, dep)
        synchronized(unitCache) { unitCache.remove(train to date) }
    }

    /** Oculta o registo do trainstatus deste comboio neste dia (só contribuidores). */
    suspend fun hideTrainStatus(train: Int, date: LocalDate) {
        api.hideTrainStatus(token(), train, date)
        synchronized(unitCache) { unitCache.remove(train to date) }
    }

    /** Unidades destes comboios hoje e ontem (comboios que partiram antes da meia-noite). */
    suspend fun unitsForTrains(trains: Collection<Int>): List<UnitContribution> =
        if (enabled) api.unitsForTrains(trains, pt.carril.app.util.TimeUtils.today().minusDays(1)) else emptyList()

    suspend fun unitSummary(days: Int? = null): List<pt.carril.app.data.remote.UnitSummary> =
        if (enabled) api.unitSummary(days) else emptyList()

    suspend fun deleteUnits(train: Int, date: LocalDate) {
        api.deleteUnits(token(), train, date)
        synchronized(unitCache) { unitCache.remove(train to date) }
    }

    suspend fun occurrences(train: Int? = null): List<CarrilOccurrence> =
        if (enabled) api.occurrences(train = train) else emptyList()

    suspend fun addOccurrence(text: String, train: Int?, station: String?, pinHours: Int = 0) {
        validateOccurrence(text)
        api.addOccurrence(token(), text, train, station, pinHours)
    }

    suspend fun unpinOccurrence(id: Long) = api.unpinOccurrence(token(), id)

    suspend fun deleteOccurrence(id: Long) = api.deleteOccurrence(token(), id)

    companion object {
        const val MAX_UNITS = 6
        const val MAX_UNIT_LEN = 12
        const val MAX_MODEL_LEN = 40
        const val MAX_OCCURRENCE_LEN = 280

        /** Os mesmos limites que a base de dados aplica (06_limpeza.sql). */
        fun validateUnits(units: List<String>, models: List<String?>) {
            require(units.isNotEmpty()) { "Indica pelo menos uma unidade." }
            require(units.size <= MAX_UNITS) { "No máximo $MAX_UNITS unidades." }
            require(units.all { it.trim().length in 1..MAX_UNIT_LEN }) { "Cada unidade tem no máximo $MAX_UNIT_LEN caracteres." }
            require(models.size <= MAX_UNITS && models.all { (it?.length ?: 0) <= MAX_MODEL_LEN }) { "O modelo tem no máximo $MAX_MODEL_LEN caracteres." }
        }

        fun validateOccurrence(text: String) {
            require(text.trim().length in 1..MAX_OCCURRENCE_LEN) { "A ocorrência tem de ter entre 1 e $MAX_OCCURRENCE_LEN caracteres." }
        }
    }
}
