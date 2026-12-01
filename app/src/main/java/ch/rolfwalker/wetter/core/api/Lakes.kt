package ch.rolfwalker.wetter.core.api

import ch.rolfwalker.wetter.core.model.CoreJson
import ch.rolfwalker.wetter.core.model.LakeSnapshot
import ch.rolfwalker.wetter.core.model.Place
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.contentOrNull
import kotlinx.serialization.json.doubleOrNull
import kotlinx.serialization.json.jsonObject

data class LakeRef(
    val id: String,
    val name: String,
    val latitude: Double,
    val longitude: Double,
    /** BAFU station that measures water temperature at/near the outlet. */
    val tempStationId: String?,
    val tempStationLabel: String?,
)

data class NearbyLake(val lake: LakeRef, val distanceKm: Double)

/** Port of lakes.ts: static Swiss lake list, BAFU water temperatures, snapshot merge. */
object Lakes {
    val ALL: List<LakeRef> = listOf(
        LakeRef("zuerich", "Zürichsee", 47.31, 8.58, "2243", "Limmat, Baden (Auslauf)"),
        LakeRef("vierwald", "Vierwaldstättersee", 47.0, 8.4, "2152", "Reuss, Luzern (Auslauf)"),
        LakeRef("genf", "Genfersee", 46.45, 6.52, "2606", "Rhône, Genf (Auslauf)"),
        LakeRef("boden", "Bodensee", 47.58, 9.42, "2288", "Rhein, Neuhausen (Auslauf)"),
        LakeRef("neuenburg", "Neuenburgersee", 46.9, 6.84, "2029", "Aare, Brügg (nach den Jurarandseen)"),
        LakeRef("thun", "Thunersee", 46.69, 7.72, "2030", "Aare, Thun (Auslauf)"),
        LakeRef("brienzer", "Brienzersee", 46.72, 7.97, "2457", "Aare, Ringgenberg (Auslauf)"),
        LakeRef("maggiore", "Lago Maggiore", 46.15, 8.78, "2068", "Ticino, Riazzino"),
        LakeRef("lugano", "Luganersee", 46.0, 8.97, "2167", "Tresa, Ponte Tresa (Auslauf)"),
        LakeRef("walen", "Walensee", 47.12, 9.2, "2104", "Linth, Weesen (Auslauf)"),
        LakeRef("zug", "Zugersee", 47.15, 8.48, null, null),
        LakeRef("biel", "Bielersee", 47.08, 7.17, "2085", "Aare, Hagneck"),
    )

    fun nearest(place: Place, maxKm: Double = 80.0, limit: Int = 2): List<NearbyLake> =
        ALL.map { NearbyLake(it, GeoDistance.haversineKm(place.latitude, place.longitude, it.latitude, it.longitude)) }
            .filter { it.distanceKm <= maxKm }
            .sortedBy { it.distanceKm }
            .take(limit)

    private const val LINDAS = "https://lindas.admin.ch/query"
    private const val EXISTENZ = "https://api.existenz.ch/apiv1/hydro/latest"

    private suspend fun tempsFromLindas(ids: List<String>): Map<String, Double> {
        val list = ids.mapNotNull { it.trim().toDoubleOrNull() }.filter { it.isFinite() }
        if (list.isEmpty()) return emptyMap()
        val query = """
PREFIX hd: <https://environment.ld.admin.ch/foen/hydro/dimension/>
PREFIX schema: <http://schema.org/>
SELECT ?id ?temp WHERE {
  GRAPH <https://lindas.admin.ch/foen/hydro> {
    ?st schema:identifier ?id .
    ?obs hd:station ?st ; hd:waterTemperature ?temp .
    FILTER(?id IN (${list.joinToString(", ") { jsNumberString(it) }}))
  }
}"""
        val url = QueryUrl(LINDAS).set("query", query).toString()
        val root = CoreJson.parseToJsonElement(
            Http.text(url, mapOf("Accept" to "application/sparql-results+json", "User-Agent" to "weatherapp/1.0")),
        ).jsonObject
        val bindings = (root["results"] as? JsonObject)?.get("bindings") as? JsonArray ?: return emptyMap()
        val map = HashMap<String, Double>()
        for (b in bindings) {
            val o = b as? JsonObject ?: continue
            val id = ((o["id"] as? JsonObject)?.get("value") as? JsonPrimitive)?.contentOrNull
            val raw = ((o["temp"] as? JsonObject)?.get("value") as? JsonPrimitive)?.contentOrNull
            val temp = raw?.trim()?.toDoubleOrNull()
            if (!id.isNullOrEmpty() && temp != null && temp.isFinite()) map[id] = temp
        }
        return map
    }

    private suspend fun tempsFromExistenz(ids: List<String>): Map<String, Double> {
        val url = QueryUrl(EXISTENZ).set("locations", ids.joinToString(",")).set("parameters", "temperature").toString()
        val root = CoreJson.parseToJsonElement(Http.text(url, mapOf("Accept" to "application/json"))).jsonObject
        val payload = root["payload"] as? JsonArray ?: return emptyMap()
        val map = HashMap<String, Double>()
        for (r in payload) {
            val o = r as? JsonObject ?: continue
            val loc = (o["loc"] as? JsonPrimitive)?.contentOrNull ?: continue
            if ((o["par"] as? JsonPrimitive)?.contentOrNull != "temperature") continue
            val v = (o["val"] as? JsonPrimitive)?.doubleOrNull
            if (v != null && v.isFinite()) map[loc] = v
        }
        return map
    }

    /** BAFU water temperatures keyed by station id. LINDAS first, Existenz (same BAFU values) as fallback; never throws. */
    suspend fun fetchBafuTemps(ids: List<String>): Map<String, Double> {
        val unique = ids.filter { it.isNotEmpty() }.distinct()
        if (unique.isEmpty()) return emptyMap()
        val lindas = runCatchingNonCancel { tempsFromLindas(unique) }
        if (!lindas.isNullOrEmpty()) return lindas
        return runCatchingNonCancel { tempsFromExistenz(unique) } ?: emptyMap()
    }

    /** Merge BAFU and marine values; null when neither temperature nor waves are known. */
    fun snapshot(nearby: NearbyLake, marineTemp: Double?, waveHeight: Double?, bafuTemp: Double?): LakeSnapshot? {
        val waterTemp = bafuTemp ?: marineTemp
        if (waterTemp == null && waveHeight == null) return null
        val label = nearby.lake.tempStationLabel
        val tempSource = when {
            waterTemp == null -> null
            bafuTemp != null && label != null -> "BAFU $label"
            else -> "Open-Meteo Marine"
        }
        return LakeSnapshot(nearby.lake.id, nearby.lake.name, nearby.distanceKm, waterTemp, waveHeight, tempSource)
    }
}

/** `try?` for suspend code: null on failure, but coroutine cancellation still propagates. */
internal suspend fun <T> runCatchingNonCancel(block: suspend () -> T): T? =
    try {
        block()
    } catch (e: Exception) {
        if (Http.isCancellation(e)) throw e
        null
    }
