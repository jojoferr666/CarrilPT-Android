package pt.carril.app.ui.theme

import androidx.compose.ui.graphics.Color

// Paleta plana (sem gradientes). Contrastes verificados para WCAG AA no texto principal.

// Marca
val Teal700 = Color(0xFF0F766E)
val Teal200 = Color(0xFF6FD3BF)
val Teal50 = Color(0xFFE3F4F0)
val Teal900 = Color(0xFF0E3B34)

// Neutros claros
val Neutral0 = Color(0xFFFFFFFF)
val Neutral10 = Color(0xFFFAFAF9)
val Neutral20 = Color(0xFFF2F3F2)
val Neutral30 = Color(0xFFE6E8E7)
val Neutral50 = Color(0xFF9AA19F)
val Neutral70 = Color(0xFF5B6361)
val Neutral90 = Color(0xFF1A1E1D)

// Neutros escuros
val Dark0 = Color(0xFF0C0F0E)
val Dark10 = Color(0xFF111413)
val Dark20 = Color(0xFF1A1E1D)
val Dark30 = Color(0xFF242928)
val Dark40 = Color(0xFF323836)
val Dark70 = Color(0xFFA9B1AE)
val Dark90 = Color(0xFFECEFEE)

// Âmbar do "ao vivo" (igual à cabeça dos carris do ícone)
val LiveAmber = Color(0xFFF4B740)

// Semântica de estado (atrasos)
val OnTime = Color(0xFF1E8E3E)
val SmallDelay = Color(0xFFB77B00)
val BigDelay = Color(0xFFD93025)
val Cancelled = Color(0xFF8A8F8D)

/** Sem destaque (a horas) onde é preciso uma cor concreta: widgets. */
val NoDelay = Color(0xFF8A8F8D)

/**
 * Regra única de atrasos (1.14), em minutos como a app os mostra (+N min = segundos / 60):
 * a horas 0–5, moderado 6–15, elevado 16–30, severo mais de 30. O planeador tem as suas cores.
 */
enum class DelayLevel(val label: String, val range: String) {
    ON_TIME("A horas", "0–5 min"),
    MODERATE("Atraso moderado", "6–15 min"),
    HIGH("Atraso elevado", "16–30 min"),
    SEVERE("Atraso severo", "mais de 30 min"),
}

fun delayLevel(seconds: Int?): DelayLevel? = seconds?.let {
    val m = it / 60
    when {
        m <= 5 -> DelayLevel.ON_TIME
        m <= 15 -> DelayLevel.MODERATE
        m <= 30 -> DelayLevel.HIGH
        else -> DelayLevel.SEVERE
    }
}

/** Atrasado = fora do "a horas" (mais de 5 min). */
fun isDelayed(seconds: Int?): Boolean = (delayLevel(seconds) ?: DelayLevel.ON_TIME) != DelayLevel.ON_TIME

// Cores para texto: amarelo-escuro e laranja com contraste nos temas claro e escuro (≈4:1).
val DelayModerate = Color(0xFF9C7500)
val DelayHigh = Color(0xFFD35400)
val DelaySevere = BigDelay

// Cores vivas para marcadores do mapa e barras de gráficos.
val MapDelayModerate = Color(0xFFF2C200)
val MapDelayHigh = Color(0xFFF57C00)

/** Cor do texto de um atraso (null = a horas: usar a cor normal do texto). */
fun delayTint(seconds: Int?): Color? = when (delayLevel(seconds)) {
    null, DelayLevel.ON_TIME -> null
    DelayLevel.MODERATE -> DelayModerate
    DelayLevel.HIGH -> DelayHigh
    DelayLevel.SEVERE -> DelaySevere
}

/** Cor viva de cada categoria (mapa, gráficos, legendas). */
fun delayLevelColor(level: DelayLevel): Color = when (level) {
    DelayLevel.ON_TIME -> OnTime
    DelayLevel.MODERATE -> MapDelayModerate
    DelayLevel.HIGH -> MapDelayHigh
    DelayLevel.SEVERE -> DelaySevere
}

// Serviços
object ServiceColors {
    val AlfaPendular = Color(0xFFB0063A)
    val Intercidades = Color(0xFF1F5AA6)
    val Internacional = Color(0xFF6A3FA0)
    val InterRegional = Color(0xFFD9730D)
    val Regional = Color(0xFF2E7D32)
    val Urbano = Color(0xFF0B7A75)
    val Fertagus = Color(0xFF3A3F8F)
    val Especial = Color(0xFFC2185B)
    val Mercadorias = Color(0xFF6D4C41)
    val Outro = Color(0xFF546E7A)
}
