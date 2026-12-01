package ch.rolfwalker.wetter.notify.push

import android.content.Context
import android.util.Log
import androidx.work.Constraints
import androidx.work.CoroutineWorker
import androidx.work.ExistingWorkPolicy
import androidx.work.NetworkType
import androidx.work.OneTimeWorkRequestBuilder
import androidx.work.WorkManager
import androidx.work.WorkerParameters
import ch.rolfwalker.wetter.BuildConfig
import ch.rolfwalker.wetter.core.CoreEnv
import ch.rolfwalker.wetter.core.api.Http
import ch.rolfwalker.wetter.core.model.CoreJson
import ch.rolfwalker.wetter.core.model.NotifyPrefs
import ch.rolfwalker.wetter.core.store.NotifyPrefsStore
import ch.rolfwalker.wetter.core.store.Preferences
import ch.rolfwalker.wetter.notify.NotifyCheck
import ch.rolfwalker.wetter.notify.NotifyWork
import com.google.android.gms.tasks.Task
import com.google.firebase.messaging.FirebaseMessaging
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.suspendCancellableCoroutine
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import kotlinx.coroutines.withTimeout
import java.io.IOException
import java.security.MessageDigest
import java.time.Instant
import java.util.Locale
import kotlin.coroutines.resume
import kotlin.coroutines.resumeWithException

/** [PushState] in the app's SharedPreferences. */
object PushStore {
    private const val TOKEN = "fcm.token"
    private const val REG_TOKEN = "fcm.registeredToken"
    private const val REG_KEY = "fcm.registeredKey"
    private const val REG_AT = "fcm.registeredAt"
    private const val HAS_FCM = "fcm.hasFcm"
    private const val MISSING = "fcm.serverMissing"
    private const val ERROR = "fcm.lastError"
    private const val ERROR_AT = "fcm.lastErrorAt"
    private const val ATTEMPT_KEY = "fcm.attemptKey"
    private const val ATTEMPT_AT = "fcm.attemptAt"
    private const val LAST_PUSH = "fcm.lastPushAt"
    private const val LAST_PUSH_RESULT = "fcm.lastPushResult"

    private val prefs get() = CoreEnv.prefs

    private fun instant(key: String): Instant? = prefs.getLong(key, 0).takeIf { it > 0 }?.let { Instant.ofEpochMilli(it) }

    fun load(): PushState = PushState(
        token = prefs.getString(TOKEN, null),
        registeredToken = prefs.getString(REG_TOKEN, null),
        registeredKey = prefs.getString(REG_KEY, null),
        registeredAt = instant(REG_AT),
        hasFcm = prefs.getBoolean(HAS_FCM, false),
        serverMissing = prefs.getBoolean(MISSING, false),
        lastError = prefs.getString(ERROR, null),
        lastErrorAt = instant(ERROR_AT),
        attemptKey = prefs.getString(ATTEMPT_KEY, null),
        attemptAt = instant(ATTEMPT_AT),
    )

    fun save(s: PushState) {
        prefs.edit()
            .putString(TOKEN, s.token)
            .putString(REG_TOKEN, s.registeredToken)
            .putString(REG_KEY, s.registeredKey)
            .putLong(REG_AT, s.registeredAt?.toEpochMilli() ?: 0)
            .putBoolean(HAS_FCM, s.hasFcm)
            .putBoolean(MISSING, s.serverMissing)
            .putString(ERROR, s.lastError)
            .putLong(ERROR_AT, s.lastErrorAt?.toEpochMilli() ?: 0)
            .putString(ATTEMPT_KEY, s.attemptKey)
            .putLong(ATTEMPT_AT, s.attemptAt?.toEpochMilli() ?: 0)
            .apply()
    }

    fun update(block: (PushState) -> PushState): PushState = synchronized(this) { block(load()).also { save(it) } }

    /** Last server notice received (diagnostics). */
    val lastPushAt: Instant? get() = instant(LAST_PUSH)
    val lastPushResult: String? get() = prefs.getString(LAST_PUSH_RESULT, null)

    fun recordPush(at: Instant, result: String) {
        prefs.edit().putLong(LAST_PUSH, at.toEpochMilli()).putString(LAST_PUSH_RESULT, result).apply()
    }
}

