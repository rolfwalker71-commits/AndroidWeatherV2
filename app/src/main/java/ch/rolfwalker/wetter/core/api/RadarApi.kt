package ch.rolfwalker.wetter.core.api

import ch.rolfwalker.wetter.core.model.CoreJson
import kotlinx.serialization.Serializable
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonElement
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.contentOrNull
import kotlinx.serialization.json.doubleOrNull
import kotlinx.serialization.json.longOrNull
import java.io.IOException
import java.math.BigDecimal
import java.math.RoundingMode
import java.time.Instant
import java.time.ZoneId
import java.time.format.DateTimeFormatter
import kotlin.math.floor
import kotlin.math.pow
import kotlin.math.roundToInt

@Serializable
data class RadarFrame(val time: Long, val path: String, val kind: Kind) {
    @Serializable
    enum class Kind { PAST, NOWCAST }
}

@Serializable
data class SatelliteFrame(val time: Long, val path: String)

@Serializable
data class RadarCatalog(val host: String, val frames: List<RadarFrame>, val infrared: List<SatelliteFrame>)

@Serializable
data class WindPoint(
    val latitude: Double,
    val longitude: Double,
    val speed: Double,
    val gusts: Double,
    val direction: Double,
    val cape: Double?,
)

@Serializable
data class MapBounds(val south: Double, val north: Double, val west: Double, val east: Double)

enum class WindTone { CALM, FRESH, STRONG }

enum class CapeTone { NONE, FAIR, STRONG }

/** A timeline tick under the radar slider. */
data class RadarTick(val index: Int, val time: Long)

/** Port of radar.ts (data side): RainViewer catalog, tile URL templates, wind grid, lightning WMS. */
object RadarApi {
    private const val RAINVIEWER = "https://api.rainviewer.com/public/weather-maps.json"
    private const val MAX_WIND_POINTS = 70

    private fun JsonElement?.obj() = this as? JsonObject
    private fun JsonElement?.arr() = this as? JsonArray

    private fun entries(list: JsonArray?): List<Pair<Long, String>> = list.orEmpty().mapNotNull { el ->
        val o = el.obj() ?: return@mapNotNull null
        val time = (o["time"] as? JsonPrimitive)?.longOrNull ?: return@mapNotNull null
        val path = (o["path"] as? JsonPrimitive)?.contentOrNull ?: return@mapNotNull null
        if (time == 0L || path.isEmpty()) null else time to path
    }

    private fun takeFrames(list: JsonArray?, kind: RadarFrame.Kind): List<RadarFrame> {
        val seen = HashSet<Long>()
        return entries(list).filter { seen.add(it.first) }.map { RadarFrame(it.first, it.second, kind) }
    }

    suspend fun fetchCatalog(): RadarCatalog {
        val data = try {
            CoreJson.parseToJsonElement(Http.text(RAINVIEWER)).obj() ?: throw IOException()
        } catch (e: Exception) {
            if (Http.isCancellation(e)) throw e
            throw IOException("Radar-Katalog nicht verfügbar")
        }
        val radar = data["radar"].obj()
        val past = takeFrames(radar?.get("past").arr(), RadarFrame.Kind.PAST)
        val nowcast = takeFrames(radar?.get("nowcast").arr(), RadarFrame.Kind.NOWCAST)
        val infrared = entries(data["satellite"].obj()?.get("infrared").arr()).map { SatelliteFrame(it.first, it.second) }
        return RadarCatalog(
            host = (data["host"] as? JsonPrimitive)?.contentOrNull ?: "",
            frames = (past + nowcast).sortedBy { it.time },
            infrared = infrared,
        )
    }

    /** Index of the newest observed frame (nowcast frames excluded); last frame when only nowcast exists. */
    fun lastObservedIndex(frames: List<RadarFrame>): Int {
        val last = frames.indexOfLast { it.kind == RadarFrame.Kind.PAST }
        return if (last >= 0) last else maxOf(0, frames.size - 1)
    }

    fun ticks(frames: List<RadarFrame>, maxTicks: Int = 5): List<RadarTick> {
        if (frames.isEmpty()) return emptyList()
        val count = minOf(maxTicks, frames.size)
        if (count == 1) return listOf(RadarTick(0, frames[0].time))
        val seen = HashSet<Int>()
        return (0 until count).mapNotNull { i ->
            val index = floor((i * (frames.size - 1)).toDouble() / (count - 1) + 0.5).toInt()
            if (seen.add(index)) RadarTick(index, frames[index].time) else null
        }
    }

    /** "HH:mm" in the device zone (`Intl.DateTimeFormat('de-CH', { hour, minute })`). */
    fun formatTime(unix: Long, zone: ZoneId = ZoneId.systemDefault()): String =
        DateTimeFormatter.ofPattern("HH:mm").format(Instant.ofEpochSecond(unix).atZone(zone))

    /** Colorful Titan scheme, smoothed, snow separate. Max radar zoom is 7. Template with `{z}/{x}/{y}`. */
    fun radarTileUrl(host: String, path: String): String = "$host$path/256/{z}/{x}/{y}/4/1_1.png"

