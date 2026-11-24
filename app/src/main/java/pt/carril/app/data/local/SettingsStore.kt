package pt.carril.app.data.local

import android.content.Context
import androidx.datastore.preferences.core.Preferences
import androidx.datastore.preferences.core.booleanPreferencesKey
import androidx.datastore.preferences.core.edit
import androidx.datastore.preferences.core.intPreferencesKey
import androidx.datastore.preferences.core.stringPreferencesKey
import androidx.datastore.preferences.preferencesDataStore
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.map

enum class ThemeMode(val label: String) { SYSTEM("Automático"), LIGHT("Claro"), DARK("Escuro") }

data class Settings(
    val themeMode: ThemeMode = ThemeMode.SYSTEM,
    val includeFertagus: Boolean = true,
    val refreshSeconds: Int = 10,
    val contributorCode: String? = null,
    val contributorName: String? = null,
    val showTrainLabels: Boolean = true,
) {
    val isContributor: Boolean get() = contributorCode?.length == 10
}

private val Context.dataStore by preferencesDataStore(name = "settings")

class SettingsStore(private val context: Context) {
    private object Keys {
        val theme = stringPreferencesKey("theme")
        val fertagus = booleanPreferencesKey("fertagus")
        val refresh = intPreferencesKey("refresh")
        val code = stringPreferencesKey("contributor_code")
        val name = stringPreferencesKey("contributor_name")
        val labels = booleanPreferencesKey("labels")
    }

    val settings: Flow<Settings> = context.dataStore.data.map { p: Preferences ->
        Settings(
            themeMode = p[Keys.theme]?.let { runCatching { ThemeMode.valueOf(it) }.getOrNull() } ?: ThemeMode.SYSTEM,
            includeFertagus = p[Keys.fertagus] ?: true,
            refreshSeconds = (p[Keys.refresh] ?: 10).coerceIn(5, 60),
            contributorCode = p[Keys.code],
            contributorName = p[Keys.name],
            showTrainLabels = p[Keys.labels] ?: true,
        )
    }

    suspend fun setTheme(mode: ThemeMode) = context.dataStore.edit { it[Keys.theme] = mode.name }
    suspend fun setIncludeFertagus(v: Boolean) = context.dataStore.edit { it[Keys.fertagus] = v }
    suspend fun setRefreshSeconds(v: Int) = context.dataStore.edit { it[Keys.refresh] = v.coerceIn(5, 60) }
    suspend fun setShowTrainLabels(v: Boolean) = context.dataStore.edit { it[Keys.labels] = v }

    suspend fun setContributor(code: String?, name: String?) = context.dataStore.edit {
        if (code.isNullOrBlank()) it.remove(Keys.code) else it[Keys.code] = code.trim()
        if (name.isNullOrBlank()) it.remove(Keys.name) else it[Keys.name] = name.trim()
    }
}
