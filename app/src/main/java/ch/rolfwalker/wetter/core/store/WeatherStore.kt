package ch.rolfwalker.wetter.core.store

import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateMapOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.lifecycle.DefaultLifecycleObserver
import androidx.lifecycle.LifecycleOwner
import androidx.lifecycle.ProcessLifecycleOwner
import ch.rolfwalker.wetter.core.api.Http
import ch.rolfwalker.wetter.core.api.RequestTimeoutException
import ch.rolfwalker.wetter.core.api.WeatherApi
import ch.rolfwalker.wetter.core.logic.PlaceTime
import ch.rolfwalker.wetter.core.logic.Proactivity
import ch.rolfwalker.wetter.core.logic.ProactivityNotice
import ch.rolfwalker.wetter.core.model.Place
import ch.rolfwalker.wetter.core.model.WeatherBundle
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.delay
import kotlinx.coroutines.isActive
import kotlinx.coroutines.joinAll
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import kotlin.coroutines.coroutineContext
import java.time.Duration
import java.time.Instant

/**
 * App-wide weather state — port of `WeatherStore.swift` (`weather.svelte.ts`). All properties are Compose
 * state; read and call from the main thread. [bundle] is only ever a bundle of [place]: the current one, the
 * cached one, or null while loading. Reach the single instance through `WetterApp.instance.weatherStore`.
 */
