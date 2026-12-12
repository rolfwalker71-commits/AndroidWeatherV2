package ch.rolfwalker.wetter.ui.theme

import android.os.Build
import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.material3.ColorScheme
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Typography
import androidx.compose.material3.darkColorScheme
import androidx.compose.material3.dynamicDarkColorScheme
import androidx.compose.material3.dynamicLightColorScheme
import androidx.compose.material3.lightColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.Immutable
import androidx.compose.runtime.staticCompositionLocalOf
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.sp

// Material 3 theme of Wetter CH. Neutral surfaces from Material, weather colours (icon tones, scale tones, skies)
// from the iOS app so moods and levels read the same on both platforms.

private val LightColors = lightColorScheme(
    primary = Color(0xFF0B63CE),
    onPrimary = Color.White,
    primaryContainer = Color(0xFFD6E3FF),
    onPrimaryContainer = Color(0xFF001B3E),
    secondary = Color(0xFF006874),
    onSecondary = Color.White,
    secondaryContainer = Color(0xFF97F0FF),
    onSecondaryContainer = Color(0xFF001F24),
    tertiary = Color(0xFF7C5CDB),
    background = Color(0xFFF4F6FA),
    onBackground = Color(0xFF191C20),
    surface = Color(0xFFF4F6FA),
    onSurface = Color(0xFF191C20),
    surfaceVariant = Color(0xFFE0E2EC),
    onSurfaceVariant = Color(0xFF44474E),
    surfaceContainerLowest = Color.White,
    surfaceContainerLow = Color(0xFFFFFFFF),
    surfaceContainer = Color(0xFFECEFF5),
    surfaceContainerHigh = Color(0xFFE6E9F0),
    surfaceContainerHighest = Color(0xFFE0E3EA),
    outline = Color(0xFF74777F),
    outlineVariant = Color(0xFFC4C6D0),
    error = Color(0xFFBA1A1A),
)

private val DarkColors = darkColorScheme(
    primary = Color(0xFFA9C7FF),
    onPrimary = Color(0xFF003063),
    primaryContainer = Color(0xFF00468C),
    onPrimaryContainer = Color(0xFFD6E3FF),
    secondary = Color(0xFF4FD8EB),
    onSecondary = Color(0xFF00363D),
    secondaryContainer = Color(0xFF004F58),
    onSecondaryContainer = Color(0xFF97F0FF),
    tertiary = Color(0xFFC5B3FF),
    background = Color(0xFF0F1115),
    onBackground = Color(0xFFE2E2E9),
    surface = Color(0xFF0F1115),
    onSurface = Color(0xFFE2E2E9),
    surfaceVariant = Color(0xFF44474E),
    onSurfaceVariant = Color(0xFFC4C6D0),
    surfaceContainerLowest = Color(0xFF0A0C10),
    surfaceContainerLow = Color(0xFF191C20),
    surfaceContainer = Color(0xFF1D2024),
    surfaceContainerHigh = Color(0xFF282A2F),
    surfaceContainerHighest = Color(0xFF33353A),
    outline = Color(0xFF8E9099),
    outlineVariant = Color(0xFF44474E),
    error = Color(0xFFFFB4AB),
)

/** Theme choice of Einstellungen → Darstellung (same values as iOS `ThemePreference`). */
enum class ThemeMode { SYSTEM, LIGHT, DARK }

@Immutable
data class WxExtraColors(
    val muted: Color,
    val separator: Color,
    val isDark: Boolean,
)

val LocalWx = staticCompositionLocalOf { WxExtraColors(Color.Gray, Color.LightGray, false) }

private val WxTypography = Typography().run {
    copy(
        displayLarge = displayLarge.copy(fontWeight = FontWeight.Light),
        displayMedium = displayMedium.copy(fontWeight = FontWeight.Light),
        headlineLarge = headlineLarge.copy(fontWeight = FontWeight.Normal),
        titleLarge = titleLarge.copy(fontWeight = FontWeight.Medium),
        titleMedium = titleMedium.copy(fontWeight = FontWeight.Medium),
    )
}

/** Large thin temperature of the hero card and widgets. */
val HeroTemperatureStyle = TextStyle(fontSize = 88.sp, fontWeight = FontWeight.Thin, letterSpacing = (-2).sp)

/**
 * App theme. `dynamic` uses Material You wallpaper colours on Android 12+ for the chrome; the weather hero keeps
 * its sky colours and warnings keep their signal colours. Falls back to the fixed palette below.
 */
@Composable
fun WetterTheme(mode: ThemeMode = ThemeMode.SYSTEM, dynamic: Boolean = true, content: @Composable () -> Unit) {
    val dark = when (mode) {
        ThemeMode.SYSTEM -> isSystemInDarkTheme()
        ThemeMode.LIGHT -> false
        ThemeMode.DARK -> true
    }
    val context = LocalContext.current
    val scheme: ColorScheme = when {
        dynamic && Build.VERSION.SDK_INT >= Build.VERSION_CODES.S ->
            if (dark) dynamicDarkColorScheme(context) else dynamicLightColorScheme(context)
        dark -> DarkColors
        else -> LightColors
    }
    val extra = WxExtraColors(
        muted = scheme.onSurfaceVariant,
        separator = scheme.outlineVariant,
        isDark = dark,
    )
    androidx.compose.runtime.CompositionLocalProvider(LocalWx provides extra) {
        MaterialTheme(colorScheme = scheme, typography = WxTypography) {
            // Surface provides LocalContentColor (onBackground); without it Text stays black in dark mode.
            Surface(color = scheme.background, contentColor = scheme.onBackground, content = content)
        }
    }
}