    /** RainViewer infrared, greyscale. */
    fun infraredTileUrl(host: String, path: String): String = "$host$path/256/{z}/{x}/{y}/0/0_0.png"

    /** Fills a template from [radarTileUrl] / [infraredTileUrl] for one tile. */
    fun fillTemplate(template: String, x: Int, y: Int, z: Int): String =
        template.replace("{z}", z.toString()).replace("{x}", x.toString()).replace("{y}", y.toString())

    /** `Number(value.toFixed(3))`: rounds the exact binary value half-up (away from zero). */
    private fun toFixed3(value: Double): Double = BigDecimal(value).setScale(3, RoundingMode.HALF_UP).toDouble()

    /** Fill the visible map with a regular grid, denser when zoomed in. */
    fun windGrid(bounds: MapBounds): Pair<List<Double>, List<Double>> {
        val west = bounds.west
        var east = bounds.east
        if (east < west) east += 360
        val latSpan = maxOf(0.08, bounds.north - bounds.south)
        val lonSpan = maxOf(0.08, east - west)
        var rows = minOf(8, maxOf(4, (latSpan / 0.28).roundToInt()))
        var cols = minOf(10, maxOf(5, (lonSpan / 0.28).roundToInt()))
        while (rows * cols > MAX_WIND_POINTS) if (cols >= rows) cols-- else rows--
        val lats = ArrayList<Double>()
        val lons = ArrayList<Double>()
        for (row in 0 until rows) {
            val lat = bounds.south + ((row + 0.5) / rows) * latSpan
            for (col in 0 until cols) {
                var lon = west + ((col + 0.5) / cols) * lonSpan
                if (lon > 180) lon -= 360
                lats += toFixed3(lat)
                lons += toFixed3(lon)
            }
        }
        return lats to lons
    }

    /** Current wind (and CAPE) on a grid covering [bounds]. */
    suspend fun fetchWindGrid(bounds: MapBounds): List<WindPoint> {
        val (lats, lons) = windGrid(bounds)
        val url = QueryUrl("https://api.open-meteo.com/v1/forecast")
            .set("latitude", lats.joinToString(",") { jsNumberString(it) })
            .set("longitude", lons.joinToString(",") { jsNumberString(it) })
            .set("current", "wind_speed_10m,wind_direction_10m,wind_gusts_10m,cape")
            .set("wind_speed_unit", "kmh")
            .set("models", "best_match")
        val root = try {
            CoreJson.parseToJsonElement(Http.text(url.toString()))
        } catch (e: Exception) {
            if (Http.isCancellation(e)) throw e
            throw IOException("Winddaten nicht verfügbar")
        }
        val points = when (root) {
            is JsonArray -> root.mapNotNull { it.obj() }
            is JsonObject -> listOf(root)
            else -> emptyList()
        }
        fun JsonObject?.num(k: String) = (this?.get(k) as? JsonPrimitive)?.doubleOrNull
        return points.mapNotNull { p ->
            val c = p["current"].obj() ?: return@mapNotNull null
            val lat = p.num("latitude") ?: return@mapNotNull null
            val lon = p.num("longitude") ?: return@mapNotNull null
            WindPoint(lat, lon, c.num("wind_speed_10m") ?: 0.0, c.num("wind_gusts_10m") ?: 0.0,
                c.num("wind_direction_10m") ?: 0.0, c.num("cape"))
        }
    }

    fun windTone(speed: Double): WindTone = when {
        speed >= 40 -> WindTone.STRONG
        speed >= 18 -> WindTone.FRESH
        else -> WindTone.CALM
    }

    fun capeTone(cape: Double?): CapeTone = when {
        cape == null || cape < 500 -> CapeTone.NONE
        cape >= 1500 -> CapeTone.STRONG
        else -> CapeTone.FAIR
    }

    /** EUMETSAT MTG Lightning Imager, accumulated flash area (public WMS). */
    object LightningWms {
        const val URL = "https://view.eumetsat.int/geoserver/wms"
        const val LAYERS = "mtg_fd:li_afa"
        const val STYLES = "mtg_li_afa"
        const val OPACITY = 0.62
        const val VERSION = "1.1.1"
        const val ATTRIBUTION = "Blitz EUMETSAT MTG LI"
        const val ATTRIBUTION_URL = "https://user.eumetsat.int/"

        /** GetMap URL for one XYZ web-mercator tile (what Leaflet's `L.tileLayer.wms` requests). */
        fun tileUrl(x: Int, y: Int, z: Int): String {
            val size = 20037508.342789244 * 2 / 2.0.pow(z)
            val minX = -20037508.342789244 + x * size
            val maxY = 20037508.342789244 - y * size
            val bbox = listOf(minX, maxY - size, minX + size, maxY)
                .joinToString(",") { String.format(java.util.Locale.ROOT, "%.6f", it) }
            return QueryUrl(URL)
                .set("service", "WMS").set("request", "GetMap").set("layers", LAYERS).set("styles", STYLES)
                .set("format", "image/png").set("transparent", "true").set("version", VERSION)
                .set("width", "256").set("height", "256").set("srs", "EPSG:3857").set("bbox", bbox)
                .toString()
        }
    }
}
