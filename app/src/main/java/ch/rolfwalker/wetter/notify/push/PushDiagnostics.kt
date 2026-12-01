package ch.rolfwalker.wetter.notify.push

import android.content.Context
import ch.rolfwalker.wetter.BuildConfig
import ch.rolfwalker.wetter.core.api.Http
import ch.rolfwalker.wetter.core.store.NotifyPrefsStore
import java.time.Instant
import java.time.LocalDateTime
import java.time.ZoneId
import java.time.ZoneOffset
import java.time.format.DateTimeFormatter

/** Texts of «Zustellung prüfen» for server push (rows are title, value, ok). */
object PushDiagnostics {
    private val STAMP: DateTimeFormatter = DateTimeFormatter.ofPattern("dd.MM.yyyy HH:mm").withZone(ZoneId.systemDefault())

    fun stamp(at: Instant): String = STAMP.format(at)

    /** Server timestamps: ISO 8601 or SQLite `2026-12-01 10:00:00` (UTC). */
    fun parseServerTime(s: String?): Instant? {
        if (s.isNullOrBlank()) return null
        runCatching { return Instant.parse(s) }
        return runCatching { LocalDateTime.parse(s.trim().replace(' ', 'T')).toInstant(ZoneOffset.UTC) }.getOrNull()
    }

    /** Rows that need no network: route, token, last server notice. */
    fun localRows(): List<Triple<String, String, Boolean>> {
        val state = PushStore.load()
        val any = PushRegistrar.anyTopic()
        val rows = mutableListOf<Triple<String, String, Boolean>>()
        val (route, ok) = PushRoute.deliveryLabel(state, any, BuildConfig.HAS_FIREBASE)
        rows += Triple("Weg", route, ok)
        rows += Triple(
            "FCM-Token",
            when {
                !BuildConfig.HAS_FIREBASE -> "Nicht verfügbar (Build ohne google-services.json)"
                state.token != null -> "Vorhanden (${state.token.take(10)}…)"
                else -> "Fehlt${state.lastError?.let { " — $it" } ?: ""}"
            },
            !BuildConfig.HAS_FIREBASE || state.token != null || !any,
        )
        state.registeredAt?.let { rows += Triple("Angemeldet", stamp(it), true) }
        if (state.lastError != null && state.lastErrorAt != null && state.token != null) {
            rows += Triple("Letzter Fehler", "${stamp(state.lastErrorAt)} · ${state.lastError}", state.serverMissing)
        }
        PushStore.lastPushAt?.let { rows += Triple("Server-Meldung", "${stamp(it)} · ${PushStore.lastPushResult ?: ""}".trimEnd(' ', '·'), true) }
        return rows
    }

    /** «Server»: what push-api knows about this device (`POST /v1/fcm-devices/status`). */
    suspend fun serverRow(): Triple<String, String, Boolean> {
        val token = PushStore.load().token ?: return Triple("Server", "Ohne FCM-Token nicht abfragbar", true)
        return try {
            val s = FcmApi.status(token, NotifyPrefsStore.clientId)
            if (!s.registered) {
                Triple("Server", "Gerät nicht angemeldet", !PushRegistrar.anyTopic())
            } else {
                val parts = mutableListOf("Angemeldet")
                s.placeName?.let { parts += "Ort $it" }
                parseServerTime(s.lastSuccessAt)?.let { parts += "zuletzt zugestellt ${stamp(it)}" }
                val error = s.lastError?.let { e -> "Fehler: $e" + (parseServerTime(s.lastErrorAt)?.let { " (${stamp(it)})" } ?: "") }
                error?.let { parts += it }
                Triple("Server", parts.joinToString(" · "), error == null || (s.failures ?: 0) == 0)
            }
        } catch (e: Exception) {
            if (Http.isCancellation(e)) throw e
            if (e is PushApiException && e.endpointMissing) Triple("Server", "Server noch ohne FCM", false)
            else Triple("Server", "Nicht erreichbar — ${e.message ?: e.javaClass.simpleName}", false)
        }
    }

    /** «Testmitteilung vom Server». */
    suspend fun sendServerTest(context: Context): Pair<String, Boolean> {
        var state = PushStore.load()
        if (state.registeredToken == null || state.registeredToken != state.token) {
            // Not registered yet: try once now.
            PushRegistrar.sync(context, force = true)
            state = PushStore.load()
        }
        val token = state.token ?: return "Kein FCM-Token — ${state.lastError ?: "Play-Dienste prüfen"}." to false
        if (state.serverMissing) return "Server noch ohne FCM — es gilt die lokale Prüfung." to false
        return try {
            FcmApi.test(token, NotifyPrefsStore.clientId)
            "Testmitteilung vom Server angefordert — sie sollte in wenigen Sekunden erscheinen." to true
        } catch (e: Exception) {
            if (Http.isCancellation(e)) throw e
            when {
                e is PushApiException && e.endpointMissing -> "Server noch ohne FCM — es gilt die lokale Prüfung." to false
                e is PushApiException -> (e.message ?: "Test fehlgeschlagen.") to false
                else -> "Server nicht erreichbar — ${e.message ?: "Netzwerk prüfen"}." to false
            }
        }
    }
}
