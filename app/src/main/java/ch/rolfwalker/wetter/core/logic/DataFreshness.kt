package ch.rolfwalker.wetter.core.logic

import java.time.Duration
import java.time.Instant
import kotlin.math.floor
import kotlin.math.max

/** How trustworthy the shown weather data is: fresh, cached/old or offline. Pure logic for the header status line. */
object DataFreshness {
    enum class Level { FRESH, CACHED, OUTDATED, OFFLINE }

    /** Subtle hint next to the status line (iOS: `wifi.slash` / `exclamationmark.triangle`). */
    enum class Icon { OFFLINE, WARNING }

    /** Older than this (minutes) counts as "Veraltet". */
    const val OUTDATED_AFTER_MINUTES = 30

    data class Status(val level: Level, val label: String) {
        /** Null when fresh. */
        val icon: Icon?
            get() = when (level) {
                Level.FRESH -> null
                Level.OFFLINE -> Icon.OFFLINE
                Level.CACHED, Level.OUTDATED -> Icon.WARNING
            }
        val isWarning: Boolean get() = level != Level.FRESH
    }

    /** Age of the data in whole minutes (null for unparseable input, never negative). */
    fun ageMinutes(fetchedAt: String, now: Instant): Int? {
        val then = PlaceTime.parseInstant(fetchedAt) ?: return null
        val seconds = Duration.between(then, now).toMillis() / 1000.0
        return max(0, floor(seconds / 60).toInt())
    }

    fun level(fetchedAt: String, stale: Boolean, offline: Boolean, now: Instant): Level {
        if (offline) return Level.OFFLINE
        val age = ageMinutes(fetchedAt, now)
        if (age != null && age >= OUTDATED_AFTER_MINUTES) return Level.OUTDATED
        return if (stale) Level.CACHED else Level.FRESH
    }

    /** "Offline · Stand 14:05 (vor 2 Std.)", "Veraltet · Stand …", "Zwischengespeichert · Stand …", "Aktualisiert vor 5 Min. · 14:05". */
    fun status(fetchedAt: String, stale: Boolean, offline: Boolean, now: Instant = Instant.now()): Status {
        val level = level(fetchedAt, stale, offline, now)
        val clock = Format.time(fetchedAt)
        val relative = Format.updatedRelative(fetchedAt, now)
        val stand = if (relative.isEmpty()) "Stand $clock" else "Stand $clock ($relative)"
        val label = when (level) {
            Level.FRESH -> Format.refreshStatus(fetchedAt, stale = false, now = now)
            Level.CACHED -> "Zwischengespeichert · $stand"
            Level.OUTDATED -> "Veraltet · $stand"
            Level.OFFLINE -> "Offline · $stand"
        }
        return Status(level, label)
    }
}
