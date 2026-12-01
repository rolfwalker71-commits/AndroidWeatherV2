package ch.rolfwalker.wetter.ui.screens.radar

import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.graphics.Canvas
import android.graphics.Paint
import android.graphics.Path
import android.graphics.Point
import android.graphics.RectF
import android.util.LruCache
import ch.rolfwalker.wetter.core.api.CapeTone
import ch.rolfwalker.wetter.core.api.Http
import ch.rolfwalker.wetter.core.api.RadarApi
import ch.rolfwalker.wetter.core.api.WindPoint
import ch.rolfwalker.wetter.core.api.WindTone
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import org.osmdroid.util.GeoPoint
import org.osmdroid.views.MapView
import org.osmdroid.views.overlay.Overlay
import kotlin.math.PI
import kotlin.math.atan
import kotlin.math.floor
import kotlin.math.ln
import kotlin.math.max
import kotlin.math.min
import kotlin.math.roundToInt
import kotlin.math.sinh
import kotlin.math.tan

/** URL of one XYZ tile, or null when the layer has nothing to show. */
typealias TileUrl = (x: Int, y: Int, z: Int) -> String

/** Shared bitmap cache of the radar layers (RainViewer, infrared, lightning). */
private object TileCache {
    val bitmaps = object : LruCache<String, Bitmap>(24 * 1024 * 1024) {
        override fun sizeOf(key: String, value: Bitmap) = value.byteCount
    }
}

/**
 * XYZ raster layer drawn on top of the osmdroid base map (`L.tileLayer`). Tiles above [maxZoom] are scaled up
 * like Leaflet's `maxNativeZoom`. While a new [url] loads, the tiles of the previous one stay visible (no flicker
 * when playing); [prefetch] loads the next frame's tiles without drawing them.
 */
class RemoteTileOverlay(
    private val maxZoom: Int,
    alpha: Float,
    private val onResult: ((Boolean) -> Unit)? = null,
) : Overlay() {
    private var url: TileUrl? = null
    private var urlKey: String? = null
    private var prefetch: TileUrl? = null
    private var prefetchKey: String? = null
    private var previous: TileUrl? = null
    private var mapView: MapView? = null

    /** Shows the layer identified by [key] (null hides it); the previous one stays until the new tiles arrived. */
    fun setLayer(key: String?, tiles: TileUrl?, prefetchKey: String? = null, prefetchTiles: TileUrl? = null) {
        if (key != urlKey) {
            previous = if (key != null) url else null
            url = tiles
            urlKey = key
            mapView?.invalidate()
        }
        if (prefetchKey != this.prefetchKey) {
            this.prefetchKey = prefetchKey
            prefetch = prefetchTiles
        }
    }

    private val paint = Paint(Paint.FILTER_BITMAP_FLAG).apply { this.alpha = (alpha * 255).roundToInt() }
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Main.immediate)
    private val loading = HashSet<String>()
    private val failed = HashSet<String>()
    private val rect = RectF()
    private val p1 = Point()
    private val p2 = Point()

    override fun draw(canvas: Canvas, map: MapView, shadow: Boolean) {
        if (shadow) return
        mapView = map
        val template = url ?: return
        val projection = map.projection
        val z = min(maxZoom, max(0, projection.zoomLevel.roundToInt()))
        val n = 1 shl z
        val box = projection.boundingBox
        val x0 = lonToX(box.lonWest, n)
        val x1 = lonToX(box.lonEast, n)
        val y0 = latToY(box.latNorth, n)
        val y1 = latToY(box.latSouth, n)
        if ((x1 - x0 + 1) * (y1 - y0 + 1) > 120) return
        var stillMissing = false
        for (x in x0..x1) for (y in y0..y1) {
            projection.toPixels(GeoPoint(yToLat(y, n), xToLon(x, n)), p1)
            projection.toPixels(GeoPoint(yToLat(y + 1, n), xToLon(x + 1, n)), p2)
            rect.set(p1.x.toFloat(), p1.y.toFloat(), p2.x.toFloat(), p2.y.toFloat())
            val key = template(x, y, z)
            val bitmap = TileCache.bitmaps.get(key)
            if (bitmap != null) {
                canvas.drawBitmap(bitmap, null, rect, paint)
            } else {
                stillMissing = true
                request(key)
                previous?.let { old -> TileCache.bitmaps.get(old(x, y, z))?.let { canvas.drawBitmap(it, null, rect, paint) } }
            }
            prefetch?.let { request(it(x, y, z)) }
        }
        if (!stillMissing) previous = null
    }

    private fun request(key: String) {
        if (key in loading || key in failed || TileCache.bitmaps.get(key) != null) return
        loading += key
        scope.launch {
            val bitmap = try {
                val bytes = Http.bytes(key)
                withContext(Dispatchers.Default) { BitmapFactory.decodeByteArray(bytes, 0, bytes.size) }
            } catch (e: Exception) {
                if (Http.isCancellation(e)) throw e
                null
            }
            loading -= key
            if (bitmap != null) TileCache.bitmaps.put(key, bitmap) else failed += key
            onResult?.invoke(bitmap != null)
            mapView?.postInvalidate()
        }
    }

    override fun onDetach(mapView: MapView?) {
        scope.cancel()
        this.mapView = null
        super.onDetach(mapView)
    }

    companion object {
        private fun lonToX(lon: Double, n: Int) = floor((lon + 180) / 360 * n).toInt().coerceIn(0, n - 1)

        private fun latToY(lat: Double, n: Int): Int {
            val r = lat.coerceIn(-85.05112878, 85.05112878) * PI / 180
            return floor((1 - ln(tan(r) + 1 / kotlin.math.cos(r)) / PI) / 2 * n).toInt().coerceIn(0, n - 1)
        }

        private fun xToLon(x: Int, n: Int) = x.toDouble() / n * 360 - 180

        private fun yToLat(y: Int, n: Int) = atan(sinh(PI * (1 - 2.0 * y / n))) * 180 / PI

        /** RainViewer radar tiles of one frame path. */
        fun rain(host: String, path: String): TileUrl {
            val template = RadarApi.radarTileUrl(host, path)
            return { x, y, z -> RadarApi.fillTemplate(template, x, y, z) }
        }

        fun infrared(host: String, path: String): TileUrl {
            val template = RadarApi.infraredTileUrl(host, path)
            return { x, y, z -> RadarApi.fillTemplate(template, x, y, z) }
        }

        val lightning: TileUrl = { x, y, z -> RadarApi.LightningWms.tileUrl(x, y, z) }
    }
}

