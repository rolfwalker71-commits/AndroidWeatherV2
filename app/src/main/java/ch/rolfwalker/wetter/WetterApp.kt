package ch.rolfwalker.wetter

import android.app.Application

class WetterApp : Application() {
    override fun onCreate() {
        super.onCreate()
        instance = this
    }

    companion object {
        lateinit var instance: WetterApp
            private set
    }
}
