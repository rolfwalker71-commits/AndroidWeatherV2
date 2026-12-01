package ch.rolfwalker.wetter.widget

import android.content.Context
import ch.rolfwalker.wetter.core.CoreEnv
import kotlinx.coroutines.launch
import java.util.concurrent.atomic.AtomicBoolean

/** Entry points the app calls. Owned by the widget agent. */
object WidgetSetup {
    private val scheduled = AtomicBoolean(false)

    /** Re-render all widgets (place, unit or favourites changed, fresh data). */
    fun refreshAll(context: Context) {
        val ctx = context.applicationContext
        CoreEnv.init(ctx)
        Widgets.scope.launch {
            runCatching {
                val placed = Widgets.placed(ctx)
                if (placed.isEmpty()) return@launch
                ensureScheduled(ctx)
                // Fresh data of the app (its bundle cache) shows right away; missing or old places are fetched.
                Widgets.render(ctx)
                val (weather, _) = Widgets.places(ctx)
                if (weather.any { WidgetRepo.needsFetch(it) }) Widgets.requestFetch(ctx, force = false)
            }
        }
    }

    /** Makes sure the periodic 30-minute refresh runs (once per process). */
    internal fun ensureScheduled(context: Context) {
        if (scheduled.compareAndSet(false, true)) Widgets.schedulePeriodic(context.applicationContext)
    }
}
