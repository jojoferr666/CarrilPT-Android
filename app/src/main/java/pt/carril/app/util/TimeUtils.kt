package pt.carril.app.util

import java.time.Duration
import java.time.LocalDate
import java.time.LocalDateTime
import java.time.LocalTime
import java.time.ZoneId
import java.time.ZonedDateTime
import java.time.format.DateTimeFormatter
import java.util.Locale
import kotlin.math.abs

object TimeUtils {
    val Lisbon: ZoneId = ZoneId.of("Europe/Lisbon")
    private val pt = Locale("pt", "PT")

    val isoDate: DateTimeFormatter = DateTimeFormatter.ofPattern("yyyy-MM-dd")
    val ipDateTime: DateTimeFormatter = DateTimeFormatter.ofPattern("yyyy-MM-dd HH:mm")
    val hhmm: DateTimeFormatter = DateTimeFormatter.ofPattern("HH:mm")
    private val niceDate = DateTimeFormatter.ofPattern("EEE, d MMM", pt)
    private val longDate = DateTimeFormatter.ofPattern("EEEE, d 'de' MMMM", pt)

    fun now(): ZonedDateTime = ZonedDateTime.now(Lisbon)
    fun today(): LocalDate = LocalDate.now(Lisbon)

    /** Data de circulação ("2026-11-25", "20261125", "25-11-2026", "25/11/2026" ou ISO com hora). */
    fun parseRunDate(text: String?): LocalDate? {
        val t = text?.trim().orEmpty()
        if (t.isEmpty()) return null
        Regex("""^(\d{4})-?(\d{2})-?(\d{2})""").find(t)?.let { m ->
            val (y, mo, d) = m.destructured
            return runCatching { LocalDate.of(y.toInt(), mo.toInt(), d.toInt()) }.getOrNull()
        }
        Regex("""^(\d{2})[-/.](\d{2})[-/.](\d{4})""").find(t)?.let { m ->
            val (d, mo, y) = m.destructured
            return runCatching { LocalDate.of(y.toInt(), mo.toInt(), d.toInt()) }.getOrNull()
        }
        return null
    }

    fun niceDate(date: LocalDate): String = when (date) {
        today() -> "Hoje"
        today().minusDays(1) -> "Ontem"
        today().plusDays(1) -> "Amanhã"
        else -> date.format(niceDate).replaceFirstChar { it.titlecase(pt) }
    }

    fun longDate(date: LocalDate): String = date.format(longDate).replaceFirstChar { it.titlecase(pt) }

    /** Extrai o primeiro "HH:mm" de um texto (ex.: "Hora Prevista:10:10"). */
    fun extractTime(text: String?): String? {
        if (text.isNullOrBlank()) return null
        val m = Regex("""(\d{1,2}):(\d{2})""").find(text) ?: return null
        val h = m.groupValues[1].toInt()
        val min = m.groupValues[2].toInt()
        if (h !in 0..23 || min !in 0..59) return null
        return "%02d:%02d".format(h, min)
    }

    fun parseHHmm(text: String?): LocalTime? = extractTime(text)?.let {
        runCatching { LocalTime.parse(it, hhmm) }.getOrNull()
    }

    /** "HH:mm" + [minutes] (dá a volta à meia-noite). */
    fun plusMinutes(time: String?, minutes: Int): String? = parseHHmm(time)?.plusMinutes(minutes.toLong())?.format(hhmm)

    /** Diferença em minutos (b - a), considerando passagem da meia-noite. */
    fun minutesBetween(a: LocalTime, b: LocalTime): Int {
        var diff = Duration.between(a, b).toMinutes().toInt()
        if (diff < -720) diff += 1440
        if (diff > 720) diff -= 1440
        return diff
    }

    /** Minutos até uma hora "HH:mm" de hoje (negativo se já passou). */
    fun minutesUntil(time: String?): Int? {
        val t = parseHHmm(time) ?: return null
        return minutesBetween(now().toLocalTime().withSecond(0).withNano(0), t)
    }

    /** "dd-MM-yyyy HH:mm:ss" ou variantes da IP -> "HH:mm". */
    fun timeFromIp(text: String?): String? = extractTime(text?.let { it.substringAfter(' ', it) })

    fun formatDelaySeconds(seconds: Int?): String? {
        if (seconds == null) return null
        if (seconds == 0) return "A horas"
        val m = abs(seconds) / 60
        val label = when {
            m >= 60 -> "${m / 60} h ${m % 60} min"
            m >= 1 -> "$m min"
            else -> "${abs(seconds)} s"
        }
        return if (seconds > 0) "+$label" else "−$label"
    }

    fun formatDelayMinutes(minutes: Int?): String? = minutes?.let { formatDelaySeconds(it * 60) }

    fun relative(epochMillis: Long): String {
        val diff = (System.currentTimeMillis() - epochMillis) / 1000
        return when {
            diff < 10 -> "agora mesmo"
            diff < 60 -> "há $diff s"
            diff < 3600 -> "há ${diff / 60} min"
            diff < 86400 -> "há ${diff / 3600} h"
            else -> "há ${diff / 86400} d"
        }
    }

    fun startOfWindow(date: LocalDate, time: LocalTime): LocalDateTime = LocalDateTime.of(date, time)
}
