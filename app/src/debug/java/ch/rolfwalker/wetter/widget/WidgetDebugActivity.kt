package ch.rolfwalker.wetter.widget

import android.app.Activity
import android.appwidget.AppWidgetManager
import android.content.ComponentName
import android.graphics.Bitmap
import android.os.Bundle
import android.util.Log
import android.view.View
import android.widget.FrameLayout
import androidx.compose.ui.unit.DpSize
import androidx.compose.ui.unit.dp
import androidx.glance.ExperimentalGlanceApi
import androidx.glance.appwidget.GlanceAppWidget
import androidx.glance.appwidget.compose
import ch.rolfwalker.wetter.core.CoreEnv
import ch.rolfwalker.wetter.core.model.Place
import ch.rolfwalker.wetter.core.store.PlaceStore
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.io.File

/**
 * Debug helper (debug builds only).
 * - `--es pin <weather_small|weather_medium|weather_large|moon|lock_rect|lock_circle>`: ask the launcher to pin it.
 * - `--ez refresh true`: re-render all widgets; `--ez fetch true`: fetch now.
 * - `--es fav "Name,lat,lon"`: add a favourite.
 * - `--ez snap true [--es focus WIND] [--es mode cycle] [--es place "Name,lat,lon"] [--ez sky true]
 *   [--es only weather_360x164,weather_353x115]`: fetch, then render every widget at several sizes into
 *   PNGs under files/snaps (offscreen, no launcher needed).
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
        if (intent.getBooleanExtra("snap", false)) {
            val focus = intent.getStringExtra("focus") ?: WidgetFocus.AUTOMATIC.name
            val mode = intent.getStringExtra("mode") ?: WidgetConf.MODE_OWN
            val at = intent.getStringExtra("place")?.split(",")?.takeIf { it.size == 3 }
            WidgetConfStore.debugOverride = if (at != null) {
                WidgetConf(mode = WidgetConf.MODE_FAV, focus = focus, favName = at[0], favLat = at[1].toDouble(), favLon = at[2].toDouble())
            } else {
                WidgetConf(mode = mode, focus = focus)
            }
            if (intent.hasExtra("sky")) ch.rolfwalker.wetter.core.store.Preferences.widgetSkyColor = intent.getBooleanExtra("sky", false)
            Widgets.scope.launch {
                try {
                    snap(focus)
                } catch (e: Throwable) {
                    Log.e("WidgetDebug", "snap failed", e)
                    File(File(filesDir, "snaps").apply { mkdirs() }, "done").writeText("failed: $e")
                } finally {
                    WidgetConfStore.debugOverride = null
                    withContext(Dispatchers.Main) { finish() }
                }
            }
            return
        }
        finish()
    }

    @OptIn(ExperimentalGlanceApi::class)
    private suspend fun snap(tag: String) {
        val place = WidgetPlaces.resolve(this, WidgetConfStore.load(this, 0))
        withContext(Dispatchers.IO) {
            WidgetRepo.fetch(place, force = false)
            WidgetRepo.fetchPollen(place, force = false)
        }
        WidgetArt.clear()
        Widgets.tick.intValue++
        val dir = File(filesDir, "snaps").apply { mkdirs() }
        val jobs: List<Triple<String, GlanceAppWidget, List<DpSize>>> = listOf(
            Triple("weather", WeatherMediumWidget(), listOf(
                DpSize(110.dp, 110.dp), DpSize(170.dp, 170.dp), DpSize(250.dp, 110.dp), DpSize(330.dp, 180.dp),
                DpSize(250.dp, 260.dp), DpSize(330.dp, 380.dp), DpSize(330.dp, 440.dp),
                DpSize(353.dp, 115.dp), DpSize(360.dp, 150.dp), DpSize(360.dp, 164.dp), DpSize(378.dp, 173.dp), DpSize(353.dp, 190.dp), DpSize(353.dp, 265.dp), DpSize(353.dp, 340.dp),
            )),
            Triple("moon", MoonWidget(), listOf(DpSize(110.dp, 110.dp), DpSize(170.dp, 170.dp), DpSize(330.dp, 160.dp), DpSize(330.dp, 380.dp), DpSize(250.dp, 260.dp))),
            Triple("lockrect", LockRectWidget(), listOf(DpSize(180.dp, 60.dp), DpSize(250.dp, 70.dp))),
            Triple("lockcircle", LockCircleWidget(), listOf(DpSize(60.dp, 60.dp), DpSize(80.dp, 80.dp))),
        )
        val only = intent.getStringExtra("only")?.split(",")
        for ((name, widget, sizes) in jobs) {
            for (size in sizes) {
                if (only != null && "${name}_${size.width.value.toInt()}x${size.height.value.toInt()}" !in only) continue
                val rv = widget.compose(this, size = size)
                val density = resources.displayMetrics.density
                val w = (size.width.value * density).toInt()
                val h = (size.height.value * density).toInt()
                val bmp = withContext(Dispatchers.Main) {
                    val parent = FrameLayout(this@WidgetDebugActivity)
                    val view = rv.apply(this@WidgetDebugActivity, parent)
                    parent.addView(view, FrameLayout.LayoutParams(w, h))
                    parent.measure(View.MeasureSpec.makeMeasureSpec(w, View.MeasureSpec.EXACTLY), View.MeasureSpec.makeMeasureSpec(h, View.MeasureSpec.EXACTLY))
                    parent.layout(0, 0, w, h)
                    val b = Bitmap.createBitmap(w, h, Bitmap.Config.ARGB_8888)
                    b.eraseColor(0xFF808080.toInt())
                    parent.draw(android.graphics.Canvas(b))
                    b
                }
                File(dir, "${name}_${tag}_${size.width.value.toInt()}x${size.height.value.toInt()}.png").outputStream().use {
                    bmp.compress(Bitmap.CompressFormat.PNG, 100, it)
                }
            }
        }
        File(dir, "done").writeText("ok")
        Log.i("WidgetDebug", "snaps written to $dir")
    }
}