/**
 * Registration of this device at push-api for FCM (iOS `PushController`): token + clientId + preferences + own
 * place. Re-sent when token, preferences or place change; removed when every topic is off.
 */
object PushRegistrar {
    private const val TAG = "WetterFCM"
    private const val SYNC_WORK = "fcm-sync"
    private val lock = Mutex()

    /** Preferences as the server gets them: the single «Pollenwarnung» switch drives the server's pollen topic. */
    fun serverPrefs(): NotifyPrefs = NotifyPrefsStore.load().copy(pollen = Preferences.pollenAlerts)

    fun anyTopic(p: NotifyPrefs = serverPrefs()): Boolean =
        p.rainSoon || p.warnings || p.frost || p.uv || p.air || p.dailyBrief || p.forecastChange || p.pollen

    /** The own place (same as the local check), with time zone when known. */
    fun place(): PushPlace {
        val p = NotifyCheck.ownPlace()
        return PushPlace(p.latitude, p.longitude, p.name, p.timezone)
    }

    /** Fingerprint of what the server has to know; place rounded like push-api's `locationKey` (2 decimals). */
    fun key(token: String, prefs: NotifyPrefs, place: PushPlace): String {
        val raw = listOf(
            token,
            CoreJson.encodeToString(NotifyPrefs.serializer(), prefs),
            String.format(Locale.ROOT, "%.2f,%.2f", place.latitude, place.longitude),
            place.name,
            place.timezone ?: "",
        ).joinToString("|")
        return MessageDigest.getInstance("SHA-256").digest(raw.toByteArray()).joinToString("") { "%02x".format(it) }
    }

    /** Server push is carrying the notices right now (the local check then leaves them out). */
    fun isServerActive(): Boolean =
        CoreEnv.isInitialized && PushRoute.delivery(PushStore.load(), anyTopic()) == PushRoute.Delivery.SERVER

    /** Sync in the background as soon as there is network (app start, new token, place change). */
    fun requestSync(context: Context) {
        if (!BuildConfig.HAS_FIREBASE) return
        val request = OneTimeWorkRequestBuilder<PushSyncWorker>()
            .setConstraints(Constraints.Builder().setRequiredNetworkType(NetworkType.CONNECTED).build())
            .build()
        WorkManager.getInstance(context).enqueueUniqueWork(SYNC_WORK, ExistingWorkPolicy.REPLACE, request)
    }

    /** New token from [WetterMessagingService.onNewToken]. */
    fun onNewToken(context: Context, token: String) {
        PushStore.update { it.copy(token = token) }
        Log.i(TAG, "new token ${shortToken(token)}")
        requestSync(context)
    }

    fun shortToken(token: String?): String = when {
        token == null -> "–"
        BuildConfig.DEBUG -> token
        else -> token.take(12) + "…"
    }

    private suspend fun <T> Task<T>.await(): T = suspendCancellableCoroutine { cont ->
        addOnCompleteListener { t ->
            val e = t.exception
            when {
                e != null -> cont.resumeWithException(e)
                t.isCanceled -> cont.resumeWithException(IOException("abgebrochen"))
                else -> cont.resume(t.result)
            }
        }
    }

    /** The FCM token, or an error text (no Play services, Firebase not configured, offline). */
    suspend fun fetchToken(): Result<String> {
        if (!BuildConfig.HAS_FIREBASE) return Result.failure(IllegalStateException("App ohne Firebase gebaut"))
        return try {
            val token = withTimeout(20_000) { FirebaseMessaging.getInstance().token.await() }
            Result.success(token)
        } catch (e: kotlinx.coroutines.TimeoutCancellationException) {
            Result.failure(IOException("Zeitüberschreitung beim Token"))
        } catch (e: Exception) {
            if (Http.isCancellation(e)) throw e
            Result.failure(e)
        }
    }

    private fun describe(e: Throwable): String {
        val m = e.message.orEmpty()
        return when {
            e is IllegalStateException && m.contains("FirebaseApp") -> "Firebase nicht eingerichtet"
            m.contains("SERVICE_NOT_AVAILABLE") || m.contains("MISSING_INSTANCEID_SERVICE") -> "Google-Play-Dienste nicht verfügbar"
            m.contains("AUTHENTICATION_FAILED") -> "Google-Konto/Play-Dienste: Anmeldung fehlgeschlagen"
            e is PushApiException -> m
            e is IOException -> "Netzwerk: ${m.ifEmpty { e.javaClass.simpleName }}"
            else -> m.ifEmpty { e.javaClass.simpleName }
        }
    }

