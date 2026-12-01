package ch.rolfwalker.wetter.notify.push

import android.content.Context
import android.util.Log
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
import java.time.Instant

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
}
