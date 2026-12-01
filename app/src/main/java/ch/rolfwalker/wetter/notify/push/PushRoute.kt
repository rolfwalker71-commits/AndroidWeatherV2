package ch.rolfwalker.wetter.notify.push

import java.time.Duration
import java.time.Instant

/** What the app knows about its FCM registration at push-api (persisted by [PushStore]). */
data class PushState(
    /** Current FCM token; null = none yet or no Play services / Firebase. */
    val token: String? = null,
    /** Token the server accepted last ([PushRegistrar] POST ok). */
    val registeredToken: String? = null,
    /** Token + preferences + place of the last successful registration. */
    val registeredKey: String? = null,
    val registeredAt: Instant? = null,
    /** Server answered `hasFcm` (it can send to Android). */
    val hasFcm: Boolean = false,
    /** Server answered 404/405: it does not know the FCM endpoints yet (before the deploy). */
    val serverMissing: Boolean = false,
    /** Last failed attempt (token or registration). */
    val lastError: String? = null,
    val lastErrorAt: Instant? = null,
    /** Key and time of the last attempt, successful or not (throttles retries). */
    val attemptKey: String? = null,
    val attemptAt: Instant? = null,
)

/** The decisions around server push. Pure: JVM tests. */
object PushRoute {
    /** Re-send an unchanged registration after this long (the server drops dead tokens; keeps it fresh). */
    val REFRESH: Duration = Duration.ofDays(7)

    /** A failed attempt with the same data is not repeated sooner (every foreground load asks). */
    val RETRY: Duration = Duration.ofHours(6)

    enum class Delivery { SERVER, LOCAL }

    /**
     * Server push carries the notices when the server accepted this token and can send to Android. Otherwise (no
     * Play services, server without FCM or not reachable at registration) the local WorkManager check stays on.
     * A pending preference/place update does not switch back to local (that would post twice).
     */
    fun delivery(state: PushState, anyTopic: Boolean): Delivery =
        if (anyTopic && state.token != null && state.registeredToken == state.token && state.hasFcm && !state.serverMissing) {
            Delivery.SERVER
        } else Delivery.LOCAL

    enum class Action { REGISTER, UNREGISTER, NONE }

    /** What a sync should do with the current [key] (token + preferences + place). */
    fun action(state: PushState, key: String, anyTopic: Boolean, now: Instant, force: Boolean = false): Action {
        if (!anyTopic) return if (state.registeredToken != null) Action.UNREGISTER else Action.NONE
        if (force) return Action.REGISTER
        if (state.registeredKey == key && state.registeredToken == state.token && !state.serverMissing) {
            val at = state.registeredAt ?: return Action.REGISTER
            return if (Duration.between(at, now) >= REFRESH) Action.REGISTER else Action.NONE
        }
        // Same data failed (or server without FCM) a short while ago: wait.
        val failedRecently = state.attemptKey == key && state.attemptAt != null &&
            Duration.between(state.attemptAt, now) < RETRY && (state.lastErrorAt == state.attemptAt || state.serverMissing)
        return if (failedRecently) Action.NONE else Action.REGISTER
    }

    /** Diagnostics line «Weg». */
    fun deliveryLabel(state: PushState, anyTopic: Boolean, hasFirebase: Boolean): Pair<String, Boolean> = when {
        !anyTopic -> "Nichts eingeschaltet" to true
        delivery(state, anyTopic) == Delivery.SERVER -> "Server-Push über Firebase (FCM)" to true
        !hasFirebase -> "Lokale Prüfung (App ohne Firebase gebaut)" to true
        state.token == null -> "Lokale Prüfung (kein FCM-Token${state.lastError?.let { ": $it" } ?: ""})" to true
        state.serverMissing -> "Lokale Prüfung (Server noch ohne FCM)" to true
        state.registeredToken == state.token && !state.hasFcm -> "Lokale Prüfung (Server ohne FCM-Schlüssel)" to true
        else -> "Lokale Prüfung (Anmeldung beim Server fehlgeschlagen)" to false
    }
}
