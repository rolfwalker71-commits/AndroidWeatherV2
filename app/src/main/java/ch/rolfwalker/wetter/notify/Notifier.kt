package ch.rolfwalker.wetter.notify

import android.Manifest
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.content.res.Configuration
import android.os.Build
import android.util.Log
import androidx.core.app.NotificationCompat
import androidx.core.app.NotificationManagerCompat
import androidx.core.content.ContextCompat
import ch.rolfwalker.wetter.R
import ch.rolfwalker.wetter.ui.MainActivity
import java.time.Instant

/** Notification channels with German names (iOS has none; each kind gets its own so the user can tune it). */
object NotifyChannels {
    fun create(context: Context) {
        val nm = context.getSystemService(NotificationManager::class.java) ?: return
        nm.createNotificationChannels(
            listOf(
                NotificationChannel(ChannelIds.RAIN, "Regen bald", NotificationManager.IMPORTANCE_HIGH).apply {
                    description = "Niederschlag in der nächsten Stunde am eigenen Ort"
                },
                NotificationChannel(ChannelIds.WARNINGS, "Unwetterwarnung", NotificationManager.IMPORTANCE_HIGH).apply {
                    description = "Meteoalarm-Warnungen am eigenen Ort"
                    lockscreenVisibility = android.app.Notification.VISIBILITY_PUBLIC
                },
                NotificationChannel(ChannelIds.BRIEF, "Tagesbericht", NotificationManager.IMPORTANCE_DEFAULT).apply {
                    description = "Kurzer Überblick zur gewählten Zeit und Testmitteilungen"
                },
                NotificationChannel(ChannelIds.POLLEN, "Pollen", NotificationManager.IMPORTANCE_DEFAULT).apply {
                    description = "Starker Pollenflug an der nächsten Messstation"
                },
                NotificationChannel(ChannelIds.LIVE, "Laufende Mitteilung", NotificationManager.IMPORTANCE_DEFAULT).apply {
                    description = "Regen im Anmarsch und Unwetter aktiv, solange es dauert"
                    setShowBadge(false)
                    lockscreenVisibility = android.app.Notification.VISIBILITY_PUBLIC
                },
            ),
        )
    }
}

/** Posting of the local notifications. */
object Notifier {
    private const val TAG = "Notifier"
    const val EXTRA_SECTION = "section"

    /** POST_NOTIFICATIONS granted (Android 13+) and notifications not switched off for the app. */
    fun canPost(context: Context): Boolean {
        if (Build.VERSION.SDK_INT >= 33 &&
            ContextCompat.checkSelfPermission(context, Manifest.permission.POST_NOTIFICATIONS) != PackageManager.PERMISSION_GRANTED
        ) return false
        return NotificationManagerCompat.from(context).areNotificationsEnabled()
    }

    fun isDark(context: Context): Boolean =
        (context.resources.configuration.uiMode and Configuration.UI_MODE_NIGHT_MASK) == Configuration.UI_MODE_NIGHT_YES

    /** Opens MainActivity on [section] (`radar`, `jetzt`, `luft` …). */
    fun openIntent(context: Context, section: String, requestCode: Int): PendingIntent {
        val intent = Intent(context, MainActivity::class.java)
            .putExtra(EXTRA_SECTION, section)
            .setAction("ch.rolfwalker.wetter.OPEN_$section")
            .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_SINGLE_TOP or Intent.FLAG_ACTIVITY_CLEAR_TOP)
        return PendingIntent.getActivity(context, requestCode, intent, PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT)
    }

    fun notificationId(slot: String): Int = slot.hashCode() and 0x7FFFFFFF

    /** Posts [notice] with its picture; false when notifications are not allowed or posting failed. */
    fun post(context: Context, notice: Notice, now: Instant = Instant.now()): Boolean {
        if (!canPost(context)) return false
        val dark = isDark(context)
        val picture = if (notice.kind == NoticeKind.OTHER) null else runCatching { NoticeRenderer.picture(notice.card, dark) }.onFailure { Log.w(TAG, "picture", it) }.getOrNull()
        val thumb = runCatching { NoticeRenderer.thumbnail(notice.card, dark) }.getOrNull()
        val lines = notice.body.lines()
        val id = notificationId(notice.slot)
        val builder = NotificationCompat.Builder(context, notice.kind.channel)
            .setSmallIcon(R.drawable.ic_stat_weather)
            .setContentTitle(notice.title)
            .setContentText(lines.firstOrNull() ?: "")
            .setColor(NoticeRenderer.accentColor(notice.card))
            .setContentIntent(openIntent(context, notice.section ?: notice.kind.section, id))
            .setAutoCancel(true)
            .setWhen(now.toEpochMilli())
            .setShowWhen(true)
            .setCategory(if (notice.kind == NoticeKind.WARNING) NotificationCompat.CATEGORY_ALARM else NotificationCompat.CATEGORY_STATUS)
            .setPriority(if (notice.urgent || notice.kind == NoticeKind.RAIN) NotificationCompat.PRIORITY_HIGH else NotificationCompat.PRIORITY_DEFAULT)
            .setVisibility(NotificationCompat.VISIBILITY_PUBLIC)
        if (thumb != null) builder.setLargeIcon(thumb)
        if (picture != null) {
            builder.setStyle(
                NotificationCompat.BigPictureStyle()
                    .bigPicture(picture)
                    .bigLargeIcon(null as android.graphics.Bitmap?)
                    .setSummaryText(lines.drop(1).joinToString(" · ").ifEmpty { lines.firstOrNull() ?: "" })
                    .showBigPictureWhenCollapsed(false),
            )
        } else {
            builder.setStyle(NotificationCompat.BigTextStyle().bigText(notice.body))
        }
        notice.expiresAt?.let { exp ->
            val ms = exp.toEpochMilli() - now.toEpochMilli()
            if (ms > 0) builder.setTimeoutAfter(ms)
        }
        return runCatching {
            NotificationManagerCompat.from(context).notify(notice.kind.category, id, builder.build())
            true
        }.onFailure { Log.w(TAG, "post", it) }.getOrDefault(false)
    }
}
