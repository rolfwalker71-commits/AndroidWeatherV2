package ch.rolfwalker.wetter.ui.screens.mehr

import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.AcUnit
import androidx.compose.material.icons.rounded.Air
import androidx.compose.material.icons.rounded.Bedtime
import androidx.compose.material.icons.rounded.BrightnessAuto
import androidx.compose.material.icons.rounded.CalendarMonth
import androidx.compose.material.icons.rounded.ChevronLeft
import androidx.compose.material.icons.rounded.ChevronRight
import androidx.compose.material.icons.rounded.Close
import androidx.compose.material.icons.rounded.Cloud
import androidx.compose.material.icons.rounded.CompareArrows
import androidx.compose.material.icons.rounded.DarkMode
import androidx.compose.material.icons.rounded.Dehaze
import androidx.compose.material.icons.rounded.Grain
import androidx.compose.material.icons.rounded.Home
import androidx.compose.material.icons.rounded.Landscape
import androidx.compose.material.icons.rounded.LightMode
import androidx.compose.material.icons.rounded.LocalFlorist
import androidx.compose.material.icons.rounded.Menu
import androidx.compose.material.icons.rounded.MoreHoriz
import androidx.compose.material.icons.rounded.MyLocation
import androidx.compose.material.icons.rounded.Nightlight
import androidx.compose.material.icons.rounded.Notifications
import androidx.compose.material.icons.rounded.Palette
import androidx.compose.material.icons.rounded.Pause
import androidx.compose.material.icons.rounded.Park
import androidx.compose.material.icons.rounded.PinDrop
import androidx.compose.material.icons.rounded.PlayArrow
import androidx.compose.material.icons.rounded.Radar
import androidx.compose.material.icons.rounded.Refresh
import androidx.compose.material.icons.rounded.Schedule
import androidx.compose.material.icons.rounded.Search
import androidx.compose.material.icons.rounded.Settings
import androidx.compose.material.icons.rounded.Speed
import androidx.compose.material.icons.rounded.Star
import androidx.compose.material.icons.rounded.Thermostat
import androidx.compose.material.icons.rounded.Thunderstorm
import androidx.compose.material.icons.rounded.Timeline
import androidx.compose.material.icons.rounded.Train
import androidx.compose.material.icons.rounded.Visibility
import androidx.compose.material.icons.rounded.Warning
import androidx.compose.material.icons.rounded.WaterDrop
import androidx.compose.material.icons.rounded.Waves
import androidx.compose.material.icons.rounded.WbCloudy
import androidx.compose.material.icons.rounded.WbSunny
import androidx.compose.material.icons.rounded.WbTwilight
import androidx.compose.material.icons.rounded.ViewWeek
import androidx.compose.runtime.Composable
import androidx.compose.runtime.ReadOnlyComposable
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import ch.rolfwalker.wetter.core.logic.AccentTone
import ch.rolfwalker.wetter.core.logic.AppIconName
import ch.rolfwalker.wetter.core.logic.ScaleTone
import ch.rolfwalker.wetter.core.logic.WeatherGlyph
import ch.rolfwalker.wetter.core.logic.WeatherMood
import ch.rolfwalker.wetter.ui.theme.IconTone
import ch.rolfwalker.wetter.ui.theme.LevelColors
import ch.rolfwalker.wetter.ui.theme.LocalWx

// Icon and tone mapping of the core enums for the screens of part B (Luft, Radar, Orte, Mehr, Themen, Einstellungen).

/** Material icon of a PWA / iOS app icon name. */
val AppIconName.vector: ImageVector
    get() = when (this) {
        AppIconName.JETZT -> Icons.Rounded.WbSunny
        AppIconName.VERLAUF -> Icons.Rounded.Timeline
        AppIconName.RADAR -> Icons.Rounded.Radar
        AppIconName.WOCHE -> Icons.Rounded.ViewWeek
        AppIconName.LUFT -> Icons.Rounded.LocalFlorist
        AppIconName.MEHR -> Icons.Rounded.MoreHoriz
        AppIconName.MENU -> Icons.Rounded.Menu
        AppIconName.LOCATE -> Icons.Rounded.MyLocation
        AppIconName.REFRESH -> Icons.Rounded.Refresh
        AppIconName.SEARCH -> Icons.Rounded.Search
        AppIconName.PIN -> Icons.Rounded.PinDrop
        AppIconName.BELL -> Icons.Rounded.Notifications
        AppIconName.CLOSE -> Icons.Rounded.Close
        AppIconName.CHEVRON_LEFT -> Icons.Rounded.ChevronLeft
        AppIconName.CHEVRON_RIGHT -> Icons.Rounded.ChevronRight
        AppIconName.STAR -> Icons.Rounded.Star
        AppIconName.PLAY -> Icons.Rounded.PlayArrow
        AppIconName.PAUSE -> Icons.Rounded.Pause
        AppIconName.THEME_LIGHT -> Icons.Rounded.LightMode
        AppIconName.THEME_DARK -> Icons.Rounded.DarkMode
        AppIconName.THEME_SYSTEM -> Icons.Rounded.BrightnessAuto
        AppIconName.WIND -> Icons.Rounded.Air
        AppIconName.BERGE -> Icons.Rounded.Landscape
        AppIconName.SEEN -> Icons.Rounded.Waves
        AppIconName.DRAUSSEN -> Icons.Rounded.Park
        AppIconName.PENDELN -> Icons.Rounded.Train
        AppIconName.TERMINE -> Icons.Rounded.CalendarMonth
        AppIconName.DARSTELLUNG -> Icons.Rounded.Palette
        AppIconName.SETTINGS -> Icons.Rounded.Settings
        AppIconName.WARNING -> Icons.Rounded.Warning
        AppIconName.DROP -> Icons.Rounded.WaterDrop
        AppIconName.SUN -> Icons.Rounded.WbSunny
        AppIconName.SUNRISE -> Icons.Rounded.WbTwilight
        AppIconName.SUNSET -> Icons.Rounded.WbTwilight
        AppIconName.THERMO -> Icons.Rounded.Thermostat
        AppIconName.EYE -> Icons.Rounded.Visibility
        AppIconName.GAUGE -> Icons.Rounded.Speed
        AppIconName.FLOWER -> Icons.Rounded.LocalFlorist
        AppIconName.SNOW -> Icons.Rounded.AcUnit
        AppIconName.MOON -> Icons.Rounded.Bedtime
        AppIconName.NOWCAST -> Icons.Rounded.Schedule
        AppIconName.VERGLEICH -> Icons.Rounded.CompareArrows
        AppIconName.HOME -> Icons.Rounded.Home
    }

