package ch.rolfwalker.wetter.notify

import android.content.Context
import android.util.Log
import ch.rolfwalker.wetter.core.api.Http
import ch.rolfwalker.wetter.core.store.PlaceStore
import ch.rolfwalker.wetter.notify.push.PushRegistrar
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

/** Entry points the shell calls. Owned by the notify agent. */
object NotifySetup {
    /** Process-wide scope for checks started from the app (outlives screens, not the process). */
    internal val scope = CoroutineScope(SupervisorJob() + Dispatchers.Default)

    /** App start: notification channels, periodic background checks. */
    fun onAppStart(context: Context) {
        val ctx = context.applicationContext
        runCatching {
            NotifyChannels.create(ctx)
            NotifyWork.schedule(ctx)
            // FCM: (re-)register when token, preferences or place changed; the plan above follows the result.
            PushRegistrar.requestSync(ctx)
        }.onFailure { Log.w("NotifySetup", "start", it) }
    }

    /** Called after each successful foreground load of the own place (live notification, alerts). */
    fun onBundleLoaded(context: Context) {
        val ctx = context.applicationContext
        // The own place may have moved: the server needs it (no-op when unchanged).
        PushRegistrar.requestSync(ctx)
        scope.launch {
            try {
                val place = PlaceStore.loadWidgetPlace().place
                // WeatherStore saves the bundle to the cache before it calls its listeners.
                val bundle = withContext(Dispatchers.IO) { PlaceStore.loadCachedBundle(place) }
                NotifyCheck.run(ctx, NotifyCheck.Mode.FULL, given = bundle)
            } catch (e: Exception) {
                if (Http.isCancellation(e)) throw e
                Log.w("NotifySetup", "bundle", e)
            }
        }
    }

    /** Settings changed: plan or cancel the periodic check and re-evaluate right away. */
    internal fun settingsChanged(context: Context, runCheck: Boolean = true) {
        val ctx = context.applicationContext
        NotifyWork.schedule(ctx)
        scope.launch {
            // Send the new topics to the server first, so the local check knows whether it still has to post.
            runCatching { PushRegistrar.sync(ctx) }.onFailure { if (Http.isCancellation(it)) throw it; Log.w("NotifySetup", "fcm", it) }
            if (runCheck && NotifySettings.needsBackgroundCheck()) NotifyWork.runNow(ctx)
        }
    }
}
