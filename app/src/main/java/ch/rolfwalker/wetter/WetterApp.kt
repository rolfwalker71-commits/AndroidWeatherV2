package ch.rolfwalker.wetter

import android.app.Application
import ch.rolfwalker.wetter.core.CoreEnv

class WetterApp : Application() {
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
