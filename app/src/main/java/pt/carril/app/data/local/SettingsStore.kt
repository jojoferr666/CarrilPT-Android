package pt.carril.app.data.local

import android.content.Context
import android.content.SharedPreferences
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow

enum class ThemeMode(val label: String) { SYSTEM("Automático"), LIGHT("Claro"), DARK("Escuro") }

/** Cor dos botões e destaques (a primeira é a de sempre). */
enum class AccentColor(val label: String) { TEAL("Verde-azulado"), BLUE("Azul"), VIOLET("Violeta"), ROSE("Rosa") }

/** Fonte das posições em tempo real. */
enum class RealtimeSource(val label: String, val description: String) {
    GTFS_RT("GTFS-RT + comboios.live", "Posições e atrasos do feed GTFS-RT da CP; ocupação, velocidade e Fertagus do comboios.live"),
    COMBOIOS_LIVE("Só comboios.live", "Como nas versões anteriores"),
}

/** O que a linha da rede ferroviária mostra no mapa. */
enum class InfraMode(val label: String) { LINES("Linhas"), SPEED("Velocidade máxima"), TRACKS("N.º de vias") }

/** Avisos novos da Infraestruturas de Portugal por notificação push. */
enum class IpAlertsMode(val label: String) { OFF("Não notificar"), RAIL("Só ferroviários"), ALL("Todos") }

data class Settings(
    val themeMode: ThemeMode = ThemeMode.SYSTEM,
    val accent: AccentColor = AccentColor.TEAL,
    val includeFertagus: Boolean = true,
    val refreshSeconds: Int = 10,
    /** Nome do contribuidor CarrilPT com sessão iniciada (null = sem sessão). */
    val contributorName: String? = null,
    val contributorEmail: String? = null,
    val showTrainLabels: Boolean = true,
    val showRailLines: Boolean = true,
    val smoothMarkers: Boolean = true,
    /** Janela do quadro de partidas/chegadas, em horas. */
    val boardHours: Int = 3,
    /** Minutos parado (fora de uma estação) até avisar. */
    val stationaryMinutes: Int = 3,
    /** Notificar a cada estação por onde o comboio seguido passa. */
    val notifyEachStation: Boolean = true,
    /** Atraso (min) a partir do qual se notifica uma subida do atraso. */
    val delayAlertMinutes: Int = 5,
    val realtimeSource: RealtimeSource = RealtimeSource.GTFS_RT,
    val infraMode: InfraMode = InfraMode.LINES,
    /** Som da animação de abertura. */
    val openingSound: Boolean = true,
    /** A apresentação inicial já foi vista (ou saltada). */
    val onboardingDone: Boolean = false,
    /** Percursos: tempo mínimo de transbordo e espera máxima (minutos). */
    val minTransferMin: Int = 5,
    val maxWaitMin: Int = 120,
    /** Ao seguir uma viagem: avisos de transbordo em risco, antes de cada partida e à chegada ao transbordo. */
    val tripAlertRisk: Boolean = true,
    val tripAlertDeparture: Boolean = true,
    val tripAlertTransfer: Boolean = true,
    /** "A minha viagem": aviso "Chegas a X em N min". */
    val myTripApproachMin: Int = 10,
    /** "A minha viagem": alarme forte (som e vibração até "Acordei") N min antes do destino/transbordo. */
    val myTripAlarmOn: Boolean = false,
    /** Sons da CarrilPT (anúncio da CP e apito) ou os sons do telemóvel. */
    val appSounds: Boolean = true,
    val myTripAlarmMin: Int = 5,
    /** Avisos da IP: notificações push e se ficam no sininho. */
    val ipAlertsMode: IpAlertsMode = IpAlertsMode.RAIL,
    val ipAlertsInBell: Boolean = true,
    /** Viagens guardadas: lembrete na véspera (a esta hora) e N horas antes (0 = desligado). */
    val reminderDayBefore: Boolean = true,
    val reminderDayBeforeHour: Int = 20,
    val reminderHoursBefore: Int = 3,
) {
    val isContributor: Boolean get() = contributorName != null
}

/**
 * Definições guardadas em SharedPreferences.
 * (Substitui o DataStore, cuja biblioteca nativa não está alinhada a 16 KB.)
 */
