package ch.rolfwalker.wetter.ui.screens.radar

import android.content.Context
import android.graphics.ColorMatrix
import android.graphics.ColorMatrixColorFilter
import android.view.MotionEvent
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.toArgb
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.viewinterop.AndroidView
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleEventObserver
import androidx.lifecycle.compose.LocalLifecycleOwner
import ch.rolfwalker.wetter.BuildConfig
import ch.rolfwalker.wetter.core.api.MapBounds
import ch.rolfwalker.wetter.core.api.RadarFrame
import ch.rolfwalker.wetter.core.api.SatelliteFrame
import ch.rolfwalker.wetter.core.api.WindPoint
import ch.rolfwalker.wetter.core.model.Place
import ch.rolfwalker.wetter.ui.theme.IconTone
import org.osmdroid.config.Configuration
import org.osmdroid.events.DelayedMapListener
import org.osmdroid.events.MapListener
import org.osmdroid.events.ScrollEvent
import org.osmdroid.events.ZoomEvent
import org.osmdroid.tileprovider.tilesource.TileSourceFactory
import org.osmdroid.util.GeoPoint
import org.osmdroid.views.CustomZoomButtonsController
import org.osmdroid.views.MapView
import java.io.File

/** Everything the map shows, as plain values (iOS `RadarMapState`). */
data class RadarMapState(
    val place: Place,
    val dark: Boolean,
    val host: String,
    /** Frame of the radar layer, null while Regen is off. */
    val rainFrame: RadarFrame?,
    /** Frame preloaded for the animation. */
    val nextRainFrame: RadarFrame?,
    val infraredFrame: SatelliteFrame?,
    val showLightning: Boolean,
    val showWind: Boolean,
    val showCape: Boolean,
    val windPoints: List<WindPoint>,
)

/** Lets the zoom buttons drive the map. */
class RadarMapController {
    internal var map: MapView? = null
    fun zoom(delta: Int) {
        val m = map ?: return
        if (delta > 0) m.controller.zoomIn() else m.controller.zoomOut()
    }
}

private class RadarLayers(context: Context) {
    val density = context.resources.displayMetrics.density
    val infrared = RemoteTileOverlay(maxZoom = 7, alpha = 0.38f)
    val rain = RemoteTileOverlay(maxZoom = 7, alpha = 0.62f)
    var lightning: RemoteTileOverlay? = null
    val markers = RadarMarkerOverlay(density)
    var placeKey: String? = null
    var dark: Boolean? = null
}

/** One-time osmdroid setup: user agent (OSM tile policy) and a private tile cache. */
private fun configureOsmdroid(context: Context) {
    val config = Configuration.getInstance()
    if (config.userAgentValue == BuildConfig.APPLICATION_ID + "/" + BuildConfig.VERSION_NAME) return
    config.load(context, context.getSharedPreferences("osmdroid", Context.MODE_PRIVATE))
    config.userAgentValue = BuildConfig.APPLICATION_ID + "/" + BuildConfig.VERSION_NAME
    config.osmdroidBasePath = File(context.cacheDir, "osmdroid")
    config.osmdroidTileCache = File(context.cacheDir, "osmdroid/tiles")
}

/** Base map tint: desaturated OSM by day, inverted and dimmed at night (like the grey Esri canvas of iOS). */
private fun baseFilter(dark: Boolean): ColorMatrixColorFilter {
    val matrix = ColorMatrix().apply { setSaturation(if (dark) 0.15f else 0.35f) }
    if (dark) {
        val invert = ColorMatrix(
            floatArrayOf(
                -0.78f, 0f, 0f, 0f, 225f,
                0f, -0.78f, 0f, 0f, 228f,
                0f, 0f, -0.78f, 0f, 236f,
                0f, 0f, 0f, 1f, 0f,
            ),
        )
        matrix.postConcat(invert)
    }
    return ColorMatrixColorFilter(matrix)
}

/**
 * The radar map (osmdroid): OpenStreetMap base tiles, RainViewer radar and infrared, EUMETSAT lightning WMS,
 * wind arrows, CAPE blobs and the place marker. [onBounds] reports the visible section (debounced by the map).
 */
