package ch.rolfwalker.wetter.core.store

import ch.rolfwalker.wetter.core.CoreEnv
import ch.rolfwalker.wetter.core.model.CoreJson
import ch.rolfwalker.wetter.core.model.Place
import ch.rolfwalker.wetter.core.model.WeatherBundle
import kotlinx.serialization.KSerializer
import kotlinx.serialization.Serializable
import kotlinx.serialization.builtins.ListSerializer
import kotlinx.serialization.json.JsonArray
import java.io.File
import kotlin.math.abs

/** The place widgets and background checks follow: the device location, else the home / fallback place. */
@Serializable
data class WidgetPlace(
    val name: String,
    val latitude: Double,
    val longitude: Double,
    val isCurrentLocation: Boolean = false,
) {
    val place: Place get() = Place(name = name, latitude = latitude, longitude = longitude)
}

/**
 * Port of storage.ts (+ the commute destination of commute.svelte.ts): favourites, recents, home / last place in
 * SharedPreferences (same keys as iOS) and the per-place bundle cache as JSON in `noBackupFilesDir`.
 * Safe to call from any thread; the bundle cache does file I/O, so call it off the main thread.
 */
object PlaceStore {
    const val MAX_FAVORITES = 8
    const val MAX_RECENT = 6
    const val MAX_CACHED_BUNDLES = 6

    private const val FAVORITES_KEY = "weather.favorites"
    private const val LAST_PLACE_KEY = "weather.lastPlace"
    private const val RECENT_KEY = "weather.recent"
    private const val HOME_KEY = "weather.homePlace"
    private const val COMMUTE_KEY = "weather.commuteDest"
    private const val WIDGET_PLACE_KEY = "widget.place"

    private val bundleLock = Any()
    private val prefs get() = CoreEnv.prefs

    // region JSON in SharedPreferences

    private fun <T> read(serializer: KSerializer<T>, key: String): T? =
        prefs.getString(key, null)?.let { runCatching { CoreJson.decodeFromString(serializer, it) }.getOrNull() }

    /** Decodes element-wise so one corrupt entry does not drop the whole list. */
    private fun <T> readLossyList(serializer: KSerializer<T>, raw: String?): List<T> {
        val array = raw?.let { runCatching { CoreJson.parseToJsonElement(it) as? JsonArray }.getOrNull() } ?: return emptyList()
        return array.mapNotNull { runCatching { CoreJson.decodeFromJsonElement(serializer, it) }.getOrNull() }
    }

    private fun <T> write(serializer: KSerializer<T>, value: T, key: String) {
        prefs.edit().putString(key, CoreJson.encodeToString(serializer, value)).apply()
    }

    private val placeList = ListSerializer(Place.serializer())

    // endregion
    // region Places

    fun isUsable(place: Place): Boolean = place.latitude.isFinite() && place.longitude.isFinite()

    /** Same location within ~1 km (`samePlace`). */
    fun samePlace(a: Place, b: Place): Boolean = abs(a.latitude - b.latitude) < 0.01 && abs(a.longitude - b.longitude) < 0.01

    /** Key for maps of per-place data (`favoriteKey`); `invalid:<name>` for non-finite coordinates. */
    fun favoriteKey(place: Place): String = if (isUsable(place)) place.key else "invalid:${place.name}"

    fun loadFavorites(): List<Place> = readLossyList(Place.serializer(), prefs.getString(FAVORITES_KEY, null))

    fun saveFavorites(places: List<Place>) = write(placeList, places.take(MAX_FAVORITES), FAVORITES_KEY)

    /** Adds or removes [place] (newest first, max 8), persists and returns the new list. */
    fun toggleFavorite(place: Place, favorites: List<Place>): List<Place> {
        val exists = favorites.any { samePlace(it, place) }
        val next = if (exists) favorites.filterNot { samePlace(it, place) } else (listOf(place) + favorites).take(MAX_FAVORITES)
        saveFavorites(next)
        return next
    }

    fun loadLastPlace(): Place? = read(Place.serializer(), LAST_PLACE_KEY)

    fun saveLastPlace(place: Place) = write(Place.serializer(), place, LAST_PLACE_KEY)

    fun loadRecent(): List<Place> = readLossyList(Place.serializer(), prefs.getString(RECENT_KEY, null))

    /** Moves [place] to the front of the recents (max 6), persists and returns the new list. */
    fun pushRecent(place: Place): List<Place> {
        val next = (listOf(place) + loadRecent().filterNot { samePlace(it, place) }).take(MAX_RECENT)
        write(placeList, next, RECENT_KEY)
        return next
    }

    fun loadHomePlace(): Place? = read(Place.serializer(), HOME_KEY)?.takeIf { isUsable(it) }

    fun saveHomePlace(place: Place) = write(Place.serializer(), place, HOME_KEY)

    fun clearHomePlace() = prefs.edit().remove(HOME_KEY).apply()

    /** Commute destination ("Pendeln"). */
    fun loadCommuteDestination(): Place? = read(Place.serializer(), COMMUTE_KEY)

    fun saveCommuteDestination(place: Place?) {
        if (place != null) write(Place.serializer(), place, COMMUTE_KEY) else prefs.edit().remove(COMMUTE_KEY).apply()
    }

    /** Place for widgets and background work (iOS `WidgetBridge.setPlace`); Bern until the first location lookup. */
    fun loadWidgetPlace(): WidgetPlace =
        read(WidgetPlace.serializer(), WIDGET_PLACE_KEY) ?: WidgetPlace(Place.BERN.name, Place.BERN.latitude, Place.BERN.longitude)

    fun saveWidgetPlace(place: Place, isCurrentLocation: Boolean) =
        write(WidgetPlace.serializer(), WidgetPlace(place.name, place.latitude, place.longitude, isCurrentLocation), WIDGET_PLACE_KEY)

    // endregion
    // region Bundle cache

    private val bundlesFile: File get() = File(File(CoreEnv.context.noBackupFilesDir, "WeatherCache"), "bundles.json")

    private fun readBundles(): List<WeatherBundle> =
        readLossyList(WeatherBundle.serializer(), runCatching { bundlesFile.readText() }.getOrNull())
            .filter { isUsable(it.place) }

    private fun writeBundles(bundles: List<WeatherBundle>): Boolean = runCatching {
        val file = bundlesFile
        file.parentFile?.mkdirs()
        val tmp = File(file.parentFile, "bundles.json.tmp")
        tmp.writeText(CoreJson.encodeToString(ListSerializer(WeatherBundle.serializer()), bundles))
        tmp.renameTo(file) || (file.delete() && tmp.renameTo(file))
    }.getOrDefault(false)

    /** Cached bundle for exactly this place — never a bundle of some other place. */
    fun loadCachedBundle(place: Place?): WeatherBundle? {
        place ?: return null
        synchronized(bundleLock) { return readBundles().firstOrNull { samePlace(it.place, place) } }
    }

    /** All cached bundles, newest first (widgets showing favourites). */
    fun loadCachedBundles(): List<WeatherBundle> = synchronized(bundleLock) { readBundles() }

    /** Stores [bundle] as the newest cache entry (max 6 places); on write failure keeps at least this one. */
    fun saveCachedBundle(bundle: WeatherBundle) = synchronized(bundleLock) {
        val rest = readBundles().filterNot { samePlace(it.place, bundle.place) }
        if (!writeBundles((listOf(bundle) + rest).take(MAX_CACHED_BUNDLES))) writeBundles(listOf(bundle))
    }

    /** Remove every cached bundle (tests, reset). */
    fun clearCachedBundles() = synchronized(bundleLock) { bundlesFile.delete() }

    // endregion
}
