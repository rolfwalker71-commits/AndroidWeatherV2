package ch.rolfwalker.wetter.widget

import android.app.Activity
import android.appwidget.AppWidgetManager
import android.content.ComponentName
import android.os.Bundle
import ch.rolfwalker.wetter.core.CoreEnv
import ch.rolfwalker.wetter.core.store.PlaceStore
import ch.rolfwalker.wetter.core.model.Place

/**
 * Debug helper (debug builds only): `--es pin <weather_small|weather_medium|weather_large|moon|lock_rect|lock_circle>`
 * asks the launcher to pin that widget; `--ez refresh true` re-renders all widgets; `--es fav "Name,lat,lon"` adds a favourite.
 */
class WidgetDebugActivity : Activity() {
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        CoreEnv.init(this)
        intent.getStringExtra("fav")?.split(",")?.takeIf { it.size == 3 }?.let { (name, lat, lon) ->
            val place = Place(name = name, latitude = lat.toDouble(), longitude = lon.toDouble())
            PlaceStore.toggleFavorite(place, PlaceStore.loadFavorites())
        }
        val receiver = when (intent.getStringExtra("pin")) {
            "weather_small" -> WeatherSmallReceiver::class.java
            "weather_medium" -> WeatherMediumReceiver::class.java
            "weather_large" -> WeatherLargeReceiver::class.java
            "moon" -> MoonReceiver::class.java
            "lock_rect" -> LockRectReceiver::class.java
            "lock_circle" -> LockCircleReceiver::class.java
            else -> null
        }
        if (receiver != null) {
            val manager = AppWidgetManager.getInstance(this)
            if (manager.isRequestPinAppWidgetSupported) manager.requestPinAppWidget(ComponentName(this, receiver), null, null)
        }
        if (intent.getBooleanExtra("refresh", false)) WidgetSetup.refreshAll(this)
        if (intent.getBooleanExtra("fetch", false)) Widgets.requestFetch(this, force = true)
        finish()
    }
}