/** Icon tint family of an accent tone (same names in core and theme). */
val AccentTone.iconTone: IconTone get() = IconTone.valueOf(name)

/** Material icon of a weather glyph. */
val WeatherGlyph.vector: ImageVector
    get() = when (this) {
        WeatherGlyph.SUNNY -> Icons.Rounded.WbSunny
        WeatherGlyph.NIGHTLIGHT -> Icons.Rounded.Nightlight
        WeatherGlyph.PARTLY_CLOUDY_DAY -> Icons.Rounded.WbCloudy
        WeatherGlyph.PARTLY_CLOUDY_NIGHT -> Icons.Rounded.Bedtime
        WeatherGlyph.CLOUD -> Icons.Rounded.Cloud
        WeatherGlyph.FOGGY -> Icons.Rounded.Dehaze
        WeatherGlyph.RAINY_LIGHT, WeatherGlyph.RAINY, WeatherGlyph.RAINY_HEAVY -> Icons.Rounded.WaterDrop
        WeatherGlyph.WEATHER_SNOWY, WeatherGlyph.SNOWFLAKE -> Icons.Rounded.AcUnit
        WeatherGlyph.THUNDERSTORM -> Icons.Rounded.Thunderstorm
        WeatherGlyph.WEATHER_HAIL -> Icons.Rounded.Grain
    }

/** Icon tint of a weather glyph. */
val WeatherGlyph.tone: IconTone
    get() = when (this) {
        WeatherGlyph.SUNNY -> IconTone.SUN
        WeatherGlyph.NIGHTLIGHT, WeatherGlyph.PARTLY_CLOUDY_NIGHT -> IconTone.NIGHT
        WeatherGlyph.PARTLY_CLOUDY_DAY, WeatherGlyph.CLOUD -> IconTone.CLOUD
        WeatherGlyph.FOGGY -> IconTone.FOG
        WeatherGlyph.RAINY_LIGHT, WeatherGlyph.RAINY, WeatherGlyph.RAINY_HEAVY -> IconTone.RAIN
        WeatherGlyph.WEATHER_SNOWY, WeatherGlyph.SNOWFLAKE, WeatherGlyph.WEATHER_HAIL -> IconTone.SNOW
        WeatherGlyph.THUNDERSTORM -> IconTone.STORM
    }

val WeatherMood.tone: IconTone
    get() = when (this) {
        WeatherMood.CLEAR -> IconTone.CLEAR
        WeatherMood.CLOUD -> IconTone.CLOUD
        WeatherMood.RAIN -> IconTone.RAIN
        WeatherMood.SNOW -> IconTone.SNOW
        WeatherMood.STORM -> IconTone.STORM
        WeatherMood.NIGHT -> IconTone.NIGHT
        WeatherMood.FOG -> IconTone.FOG
    }

/** Bar / dot colour of a scale level (AQI, UV, pollen). */
val ScaleTone.bar: Color
    get() = when (this) {
        ScaleTone.NEUTRAL -> Color(0xFF8E8E93)
        ScaleTone.GOOD -> LevelColors.good
        ScaleTone.FAIR -> LevelColors.fair
        ScaleTone.WARN -> LevelColors.warn
        ScaleTone.BAD -> LevelColors.bad
        ScaleTone.EXTREME -> LevelColors.extreme
    }

/** Soft tile fill of a scale level. */
val ScaleTone.fill: Color
    @Composable @ReadOnlyComposable
    get() = bar.copy(alpha = if (LocalWx.current.isDark) 0.24f else 0.18f)
