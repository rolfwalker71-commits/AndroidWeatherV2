package ch.rolfwalker.wetter.notify

import android.content.Context

/** Entry points the shell calls. Owned by the notify agent. */
object NotifySetup {
    /** App start: notification channels, periodic background checks. */
    fun onAppStart(context: Context) {}

    /** Called after each successful foreground load of the own place (live notification, alerts). */
    fun onBundleLoaded(context: Context) {}
}
