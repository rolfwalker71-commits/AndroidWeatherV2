package ch.rolfwalker.wetter.core.store

import ch.rolfwalker.wetter.core.CoreEnv
import ch.rolfwalker.wetter.core.model.CoreJson
import ch.rolfwalker.wetter.core.model.NotifyPrefs
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.booleanOrNull
import java.util.UUID

/** The notification topics of [NotifyPrefs], in the order and wording of the PWA's `PREF_META`. */
enum class NotifyPrefKey(val key: String, val label: String, val hint: String) {
    RAIN_SOON("rainSoon", "Regen bald", "Niederschlag in der nächsten Stunde"),
    WARNINGS("warnings", "Warnungen", "Meteoalarm / Unwetter am gespeicherten Ort"),
    FROST("frost", "Frost", "Glatteis und Temperaturen um den Gefrierpunkt"),
    UV("uv", "UV hoch", "Starke Sonne am Tag"),
    AIR("air", "Luft & Pollen", "Schlechte Luft oder starker Pollenflug"),
    POLLEN("pollen", "Pollenflug", "Mässiger bis starker Pollenflug an der nächsten Messstation (MeteoSchweiz)"),
    DAILY_BRIEF("dailyBrief", "Morgenbriefing", "Kurzer Überblick am Morgen"),
    FORECAST_CHANGE("forecastChange", "Wetteränderung",
        "Wenn sich Regen, Wind oder Temperatur gegenüber der letzten Prognose deutlich ändern"),
}

operator fun NotifyPrefs.get(key: NotifyPrefKey): Boolean = when (key) {
    NotifyPrefKey.RAIN_SOON -> rainSoon
    NotifyPrefKey.WARNINGS -> warnings
    NotifyPrefKey.FROST -> frost
    NotifyPrefKey.UV -> uv
    NotifyPrefKey.AIR -> air
    NotifyPrefKey.POLLEN -> pollen
    NotifyPrefKey.DAILY_BRIEF -> dailyBrief
    NotifyPrefKey.FORECAST_CHANGE -> forecastChange
}

/** Copy with one topic switched. */
fun NotifyPrefs.with(key: NotifyPrefKey, value: Boolean): NotifyPrefs = when (key) {
    NotifyPrefKey.RAIN_SOON -> copy(rainSoon = value)
    NotifyPrefKey.WARNINGS -> copy(warnings = value)
    NotifyPrefKey.FROST -> copy(frost = value)
    NotifyPrefKey.UV -> copy(uv = value)
    NotifyPrefKey.AIR -> copy(air = value)
    NotifyPrefKey.POLLEN -> copy(pollen = value)
    NotifyPrefKey.DAILY_BRIEF -> copy(dailyBrief = value)
    NotifyPrefKey.FORECAST_CHANGE -> copy(forecastChange = value)
}

/** Port of notify-prefs.ts: persisted notification toggles (checked locally by the background worker) and the client id. */
object NotifyPrefsStore {
    private const val PREFS_KEY = "weather.notifyPrefs"
    private const val CLIENT_KEY = "weather.pushClientId"

    val DEFAULT_PREFS = NotifyPrefs()

    /** Toggle metadata in display order (`PREF_META`). */
    val META: List<NotifyPrefKey> = NotifyPrefKey.entries

    /** Stored toggles merged over the defaults (missing or malformed keys stay off). */
    fun load(): NotifyPrefs {
        var prefs = DEFAULT_PREFS
        val raw = CoreEnv.prefs.getString(PREFS_KEY, null) ?: return prefs
        val obj = runCatching { CoreJson.parseToJsonElement(raw) as? JsonObject }.getOrNull() ?: return prefs
        for (key in NotifyPrefKey.entries) {
            (obj[key.key] as? JsonPrimitive)?.booleanOrNull?.let { prefs = prefs.with(key, it) }
        }
        return prefs
    }

    fun save(prefs: NotifyPrefs) {
        CoreEnv.prefs.edit().putString(PREFS_KEY, CoreJson.encodeToString(NotifyPrefs.serializer(), prefs)).apply()
    }

    /** Random id that identifies this install (kept for a later server push); created on first use. */
    val clientId: String
        get() {
            CoreEnv.prefs.getString(CLIENT_KEY, null)?.takeIf { it.isNotEmpty() }?.let { return it }
            val id = UUID.randomUUID().toString().lowercase()
            CoreEnv.prefs.edit().putString(CLIENT_KEY, id).apply()
            return id
        }
}
