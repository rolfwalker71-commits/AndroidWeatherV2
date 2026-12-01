package ch.rolfwalker.wetter.core

import android.content.Context
import android.content.SharedPreferences

/**
 * Application context for the core layer (preferences, caches). Set once by `WetterApp.onCreate`,
 * so it is available to the UI, widgets, workers and receivers alike.
 */
object CoreEnv {
    @Volatile
    private var appContext: Context? = null

    fun init(context: Context) {
        appContext = context.applicationContext
    }

    val context: Context
        get() = appContext ?: error("CoreEnv.init(context) was not called")

    val isInitialized: Boolean get() = appContext != null

    /** All app preferences live in one file, keys as on iOS (`weather.favorites`, `theme` …). */
    val prefs: SharedPreferences
        get() = context.getSharedPreferences("wetter", Context.MODE_PRIVATE)
}