class WeatherStore(
    private val location: LocationService = LocationService(),
) {
    var place: Place by mutableStateOf(Place.BERN)
        private set
    var bundle: WeatherBundle? by mutableStateOf(null)
        private set
    var favorites: List<Place> by mutableStateOf(emptyList())
        private set
    var recents: List<Place> by mutableStateOf(emptyList())
        private set
    var loading: Boolean by mutableStateOf(false)
        private set
    var locating: Boolean by mutableStateOf(false)
        private set
    var error: String? by mutableStateOf(null)
        private set
    var stale: Boolean by mutableStateOf(false)
        private set
    var proactivity: ProactivityNotice? by mutableStateOf(null)
        private set

    /** Ticks every 30 s while the app is in the foreground so relative labels ("vor 5 Min.") stay fresh. */
    var now: Instant by mutableStateOf(Instant.now())
        private set

    /** Light bundles / error texts of the Favoriten page, keyed by [PlaceStore.favoriteKey]. */
    val favoriteBundles: MutableMap<String, WeatherBundle> = mutableStateMapOf()
    val favoriteErrors: MutableMap<String, String> = mutableStateMapOf()
    var favoritesLoading: Boolean by mutableStateOf(false)
        private set

    /** The user's own place (GPS, else home / fallback). Browsing other cities never starts ongoing notifications. */
    var ownPlace: Place? by mutableStateOf(null)
        private set

    /** [ownPlace] comes from the device location (not the home / last-place fallback). */
    var ownIsGPS: Boolean by mutableStateOf(false)
        private set

    /** How the shown place relates to the user: where they are, their home, or a place picked from search / favourites. */
    enum class PlaceRole { GPS, HOME, LAST, OTHER, UNKNOWN }

    val placeRole: PlaceRole
        get() {
            // The own place is only known once the first location lookup (or its fallback) has finished.
            val own = ownPlace ?: return PlaceRole.UNKNOWN
            if (PlaceStore.samePlace(own, place)) {
                if (ownIsGPS) return PlaceRole.GPS
                // Without location the own place is the home place, else the last place shown.
                val home = PlaceStore.loadHomePlace()
                return if (home != null && PlaceStore.samePlace(home, own)) PlaceRole.HOME else PlaceRole.LAST
            }
            return PlaceRole.OTHER
        }

    val isOffline: Boolean get() = error?.startsWith("Offline") ?: false
    val isLocationDenied: Boolean get() = location.isDenied
    val locationService: LocationService get() = location

    /** Called after every successful full load (ongoing notification, widgets). `isOwnPlace` as in iOS. */
    private val bundleListeners = mutableListOf<(WeatherBundle, Boolean) -> Unit>()

    fun addBundleListener(listener: (bundle: WeatherBundle, isOwnPlace: Boolean) -> Unit) {
        bundleListeners += listener
    }

    /** Main-thread scope of the store; lives as long as the process. */
    val scope: CoroutineScope = CoroutineScope(SupervisorJob() + Dispatchers.Main.immediate)

    private var loadJob: Job? = null
    private var loadToken = 0
    private val favoriteJobs = HashMap<String, Job>()
    private var clockJob: Job? = null
    private var started = false

    companion object {
        val AUTO_REFRESH_INTERVAL: Duration = Duration.ofMinutes(15)
        private const val CLOCK_TICK_MS = 30_000L
    }

    // region Lifecycle

    /** `hydrateFromCache`: favourites, recents and the last place from disk (before any network). */
    suspend fun hydrate() {
        val (favs, rec, last) = withContext(Dispatchers.IO) {
            Triple(PlaceStore.loadFavorites().filter { PlaceStore.isUsable(it) }, PlaceStore.loadRecent(), PlaceStore.loadLastPlace())
        }
        favorites = favs
        recents = rec
        if (last != null && PlaceStore.isUsable(last)) showPlace(last)
    }

    /** App start: show cached data, locate, keep the clock and auto refresh running while in the foreground. Idempotent. */
    fun start() {
        if (started) return
        started = true
        ProcessLifecycleOwner.get().lifecycle.addObserver(object : DefaultLifecycleObserver {
            override fun onStart(owner: LifecycleOwner) = becameActive()
            override fun onStop(owner: LifecycleOwner) = stopClock()
        })
        scope.launch {
            hydrate()
            locateUser()
        }
    }

    /** `startAutoRefresh`: clock tick plus refresh when the bundle is older than 15 min. */
    private fun startClock() {
        clockJob?.cancel()
        now = Instant.now()
        clockJob = scope.launch {
            while (isActive) {
                delay(CLOCK_TICK_MS)
                tick()
            }
        }
    }

    private fun stopClock() {
        clockJob?.cancel()
        clockJob = null
    }

    fun tick() {
        now = Instant.now()
        refreshIfDue()
    }

    /** Foreground return: refresh when stale (`visibilitychange`), restart the clock. */
    fun becameActive() {
        startClock()
        tick()
    }

    private fun refreshIfDue() {
        if (loading || locating) return
        val at = bundle?.fetchedAt?.let { PlaceTime.parseInstant(it) } ?: return
        if (Duration.between(at, Instant.now()) < AUTO_REFRESH_INTERVAL) return
        scope.launch { loadPlace(place, recent = false) }
    }

    // endregion
    // region Place switching

    private suspend fun showPlace(next: Place) {
        place = next
        val current = bundle
        if (current != null && PlaceStore.samePlace(current.place, next)) return
        val cached = withContext(Dispatchers.IO) { PlaceStore.loadCachedBundle(next) }
        if (!PlaceStore.samePlace(place, next)) return
        if (cached != null) {
            bundle = WeatherApi.emptyExtras(cached)
            stale = true
            proactivity = withContext(Dispatchers.IO) { Proactivity.loadProactivityNotice(next) }
        } else {
            bundle = null
            stale = false
            proactivity = null
        }
    }

    /** Fire-and-forget [loadPlace] for click handlers. */
    fun select(next: Place, recent: Boolean = true) {
        scope.launch { loadPlace(next, recent) }
    }

    /** Shows [next] (cached bundle first), fetches the full bundle and returns when this load has finished. */
    suspend fun loadPlace(next: Place, recent: Boolean = true) {
        loadJob?.cancel()
        loadToken += 1
        val token = loadToken
        loading = true
        error = null
        if (recent) recents = withContext(Dispatchers.IO) { PlaceStore.pushRecent(next) }
        showPlace(next)
        withContext(Dispatchers.IO) { PlaceStore.saveLastPlace(next) }

        val job = scope.launch {
            try {
                val fetched = WeatherApi.fetchWeather(next)
                if (loadToken != token || !PlaceStore.samePlace(fetched.place, place)) return@launch
                bundle = fetched
                stale = false
                proactivity = withContext(Dispatchers.IO) {
                    PlaceStore.saveCachedBundle(fetched)
                    Proactivity.applyProactivity(next, fetched)
                }
                val own = ownPlace?.let { PlaceStore.samePlace(it, fetched.place) } ?: false
                bundleListeners.forEach { it(fetched, own) }
            } catch (e: Exception) {
                if (Http.isCancellation(e)) throw e
                if (loadToken != token) return@launch
                val current = bundle
                if (current != null && PlaceStore.samePlace(current.place, next)) {
                    stale = true
                    proactivity = withContext(Dispatchers.IO) { Proactivity.loadProactivityNotice(next) }
                    error = "Offline — zuletzt gespeicherte Daten."
                } else {
                    error = "Wetterdaten konnten nicht geladen werden."
                }
            } finally {
                if (loadToken == token) loading = false
            }
        }
        loadJob = job
        job.join()
    }

    suspend fun refresh() = loadPlace(place, recent = false)

    // endregion
    // region Location

    private suspend fun loadFallbackPlace(reason: String) {
        val (home, last) = withContext(Dispatchers.IO) { PlaceStore.loadHomePlace() to PlaceStore.loadLastPlace() }
        val fallback = home ?: last ?: Place.BERN
        withContext(Dispatchers.IO) { PlaceStore.saveWidgetPlace(fallback, isCurrentLocation = false) }
        ownPlace = fallback
        ownIsGPS = false
        loadPlace(fallback, recent = false)
        if (home != null && PlaceStore.samePlace(fallback, home)) {
            error = "$reason Home-Ort ${home.name}."
        } else if (home == null && last == null) {
            error = "$reason Fallback Bern."
        }
    }

    /** Locates the device, reverse-geocodes and loads it; falls back to home / last place / Bern. */
    suspend fun locateUser() {
        locating = true
        try {
            val position = location.requestOnce()
            val resolved = WeatherApi.reverseGeocode(position.latitude, position.longitude)
            // Widgets follow the device location, like "Mein Standort" in Apple Weather.
            withContext(Dispatchers.IO) { PlaceStore.saveWidgetPlace(resolved, isCurrentLocation = true) }
            ownPlace = resolved
            ownIsGPS = true
            loadPlace(resolved, recent = false)
        } catch (e: Exception) {
            if (Http.isCancellation(e)) throw e
            loadFallbackPlace("Standort nicht verfügbar.")
        } finally {
            locating = false
        }
    }

    /** Fire-and-forget [locateUser]. */
    fun locate() {
        scope.launch { locateUser() }
    }

    /** Back to the user's own place (location, else the home / last place). */
    suspend fun showOwnPlace() {
        val own = ownPlace
        if (own != null && ownIsGPS) loadPlace(own, recent = false) else locateUser()
    }

    // endregion
    // region Favourites

    fun isFavorite(candidate: Place): Boolean = favorites.any { PlaceStore.samePlace(it, candidate) }

    fun toggleFavorite(candidate: Place) {
        favorites = PlaceStore.toggleFavorite(candidate, favorites)
    }

    /** `loadFavoriteHeroes`: light bundles for the Favoriten page, reusing fresh ones. */
    suspend fun loadFavoriteHeroes() {
        val places = favorites.filter { PlaceStore.isUsable(it) }
        val wanted = places.map { PlaceStore.favoriteKey(it) }.toSet()
        favoriteBundles.keys.retainAll(wanted)
        favoriteErrors.keys.retainAll(wanted)
        favoriteJobs.keys.filter { it !in wanted }.forEach { favoriteJobs.remove(it)?.cancel() }
        if (places.isEmpty()) {
            favoritesLoading = false
            return
        }
        val current = bundle
        if (current != null) {
            places.firstOrNull { PlaceStore.samePlace(it, current.place) }?.let {
                val key = PlaceStore.favoriteKey(it)
                favoriteBundles[key] = current
                favoriteErrors.remove(key)
            }
        }
        favoritesLoading = true
        places.mapNotNull { loadOneFavoriteHero(it) }.joinAll()
        favoritesLoading = favoriteJobs.values.any { it.isActive }
    }

    private fun loadOneFavoriteHero(target: Place): Job? {
        val key = PlaceStore.favoriteKey(target)
        favoriteJobs[key]?.let { return it }
        val cached = favoriteBundles[key]
        val at = cached?.fetchedAt?.let { PlaceTime.parseInstant(it) }
        if (at != null && Duration.between(at, Instant.now()) < AUTO_REFRESH_INTERVAL) return null
        val job = scope.launch {
            try {
                val hero = Http.withTimeoutSeconds(WeatherApi.FAVORITE_FETCH_TIMEOUT) { WeatherApi.fetchWeatherHero(target) }
                favoriteBundles[key] = hero
                favoriteErrors.remove(key)
            } catch (e: Exception) {
                if (Http.isCancellation(e) && e !is RequestTimeoutException) throw e
                if (favoriteBundles[key] == null) favoriteErrors[key] = "Wetterdaten konnten nicht geladen werden."
            } finally {
                if (favoriteJobs[key] === coroutineContext[Job]) favoriteJobs.remove(key)
            }
        }
        if (job.isActive) favoriteJobs[key] = job
        return job
    }

    // endregion
}