class SettingsStore(context: Context) {
    private val prefs: SharedPreferences = context.getSharedPreferences("settings", Context.MODE_PRIVATE)
    /**
     * Sessão do contribuidor num ficheiro à parte: fica fora das cópias de segurança
     * (res/xml/backup_rules.xml e data_extraction_rules.xml) e os tokens vão cifrados ([SecretBox]).
     */
    private val sessionPrefs: SharedPreferences = context.getSharedPreferences(SESSION_FILE, Context.MODE_PRIVATE)

    init { migrateSession() }

    private val _settings = MutableStateFlow(read())
    val settings: StateFlow<Settings> = _settings.asStateFlow()

    val current: Settings get() = _settings.value

    private fun read(): Settings = Settings(
        themeMode = prefs.getString(K_THEME, null)?.let { runCatching { ThemeMode.valueOf(it) }.getOrNull() } ?: ThemeMode.SYSTEM,
        accent = prefs.getString(K_ACCENT, null)?.let { runCatching { AccentColor.valueOf(it) }.getOrNull() } ?: AccentColor.TEAL,
        includeFertagus = prefs.getBoolean(K_FERTAGUS, true),
        refreshSeconds = prefs.getInt(K_REFRESH, 10).coerceIn(5, 60),
        contributorName = sessionPrefs.getString(K_NAME, null)?.takeIf { sessionPrefs.getString(K_TOKEN_REFRESH, null) != null },
        contributorEmail = sessionPrefs.getString(K_EMAIL, null),
        showTrainLabels = prefs.getBoolean(K_LABELS, true),
        showRailLines = prefs.getBoolean(K_RAIL, true),
        smoothMarkers = prefs.getBoolean(K_SMOOTH, true),
        boardHours = prefs.getInt(K_BOARD_HOURS, 3).coerceIn(1, 12),
        stationaryMinutes = prefs.getInt(K_STATIONARY, 3).coerceIn(1, 30),
        notifyEachStation = prefs.getBoolean(K_EACH_STATION, true),
        delayAlertMinutes = prefs.getInt(K_DELAY_ALERT, 5).coerceIn(1, 60),
        realtimeSource = prefs.getString(K_RT_SOURCE, null)?.let { runCatching { RealtimeSource.valueOf(it) }.getOrNull() } ?: RealtimeSource.GTFS_RT,
        infraMode = prefs.getString(K_INFRA, null)?.let { runCatching { InfraMode.valueOf(it) }.getOrNull() } ?: InfraMode.LINES,
        openingSound = prefs.getBoolean(K_OPENING_SOUND, true),
        onboardingDone = prefs.getBoolean(K_ONBOARDING, false),
        minTransferMin = prefs.getInt(K_MIN_TRANSFER, 5).coerceIn(1, 30),
        maxWaitMin = prefs.getInt(K_MAX_WAIT, 120).coerceIn(30, 240),
        tripAlertRisk = prefs.getBoolean(K_TRIP_RISK, true),
        tripAlertDeparture = prefs.getBoolean(K_TRIP_DEP, true),
        tripAlertTransfer = prefs.getBoolean(K_TRIP_TRANSFER, true),
        myTripApproachMin = prefs.getInt(K_MYTRIP_APPROACH, 10).coerceIn(2, 30),
        myTripAlarmOn = prefs.getBoolean(K_MYTRIP_ALARM, false),
        appSounds = prefs.getBoolean(K_APP_SOUNDS, true),
        myTripAlarmMin = prefs.getInt(K_MYTRIP_ALARM_MIN, 5).coerceIn(1, 30),
        ipAlertsMode = prefs.getString(K_IP_ALERTS, null)?.let { runCatching { IpAlertsMode.valueOf(it) }.getOrNull() } ?: IpAlertsMode.RAIL,
        ipAlertsInBell = prefs.getBoolean(K_IP_BELL, true),
        reminderDayBefore = prefs.getBoolean(K_REM_EVE, true),
        reminderDayBeforeHour = prefs.getInt(K_REM_EVE_HOUR, 20).coerceIn(17, 23),
        reminderHoursBefore = prefs.getInt(K_REM_HOURS, 3).coerceIn(0, 12),
    )

