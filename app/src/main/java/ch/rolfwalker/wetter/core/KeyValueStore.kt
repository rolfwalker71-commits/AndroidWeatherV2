package ch.rolfwalker.wetter.core

import android.content.SharedPreferences

/** Minimal string store so logic that persists small state (Proactivity) can run in JVM tests. */
interface KeyValueStore {
    fun getString(key: String): String?
    fun putString(key: String, value: String)
    fun remove(key: String)

    companion object {
        /** The app's SharedPreferences ([CoreEnv.prefs]). */
        val app: KeyValueStore by lazy { SharedPrefsStore { CoreEnv.prefs } }
    }
}

class SharedPrefsStore(private val prefs: () -> SharedPreferences) : KeyValueStore {
    override fun getString(key: String): String? = prefs().getString(key, null)
    override fun putString(key: String, value: String) = prefs().edit().putString(key, value).apply()
    override fun remove(key: String) = prefs().edit().remove(key).apply()
}

class MemoryStore : KeyValueStore {
    private val map = HashMap<String, String>()
    override fun getString(key: String): String? = map[key]
    override fun putString(key: String, value: String) { map[key] = value }
    override fun remove(key: String) { map.remove(key) }
}
