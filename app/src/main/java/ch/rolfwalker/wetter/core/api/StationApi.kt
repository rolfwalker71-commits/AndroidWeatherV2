package ch.rolfwalker.wetter.core.api

import ch.rolfwalker.wetter.core.CoreEnv
import ch.rolfwalker.wetter.core.model.CoreJson
import ch.rolfwalker.wetter.core.model.PassObservation
import ch.rolfwalker.wetter.core.model.Place
import ch.rolfwalker.wetter.core.model.StationObservation
import kotlinx.coroutines.async
import kotlinx.coroutines.coroutineScope
import kotlinx.serialization.Serializable
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.contentOrNull
import kotlinx.serialization.json.doubleOrNull
import java.io.File
import java.nio.charset.Charset
import java.time.Duration
import java.time.Instant

/** Port of station.ts: nearest live observation (MeteoSwiss SwissMetNet in CH, METAR elsewhere) and pass stations. */
object StationApi {
    private const val SMN_META_URL = "https://data.geo.admin.ch/ch.meteoschweiz.ogd-smn/ogd-smn_meta_stations.csv"
    private const val VQHA80_URL = "https://data.geo.admin.ch/ch.meteoschweiz.messwerte-aktuell/VQHA80.csv"
    private const val METAR_URL = "https://aviationweather.gov/api/data/metar"
    private const val META_TTL_MS = 24.0 * 60 * 60 * 1000
    private const val MAX_DISTANCE_KM = 80.0
    private val MAX_AGE: Duration = Duration.ofHours(3)
    private const val METAR_BBOX_DEG = 0.9
    private const val MAX_PASS_RESULTS = 5

    /** Curated SwissMetNet pass / pass-area stations (coordinates come from the SMN metadata at fetch time). */
    private val PASS_STATION_IDS = listOf("BEH", "CDM", "GSB", "JUN", "VAB", "GUE", "GRH", "SIM", "SBE", "BUF")

    @Serializable
    internal data class SmnStation(val id: String, val name: String, val latitude: Double, val longitude: Double)

    @Serializable
    private data class StationCache(val at: Double, val stations: List<SmnStation>)

    private data class Candidate(
        val id: String, val name: String, val latitude: Double, val longitude: Double,
        val temperature: Double, val observedAt: String?, val source: StationObservation.Source,
    )

    internal data class VqhaObs(val temperature: Double?, val windKmh: Double?, val windDir: Double?, val observedAt: String?)

    @Volatile
    private var memoryMeta: StationCache? = null

    private val metaFile: File? get() = if (CoreEnv.isInitialized) File(CoreEnv.context.cacheDir, "smnStations.json") else null

    // region Parsing

    private fun lines(text: String) = text.split("\n").filter { it.isNotBlank() }

    private fun splitCsvLine(line: String) = line.removeSuffix("\r").split(";")

    internal fun parseNumber(raw: String?): Double? {
        val value = raw?.trim() ?: return null
        if (value.isEmpty() || value == "-") return null
        val parsed = value.replaceFirst(",", ".").toDoubleOrNull() ?: return null
        return if (parsed.isFinite()) parsed else null
    }

    internal fun parseVqhaDate(raw: String): String? {
        if (raw.length != 12 || !raw.all { it in '0'..'9' }) return null
        return "${raw.substring(0, 4)}-${raw.substring(4, 6)}-${raw.substring(6, 8)}T${raw.substring(8, 10)}:${raw.substring(10, 12)}:00Z"
    }

    private fun isFresh(iso: String?, now: Instant): Boolean {
        if (iso == null) return true
        val then = ServiceTime.parseInstant(iso) ?: return false
        return Duration.between(then, now) <= MAX_AGE
    }

    private fun pickNearest(place: Place, rows: List<Candidate>, now: Instant): StationObservation? {
        var best: StationObservation? = null
        for (row in rows) {
            if (!isFresh(row.observedAt, now)) continue
            val d = GeoDistance.haversineKm(place.latitude, place.longitude, row.latitude, row.longitude)
            if (d > MAX_DISTANCE_KM) continue
            if (best == null || d < best.distanceKm) {
                best = StationObservation(row.id, row.name, row.temperature, row.observedAt, d, row.source)
            }
        }
        return best
    }