@Composable
fun RadarMap(
    state: RadarMapState,
    controller: RadarMapController,
    onBounds: (MapBounds) -> Unit,
    onLightningTile: (Boolean) -> Unit,
    modifier: Modifier = Modifier,
) {
    val context = LocalContext.current
    val lifecycle = LocalLifecycleOwner.current.lifecycle
    val layers = remember { RadarLayers(context) }
    val boundsCallback = rememberUpdatedState(onBounds)
    val markerColors = MarkerColors(
        windCalm = IconTone.WIND.color(state.dark).toArgb(),
        windFresh = IconTone.RAIN.color(state.dark).toArgb(),
        windStrong = IconTone.THERMO.color(state.dark).toArgb(),
        halo = if (state.dark) 0xFF0F1115.toInt() else 0xFFFFFFFF.toInt(),
        placeTint = if (state.dark) 0xFF60CDFF.toInt() else 0xFF005FB8.toInt(),
        labelFill = if (state.dark) 0xE6282A2F.toInt() else 0xEBFFFFFF.toInt(),
        labelText = if (state.dark) 0xFFE2E2E9.toInt() else 0xFF191C20.toInt(),
    )

    val mapView = remember {
        configureOsmdroid(context)
        MapView(context).apply {
            setTileSource(TileSourceFactory.MAPNIK)
            setMultiTouchControls(true)
            zoomController.setVisibility(CustomZoomButtonsController.Visibility.NEVER)
            isTilesScaledToDpi = true
            isHorizontalMapRepetitionEnabled = false
            isVerticalMapRepetitionEnabled = false
            minZoomLevel = 4.0
            maxZoomLevel = 13.0
            setScrollableAreaLimitLatitude(MapView.getTileSystem().maxLatitude, MapView.getTileSystem().minLatitude, 0)
            getController().setZoom(INITIAL_ZOOM)
            getController().setCenter(GeoPoint(state.place.latitude, state.place.longitude))
            overlays.add(layers.infrared)
            overlays.add(layers.rain)
            overlays.add(layers.markers)
            // Keep the parent page from scrolling while the map is dragged.
            setOnTouchListener { v, event ->
                if (event.actionMasked == MotionEvent.ACTION_DOWN) v.parent?.requestDisallowInterceptTouchEvent(true)
                false
            }
        }
    }
    controller.map = mapView

    DisposableEffect(lifecycle) {
        val observer = LifecycleEventObserver { _, event ->
            when (event) {
                Lifecycle.Event.ON_RESUME -> mapView.onResume()
                Lifecycle.Event.ON_PAUSE -> mapView.onPause()
                else -> Unit
            }
        }
        lifecycle.addObserver(observer)
        mapView.onResume()
        val listener = DelayedMapListener(object : MapListener {
            override fun onScroll(event: ScrollEvent?): Boolean = report()
            override fun onZoom(event: ZoomEvent?): Boolean = report()
            fun report(): Boolean {
                val box = mapView.boundingBox
                boundsCallback.value(MapBounds(south = box.latSouth, north = box.latNorth, west = box.lonWest, east = box.lonEast))
                return false
            }
        }, 120)
        mapView.addMapListener(listener)
        mapView.addOnFirstLayoutListener { _, _, _, _, _ ->
            val box = mapView.boundingBox
            boundsCallback.value(MapBounds(south = box.latSouth, north = box.latNorth, west = box.lonWest, east = box.lonEast))
        }
        onDispose {
            lifecycle.removeObserver(observer)
            mapView.removeMapListener(listener)
            mapView.onPause()
            mapView.onDetach()
            controller.map = null
        }
    }

    AndroidView(
        factory = { mapView },
        modifier = modifier,
        update = { map ->
            if (layers.dark != state.dark) {
                layers.dark = state.dark
                map.overlayManager.tilesOverlay.setColorFilter(baseFilter(state.dark))
                map.overlayManager.tilesOverlay.loadingBackgroundColor = if (state.dark) 0xFF1D2024.toInt() else 0xFFECEFF5.toInt()
                map.overlayManager.tilesOverlay.loadingLineColor = if (state.dark) 0xFF282A2F.toInt() else 0xFFE0E3EA.toInt()
            }
            val rain = state.rainFrame
            val next = state.nextRainFrame
            layers.rain.setLayer(
                rain?.let { state.host + it.path }, rain?.let { RemoteTileOverlay.rain(state.host, it.path) },
                next?.let { state.host + it.path }, next?.let { RemoteTileOverlay.rain(state.host, it.path) },
            )
            val ir = state.infraredFrame
            layers.infrared.setLayer(ir?.let { state.host + it.path }, ir?.let { RemoteTileOverlay.infrared(state.host, it.path) })

            if (state.showLightning && layers.lightning == null) {
                val overlay = RemoteTileOverlay(maxZoom = 10, alpha = RADAR_LIGHTNING_OPACITY, onResult = onLightningTile)
                overlay.setLayer("lightning", RemoteTileOverlay.lightning)
                map.overlays.add(map.overlays.indexOf(layers.markers), overlay)
                layers.lightning = overlay
            } else if (!state.showLightning) {
                layers.lightning?.let { map.overlays.remove(it); it.onDetach(map) }
                layers.lightning = null
            }

            val markers = layers.markers
            markers.colors = markerColors
            markers.windPoints = state.windPoints
            markers.showWind = state.showWind
            markers.showCape = state.showCape
            markers.placeName = state.place.name
            val point = GeoPoint(state.place.latitude, state.place.longitude)
            markers.place = point
            val key = state.place.key
            if (layers.placeKey != null && layers.placeKey != key) {
                map.controller.animateTo(point, maxOf(map.zoomLevelDouble, INITIAL_ZOOM), 600L)
            }
            layers.placeKey = key
            map.invalidate()
        },
    )
}

private const val INITIAL_ZOOM = 8.0
private val RADAR_LIGHTNING_OPACITY = ch.rolfwalker.wetter.core.api.RadarApi.LightningWms.OPACITY.toFloat()
