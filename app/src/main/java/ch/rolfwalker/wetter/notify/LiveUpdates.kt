package ch.rolfwalker.wetter.notify

import android.app.NotificationManager
import android.content.Context
import android.os.Build
import android.util.Log
import androidx.compose.ui.graphics.toArgb
import androidx.core.app.NotificationCompat
import androidx.core.app.NotificationManagerCompat
import ch.rolfwalker.wetter.R
import ch.rolfwalker.wetter.core.CoreEnv
import ch.rolfwalker.wetter.core.store.Preferences
import ch.rolfwalker.wetter.ui.theme.LevelColors
import java.time.Instant

/**
 * «Regen im Anmarsch» / «Unwetter aktiv» as ongoing notification instead of a Live Activity. From Android 16 it asks
 * to be promoted (Live Update: status bar chip, top of the lock screen) with a `ProgressStyle`: eight 15-minute
 * segments coloured by the rain amount, or the warning level. Started once per episode with an alert, then updated
 * silently; a notification the user swiped away stays away until the weather has been calm once (push-api
 * `driveKind`). Ends with a short «Regen vorbei» / «Warnung beendet».
 */
object LiveUpdates {
    private const val TAG = "LiveUpdates"
    const val TAG_LIVE = "live"
    private const val END_LINGER_MS = 5 * 60_000L

    private fun id(kind: LiveKind) = kind.ordinal + 1
    private fun phaseKey(kind: LiveKind) = "notify.live.${kind.key}.active"

    fun isEnabled(kind: LiveKind): Boolean = Preferences.liveActivities.let { if (kind == LiveKind.RAIN) it.rain else it.warning }

    /** An episode is running (notification shown or swiped away while the weather lasts). */
    fun isActive(kind: LiveKind): Boolean = CoreEnv.prefs.getBoolean(phaseKey(kind), false)

    private fun setActive(kind: LiveKind, active: Boolean) = CoreEnv.prefs.edit().putBoolean(phaseKey(kind), active).apply()

    private fun isShowing(context: Context, kind: LiveKind): Boolean = runCatching {
        context.getSystemService(NotificationManager::class.java).activeNotifications.any { it.tag == TAG_LIVE && it.id == id(kind) }
    }.getOrDefault(true)

    /** Shows, updates or ends the notification of [kind] for the [desired] state (null: calm). */
    fun apply(context: Context, kind: LiveKind, desired: LiveState?, placeName: String, now: Instant = Instant.now()) {
        if (!isEnabled(kind)) {
            end(context, kind, linger = false)
            return
        }
        val active = isActive(kind)
        if (desired != null) {
            if (active) {
                // Swiped away: keep quiet until this episode is over.
                if (!isShowing(context, kind)) return
                post(context, desired, placeName, alert = false, now = now)
            } else if (post(context, desired, placeName, alert = true, now = now)) {
                setActive(kind, true)
            }
        } else if (active) {
            end(context, kind, linger = true)
        }
    }

    /** Ends [kind]: with [linger] a short closing line stays for five minutes (iOS dismissal date). */
    fun end(context: Context, kind: LiveKind, linger: Boolean) {
        val showing = isShowing(context, kind)
        setActive(kind, false)
        val nm = NotificationManagerCompat.from(context)
        if (!showing) return
        if (!linger || !Notifier.canPost(context)) {
            nm.cancel(TAG_LIVE, id(kind))
            return
        }
        val b = NotificationCompat.Builder(context, ChannelIds.LIVE)
            .setSmallIcon(R.drawable.ic_stat_weather)
            .setContentTitle(kind.endHeadline)
            .setContentIntent(Notifier.openIntent(context, if (kind == LiveKind.RAIN) "radar" else "jetzt", 7_000 + id(kind)))
            .setOngoing(false)
            .setVisibility(NotifySettings.visibility)
            .setAutoCancel(true)
            .setSilent(true)
            .setTimeoutAfter(END_LINGER_MS)
        runCatching { nm.notify(TAG_LIVE, id(kind), b.build()) }
    }

    /** Ends both kinds now (switched off). */
    fun endAll(context: Context) = LiveKind.entries.forEach { end(context, it, linger = false) }

    /** Sample «Regen im Anmarsch» for the settings (Einstellungen → Meldungen), ends by itself after 10 minutes. */
    fun preview(context: Context, placeName: String, now: Instant = Instant.now()) {
        val base = now.minusSeconds(now.epochSecond % 900)
        val mm = listOf(0.0, 0.0, 0.2, 0.6, 1.1, 0.5, 0.1, 0.0)
        val steps = mm.mapIndexed { i, v -> LiveStep(base.plusSeconds(i * 900L), v) }
        val start = steps[2].at
        val zone = java.time.ZoneId.systemDefault().id
        val state = LiveState(
            kind = LiveKind.RAIN,
            headline = "Regen ab ${ch.rolfwalker.wetter.core.logic.Format.time(start, zone)}",
            detail = "mässig · etwa 3 mm, trocken ab ${ch.rolfwalker.wetter.core.logic.Format.time(steps[7].at, zone)}",
            startsAt = start,
            endsAt = steps[7].at,
            steps = steps,
            chip = ch.rolfwalker.wetter.core.logic.Format.time(start, zone),
        )
        post(context, state, placeName, alert = true, now = now, timeoutMs = 10 * 60_000L)
    }

