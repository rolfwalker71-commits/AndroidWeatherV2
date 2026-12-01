package ch.rolfwalker.wetter

import android.app.Application
import ch.rolfwalker.wetter.core.CoreEnv
import ch.rolfwalker.wetter.core.store.AppSettings
import ch.rolfwalker.wetter.core.store.CommuteStore
import ch.rolfwalker.wetter.core.store.PollenStore
import ch.rolfwalker.wetter.core.store.WeatherStore

class WetterApp : Application() {
    /** App-wide weather state (Compose state, main thread). Call `weatherStore.start()` once from the first Activity. */
    val weatherStore: WeatherStore by lazy { WeatherStore() }

    /** User preferences as Compose state. */
    val settings: AppSettings by lazy { AppSettings() }

    /** Pendeln destination and its weather. */
    val commuteStore: CommuteStore by lazy { CommuteStore() }

    /** MeteoSchweiz pollen of the place on screen. */
    val pollenStore: PollenStore by lazy { PollenStore() }

    override fun onCreate() {
        super.onCreate()
        instance = this
        CoreEnv.init(this)
    }

    companion object {
        lateinit var instance: WetterApp
            private set
    }
}
