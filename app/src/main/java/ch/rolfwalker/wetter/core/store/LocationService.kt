package ch.rolfwalker.wetter.core.store

import android.Manifest
import android.annotation.SuppressLint
import android.content.Context
import android.content.pm.PackageManager
import android.location.Location
import android.location.LocationManager
import android.os.Build
import android.os.CancellationSignal
import android.os.SystemClock
import androidx.core.content.ContextCompat
import androidx.core.location.LocationManagerCompat
import ch.rolfwalker.wetter.core.CoreEnv
import kotlinx.coroutines.suspendCancellableCoroutine
import kotlinx.coroutines.withTimeoutOrNull
import java.util.concurrent.Executor
import kotlin.coroutines.resume

/** Location failures with the PWA's wording. */
sealed class LocationException(message: String) : Exception(message) {
    class Denied : LocationException("Standortzugriff nicht erlaubt.")
    class Timeout : LocationException("Standort nicht verfügbar.")
    class Failed(message: String) : LocationException(message)
}

data class Coordinates(val latitude: Double, val longitude: Double)

/**
 * One-shot device location through the platform `LocationManager` (no Play services): low accuracy, 8 s timeout,
 * fixes up to 5 min old are accepted. Asking for the permission is the UI's job (Activity result API); call
 * [markPermissionAsked] afterwards so [status] can tell "not asked yet" from "denied".
 */
class LocationService(private val context: Context = CoreEnv.context) {
    enum class Status { NOT_DETERMINED, GRANTED, DENIED }

    companion object {
        const val TIMEOUT_MS = 8_000L
        const val MAXIMUM_AGE_MS = 5 * 60 * 1000L
        private const val ASKED_KEY = "weather.locationAsked"
    }

    private val manager: LocationManager? get() = context.getSystemService(LocationManager::class.java)

    val hasPermission: Boolean
        get() = ContextCompat.checkSelfPermission(context, Manifest.permission.ACCESS_COARSE_LOCATION) == PackageManager.PERMISSION_GRANTED ||
            ContextCompat.checkSelfPermission(context, Manifest.permission.ACCESS_FINE_LOCATION) == PackageManager.PERMISSION_GRANTED

    val status: Status
        get() = when {
            hasPermission -> Status.GRANTED
            CoreEnv.prefs.getBoolean(ASKED_KEY, false) -> Status.DENIED
            else -> Status.NOT_DETERMINED
        }

    val isDenied: Boolean get() = status == Status.DENIED

    /** Location services switched off in the system settings. */
    val isLocationEnabled: Boolean get() = manager?.let { LocationManagerCompat.isLocationEnabled(it) } ?: false

    fun markPermissionAsked() = CoreEnv.prefs.edit().putBoolean(ASKED_KEY, true).apply()

    private fun providers(m: LocationManager): List<String> {
        val candidates = buildList {
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) add(LocationManager.FUSED_PROVIDER)
            add(LocationManager.NETWORK_PROVIDER)
            add(LocationManager.GPS_PROVIDER)
        }
        val all = m.allProviders
        return candidates.filter { it in all && runCatching { m.isProviderEnabled(it) }.getOrDefault(false) }
    }

    private fun ageMs(location: Location): Long =
        (SystemClock.elapsedRealtimeNanos() - location.elapsedRealtimeNanos) / 1_000_000

    /** Current position. Throws [LocationException]. */
    @SuppressLint("MissingPermission")
    suspend fun requestOnce(): Coordinates {
        if (!hasPermission) throw LocationException.Denied()
        val m = manager ?: throw LocationException.Failed("Standort nicht verfügbar.")
        val providers = providers(m)
        if (providers.isEmpty()) throw LocationException.Timeout()

        providers.mapNotNull { runCatching { m.getLastKnownLocation(it) }.getOrNull() }
            .filter { ageMs(it) <= MAXIMUM_AGE_MS }
            .minByOrNull { ageMs(it) }
            ?.let { return Coordinates(it.latitude, it.longitude) }

        val fix = withTimeoutOrNull(TIMEOUT_MS) { currentLocation(m, providers.first()) }
            ?: throw LocationException.Timeout()
        return Coordinates(fix.latitude, fix.longitude)
    }

    @SuppressLint("MissingPermission")
    private suspend fun currentLocation(m: LocationManager, provider: String): Location? =
        suspendCancellableCoroutine { cont ->
            val signal = CancellationSignal()
            cont.invokeOnCancellation { signal.cancel() }
            val direct = Executor { it.run() }
            try {
                LocationManagerCompat.getCurrentLocation(m, provider, signal, direct) { location ->
                    if (cont.isActive) cont.resume(location)
                }
            } catch (e: SecurityException) {
                if (cont.isActive) cont.resume(null)
            }
        }
}