    private fun edit(block: SharedPreferences.Editor.() -> Unit) {
        prefs.edit().apply(block).apply()
        _settings.value = read()
    }

    fun setTheme(mode: ThemeMode) = edit { putString(K_THEME, mode.name) }
    fun setAccent(accent: AccentColor) = edit { putString(K_ACCENT, accent.name) }
    fun setIncludeFertagus(v: Boolean) = edit { putBoolean(K_FERTAGUS, v) }
    fun setRefreshSeconds(v: Int) = edit { putInt(K_REFRESH, v.coerceIn(5, 60)) }
    fun setShowTrainLabels(v: Boolean) = edit { putBoolean(K_LABELS, v) }
    fun setShowRailLines(v: Boolean) = edit { putBoolean(K_RAIL, v) }
    fun setSmoothMarkers(v: Boolean) = edit { putBoolean(K_SMOOTH, v) }
    fun setBoardHours(v: Int) = edit { putInt(K_BOARD_HOURS, v.coerceIn(1, 12)) }
    fun setStationaryMinutes(v: Int) = edit { putInt(K_STATIONARY, v.coerceIn(1, 30)) }
    fun setNotifyEachStation(v: Boolean) = edit { putBoolean(K_EACH_STATION, v) }
    fun setDelayAlertMinutes(v: Int) = edit { putInt(K_DELAY_ALERT, v.coerceIn(1, 60)) }
    fun setRealtimeSource(v: RealtimeSource) = edit { putString(K_RT_SOURCE, v.name) }
    fun setInfraMode(v: InfraMode) = edit { putString(K_INFRA, v.name) }
    fun setOpeningSound(v: Boolean) = edit { putBoolean(K_OPENING_SOUND, v) }
    fun setOnboardingDone(v: Boolean) = edit { putBoolean(K_ONBOARDING, v) }
    fun setMinTransfer(v: Int) = edit { putInt(K_MIN_TRANSFER, v.coerceIn(1, 30)) }
    fun setMaxWait(v: Int) = edit { putInt(K_MAX_WAIT, v.coerceIn(30, 240)) }
    fun setTripAlertRisk(v: Boolean) = edit { putBoolean(K_TRIP_RISK, v) }
    fun setTripAlertDeparture(v: Boolean) = edit { putBoolean(K_TRIP_DEP, v) }
    fun setTripAlertTransfer(v: Boolean) = edit { putBoolean(K_TRIP_TRANSFER, v) }
    fun setMyTripApproach(min: Int) = edit { putInt(K_MYTRIP_APPROACH, min.coerceIn(2, 30)) }
    fun setMyTripAlarm(on: Boolean) = edit { putBoolean(K_MYTRIP_ALARM, on) }
    fun setAppSounds(on: Boolean) = edit { putBoolean(K_APP_SOUNDS, on) }
    fun setMyTripAlarmMin(min: Int) = edit { putInt(K_MYTRIP_ALARM_MIN, min.coerceIn(1, 30)) }
    fun setIpAlertsMode(mode: IpAlertsMode) = edit { putString(K_IP_ALERTS, mode.name) }
    fun setIpAlertsInBell(on: Boolean) = edit { putBoolean(K_IP_BELL, on) }
    fun setReminderDayBefore(on: Boolean) = edit { putBoolean(K_REM_EVE, on) }
    fun setReminderDayBeforeHour(hour: Int) = edit { putInt(K_REM_EVE_HOUR, hour.coerceIn(17, 23)) }
    fun setReminderHoursBefore(hours: Int) = edit { putInt(K_REM_HOURS, hours.coerceIn(0, 12)) }

    /** Sessão do contribuidor CarrilPT (tokens do Supabase Auth, só neste dispositivo, cifrados). */
    fun session(): pt.carril.app.data.remote.ContribSession? {
        val access = sessionPrefs.getString(K_ACCESS, null)?.let(SecretBox::decrypt) ?: return null
        val refresh = sessionPrefs.getString(K_TOKEN_REFRESH, null)?.let(SecretBox::decrypt) ?: return null
        return pt.carril.app.data.remote.ContribSession(access, refresh, sessionPrefs.getLong(K_EXPIRES, 0), sessionPrefs.getString(K_EMAIL, null))
    }