    internal fun parseSmnStations(text: String): List<SmnStation> {
        val rows = lines(text)
        if (rows.size < 2) return emptyList()
        val header = splitCsvLine(rows[0]).map { it.trim() }
        val idIdx = header.indexOf("station_abbr").takeIf { it >= 0 } ?: return emptyList()
        val nameIdx = header.indexOf("station_name").takeIf { it >= 0 } ?: return emptyList()
        val latIdx = header.indexOf("station_coordinates_wgs84_lat").takeIf { it >= 0 } ?: return emptyList()
        val lonIdx = header.indexOf("station_coordinates_wgs84_lon").takeIf { it >= 0 } ?: return emptyList()
        return rows.drop(1).mapNotNull { line ->
            val cells = splitCsvLine(line)
            val id = cells.getOrNull(idIdx)?.trim()
            val name = cells.getOrNull(nameIdx)?.trim()
            val lat = parseNumber(cells.getOrNull(latIdx))
            val lon = parseNumber(cells.getOrNull(lonIdx))
            if (id.isNullOrEmpty() || name.isNullOrEmpty() || lat == null || lon == null) null
            else SmnStation(id, name, lat, lon)
        }
    }

    internal fun parseVqha80(text: String): Map<String, VqhaObs> {
        val rows = lines(text)
        val map = HashMap<String, VqhaObs>()
        if (rows.size < 2) return map
        val header = splitCsvLine(rows[0]).map { it.trim() }
        val idIdx = header.indexOf("Station/Location").takeIf { it >= 0 } ?: return map
        val dateIdx = header.indexOf("Date").takeIf { it >= 0 } ?: return map
        val tempIdx = header.indexOf("tre200s0").takeIf { it >= 0 }
        val windIdx = header.indexOf("fu3010z0").takeIf { it >= 0 }
        val dirIdx = header.indexOf("dkl010z0").takeIf { it >= 0 }
        for (line in rows.drop(1)) {
            val cells = splitCsvLine(line)
            val id = cells.getOrNull(idIdx)?.trim()
            if (id.isNullOrEmpty()) continue
            val temperature = tempIdx?.let { parseNumber(cells.getOrNull(it)) }
            val windMs = windIdx?.let { parseNumber(cells.getOrNull(it)) }
            val windDir = dirIdx?.let { parseNumber(cells.getOrNull(it)) }
            if (temperature == null && windMs == null) continue
            map[id] = VqhaObs(temperature, windMs?.times(3.6), windDir, parseVqhaDate(cells.getOrNull(dateIdx)?.trim() ?: ""))
        }
        return map
    }

    // endregion
    // region Loading

    private suspend fun fetchBytes(url: String) =
        Http.bytes(url, mapOf("Accept" to "text/csv,text/plain,application/json,*/*"))

    private fun readCachedMeta(now: Instant): List<SmnStation>? {
        val nowMs = now.toEpochMilli().toDouble()
        memoryMeta?.let { if (nowMs - it.at < META_TTL_MS && it.stations.isNotEmpty()) return it.stations }
        val stored = runCatching {
            CoreJson.decodeFromString(StationCache.serializer(), metaFile!!.readText())
        }.getOrNull() ?: return null
        if (stored.at <= 0 || nowMs - stored.at >= META_TTL_MS || stored.stations.isEmpty()) return null
        memoryMeta = stored
        return stored.stations
    }

    private fun writeCachedMeta(stations: List<SmnStation>, now: Instant) {
        val cache = StationCache(now.toEpochMilli().toDouble(), stations)
        memoryMeta = cache
        runCatching { metaFile?.writeText(CoreJson.encodeToString(StationCache.serializer(), cache)) }
    }

    private suspend fun loadSmnStations(): List<SmnStation> {
        readCachedMeta(ServiceTime.now())?.let { return it }
        // WHATWG "iso-8859-1" is windows-1252.
        val text = String(fetchBytes(SMN_META_URL), Charset.forName("windows-1252"))
        val stations = parseSmnStations(text)
        if (stations.isNotEmpty()) writeCachedMeta(stations, ServiceTime.now())
        return stations
    }

    /** Forget the cached station list (tests). */
    fun resetMetaCache() {
        memoryMeta = null
        metaFile?.delete()
    }

