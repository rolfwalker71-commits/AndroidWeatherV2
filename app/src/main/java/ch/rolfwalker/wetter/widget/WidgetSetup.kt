package ch.rolfwalker.wetter.widget

import android.content.Context

/** Entry points the app calls. Owned by the widget agent. */
object WidgetSetup {
    /** Re-render all widgets (place, unit or favourites changed, fresh data). */
    fun refreshAll(context: Context) {}
}
