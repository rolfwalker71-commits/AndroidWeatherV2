package ch.rolfwalker.wetter.notify

import ch.rolfwalker.wetter.core.CoreEnv
import ch.rolfwalker.wetter.core.KeyValueStore
import ch.rolfwalker.wetter.core.store.NotifyPrefsStore
import ch.rolfwalker.wetter.core.store.Preferences
import ch.rolfwalker.wetter.notify.push.PushRegistrar
import java.time.Instant

/**
 * Android-only notification settings (no iOS counterpart: there the server decides) and the diagnostics of the
 * background check. The topic toggles themselves stay in [NotifyPrefsStore] / [Preferences] (same keys as iOS).
 */
object NotifySettings {
    private const val WARNING_LEVEL = "notify.warningMinLevel"
    private const val BRIEF_MINUTE = "notify.briefMinute"
    private const val LOCK_SCREEN = "notify.lockScreen"
    private const val QUIET_ON = "notify.quiet.enabled"
    private const val QUIET_START = "notify.quiet.start"
    private const val QUIET_END = "notify.quiet.end"
    private const val LAST_CHECK = "notify.lastCheckAt"
    private const val LAST_RESULT = "notify.lastCheckResult"
    private const val LAST_POSTED = "notify.lastPostedAt"

    private val prefs get() = CoreEnv.prefs

    var warningMinLevel: Int
        get() = prefs.getInt(WARNING_LEVEL, 2).coerceIn(2, 4)
        set(value) = prefs.edit().putInt(WARNING_LEVEL, value.coerceIn(2, 4)).apply()

    var briefMinute: Int
        get() = prefs.getInt(BRIEF_MINUTE, 7 * 60)
        set(value) = prefs.edit().putInt(BRIEF_MINUTE, Math.floorMod(value, 24 * 60)).apply()

    /** Notices and the ongoing notification may appear on the lock screen. */
    var lockScreen: Boolean
        get() = prefs.getBoolean(LOCK_SCREEN, true)
        set(value) = prefs.edit().putBoolean(LOCK_SCREEN, value).apply()

    val visibility: Int
        get() = if (lockScreen) android.app.Notification.VISIBILITY_PUBLIC else android.app.Notification.VISIBILITY_SECRET

    var quiet: QuietHours
        get() = QuietHours(prefs.getBoolean(QUIET_ON, true), prefs.getInt(QUIET_START, 22 * 60), prefs.getInt(QUIET_END, 7 * 60))
        set(value) = prefs.edit().putBoolean(QUIET_ON, value.enabled).putInt(QUIET_START, value.start).putInt(QUIET_END, value.end).apply()

    /** All toggles of the check in one value. */
    fun config(): NotifyConfig {
        val p = NotifyPrefsStore.load()
        return NotifyConfig(
            rainSoon = p.rainSoon,
            warnings = p.warnings,
            warningMinLevel = warningMinLevel,
            dailyBrief = p.dailyBrief,
            briefMinute = briefMinute,
            pollenAlerts = Preferences.pollenAlerts,
            quiet = quiet,
        )
    }

    /** Anything that needs the periodic background check (notices or ongoing notifications). */
    fun needsBackgroundCheck(): Boolean {
        val live = Preferences.liveActivities
        return (config().anyNotice && !PushRegistrar.isServerActive()) || live.rain || live.warning
    }

    val sentLog: SentLog by lazy { SentLog(KeyValueStore.app) }

    // region Diagnostics

    val lastCheckAt: Instant? get() = prefs.getLong(LAST_CHECK, 0).takeIf { it > 0 }?.let { Instant.ofEpochSecond(it) }
    val lastCheckResult: String? get() = prefs.getString(LAST_RESULT, null)
    val lastPostedAt: Instant? get() = prefs.getLong(LAST_POSTED, 0).takeIf { it > 0 }?.let { Instant.ofEpochSecond(it) }

    fun recordCheck(at: Instant, result: String) {
        prefs.edit().putLong(LAST_CHECK, at.epochSecond).putString(LAST_RESULT, result).apply()
    }

    fun recordPosted(at: Instant) = prefs.edit().putLong(LAST_POSTED, at.epochSecond).apply()

    // endregion
}