    // region Building

    private const val DRY = 0xFFB0BEC5.toInt()

    /** Colour of one 15-minute step by its hourly intensity (leicht / mässig / stark). */
    fun stepColor(mm: Double): Int = when {
        mm < 0.1 -> DRY
        mm * 4 < 1 -> 0xFF7AB8FF.toInt()
        mm * 4 < 4 -> 0xFF1A73E8.toInt()
        else -> 0xFF0B3D91.toInt()
    }

    private fun post(context: Context, s: LiveState, placeName: String, alert: Boolean, now: Instant, timeoutMs: Long? = null): Boolean {
        if (!Notifier.canPost(context)) return false
        val nowMs = now.toEpochMilli()
        val b = NotificationCompat.Builder(context, ChannelIds.LIVE)
            .setSmallIcon(R.drawable.ic_stat_weather)
            .setContentTitle(s.headline)
            .setContentText(s.detail)
            .setSubText(listOf(s.kind.title, placeName).filter { it.isNotEmpty() }.joinToString(" · "))
            .setContentIntent(Notifier.openIntent(context, if (s.kind == LiveKind.RAIN) "radar" else "jetzt", 7_000 + id(s.kind)))
            .setOngoing(true)
            .setOnlyAlertOnce(true)
            .setCategory(NotificationCompat.CATEGORY_PROGRESS)
            .setVisibility(NotifySettings.visibility)
            .setRequestPromotedOngoing(true)
            .setShortCriticalText(s.chip)
        if (alert) b.setTicker("${s.kind.title}: ${s.headline}") else b.setSilent(true)

        // Countdown to the start of the rain, else to its end / the end of the warning.
        val target = s.startsAt?.takeIf { it > now } ?: s.endsAt?.takeIf { it > now }
        if (target != null) {
            b.setWhen(target.toEpochMilli()).setShowWhen(true).setUsesChronometer(true).setChronometerCountDown(true)
        } else {
            b.setShowWhen(false)
        }

        when (s.kind) {
            LiveKind.RAIN -> {
                val first = s.steps.firstOrNull()?.at ?: now
                val elapsed = ((nowMs - first.toEpochMilli()) / 60_000L).toInt().coerceIn(0, s.steps.size * 15)
                val style = NotificationCompat.ProgressStyle()
                    .setProgressSegments(s.steps.map { NotificationCompat.ProgressStyle.Segment(15).setColor(stepColor(it.mm)) })
                    .setProgress(elapsed)
                    .setStyledByProgress(true)
                val points = listOfNotNull(s.startsAt, s.endsAt).map { ((it.toEpochMilli() - first.toEpochMilli()) / 60_000L).toInt() }
                    .filter { it in 1 until s.steps.size * 15 }
                if (points.isNotEmpty()) {
                    style.setProgressPoints(points.map { NotificationCompat.ProgressStyle.Point(it).setColor(0xFF1A73E8.toInt()) })
                }
                b.setStyle(style).setColor(0xFF1A73E8.toInt())
                // Disappears by itself if no later check extends it (end of the two hours or 15 minutes after the rain).
                val last = s.endsAt?.plusSeconds(15 * 60) ?: s.steps.lastOrNull()?.at?.plusSeconds(15 * 60)
                val ms = timeoutMs ?: last?.let { it.toEpochMilli() - nowMs }
                ms?.takeIf { it > 0 }?.let { b.setTimeoutAfter(it) }
            }
            LiveKind.WARNING -> {
                val tones = listOf(LevelColors.good, LevelColors.fair, LevelColors.warn, LevelColors.bad).map { it.toArgb() }
                b.setStyle(
                    NotificationCompat.ProgressStyle()
                        .setProgressSegments(tones.map { NotificationCompat.ProgressStyle.Segment(25).setColor(it) })
                        .setProgress(s.level.coerceIn(1, 4) * 25)
                        .setStyledByProgress(true),
                ).setColor(LevelColors.warning(s.level).toArgb())
                val ms = timeoutMs ?: s.endsAt?.let { it.toEpochMilli() - nowMs }
                ms?.takeIf { it > 0 }?.let { b.setTimeoutAfter(it) }
            }
        }
        return runCatching {
            NotificationManagerCompat.from(context).notify(TAG_LIVE, id(s.kind), b.build())
            true
        }.onFailure { Log.w(TAG, "post", it) }.getOrDefault(false)
    }

    /** Android 16+: the user allows Live Updates (promoted notifications) for the app. */
    fun canPromote(context: Context): Boolean? {
        if (Build.VERSION.SDK_INT < 36) return null
        return runCatching { context.getSystemService(NotificationManager::class.java).canPostPromotedNotifications() }.getOrNull()
    }

    // endregion
}
