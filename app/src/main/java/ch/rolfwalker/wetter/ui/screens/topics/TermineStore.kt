package ch.rolfwalker.wetter.ui.screens.topics

import android.location.Geocoder
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import ch.rolfwalker.wetter.core.CoreEnv
import ch.rolfwalker.wetter.core.api.Http
import ch.rolfwalker.wetter.core.api.WeatherApi
import ch.rolfwalker.wetter.core.logic.EventSummary
import ch.rolfwalker.wetter.core.logic.EventWeather
import ch.rolfwalker.wetter.core.model.Place
import ch.rolfwalker.wetter.core.model.WeatherBundle
import ch.rolfwalker.wetter.core.store.CalendarEvent
import ch.rolfwalker.wetter.core.store.CalendarService
import ch.rolfwalker.wetter.core.store.PlaceStore
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import java.time.Duration
import java.time.Instant
import java.util.Locale

/** One calendar event together with the weather at its place and time. */
data class TermineItem(
    val event: CalendarEvent,
    /** Where the weather was taken: the event's own location, else the user's place. */
    val placeName: String,
    /** True when [placeName] comes from the event rather than the default place. */
    val ownLocation: Boolean,
    /** null while the forecast does not reach that far or could not be loaded. */
    val summary: EventSummary?,
)

/**
 * Calendar events of the next days with their weather (iOS `TermineStore`). Android calendars carry no
 * coordinates, so locations are geocoded (platform `Geocoder`, else the Open-Meteo place search). Main thread.
 */
object TermineStore {
    const val HORIZON_DAYS = 7
    private const val MAX_ITEMS = 25
    private const val MAX_GEOCODES = 12
    private val BUNDLE_TTL: Duration = Duration.ofMinutes(15)

    val calendar = CalendarService()
    var access by mutableStateOf(calendar.access)
        private set
    var items by mutableStateOf<List<TermineItem>>(emptyList())
        private set
    var loading by mutableStateOf(false)
        private set

    private val bundles = HashMap<String, Pair<WeatherBundle, Instant>>()
    private val geocoded = HashMap<String, Place?>()
    private var token = 0

    /** After the permission dialog: remember it was asked, then load. */
    suspend fun permissionAnswered(defaultPlace: Place, defaultBundle: WeatherBundle?) {
        calendar.markPermissionAsked()
        load(defaultPlace, defaultBundle)
    }

    fun refreshAccess() {
        access = calendar.access
    }

    suspend fun load(defaultPlace: Place, defaultBundle: WeatherBundle?) {
        access = calendar.access
        token += 1
        val mine = token
        if (access != CalendarService.Access.GRANTED) {
            items = emptyList()
            return
        }
        loading = true
        try {
            val events = calendar.upcoming(HORIZON_DAYS).take(MAX_ITEMS)
            var geocodes = 0
            val resolved = ArrayList<Pair<CalendarEvent, Place?>>()
            for (event in events) {
                val text = event.locationText
                val place = coordinatePlace(event) ?: if (text != null && looksLikeAddress(text)) {
                    val cached = geocoded.containsKey(text)
                    if (!cached && geocodes >= MAX_GEOCODES) {
                        null
                    } else {
                        if (!cached) geocodes += 1
                        geocode(text)
                    }
                } else {
                    null
                }
                resolved += event to place
                if (mine != token) return
            }
            val built = resolved.map { (event, place) ->
                val target = place ?: defaultPlace
                val bundle = bundle(target, defaultBundle)
                TermineItem(event, target.name, place != null, bundle?.let { EventWeather.summary(event.start, event.end, it) })
            }
            if (mine == token) items = built
        } finally {
            if (mine == token) loading = false
        }
    }

    private fun coordinatePlace(event: CalendarEvent): Place? {
        val lat = event.latitude ?: return null
        val lon = event.longitude ?: return null
        if (!lat.isFinite() || !lon.isFinite()) return null
        return Place(name = event.locationText?.lineSequence()?.firstOrNull() ?: "Terminort", latitude = lat, longitude = lon)
    }

    /** Online-meeting links and room names are not addresses. */
    private fun looksLikeAddress(text: String): Boolean {
        val lower = text.lowercase()
        val skip = listOf("http", "www.", "teams", "zoom", "meet.", "webex", "skype", "online", "telefon", "phone")
        if (skip.any { lower.contains(it) }) return false
        return text.length >= 4
    }

    @Suppress("DEPRECATION")
    private suspend fun geocode(text: String): Place? {
        if (geocoded.containsKey(text)) return geocoded[text]
        val found: Place? = try {
            val platform = if (Geocoder.isPresent()) {
                withContext(Dispatchers.IO) {
                    runCatching { Geocoder(CoreEnv.context, Locale.GERMAN).getFromLocationName(text, 1)?.firstOrNull() }.getOrNull()
                }?.let { a ->
                    val name = a.locality ?: a.featureName ?: text.substringBefore(',')
                    Place(name = name, latitude = a.latitude, longitude = a.longitude, countryCode = a.countryCode)
                }
            } else {
                null
            }
            platform ?: searchFallback(text)
        } catch (e: Exception) {
            if (Http.isCancellation(e)) throw e
            null
        }
        geocoded[text] = found
        return found
    }

    /** "Bahnhofstrasse 1, 8001 Zürich" → search "Zürich". */
    private suspend fun searchFallback(text: String): Place? {
        val part = text.split(',', '\n').map { it.trim() }.lastOrNull { it.isNotEmpty() } ?: return null
        val query = part.replace(Regex("^\\d{4,5}\\s+"), "").trim()
        if (query.length < 2) return null
        return WeatherApi.searchPlaces(query).firstOrNull()
    }

    private suspend fun bundle(place: Place, defaultBundle: WeatherBundle?): WeatherBundle? {
        if (defaultBundle != null && PlaceStore.samePlace(defaultBundle.place, place)) return defaultBundle
        val key = PlaceStore.favoriteKey(place)
        bundles[key]?.let { (b, at) -> if (Duration.between(at, Instant.now()) < BUNDLE_TTL) return b }
        val fetched = try {
            WeatherApi.fetchWeatherLite(place)
        } catch (e: Exception) {
            if (Http.isCancellation(e)) throw e
            return bundles[key]?.first
        }
        bundles[key] = fetched to Instant.now()
        return fetched
    }
}
