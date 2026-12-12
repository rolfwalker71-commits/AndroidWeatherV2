package ch.rolfwalker.wetter.core.store

import android.content.SharedPreferences
import ch.rolfwalker.wetter.core.CoreEnv
import ch.rolfwalker.wetter.core.model.CoreJson
import ch.rolfwalker.wetter.core.model.ThemePreference
import ch.rolfwalker.wetter.core.model.WindUnit
import kotlinx.serialization.Serializable
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.booleanOrNull

/**
 * Which ongoing notifications the user allows (iOS: Live Activities, `LiveActivityPrefs` of live-activities.ts).
 * Both default to on.
 */
@Serializable
data class LiveActivityPrefs(val rain: Boolean = true, val warning: Boolean = true)

/**
 * Persistence of the small user preferences (units, theme, card flags, ongoing-notification prefs), same keys
 * and defaults as the iOS `Preferences`. Values live in [CoreEnv.prefs]; widgets and workers read them directly.
 */
object Preferences {
    private const val WIND_UNIT_KEY = "weather.windUnit"
    private const val THEME_KEY = "theme"
    private const val LIVE_ACTIVITIES_KEY = "weather.liveActivities"
    private const val POLLEN_ALERTS_KEY = "weather.pollenAlerts"
    private const val ONBOARDING_KEY = "weather.onboardingDone"

    /** Card flags of Einstellungen → Karten (default on). */
    const val SHOW_DAY_SUMMARY = "showDaySummary"
    const val SHOW_TERMINE_HINT = "showTermineHint"
    const val SHOW_MOON = "showMoon"
    const val DYNAMIC_COLOR = "dynamicColor"

    /** Hero "Details" strip: unset until the user toggled it. */
    const val HERO_DETAILS_OPEN = "heroDetailsOpen"

    private val prefs: SharedPreferences get() = CoreEnv.prefs

    var windUnit: WindUnit
        get() = if (prefs.getString(WIND_UNIT_KEY, null) == WindUnit.MS.raw) WindUnit.MS else WindUnit.KMH
        set(value) = prefs.edit().putString(WIND_UNIT_KEY, value.raw).apply()

    var theme: ThemePreference
        get() = ThemePreference.from(prefs.getString(THEME_KEY, null)) ?: ThemePreference.SYSTEM
        set(value) = prefs.edit().putString(THEME_KEY, value.raw).apply()

    /** Next theme in the PWA's cycle system → light → dark. */
    fun nextTheme(after: ThemePreference): ThemePreference = when (after) {
        ThemePreference.SYSTEM -> ThemePreference.LIGHT
        ThemePreference.LIGHT -> ThemePreference.DARK
        ThemePreference.DARK -> ThemePreference.SYSTEM
    }

    /** On/off switches that default to on; stored as "weather.<name>". */
    fun flag(name: String): Boolean = prefs.getBoolean("weather.$name", true)

    /** Flag without a default: null until the user chose. */
    fun optionalFlag(name: String): Boolean? =
        if (prefs.contains("weather.$name")) prefs.getBoolean("weather.$name", false) else null

    fun setFlag(name: String, value: Boolean) = prefs.edit().putBoolean("weather.$name", value).apply()

    /** Weather widget in sky colours instead of Material You colours; defaults to off. */
    var widgetSkyColor: Boolean
        get() = prefs.getBoolean("weather.widgetSkyColor", false)
        set(value) = prefs.edit().putBoolean("weather.widgetSkyColor", value).apply()

    /** Local pollen alert ("Stark" or higher, once per species and day). Unlike [flag], defaults to off. */
    var pollenAlerts: Boolean
        get() = prefs.getBoolean(POLLEN_ALERTS_KEY, false)
        set(value) = prefs.edit().putBoolean(POLLEN_ALERTS_KEY, value).apply()

    /** Set when the onboarding tour is finished or skipped. */
    var onboardingDone: Boolean
        get() = prefs.getBoolean(ONBOARDING_KEY, false)
        set(value) = prefs.edit().putBoolean(ONBOARDING_KEY, value).apply()

    var liveActivities: LiveActivityPrefs
        get() {
            val raw = prefs.getString(LIVE_ACTIVITIES_KEY, null) ?: return LiveActivityPrefs()
            val obj = runCatching { CoreJson.parseToJsonElement(raw) as? JsonObject }.getOrNull() ?: return LiveActivityPrefs()
            // Only an explicit `false` switches a kind off.
            fun on(key: String) = (obj[key] as? JsonPrimitive)?.booleanOrNull != false
            return LiveActivityPrefs(rain = on("rain"), warning = on("warning"))
        }
        set(value) = prefs.edit().putString(LIVE_ACTIVITIES_KEY, CoreJson.encodeToString(LiveActivityPrefs.serializer(), value)).apply()
}
