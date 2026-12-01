package ch.rolfwalker.wetter.notify.push

import ch.rolfwalker.wetter.core.api.Http
import ch.rolfwalker.wetter.core.api.PushApi
import ch.rolfwalker.wetter.core.model.CoreJson
import ch.rolfwalker.wetter.core.model.NotifyPrefs
import kotlinx.serialization.Serializable
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.booleanOrNull
import kotlinx.serialization.json.intOrNull
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.Request
import okhttp3.RequestBody.Companion.toRequestBody
import java.io.IOException

/** A place as push-api stores it (iOS `PushPlace`). */
@Serializable
data class PushPlace(val latitude: Double, val longitude: Double, val name: String, val timezone: String? = null)

/** push-api answered with a non-2xx status; [message] is its `{ error, hint }` text like iOS `PushAPI.errorMessage`. */
class PushApiException(val status: Int, message: String, private val hasErrorBody: Boolean = false) : IOException(message) {
    /**
     * The server does not know the endpoint yet (FCM not deployed): 404/405 without push-api's JSON `error` (a known
     * route answers e.g. 404 `{ error: "Dieses Gerät ist nicht angemeldet" }`).
     */
    val endpointMissing: Boolean get() = (status == 404 || status == 405) && !hasErrorBody
}

/** Server record of this device (`POST /v1/fcm-devices/status`). */
data class FcmDeviceStatus(
    val registered: Boolean,
    val lastSuccessAt: String? = null,
    val lastError: String? = null,
    val lastErrorAt: String? = null,
    val failures: Int? = null,
    val placeName: String? = null,
)

/** The FCM endpoints of push-api (contract: docs/server/FCM.md). */
object FcmApi {
    const val APP_ID = "ch.rolfwalker.wetter"

    @Serializable
    private data class RegisterBody(
        val token: String,
        val clientId: String,
        val appId: String = APP_ID,
        val preferences: NotifyPrefs,
        val place: PushPlace? = null,
    )

    @Serializable
    private data class TokenBody(val token: String, val clientId: String)

    /** Registers (or refreshes) the token; returns `hasFcm`. */
    suspend fun register(token: String, clientId: String, prefs: NotifyPrefs, place: PushPlace?): Boolean {
        val body = CoreJson.encodeToString(RegisterBody.serializer(), RegisterBody(token, clientId, APP_ID, prefs, place))
        val reply = send("/v1/fcm-devices", "POST", body)
        return (reply["hasFcm"] as? JsonPrimitive)?.booleanOrNull ?: false
    }

    suspend fun unregister(token: String, clientId: String) {
        send("/v1/fcm-devices", "DELETE", tokenBody(token, clientId))
    }

    suspend fun status(token: String, clientId: String): FcmDeviceStatus {
        val r = send("/v1/fcm-devices/status", "POST", tokenBody(token, clientId))
        fun s(k: String) = (r[k] as? JsonPrimitive)?.takeIf { it.isString }?.content?.ifEmpty { null }
        return FcmDeviceStatus(
            registered = (r["registered"] as? JsonPrimitive)?.booleanOrNull ?: false,
            lastSuccessAt = s("lastSuccessAt"),
            lastError = s("lastError"),
            lastErrorAt = s("lastErrorAt"),
            failures = (r["failures"] as? JsonPrimitive)?.intOrNull,
            placeName = s("placeName"),
        )
    }

    /** «Testmitteilung vom Server»: push to this device only. */
    suspend fun test(token: String, clientId: String) {
        send("/v1/fcm-devices/test", "POST", tokenBody(token, clientId))
    }

    private fun tokenBody(token: String, clientId: String) = CoreJson.encodeToString(TokenBody.serializer(), TokenBody(token, clientId))

    private suspend fun send(path: String, method: String, json: String): JsonObject {
        val request = Request.Builder()
            .url(PushApi.baseUrl.trimEnd('/') + path)
            .header("Accept", "application/json")
            .method(method, json.toRequestBody("application/json".toMediaType()))
            .build()
        val (code, text) = Http.withTimeoutSeconds(20.0) {
            Http.execute(request) { it.code to Http.decodeUtf8(it.body.bytes()) }
        }
        if (code !in 200..299) {
            val message = errorMessage(text, code)
            throw PushApiException(code, message, hasErrorBody = message != "Push-API $code")
        }
        return runCatching { CoreJson.parseToJsonElement(text) as? JsonObject }.getOrNull() ?: JsonObject(emptyMap())
    }

    /** `{ error, hint }` → "error. hint"; anything else → "Push-API 502". */
    fun errorMessage(text: String, status: Int): String {
        val o = runCatching { CoreJson.parseToJsonElement(text) as? JsonObject }.getOrNull()
        val error = (o?.get("error") as? JsonPrimitive)?.takeIf { it.isString }?.content?.ifEmpty { null }
        val hint = (o?.get("hint") as? JsonPrimitive)?.takeIf { it.isString }?.content?.ifEmpty { null }
        return when {
            error != null && hint != null -> "$error. $hint"
            error != null -> error
            else -> "Push-API $status"
        }
    }
}
