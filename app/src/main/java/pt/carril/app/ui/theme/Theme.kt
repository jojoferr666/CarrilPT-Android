package pt.carril.app.ui.theme

import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Shapes
import androidx.compose.material3.darkColorScheme
import androidx.compose.material3.lightColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.unit.dp
import pt.carril.app.data.local.AccentColor
import pt.carril.app.data.local.ThemeMode

private val LightColors = lightColorScheme(
    primary = Teal700,
    onPrimary = Neutral0,
    primaryContainer = Teal50,
    onPrimaryContainer = Teal900,
    secondary = Neutral70,
    onSecondary = Neutral0,
    secondaryContainer = Neutral20,
    onSecondaryContainer = Neutral90,
    background = Neutral10,
    onBackground = Neutral90,
    surface = Neutral10,
    onSurface = Neutral90,
    surfaceVariant = Neutral20,
    onSurfaceVariant = Neutral70,
    surfaceContainerLowest = Neutral0,
    surfaceContainerLow = Neutral0,
    surfaceContainer = Neutral20,
    surfaceContainerHigh = Neutral20,
    surfaceContainerHighest = Neutral30,
    outline = Neutral50,
    outlineVariant = Neutral30,
    error = BigDelay,
    onError = Neutral0,
    surfaceTint = Color.Transparent,
)

private val DarkColors = darkColorScheme(
    primary = Teal200,
    onPrimary = Teal900,
    primaryContainer = Color(0xFF16423A),
    onPrimaryContainer = Teal50,
    secondary = Dark70,
    onSecondary = Dark10,
    secondaryContainer = Dark30,
    onSecondaryContainer = Dark90,
    background = Dark10,
    onBackground = Dark90,
    surface = Dark10,
    onSurface = Dark90,
    surfaceVariant = Dark30,
    onSurfaceVariant = Dark70,
    surfaceContainerLowest = Dark0,
    surfaceContainerLow = Dark20,
    surfaceContainer = Dark20,
    surfaceContainerHigh = Dark30,
    surfaceContainerHighest = Dark40,
    outline = Color(0xFF6E7673),
    outlineVariant = Dark30,
    error = Color(0xFFFF8A80),
    onError = Dark10,
    surfaceTint = Color.Transparent,
)

val AppShapes = Shapes(
    extraSmall = RoundedCornerShape(6.dp),
    small = RoundedCornerShape(10.dp),
    medium = RoundedCornerShape(14.dp),
    large = RoundedCornerShape(20.dp),
    extraLarge = RoundedCornerShape(28.dp),
)

@Composable
fun isAppInDarkTheme(mode: ThemeMode): Boolean = when (mode) {
    ThemeMode.SYSTEM -> isSystemInDarkTheme()
    ThemeMode.LIGHT -> false
    ThemeMode.DARK -> true
}

/** Tons de cada cor de destaque: (primary, onPrimary, primaryContainer, onPrimaryContainer). */
private data class AccentTones(val p: Color, val onP: Color, val pc: Color, val onPc: Color)

private fun accentTones(accent: AccentColor, dark: Boolean): AccentTones? = when (accent) {
    AccentColor.TEAL -> null // a de sempre (LightColors/DarkColors)
    AccentColor.BLUE -> if (dark) AccentTones(Color(0xFF9CC3FF), Color(0xFF0B2A57), Color(0xFF1C3D6E), Color(0xFFD7E5FF))
        else AccentTones(Color(0xFF1E5AA8), Color(0xFFFFFFFF), Color(0xFFDCE7FA), Color(0xFF0B2A57))
    AccentColor.VIOLET -> if (dark) AccentTones(Color(0xFFCFBDFE), Color(0xFF35246E), Color(0xFF4B3A86), Color(0xFFEADDFF))
        else AccentTones(Color(0xFF5E4AAE), Color(0xFFFFFFFF), Color(0xFFE9E1FC), Color(0xFF241458))
    AccentColor.ROSE -> if (dark) AccentTones(Color(0xFFFFB0CF), Color(0xFF5A1036), Color(0xFF74284E), Color(0xFFFFD9E6))
        else AccentTones(Color(0xFF9C2F63), Color(0xFFFFFFFF), Color(0xFFFBE0EA), Color(0xFF3E0423))
}

@Composable
fun CarrilTheme(
    darkTheme: Boolean = isSystemInDarkTheme(),
    accent: AccentColor = AccentColor.TEAL,
    content: @Composable () -> Unit,
) {
    val base = if (darkTheme) DarkColors else LightColors
    val t = accentTones(accent, darkTheme)
    MaterialTheme(
        colorScheme = if (t == null) base else base.copy(primary = t.p, onPrimary = t.onP, primaryContainer = t.pc, onPrimaryContainer = t.onPc),
        typography = AppTypography,
        shapes = AppShapes,
        content = content,
    )
}