    fun setSession(session: pt.carril.app.data.remote.ContribSession?, name: String? = current.contributorName) {
        sessionPrefs.edit().apply {
            if (session == null) {
                remove(K_ACCESS); remove(K_TOKEN_REFRESH); remove(K_EXPIRES); remove(K_NAME)
            } else {
                putString(K_ACCESS, SecretBox.encrypt(session.accessToken))
                putString(K_TOKEN_REFRESH, SecretBox.encrypt(session.refreshToken))
                putLong(K_EXPIRES, session.expiresAt)
                session.email?.let { putString(K_EMAIL, it) }
                if (name.isNullOrBlank()) remove(K_NAME) else putString(K_NAME, name.trim())
            }
        }.commit()
        _settings.value = read()
    }

    /** Versões ≤ 1.9 guardavam a sessão em claro nas definições: passa-a para o ficheiro cifrado. */
    private fun migrateSession() {
        if (!prefs.contains(K_TOKEN_REFRESH) && !prefs.contains(K_ACCESS) && !prefs.contains(K_NAME) && !prefs.contains(K_EMAIL) && !prefs.contains(K_CODE)) return
        val access = prefs.getString(K_ACCESS, null)
        val refresh = prefs.getString(K_TOKEN_REFRESH, null)
        val name = prefs.getString(K_NAME, null)
        val email = prefs.getString(K_EMAIL, null)
        val expires = prefs.getLong(K_EXPIRES, 0)
        runCatching {
            sessionPrefs.edit().apply {
                email?.let { putString(K_EMAIL, it) }
                if (access != null && refresh != null) {
                    putString(K_ACCESS, SecretBox.encrypt(access))
                    putString(K_TOKEN_REFRESH, SecretBox.encrypt(refresh))
                    putLong(K_EXPIRES, expires)
                    name?.let { putString(K_NAME, it) }
                }
            }.commit()
        }
        prefs.edit().remove(K_ACCESS).remove(K_TOKEN_REFRESH).remove(K_EXPIRES).remove(K_NAME).remove(K_EMAIL).remove(K_CODE).commit()
    }

    private companion object {
        /** Também em res/xml/backup_rules.xml e data_extraction_rules.xml. */
        const val SESSION_FILE = "contrib_session"
        const val K_THEME = "theme"
        const val K_IP_ALERTS = "ip_alerts_mode"
        const val K_IP_BELL = "ip_alerts_bell"
        const val K_REM_EVE = "reminder_eve"
        const val K_REM_EVE_HOUR = "reminder_eve_hour"
        const val K_REM_HOURS = "reminder_hours"
        const val K_ACCENT = "accent"
        const val K_FERTAGUS = "fertagus"
        const val K_REFRESH = "refresh"
        const val K_CODE = "contributor_code"
        const val K_NAME = "contributor_name"
        const val K_ACCESS = "contrib_access"
        const val K_TOKEN_REFRESH = "contrib_refresh"
        const val K_EXPIRES = "contrib_expires"
        const val K_EMAIL = "contrib_email"
        const val K_LABELS = "labels"
        const val K_RAIL = "rail_lines"
        const val K_SMOOTH = "smooth_markers"
        const val K_BOARD_HOURS = "board_hours"
        const val K_STATIONARY = "stationary_minutes"
        const val K_EACH_STATION = "notify_each_station"
        const val K_DELAY_ALERT = "delay_alert_minutes"
        const val K_RT_SOURCE = "realtime_source"
        const val K_INFRA = "infra_mode"
        const val K_OPENING_SOUND = "opening_sound"
        const val K_ONBOARDING = "onboarding_done"
        const val K_MIN_TRANSFER = "min_transfer_min"
        const val K_MAX_WAIT = "max_wait_min"
        const val K_TRIP_RISK = "trip_alert_risk"
        const val K_TRIP_DEP = "trip_alert_departure"
        const val K_TRIP_TRANSFER = "trip_alert_transfer"
        const val K_MYTRIP_APPROACH = "mytrip_approach_min"
        const val K_MYTRIP_ALARM = "mytrip_alarm"
        const val K_APP_SOUNDS = "app_sounds"
        const val K_MYTRIP_ALARM_MIN = "mytrip_alarm_min"
    }
}