    /**
     * Fetches the token and registers / unregisters as needed. Returns a short German result (diagnostics). The
     * WorkManager plan follows the outcome (local check on or off).
     */
    suspend fun sync(context: Context, force: Boolean = false): String = lock.withLock {
        val ctx = context.applicationContext
        val result = withContext(Dispatchers.IO) { syncLocked(force) }
        Log.i(TAG, "sync: $result")
        NotifyWork.schedule(ctx)
        result
    }

    private suspend fun syncLocked(force: Boolean): String {
        val now = Instant.now()
        val tokenResult = fetchToken()
        val token = tokenResult.getOrElse { e ->
            val text = describe(e)
            Log.w(TAG, "token: $text", e)
            PushStore.update { it.copy(lastError = text, lastErrorAt = now) }
            return "Kein FCM-Token: $text"
        }
        val before = PushStore.update { it.copy(token = token) }
        if (before.registeredToken == null || before.token != token) Log.i(TAG, "token ${shortToken(token)}")
        val prefs = serverPrefs()
        val any = anyTopic(prefs)
        val place = place()
        val key = key(token, prefs, place)
        val clientId = NotifyPrefsStore.clientId
        return when (PushRoute.action(before, key, any, now, force)) {
            PushRoute.Action.NONE -> if (any) "Unverändert" else "Nichts eingeschaltet"
            PushRoute.Action.UNREGISTER -> {
                val old = before.registeredToken ?: token
                try {
                    FcmApi.unregister(old, clientId)
                } catch (e: Exception) {
                    if (Http.isCancellation(e)) throw e
                    if (e !is PushApiException || !e.endpointMissing) Log.w(TAG, "unregister", e)
                }
                PushStore.update { it.copy(registeredToken = null, registeredKey = null, registeredAt = null) }
                "Abgemeldet (alle Meldungen aus)"
            }
            PushRoute.Action.REGISTER -> try {
                val hasFcm = FcmApi.register(token, clientId, prefs, place)
                PushStore.update {
                    it.copy(
                        registeredToken = token, registeredKey = key, registeredAt = now, hasFcm = hasFcm,
                        serverMissing = false, lastError = null, lastErrorAt = null, attemptKey = key, attemptAt = now,
                    )
                }
                if (hasFcm) "Angemeldet, Server-Push aktiv" else "Angemeldet, aber Server ohne FCM-Schlüssel"
            } catch (e: Exception) {
                if (Http.isCancellation(e)) throw e
                val missing = e is PushApiException && e.endpointMissing
                val text = if (missing) "Server noch ohne FCM" else describe(e)
                Log.w(TAG, "register: $text")
                PushStore.update {
                    if (missing) {
                        it.copy(serverMissing = true, hasFcm = false, registeredToken = null, registeredKey = null,
                            lastError = text, lastErrorAt = now, attemptKey = key, attemptAt = now)
                    } else if (e is PushApiException) {
                        it.copy(lastError = text, lastErrorAt = now, attemptKey = key, attemptAt = now)
                    } else {
                        // Network: no throttle, the worker retries.
                        it.copy(lastError = text, lastErrorAt = now)
                    }
                }
                "Anmeldung fehlgeschlagen: $text"
            }
        }
    }
}

/** Background registration (needs network; retried with backoff on network errors). */
class PushSyncWorker(context: Context, params: WorkerParameters) : CoroutineWorker(context, params) {
    override suspend fun doWork(): Result {
        if (!CoreEnv.isInitialized) CoreEnv.init(applicationContext)
        return try {
            val result = PushRegistrar.sync(applicationContext)
            if (result.startsWith("Anmeldung fehlgeschlagen: Netzwerk") && runAttemptCount < 3) Result.retry() else Result.success()
        } catch (e: Exception) {
            if (Http.isCancellation(e)) throw e
            Log.w("WetterFCM", "sync worker", e)
            Result.success()
        }
    }
}
