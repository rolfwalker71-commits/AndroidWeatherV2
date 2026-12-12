package ch.rolfwalker.wetter.core.store

import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import ch.rolfwalker.wetter.core.model.NotifyPrefs
import ch.rolfwalker.wetter.core.model.ThemePreference
import ch.rolfwalker.wetter.core.model.WindUnit

/**
 * User preferences as Compose state (port of `AppSettings` / theme.svelte.ts / units.svelte.ts). Every setter
 * persists through [Preferences] / [NotifyPrefsStore]; read from the main thread.
 */
class AppSettings {
    var theme: ThemePreference by mutableStateOf(Preferences.theme)
        private set
    var windUnit: WindUnit by mutableStateOf(Preferences.windUnit)
        private set

    /** Cards on the Jetzt page the user can hide (Einstellungen → Karten). */
    var showDaySummary: Boolean by mutableStateOf(Preferences.flag(Preferences.SHOW_DAY_SUMMARY))
        private set
    var showTermineHint: Boolean by mutableStateOf(Preferences.flag(Preferences.SHOW_TERMINE_HINT))
        private set
    var showMoon: Boolean by mutableStateOf(Preferences.flag(Preferences.SHOW_MOON))
        private set

    /** Material You colours from the wallpaper (Android 12+); on by default. */
    var dynamicColor: Boolean by mutableStateOf(Preferences.flag(Preferences.DYNAMIC_COLOR))
        private set

    /** Weather widgets in sky colours instead of Material You colours. */
    var widgetSkyColor: Boolean by mutableStateOf(Preferences.widgetSkyColor)
        private set

    /** Hero "Details" strip: null until the user toggled it (then tablets open it, phones keep it closed). */
    var heroDetailsOpen: Boolean? by mutableStateOf(Preferences.optionalFlag(Preferences.HERO_DETAILS_OPEN))
        private set

    var pollenAlerts: Boolean by mutableStateOf(Preferences.pollenAlerts)
        private set
    var liveActivities: LiveActivityPrefs by mutableStateOf(Preferences.liveActivities)
        private set
    var notifyPrefs: NotifyPrefs by mutableStateOf(NotifyPrefsStore.load())
        private set
    var onboardingDone: Boolean by mutableStateOf(Preferences.onboardingDone)
        private set

    fun updateTheme(value: ThemePreference) { theme = value; Preferences.theme = value }
    fun cycleTheme() = updateTheme(Preferences.nextTheme(theme))
    fun updateWindUnit(value: WindUnit) { windUnit = value; Preferences.windUnit = value }
    fun updateShowDaySummary(value: Boolean) { showDaySummary = value; Preferences.setFlag(Preferences.SHOW_DAY_SUMMARY, value) }
    fun updateShowTermineHint(value: Boolean) { showTermineHint = value; Preferences.setFlag(Preferences.SHOW_TERMINE_HINT, value) }
    fun updateShowMoon(value: Boolean) { showMoon = value; Preferences.setFlag(Preferences.SHOW_MOON, value) }
    fun updateWidgetSkyColor(value: Boolean) {
        widgetSkyColor = value
        Preferences.widgetSkyColor = value
        ch.rolfwalker.wetter.widget.WidgetSetup.refreshAll(ch.rolfwalker.wetter.WetterApp.instance)
    }
    fun updateDynamicColor(value: Boolean) { dynamicColor = value; Preferences.setFlag(Preferences.DYNAMIC_COLOR, value) }
    fun updateHeroDetailsOpen(value: Boolean) { heroDetailsOpen = value; Preferences.setFlag(Preferences.HERO_DETAILS_OPEN, value) }
    fun updatePollenAlerts(value: Boolean) { pollenAlerts = value; Preferences.pollenAlerts = value }
    fun updateLiveActivities(value: LiveActivityPrefs) { liveActivities = value; Preferences.liveActivities = value }
    fun updateNotify(key: NotifyPrefKey, value: Boolean) { notifyPrefs = notifyPrefs.with(key, value); NotifyPrefsStore.save(notifyPrefs) }
    fun updateOnboardingDone(value: Boolean) { onboardingDone = value; Preferences.onboardingDone = value }
}