    private suspend fun fetchSwissMetNet(place: Place): StationObservation? = coroutineScope {
        val stationsTask = async { loadSmnStations() }
        val vqhaTask = async { fetchBytes(VQHA80_URL) }
        val stations = stationsTask.await()
        val vqha = vqhaTask.await()
        if (stations.isEmpty()) return@coroutineScope null
        val obs = parseVqha80(Http.decodeUtf8(vqha))
        val rows = stations.mapNotNull { s ->
            val o = obs[s.id] ?: return@mapNotNull null
            val t = o.temperature ?: return@mapNotNull null
            Candidate(s.id, s.name, s.latitude, s.longitude, t, o.observedAt, StationObservation.Source.METEOSWISS)
        }
        pickNearest(place, rows, ServiceTime.now())
    }

    private fun JsonObject.str(key: String) = (this[key] as? JsonPrimitive)?.takeIf { it.isString }?.contentOrNull
    private fun JsonObject.num(key: String) = (this[key] as? JsonPrimitive)?.takeIf { !it.isString }?.doubleOrNull

    private suspend fun fetchMetar(place: Place): StationObservation? {
        val bbox = listOf(
            place.latitude - METAR_BBOX_DEG, place.longitude - METAR_BBOX_DEG,
            place.latitude + METAR_BBOX_DEG, place.longitude + METAR_BBOX_DEG,
        ).joinToString(",") { jsNumberString(it) }
        val url = QueryUrl(METAR_URL).set("bbox", bbox).set("format", "json").toString()
        val rows = runCatching {
            CoreJson.parseToJsonElement(Http.text(url, mapOf("Accept" to "application/json"))) as? JsonArray
        }.getOrNull() ?: return null
        val candidates = rows.mapNotNull { el ->
            val row = el as? JsonObject ?: return@mapNotNull null
            val id = row.str("icaoId")?.trim()
            val trimmedName = row.str("name")?.trim()
            val name = if (!trimmedName.isNullOrEmpty()) trimmedName else id
            val temp = row.num("temp")
            val lat = row.num("lat")
            val lon = row.num("lon")
            if (temp == null || !temp.isFinite() || lat == null || lon == null || id.isNullOrEmpty() || name.isNullOrEmpty()) {
                return@mapNotNull null
            }
            val observedAt = row.str("reportTime")?.let { ServiceTime.parseInstant(it) }?.let { ServiceTime.isoString(it) }
                ?: row.num("obsTime")?.takeIf { it.isFinite() && it > 1e9 }
                    ?.let { ServiceTime.isoString(Instant.ofEpochMilli((it * 1000).toLong())) }
            Candidate(id, name, lat, lon, temp, observedAt, StationObservation.Source.METAR)
        }
        return pickNearest(place, candidates, ServiceTime.now())
    }

    // endregion
    // region Public

    /** Nearest observation within 80 km and 3 h: MeteoSwiss in Switzerland (never another source there), METAR elsewhere. */
    suspend fun fetchNearestStation(place: Place): StationObservation? =
        try {
            if (GeoDistance.isSwitzerland(place)) fetchSwissMetNet(place) else fetchMetar(place)
        } catch (e: Exception) {
            if (Http.isCancellation(e)) throw e
            null
        }

    /** SwissMetNet pass stations within 80 km, nearest first (max 5). Empty on any failure. */
    suspend fun fetchPassObservations(latitude: Double, longitude: Double): List<PassObservation> {
        if (!latitude.isFinite() || !longitude.isFinite()) return emptyList()
        return try {
            coroutineScope {
                val stationsTask = async { loadSmnStations() }
                val vqhaTask = async { fetchBytes(VQHA80_URL) }
                val stations = stationsTask.await()
                val vqha = vqhaTask.await()
                if (stations.isEmpty()) return@coroutineScope emptyList()
                val obs = parseVqha80(Http.decodeUtf8(vqha))
                val byId = stations.associateBy { it.id }
                val now = ServiceTime.now()
                PASS_STATION_IDS.mapNotNull { id ->
                    val meta = byId[id] ?: return@mapNotNull null
                    val o = obs[id] ?: return@mapNotNull null
                    if (!isFresh(o.observedAt, now)) return@mapNotNull null
                    if (o.temperature == null && o.windKmh == null) return@mapNotNull null
                    val d = GeoDistance.haversineKm(latitude, longitude, meta.latitude, meta.longitude)
                    if (d > MAX_DISTANCE_KM) return@mapNotNull null
                    PassObservation(id, meta.name, o.temperature, o.windKmh, o.windDir, o.observedAt, d)
                }.sortedBy { it.distanceKm }.take(MAX_PASS_RESULTS)
            }
        } catch (e: Exception) {
            if (Http.isCancellation(e)) throw e
            emptyList()
        }
    }

    // endregion
}
