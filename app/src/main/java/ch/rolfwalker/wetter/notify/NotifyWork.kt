package ch.rolfwalker.wetter.notify

import android.app.AlarmManager
import android.app.PendingIntent
import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.util.Log
import androidx.work.Constraints
import androidx.work.CoroutineWorker
import androidx.work.Data
import androidx.work.ExistingPeriodicWorkPolicy
import androidx.work.ExistingWorkPolicy
import androidx.work.NetworkType
import androidx.work.OneTimeWorkRequestBuilder
import androidx.work.OutOfQuotaPolicy
import androidx.work.PeriodicWorkRequestBuilder
import androidx.work.WorkManager
import androidx.work.WorkerParameters
import ch.rolfwalker.wetter.core.CoreEnv
import ch.rolfwalker.wetter.core.api.Http
import java.util.concurrent.TimeUnit

/** WorkManager plumbing: the periodic 15-minute check, a one-off check, and the 5-minute tick of a running Live Update. */
object NotifyWork {
    private const val PERIODIC = "notify-periodic"
    private const val ONCE = "notify-once"
    private const val LIVE_TICK = "notify-live"
    const val KEY_MODE = "mode"

    private val network = Constraints.Builder().setRequiredNetworkType(NetworkType.CONNECTED).build()

    /** Plans (or cancels) the periodic check according to the settings. Keeps an existing schedule. */
    fun schedule(context: Context) {
        val wm = WorkManager.getInstance(context)
        if (!NotifySettings.needsBackgroundCheck()) {
            wm.cancelUniqueWork(PERIODIC)
            cancelLiveTick(context)
            return
        }
        val request = PeriodicWorkRequestBuilder<NotifyWorker>(15, TimeUnit.MINUTES)
            .setConstraints(network)
            .build()
        wm.enqueueUniquePeriodicWork(PERIODIC, ExistingPeriodicWorkPolicy.KEEP, request)
    }

    /** Runs one full check as soon as possible (settings: «Jetzt prüfen», switching a topic on). */
    fun runNow(context: Context) {
        val request = OneTimeWorkRequestBuilder<NotifyWorker>()
            .setConstraints(network)
            .setExpedited(OutOfQuotaPolicy.RUN_AS_NON_EXPEDITED_WORK_REQUEST)
            .build()
        WorkManager.getInstance(context).enqueueUniqueWork(ONCE, ExistingWorkPolicy.REPLACE, request)
    }

    /**
     * Next refresh of a running ongoing notification in five minutes (the periodic check alone is too coarse). A
     * non-waking alarm (refreshes only while the device is awake, like the shift planner's Live Update) whose receiver
     * enqueues the work; enqueueing directly from the running tick would cancel it.
     */
    fun scheduleLiveTick(context: Context) {
        val am = context.getSystemService(AlarmManager::class.java) ?: return
        am.set(AlarmManager.RTC, System.currentTimeMillis() + 5 * 60_000L, liveTickIntent(context))
    }

    fun cancelLiveTick(context: Context) {
        context.getSystemService(AlarmManager::class.java)?.cancel(liveTickIntent(context))
        WorkManager.getInstance(context).cancelUniqueWork(LIVE_TICK)
    }

    private fun liveTickIntent(context: Context): PendingIntent =
        PendingIntent.getBroadcast(
            context, 0x11FE, Intent(context, LiveTickReceiver::class.java),
            PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT,
        )

    internal fun enqueueLiveCheck(context: Context) {
        val request = OneTimeWorkRequestBuilder<NotifyWorker>()
            .setConstraints(network)
            .setInputData(Data.Builder().putString(KEY_MODE, NotifyCheck.Mode.LIVE_ONLY.name).build())
            .build()
        WorkManager.getInstance(context).enqueueUniqueWork(LIVE_TICK, ExistingWorkPolicy.REPLACE, request)
    }
}

/** Five-minute tick of a running ongoing notification. */
class LiveTickReceiver : BroadcastReceiver() {
    override fun onReceive(context: Context, intent: Intent) {
        if (!CoreEnv.isInitialized) CoreEnv.init(context.applicationContext)
        NotifyWork.enqueueLiveCheck(context.applicationContext)
    }
}

/** The background check (BGAppRefresh + push-api worker of iOS, here local). */
class NotifyWorker(context: Context, params: WorkerParameters) : CoroutineWorker(context, params) {
    override suspend fun doWork(): Result {
        if (!CoreEnv.isInitialized) CoreEnv.init(applicationContext)
        val mode = inputData.getString(NotifyWork.KEY_MODE)?.let { runCatching { NotifyCheck.Mode.valueOf(it) }.getOrNull() }
            ?: NotifyCheck.Mode.FULL
        return try {
            NotifyCheck.run(applicationContext, mode)
            Result.success()
        } catch (e: Exception) {
            if (Http.isCancellation(e)) throw e
            Log.w("NotifyWorker", "check", e)
            Result.success()
        }
    }

    override suspend fun getForegroundInfo(): androidx.work.ForegroundInfo {
        // Expedited work on Android 11 and older needs a notification; reuse the quiet daily channel.
        NotifyChannels.create(applicationContext)
        val n = androidx.core.app.NotificationCompat.Builder(applicationContext, ChannelIds.BRIEF)
            .setSmallIcon(ch.rolfwalker.wetter.R.drawable.ic_stat_weather)
            .setContentTitle("Wetter wird geprüft")
            .setSilent(true)
            .build()
        return androidx.work.ForegroundInfo(0x5EA7, n)
    }
}

/** Boot, app update: channels and the periodic check anew (WorkManager keeps it, this makes sure). */
class NotifyBootReceiver : BroadcastReceiver() {
    override fun onReceive(context: Context, intent: Intent) {
        when (intent.action) {
            Intent.ACTION_BOOT_COMPLETED, Intent.ACTION_MY_PACKAGE_REPLACED, "android.intent.action.QUICKBOOT_POWERON" -> {
                if (!CoreEnv.isInitialized) CoreEnv.init(context.applicationContext)
                NotifySetup.onAppStart(context.applicationContext)
            }
        }
    }
}
