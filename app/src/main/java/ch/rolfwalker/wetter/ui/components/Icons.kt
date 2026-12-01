package ch.rolfwalker.wetter.ui.components

import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.ShowChart
import androidx.compose.material.icons.rounded.AcUnit
import androidx.compose.material.icons.rounded.Air
import androidx.compose.material.icons.rounded.Bedtime
import androidx.compose.material.icons.rounded.BrightnessAuto
import androidx.compose.material.icons.rounded.CalendarViewWeek
import androidx.compose.material.icons.rounded.ChevronLeft
import androidx.compose.material.icons.rounded.ChevronRight
import androidx.compose.material.icons.rounded.Close
import androidx.compose.material.icons.rounded.Commute
import androidx.compose.material.icons.automirrored.rounded.CompareArrows
import androidx.compose.material.icons.rounded.DarkMode
import androidx.compose.material.icons.rounded.Event
import androidx.compose.material.icons.rounded.Hiking
import androidx.compose.material.icons.rounded.Home
import androidx.compose.material.icons.rounded.Landscape
import androidx.compose.material.icons.rounded.LightMode
import androidx.compose.material.icons.rounded.LocalFlorist
import androidx.compose.material.icons.rounded.Menu
import androidx.compose.material.icons.rounded.MoreHoriz
import androidx.compose.material.icons.rounded.MyLocation
import androidx.compose.material.icons.rounded.Notifications
import androidx.compose.material.icons.rounded.Palette
import androidx.compose.material.icons.rounded.Pause
import androidx.compose.material.icons.rounded.Place
import androidx.compose.material.icons.rounded.PlayArrow
import androidx.compose.material.icons.rounded.Radar
import androidx.compose.material.icons.rounded.Refresh
import androidx.compose.material.icons.rounded.Search
import androidx.compose.material.icons.rounded.Settings
import androidx.compose.material.icons.rounded.Speed
import androidx.compose.material.icons.rounded.Star
import androidx.compose.material.icons.rounded.StarOutline
import androidx.compose.material.icons.rounded.Thermostat
import androidx.compose.material.icons.rounded.Umbrella
import androidx.compose.material.icons.rounded.Visibility
import androidx.compose.material.icons.rounded.Warning
import androidx.compose.material.icons.rounded.WaterDrop
import androidx.compose.material.icons.rounded.Waves
import androidx.compose.material.icons.rounded.WbSunny
import androidx.compose.material.icons.rounded.WbTwilight
import androidx.compose.runtime.Composable
import androidx.compose.runtime.ReadOnlyComposable
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import ch.rolfwalker.wetter.core.logic.AccentTone
import ch.rolfwalker.wetter.core.logic.AppIconName
import ch.rolfwalker.wetter.core.logic.ScaleTone
import ch.rolfwalker.wetter.core.logic.SectionID
import ch.rolfwalker.wetter.ui.theme.IconTone
import ch.rolfwalker.wetter.ui.theme.LevelColors
import ch.rolfwalker.wetter.ui.theme.LocalWx

