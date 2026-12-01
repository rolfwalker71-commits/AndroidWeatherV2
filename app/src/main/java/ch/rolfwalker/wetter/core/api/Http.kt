package ch.rolfwalker.wetter.core.api

import ch.rolfwalker.wetter.core.model.CoreJson
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.suspendCancellableCoroutine
import kotlinx.coroutines.withTimeout
import kotlinx.serialization.DeserializationStrategy
import okhttp3.Call
import okhttp3.Callback
import okhttp3.OkHttpClient
import okhttp3.Request
import okhttp3.Response
import java.io.IOException
import java.util.concurrent.TimeUnit
import kotlin.coroutines.resume
import kotlin.coroutines.resumeWithException

/** Error text identical to the PWA's `getJson` (`Anfrage fehlgeschlagen (status)`). */
class HttpStatusException(val status: Int) : IOException("Anfrage fehlgeschlagen ($status)")

/** Thrown when a per-request budget ran out (`HTTP.withTimeout`). */
class RequestTimeoutException : IOException("Zeitüberschreitung")

/** Thin `fetch` equivalent shared by all services (OkHttp + coroutines, cancellable). */
object Http {
    /** Replaceable so tests can serve recorded responses. */
    var client: OkHttpClient = OkHttpClient.Builder()
        .callTimeout(30, TimeUnit.SECONDS)
        .readTimeout(30, TimeUnit.SECONDS)
        .build()

    /** Body bytes of a GET request; non-2xx throws [HttpStatusException]. */
    suspend fun bytes(url: String, headers: Map<String, String> = emptyMap()): ByteArray {
        val request = Request.Builder().url(url).apply { headers.forEach { (k, v) -> header(k, v) } }.build()
        return execute(request) { response ->
            if (!response.isSuccessful) throw HttpStatusException(response.code)
            response.body.bytes()
        }
    }

    suspend fun text(url: String, headers: Map<String, String> = emptyMap()): String =
        decodeUtf8(bytes(url, headers))

    suspend fun <T> json(
        deserializer: DeserializationStrategy<T>,
        url: String,
        headers: Map<String, String> = emptyMap(),
    ): T = CoreJson.decodeFromString(deserializer, text(url, headers))

    /** Runs a raw request; [block] reads the response on OkHttp's thread. */
    suspend fun <T> execute(request: Request, block: (Response) -> T): T =
        suspendCancellableCoroutine { cont ->
            val call = client.newCall(request)
            cont.invokeOnCancellation { call.cancel() }
            call.enqueue(object : Callback {
                override fun onFailure(call: Call, e: IOException) {
                    if (!cont.isCancelled) cont.resumeWithException(e)
                }

                override fun onResponse(call: Call, response: Response) {
                    val result = runCatching { response.use(block) }
                    result.fold({ cont.resume(it) }, { cont.resumeWithException(it) })
                }
            })
        }

    /** Runs [block], throwing [RequestTimeoutException] after [seconds] (the store's AbortController + timer). */
    suspend fun <T> withTimeoutSeconds(seconds: Double, block: suspend () -> T): T =
        try {
            withTimeout((seconds * 1000).toLong()) { block() }
        } catch (e: kotlinx.coroutines.TimeoutCancellationException) {
            throw RequestTimeoutException()
        }

    /** True for coroutine cancellation (the PWA's `AbortError`). */
    fun isCancellation(error: Throwable): Boolean = error is CancellationException

    /** `TextDecoder('utf-8')`: lossy decode, leading BOM dropped. */
    fun decodeUtf8(bytes: ByteArray): String {
        val text = String(bytes, Charsets.UTF_8)
        return if (text.startsWith('﻿')) text.substring(1) else text
    }
}

/** Query-string builder that mirrors `URL.searchParams.set` (form-urlencoding, insertion order). */
class QueryUrl private constructor(private val base: String, private val items: List<Pair<String, String>>) {
    constructor(base: String) : this(base, emptyList())

    fun set(name: String, value: String): QueryUrl = QueryUrl(base, items.filter { it.first != name } + (name to value))

    fun remove(name: String): QueryUrl = QueryUrl(base, items.filter { it.first != name })

    override fun toString(): String =
        if (items.isEmpty()) base else base + "?" + items.joinToString("&") { "${encode(it.first)}=${encode(it.second)}" }

    companion object {
        /** application/x-www-form-urlencoded: unreserved `*-._` plus alphanumerics, space as `+`. */
        fun encode(value: String): String {
            val out = StringBuilder()
            for (b in value.toByteArray(Charsets.UTF_8)) {
                val c = b.toInt() and 0xff
                when {
                    c in 'a'.code..'z'.code || c in 'A'.code..'Z'.code || c in '0'.code..'9'.code ||
                        c == '*'.code || c == '-'.code || c == '.'.code || c == '_'.code -> out.append(c.toChar())
                    c == ' '.code -> out.append('+')
                    else -> out.append('%').append(String.format("%02X", c))
                }
            }
            return out.toString()
        }
    }
}

/** `String(number)` as JavaScript prints it (`8` instead of `8.0`), for URL parameters. */
fun jsNumberString(value: Double): String {
    if (value == 0.0) return "0"
    if (value.isFinite() && value == Math.rint(value) && kotlin.math.abs(value) < 1e15) return value.toLong().toString()
    return value.toString()
}
