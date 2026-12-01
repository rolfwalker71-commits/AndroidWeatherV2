package ch.rolfwalker.wetter.core.store

import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import ch.rolfwalker.wetter.core.api.Http
import ch.rolfwalker.wetter.core.api.WeatherApi
import ch.rolfwalker.wetter.core.model.Place
import ch.rolfwalker.wetter.core.model.WeatherBundle

/**
 * Commute destination, its weather and load state — port of `commute.svelte.ts`. One shared instance keeps the
 * destination weather while the Pendeln sheet is closed and reopened. Main thread.
 */
class CommuteStore {
    var destination: Place? by mutableStateOf(PlaceStore.loadCommuteDestination())
        private set
    var bundle: WeatherBundle? by mutableStateOf(null)
        private set
    var loading: Boolean by mutableStateOf(false)
        private set
    var error: String? by mutableStateOf(null)
        private set

    /** `setCommuteDestination`: persists the destination (`null` removes it). */
    fun updateDestination(place: Place?) {
        destination = place
        PlaceStore.saveCommuteDestination(place)
    }

    /** "Ziel entfernen": drops the destination together with its weather and any stale error. */
    fun clear() {
        updateDestination(null)
        bundle = null
        error = null
    }

    /** `loadCommute`: weather of the destination for the given origin (the place on screen). */
    suspend fun load(origin: Place) {
        val dest = destination
        if (dest == null) {
            bundle = null
            return
        }
        if (PlaceStore.samePlace(origin, dest)) {
            bundle = null
            error = "Ziel ist derselbe Ort."
            return
        }
        loading = true
        error = null
        try {
            val fetched = WeatherApi.fetchWeatherLite(dest)
            // A newer destination or a removal while the request was in flight wins.
            val current = destination
            if (current != null && PlaceStore.samePlace(current, dest)) bundle = fetched
        } catch (e: Exception) {
            if (Http.isCancellation(e)) {
                loading = false
                throw e
            }
            error = "Zielwetter nicht verfügbar."
        }
        loading = false
    }
}