/** Material icon of a PWA / iOS icon name. Weather conditions use [WeatherIcon] instead. */
fun AppIconName.vector(filled: Boolean = false): ImageVector = when (this) {
    AppIconName.JETZT -> Icons.Rounded.WbSunny
    AppIconName.VERLAUF -> Icons.AutoMirrored.Rounded.ShowChart
    AppIconName.RADAR -> Icons.Rounded.Radar
    AppIconName.WOCHE -> Icons.Rounded.CalendarViewWeek
    AppIconName.LUFT -> Icons.Rounded.Air
    AppIconName.MEHR -> Icons.Rounded.MoreHoriz
    AppIconName.MENU -> Icons.Rounded.Menu
    AppIconName.LOCATE -> Icons.Rounded.MyLocation
    AppIconName.REFRESH -> Icons.Rounded.Refresh
    AppIconName.SEARCH -> Icons.Rounded.Search
    AppIconName.PIN -> Icons.Rounded.Place
    AppIconName.BELL -> Icons.Rounded.Notifications
    AppIconName.CLOSE -> Icons.Rounded.Close
    AppIconName.CHEVRON_LEFT -> Icons.Rounded.ChevronLeft
    AppIconName.CHEVRON_RIGHT -> Icons.Rounded.ChevronRight
    AppIconName.STAR -> if (filled) Icons.Rounded.Star else Icons.Rounded.StarOutline
    AppIconName.PLAY -> Icons.Rounded.PlayArrow
    AppIconName.PAUSE -> Icons.Rounded.Pause
    AppIconName.THEME_LIGHT -> Icons.Rounded.LightMode
    AppIconName.THEME_DARK -> Icons.Rounded.DarkMode
    AppIconName.THEME_SYSTEM -> Icons.Rounded.BrightnessAuto
    AppIconName.WIND -> Icons.Rounded.Air
    AppIconName.BERGE -> Icons.Rounded.Landscape
    AppIconName.SEEN -> Icons.Rounded.Waves
    AppIconName.DRAUSSEN -> Icons.Rounded.Hiking
    AppIconName.PENDELN -> Icons.Rounded.Commute
    AppIconName.TERMINE -> Icons.Rounded.Event
    AppIconName.DARSTELLUNG -> Icons.Rounded.Palette
    AppIconName.SETTINGS -> Icons.Rounded.Settings
    AppIconName.WARNING -> Icons.Rounded.Warning
    AppIconName.DROP -> Icons.Rounded.WaterDrop
    AppIconName.SUN -> Icons.Rounded.WbSunny
    AppIconName.SUNRISE, AppIconName.SUNSET -> Icons.Rounded.WbTwilight
    AppIconName.THERMO -> Icons.Rounded.Thermostat
    AppIconName.EYE -> Icons.Rounded.Visibility
    AppIconName.GAUGE -> Icons.Rounded.Speed
    AppIconName.FLOWER -> Icons.Rounded.LocalFlorist
    AppIconName.SNOW -> Icons.Rounded.AcUnit
    AppIconName.MOON -> Icons.Rounded.Bedtime
    AppIconName.NOWCAST -> Icons.Rounded.Umbrella
    AppIconName.VERGLEICH -> Icons.AutoMirrored.Rounded.CompareArrows
    AppIconName.HOME -> Icons.Rounded.Home
}

/** Icon tint of an accent family (`wx-icon-*`). */
val AccentTone.iconTone: IconTone get() = IconTone.valueOf(name)

/** Accent colour for the current light / dark mode. */
val AccentTone.color: Color @Composable @ReadOnlyComposable get() = iconTone.current

/** Level colour of a scale tone; neutral is a soft grey. */
val ScaleTone.color: Color
    get() = when (this) {
        ScaleTone.NEUTRAL -> Color(0xFF8E8E93)
        ScaleTone.GOOD -> LevelColors.good
        ScaleTone.FAIR -> LevelColors.fair
        ScaleTone.WARN -> LevelColors.warn
        ScaleTone.BAD -> LevelColors.bad
        ScaleTone.EXTREME -> LevelColors.extreme
    }

/** Translucent tile fill of a scale tone (warning tiles, UV chips). */
val ScaleTone.fill: Color
    @Composable @ReadOnlyComposable get() = color.copy(alpha = if (LocalWx.current.isDark) 0.26f else 0.2f)

/** Colour of the nav glyph of a section (iOS `WXNavIcon`). */
val SectionID.navTone: IconTone
    get() = when (this) {
        SectionID.JETZT -> IconTone.SUN
        SectionID.VERLAUF -> IconTone.THERMO
        SectionID.WOCHE, SectionID.VERGLEICH -> IconTone.WEEK
        SectionID.LUFT -> IconTone.WIND
        SectionID.MEHR -> IconTone.NIGHT
        SectionID.FAVORITEN -> IconTone.STAR
        SectionID.RADAR -> IconTone.STORM
        SectionID.EINSTELLUNGEN, SectionID.WIDGET -> IconTone.CLOUD
    }
