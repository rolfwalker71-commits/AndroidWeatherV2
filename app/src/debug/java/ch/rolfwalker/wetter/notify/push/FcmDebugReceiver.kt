package ch.rolfwalker.wetter.notify.push

import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.util.Log
import ch.rolfwalker.wetter.core.CoreEnv
import ch.rolfwalker.wetter.notify.NotifySetup
import kotlinx.coroutines.launch

/**
 * Debug builds only: simulates an FCM data message or shows the token, without the server.
 *
 * ```
 * adb shell am broadcast -n ch.rolfwalker.wetter/.notify.push.FcmDebugReceiver --es sample rain   # rain|storm|warning|brief|pollen|test|frost
 * adb shell am broadcast -n ch.rolfwalker.wetter/.notify.push.FcmDebugReceiver --es payload '<noticePayload JSON>'
 * adb shell am broadcast -n ch.rolfwalker.wetter/.notify.push.FcmDebugReceiver --es sample token  # log token, sync
 * adb logcat -s WetterFCM
 * ```
 */
class FcmDebugReceiver : BroadcastReceiver() {
    override fun onReceive(context: Context, intent: Intent) {
        if (!CoreEnv.isInitialized) CoreEnv.init(context.applicationContext)
        val app = context.applicationContext
        val sample = intent.getStringExtra("sample")
        if (sample == "token") {
            val pending = goAsync()
            NotifySetup.scope.launch {
                try {
                    val token = PushRegistrar.fetchToken()
                    Log.i(TAG, "debug token: ${token.getOrNull() ?: token.exceptionOrNull()}")
                    Log.i(TAG, "debug sync: ${PushRegistrar.sync(app, force = intent.getBooleanExtra("force", false))}")
                } finally {
                    pending.finish()
                }
            }
            return
        }
        val payload = intent.getStringExtra("payload") ?: samplePayload(sample ?: "rain", System.currentTimeMillis())
        Log.i(TAG, "debug message: ${ServerPushHandler.handle(app, payload)}")
    }

    companion object {
        private const val TAG = "WetterFCM"

        private fun place() = """"place":{"name":"Zürich","lat":47.3769,"lon":8.5417,"tz":"Europe/Zurich"}"""

        /** push-api `noticePayload` shapes (values from the iOS push samples). */
        fun samplePayload(kind: String, now: Long): String = when (kind) {
            "storm" -> """{"title":"⛈️ Gewitter ab 17:10 · Zürich","body":"Kräftiger Gewitter, etwa 6.4 mm in der nächsten Stunde · Wahrscheinlichkeit 90 %.\n⚡ Drinnen bleiben, bis es durch ist — trocken ab ca. 18:20.","url":"/#radar","tag":"rainSoon","category":"rainSoon","timestamp":$now,"ios":{"interruption":"active","relevance":0.9,${place()},"wx":{"isDay":true,"noun":"Gewitter","startsAt":"17:10","dryAt":"18:20","totalMm":6.4,"prob":90,"series":[0,0.3,1.4,2.2,1.9,0.8,0.2,0],"t0":"17:00","t1":"18:45"}},"actions":[],"requireInteraction":false,"urgency":"high","ttl":2700}"""
            "warning" -> """{"title":"⚠️ Gewitterwarnung · Zürich","body":"Hagel und Sturmböen möglich\n🕐 15:00 bis 21:00\n🟠 Gefahr erheblich · Kanton Zürich\nQuelle: MeteoSchweiz","url":"/#jetzt","tag":"warnings","category":"warnings","timestamp":$now,"ios":{"interruption":"time-sensitive","relevance":1,${place()},"wx":{"isDay":true,"level":3,"event":"Gewitterwarnung","headline":"Hagel und Sturmböen möglich","area":"Kanton Zürich","from":"15:00","until":"21:00","source":"MeteoSchweiz"}},"actions":[],"requireInteraction":true,"urgency":"high","ttl":21600}"""
            "brief" -> """{"title":"⛅ Guten Morgen, Zürich","body":"Heute 8° bis 19°, wolkig, Regenrisiko 30 %.\nSchirm einpacken, trocken bis 16:00","url":"/#jetzt","tag":"dailyBrief","category":"dailyBrief","timestamp":$now,"ios":{"interruption":"passive","relevance":0.5,${place()},"wx":{"isDay":true,"code":2,"tMin":8,"tMax":19,"rainProb":30,"condition":"wolkig","sunrise":"07:22","sunset":"19:04","series":[9,10,12,14,16,18,19,19],"t0":"07:00","t1":"14:00"}},"actions":[],"requireInteraction":false,"urgency":"low","ttl":10800}"""
            "pollen" -> """{"title":"🌿 Pollenflug: Gräser stark · Zürich","body":"Gräser 57 /m³ (stark) · Birke 16 /m³ (mässig).\n🪟 Fenster tagsüber geschlossen halten, abends Haare waschen.\nStation Zürich (MeteoSchweiz).","url":"/#luft","tag":"pollen","category":"pollen","timestamp":$now,"ios":{"interruption":"passive","relevance":0.6,${place()},"wx":{"station":"Zürich","species":[{"name":"Gräser","value":57,"level":3},{"name":"Birke","value":16,"level":2}]}},"actions":[],"requireInteraction":false,"urgency":"normal","ttl":21600}"""
            "test" -> """{"title":"⛅ Mitteilungen aktiv · Zürich","body":"Jetzt 14°, wolkig · heute 8° bis 19°.\n✅ So sehen deine Meldungen aus.","url":"/#jetzt","tag":"test","category":"test","timestamp":$now,"ios":{"interruption":"active","relevance":0.3,${place()},"wx":{"isDay":true,"code":2,"tMin":8,"tMax":19,"rainProb":30,"condition":"wolkig","sunrise":"07:22","sunset":"19:04","series":[9,10,12,14,16,18,19,19],"t0":"07:00","t1":"14:00"}},"actions":[],"requireInteraction":false,"urgency":"normal","ttl":600}"""
            "frost" -> """{"title":"🥶 Frost · Zürich","body":"Jetzt 1°, gefühlt −3°. Tiefstwert −2° um 06:00.\n🚗 Scheiben kratzen, empfindliche Pflanzen abdecken.","url":"/#verlauf","tag":"frost","category":"frost","timestamp":$now,"ios":{"interruption":"active","relevance":0.6,${place()},"wx":{"isDay":false,"now":1,"feels":-3,"lowest":-2,"lowestAt":"06:00"}},"actions":[],"requireInteraction":false,"urgency":"normal","ttl":10800}"""
            else -> """{"title":"🌧️ Regen ab 14:25 · Zürich","body":"Mässiger Regen, etwa 2.6 mm in der nächsten Stunde · Wahrscheinlichkeit 80 %.\n☂️ Schirm mitnehmen — trocken ab ca. 15:40.\n🌡️ 14°, Wind 12 km/h","url":"/#radar","tag":"rainSoon","category":"rainSoon","timestamp":$now,"ios":{"interruption":"active","relevance":0.8,${place()},"wx":{"isDay":true,"noun":"Regen","startsAt":"14:25","dryAt":"15:40","totalMm":2.6,"prob":80,"series":[0,0,0.2,0.9,1.1,0.6,0.2,0],"t0":"14:00","t1":"15:45"}},"actions":[],"requireInteraction":false,"urgency":"high","ttl":2700}"""
        }
    }
}