/** Colours of the map markers (light / dark map). */
data class MarkerColors(
    val windCalm: Int,
    val windFresh: Int,
    val windStrong: Int,
    val halo: Int,
    val placeTint: Int,
    val labelFill: Int,
    val labelText: Int,
)

/** Wind arrows, CAPE blobs and the place marker with its name (iOS `RadarAnnotations`). */
class RadarMarkerOverlay(private val density: Float) : Overlay() {
    var windPoints: List<WindPoint> = emptyList()
    var showWind = true
    var showCape = false
    var place: GeoPoint? = null
    var placeName: String = ""
    var colors = MarkerColors(0, 0, 0, 0, 0, 0, 0)

    private val fill = Paint(Paint.ANTI_ALIAS_FLAG).apply { style = Paint.Style.FILL }
    private val stroke = Paint(Paint.ANTI_ALIAS_FLAG).apply { style = Paint.Style.STROKE }
    private val text = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        textSize = 12 * density
        typeface = android.graphics.Typeface.DEFAULT_BOLD
    }
    private val arrow = Path()
    private val point = Point()
    private val rect = RectF()

    override fun draw(canvas: Canvas, map: MapView, shadow: Boolean) {
        if (shadow) return
        val projection = map.projection
        if (showCape) {
            for (p in windPoints) {
                val tone = RadarApi.capeTone(p.cape)
                if (tone == CapeTone.NONE) continue
                projection.toPixels(GeoPoint(p.latitude, p.longitude), point)
                fill.color = if (tone == CapeTone.STRONG) 0x47E65100 else 0x47F9A825
                canvas.drawCircle(point.x.toFloat(), point.y.toFloat(), (if (tone == CapeTone.STRONG) 10 else 7) * density, fill)
            }
        }
        if (showWind) {
            for (p in windPoints) {
                projection.toPixels(GeoPoint(p.latitude, p.longitude), point)
                drawArrow(canvas, point.x.toFloat(), point.y.toFloat(), p)
            }
        }
        place?.let { drawPlace(canvas, projection.toPixels(it, point)) }
    }

    private fun drawArrow(canvas: Canvas, cx: Float, cy: Float, p: WindPoint) {
        val d = density
        arrow.reset()
        arrow.moveTo(0f, -9.2f * d)
        arrow.lineTo(5.6f * d, 9.2f * d)
        arrow.lineTo(-5.6f * d, 9.2f * d)
        arrow.close()
        canvas.save()
        canvas.translate(cx, cy)
        canvas.rotate(p.direction.toFloat())
        stroke.color = colors.halo
        stroke.strokeWidth = 2 * d
        canvas.drawPath(arrow, stroke)
        fill.color = when (RadarApi.windTone(p.speed)) {
            WindTone.CALM -> colors.windCalm
            WindTone.FRESH -> colors.windFresh
            WindTone.STRONG -> colors.windStrong
        }
        canvas.drawPath(arrow, fill)
        canvas.restore()
    }

    private fun drawPlace(canvas: Canvas, at: Point) {
        val d = density
        val x = at.x.toFloat()
        val y = at.y.toFloat()
        val r = 8 * d
        fill.color = (colors.placeTint and 0x00FFFFFF) or (0xD9 shl 24)
        canvas.drawCircle(x, y, r, fill)
        stroke.color = colors.placeTint
        stroke.strokeWidth = 2 * d
        canvas.drawCircle(x, y, r - d, stroke)
        if (placeName.isEmpty()) return
        text.color = colors.labelText
        val w = text.measureText(placeName)
        val h = text.textSize
        val padX = 8 * d
        val padY = 3 * d
        val bottom = y - r - 2 * d
        rect.set(x - w / 2 - padX, bottom - h - 2 * padY, x + w / 2 + padX, bottom)
        fill.color = colors.labelFill
        canvas.drawRoundRect(rect, rect.height() / 2, rect.height() / 2, fill)
        canvas.drawText(placeName, x - w / 2, bottom - padY - text.descent(), text)
    }
}
