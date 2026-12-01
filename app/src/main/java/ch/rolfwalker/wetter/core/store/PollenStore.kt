package ch.rolfwalker.wetter.core.store

import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import ch.rolfwalker.wetter.core.api.Http
import ch.rolfwalker.wetter.core.logic.PollenReport
import ch.rolfwalker.wetter.core.logic.SwissPollen
import ch.rolfwalker.wetter.core.model.Place
import kotlinx.coroutines.async
import kotlinx.coroutines.coroutineScope
import java.time.Duration
import java.time.Instant

/**
 * Swiss pollen measurements for the place on screen. [report] is null outside Switzerland (no station within
 * [SwissPollen.MAX_DISTANCE_KM]) or when the files cannot be loaded; the air card then keeps its model rows.
 * Main thread; [fetchReport] is the stateless variant for workers and widgets.
 */
class PollenStore {
    var report: PollenReport? by mutableStateOf(null)
        private set
    var loading: Boolean by mutableStateOf(false)
        private set

    private var loadedKey: String? = null
    private var loadedAt: Instant? = null
    private var token = 0

    suspend fun load(place: Place) {
        val near = SwissPollen.nearestStation(place.latitude, place.longitude)
        if (near == null) {
            report = null
            loadedKey = null
            return
        }
        val key = near.station.abbr
        val at = loadedAt
        if (loadedKey == key && at != null && Duration.between(at, Instant.now()) < TTL && report != null) return
        token += 1
        val mine = token
        loading = true
        try {
            val next = fetchReport(place) ?: throw IllegalStateException()
            if (mine != token) return
            report = next
            loadedKey = key
            loadedAt = Instant.now()
        } catch (e: Exception) {
            if (Http.isCancellation(e)) throw e
            if (mine == token && loadedKey != key) report = null
        } finally {
            if (mine == token) loading = false
        }
    }

    companion object {
        private val TTL: Duration = Duration.ofMinutes(30)

        /** Report of the station nearest to [place], or null (outside CH). Network errors are thrown. */
        suspend fun fetchReport(place: Place): PollenReport? = coroutineScope {
            val near = SwissPollen.nearestStation(place.latitude, place.longitude) ?: return@coroutineScope null
            val hourly = async { Http.text(SwissPollen.hourlyUrl(near.station)) }
            val daily = async { Http.text(SwissPollen.dailyUrl(near.station)) }
            SwissPollen.report(near.station, near.km, hourly.await(), daily.await())
        }
    }
}
