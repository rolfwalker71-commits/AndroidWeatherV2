package ch.rolfwalker.wetter.notify.push

import android.content.Context
import android.util.Log
import androidx.work.CoroutineWorker
import androidx.work.ExistingWorkPolicy
import androidx.work.OneTimeWorkRequestBuilder
import androidx.work.WorkManager
import androidx.work.WorkerParameters
import androidx.work.workDataOf
import ch.rolfwalker.wetter.core.CoreEnv
import ch.rolfwalker.wetter.core.store.NotifyPrefsStore
import ch.rolfwalker.wetter.core.store.Preferences
import ch.rolfwalker.wetter.notify.LiveKind
import ch.rolfwalker.wetter.notify.LiveUpdates
import ch.rolfwalker.wetter.notify.NoticeKind
import ch.rolfwalker.wetter.notify.Notifier
import ch.rolfwalker.wetter.notify.NotifyChannels
import ch.rolfwalker.wetter.notify.NotifySettings
import ch.rolfwalker.wetter.notify.NotifyWork
import com.google.firebase.messaging.FirebaseMessagingService
import com.google.firebase.messaging.RemoteMessage
import java.time.Duration
import java.time.Instant
import java.util.concurrent.TimeUnit

/** FCM entry point: new tokens go to push-api, data messages become the usual picture notifications. */
class WetterMessagingService : FirebaseMessagingService() {
    override fun onNewToken(token: String) {
        if (!CoreEnv.isInitialized) CoreEnv.init(applicationContext)
        PushRegistrar.onNewToken(applicationContext, token)
    }

    override fun onMessageReceived(message: RemoteMessage) {
        if (!CoreEnv.isInitialized) CoreEnv.init(applicationContext)
        ServerPushHandler.handle(applicationContext, message.data["payload"])
    }
}

/** Shows one server notice like a local one (shared by the service and the debug receiver). */
object ServerPushHandler {
    private const val TAG = "WetterFCM"

    /** Returns the outcome in German (diagnostics, debug log). */
    fun handle(context: Context, payload: String?, now: Instant = Instant.now()): String {
        val ctx = context.applicationContext
        val push = FcmPayload.parse(payload, now)
        if (push == null) {
            Log.w(TAG, "message without valid payload")
            PushStore.recordPush(now, "Ungültige Nachricht")
            return "Ungültige Nachricht"
        }
        val prefs = NotifyPrefsStore.load()
        val topics = ServerNoticeFilter.Topics(prefs.rainSoon, prefs.warnings, prefs.dailyBrief, Preferences.pollenAlerts)
        val verdict = ServerNoticeFilter.verdict(push, topics, NotifySettings.warningMinLevel, NotifySettings.quiet, now)
        val result = if (verdict == ServerNoticeFilter.Verdict.SHOW) {
            NotifyChannels.create(ctx)
            if (Notifier.post(ctx, push.notice, now)) {
                NotifySettings.recordPosted(now)
                "${push.category}: angezeigt"
            } else "${push.category}: Mitteilungen nicht erlaubt"
        } else if (verdict == ServerNoticeFilter.Verdict.QUIET && payload != null && defer(ctx, push, payload, now)) {
            "${push.category}: zurückgehalten bis Ende der Ruhezeit"
        } else "${push.category}: nicht angezeigt (${verdict.reason})"
        Log.i(TAG, "push $result")
        PushStore.recordPush(now, result)

        // Rain / warning from the server: bring the local ongoing notification up to date.
        val live = when (push.notice.kind) {
            NoticeKind.RAIN -> LiveKind.RAIN
            NoticeKind.WARNING -> LiveKind.WARNING
            else -> null
        }
        if (live != null && LiveUpdates.isEnabled(live)) NotifyWork.enqueueLiveCheck(ctx)
        return result
    }

    /**
     * The server does not know the quiet hours and counts the notice as delivered, so dropping it would lose it (the
     * morning brief arrives from 06:00). Shows it when the quiet hours end, unless it has expired by then.
     */
    private fun defer(ctx: Context, push: ServerNotice, payload: String, now: Instant): Boolean {
        val end = NotifySettings.quiet.endAfter(now)
        if (push.notice.expiresAt?.isAfter(end) == false) return false
        val request = OneTimeWorkRequestBuilder<DeferredPushWorker>()
            .setInitialDelay(Duration.between(now, end).toMillis() + 5_000, TimeUnit.MILLISECONDS)
            .setInputData(workDataOf(DeferredPushWorker.KEY_PAYLOAD to payload))
            .build()
        // One per slot: a newer notice of the same kind replaces the held one.
        WorkManager.getInstance(ctx).enqueueUniqueWork("fcm-quiet-${push.notice.slot}", ExistingWorkPolicy.REPLACE, request)
        return true
    }
}

/** Shows a notice held back during the quiet hours. */
class DeferredPushWorker(context: Context, params: WorkerParameters) : CoroutineWorker(context, params) {
    override suspend fun doWork(): Result {
        if (!CoreEnv.isInitialized) CoreEnv.init(applicationContext)
        ServerPushHandler.handle(applicationContext, inputData.getString(KEY_PAYLOAD))
        return Result.success()
    }

    companion object {
        const val KEY_PAYLOAD = "payload"
    }
}
