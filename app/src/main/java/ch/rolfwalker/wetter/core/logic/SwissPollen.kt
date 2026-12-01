package ch.rolfwalker.wetter.core.logic

import java.time.Instant
import kotlin.math.asin
import kotlin.math.cos
import kotlin.math.min
import kotlin.math.sin
import kotlin.math.sqrt

// Pollen measured by MeteoSwiss' national network (hourly values, open data — Quelle: MeteoSchweiz).
// Load classes follow MeteoSchweiz' "Belastungsklassen der allergenen Pollenarten" (mean daily concentration, grains/m³).

enum class PollenClass(val label: String) {
    NONE("Kein"), WEAK("Schwach"), MODERATE("Mässig"), STRONG("Stark"), VERY_STRONG("Sehr stark");

    /** Colour scale of the class. */
    val tone: ScaleTone
        get() = when (this) {
            NONE -> ScaleTone.GOOD
            WEAK -> ScaleTone.FAIR
            MODERATE -> ScaleTone.WARN
            STRONG -> ScaleTone.BAD
            VERY_STRONG -> ScaleTone.EXTREME
        }
}

data class PollenSpecies(
    val id: String,
    val name: String,
    /** Column of the hourly file and of the daily file (calendar-day mean, 0–0 UTC). */
    val hourly: String,
    val daily: String,
    /** Lower bounds of the classes "mässig", "stark", "sehr stark" (grains/m³). "Schwach" starts at 1. */
    val moderate: Double,
    val strong: Double,
    val veryStrong: Double,
) {
    fun classify(value: Double?): PollenClass = when {
        value == null || value < 1 -> PollenClass.NONE
        value >= veryStrong -> PollenClass.VERY_STRONG
        value >= strong -> PollenClass.STRONG
        value >= moderate -> PollenClass.MODERATE
        else -> PollenClass.WEAK
    }
}

data class PollenStation(val abbr: String, val name: String, val latitude: Double, val longitude: Double)

data class PollenReading(
    val species: PollenSpecies,
    /** Latest hourly value; null when the station reports nothing for this species. */
    val current: Double?,
    /** Calendar-day means of the current year (until yesterday). */
    val year: List<Day>,
    /** Hourly values of the last ~48 h. */
    val hours: List<Hour> = emptyList(),
) {
    data class Day(val date: Instant, val mean: Double)

    /** One hourly value (grains/m³). */
    data class Hour(val date: Instant, val value: Double)

    val id: String get() = species.id
    val currentClass: PollenClass get() = species.classify(current)
    val isActive: Boolean get() = (current ?: 0.0) >= 1
    val peak: Day? get() = year.maxByOrNull { it.mean }

    /** Most recent day with any pollen. */
    val lastSeen: Day? get() = year.lastOrNull { it.mean >= 1 }
}

data class PollenReport(
    val station: PollenStation,
    val distanceKm: Double,
    /** Time of the latest hourly value. */
    val updated: Instant?,
    val readings: List<PollenReading>,
) {
    val active: List<PollenReading>
        get() = readings.filter { it.isActive }.sortedByDescending { it.currentClass }

    /** The species with the most recent pollen, for the quiet season ("zuletzt: Gräser am 19.05."). */
    val lastSeen: Pair<PollenReading, PollenReading.Day>?
        get() = readings.mapNotNull { r -> r.lastSeen?.let { r to it } }.maxByOrNull { it.second.date }
}

data class NearPollenStation(val station: PollenStation, val km: Double)

object SwissPollen {
    /** Hay-fever species in the order of the season: Hasel, Erle, Esche, Birke, Buche, Eiche, Gräser. */
    val SPECIES: List<PollenSpecies> = listOf(
        PollenSpecies("hazel", "Hasel", "kacoryh0", "kacoryd1", 11.0, 70.0, 250.0),
        PollenSpecies("alder", "Erle", "kaalnuh0", "kaalnud1", 11.0, 70.0, 250.0),
        PollenSpecies("ash", "Esche", "kafraxh0", "kafraxd1", 11.0, 100.0, 350.0),
        PollenSpecies("birch", "Birke", "kabetuh0", "kabetud1", 11.0, 70.0, 300.0),
        PollenSpecies("beech", "Buche", "kafaguh0", "kafagud1", 50.0, 130.0, 400.0),
        PollenSpecies("oak", "Eiche", "kaquerh0", "kaquerd1", 50.0, 130.0, 400.0),
        PollenSpecies("grass", "Gräser", "khpoach0", "khpoacd1", 20.0, 50.0, 150.0),
    )

    val STATIONS: List<PollenStation> = listOf(
        PollenStation("pbe", "Bern", 46.950342, 7.424661),
        PollenStation("pbs", "Basel", 47.5618, 7.583931),
        PollenStation("pbu", "Buchs SG", 47.173267, 9.472614),
        PollenStation("pcf", "La Chaux-de-Fonds", 47.113514, 6.832),
        PollenStation("pds", "Davos", 46.829092, 9.855489),
        PollenStation("pge", "Genf", 46.191969, 6.147544),
        PollenStation("plo", "Locarno", 46.172547, 8.787389),
        PollenStation("pls", "Lausanne", 46.524103, 6.644825),
        PollenStation("plu", "Lugano", 46.004231, 8.960631),
        PollenStation("plz", "Luzern", 47.057678, 8.296803),
        PollenStation("pmu", "Münsterlingen", 47.630206, 9.236878),
        PollenStation("pne", "Neuenburg", 47.000269, 6.949828),
        PollenStation("ppy", "Payerne", 46.813403, 6.942939),
        PollenStation("psn", "Sitten", 46.235403, 7.384606),
        PollenStation("pzh", "Zürich", 47.378225, 8.565644),
    )

    /** Stations farther away say little about the local pollen load. */
    const val MAX_DISTANCE_KM = 100.0

    fun nearestStation(latitude: Double, longitude: Double): NearPollenStation? {
        val best = STATIONS.map { NearPollenStation(it, distanceKm(latitude, longitude, it.latitude, it.longitude)) }
            .minByOrNull { it.km } ?: return null
        return if (best.km <= MAX_DISTANCE_KM) best else null
    }

    fun hourlyUrl(s: PollenStation) =
        "https://data.geo.admin.ch/ch.meteoschweiz.ogd-pollen/${s.abbr}/ogd-pollen_${s.abbr}_h_now.csv"

    fun dailyUrl(s: PollenStation) =
        "https://data.geo.admin.ch/ch.meteoschweiz.ogd-pollen/${s.abbr}/ogd-pollen_${s.abbr}_d_recent.csv"

    /** Builds the report from the two CSV files (semicolon separated, UTC timestamps "dd.MM.yyyy HH:mm"). */
    fun report(station: PollenStation, km: Double, hourlyCsv: String, dailyCsv: String): PollenReport {
        val hourly = table(hourlyCsv)
        val daily = table(dailyCsv)
        val readings = SPECIES.map { sp ->
            val current = hourly.lastOrNull { it.value(sp.hourly) != null }?.value(sp.hourly)
            val year = daily.mapNotNull { row ->
                val date = row.date ?: return@mapNotNull null
                val mean = row.value(sp.daily) ?: return@mapNotNull null
                PollenReading.Day(date, mean)
            }
            val hours = hourly.takeLast(48).mapNotNull { row ->
                val date = row.date ?: return@mapNotNull null
                val v = row.value(sp.hourly) ?: return@mapNotNull null
                PollenReading.Hour(date, v)
            }
            PollenReading(sp, current, year, hours)
        }
        return PollenReport(station, km, hourly.lastOrNull()?.date, readings)
    }

    private class Row(val date: Instant?, val cells: Map<String, String>) {
        fun value(key: String): Double? = cells[key]?.let { swiftDouble(it) }
    }

    /** Swift `Double(String)`: no surrounding whitespace, no empty string. */
    private fun swiftDouble(s: String): Double? =
        if (s.isEmpty() || s.first().isWhitespace() || s.last().isWhitespace()) null else s.toDoubleOrNull()

    private fun table(csv: String): List<Row> {
        val lines = csv.split('\n', '\r').filter { it.isNotEmpty() }
        val first = lines.firstOrNull() ?: return emptyList()
        val header = first.split(';')
        return lines.drop(1).map { line ->
            val parts = line.split(';')
            val cells = HashMap<String, String>()
            header.zip(parts).forEach { (name, value) -> cells[name] = value }
            Row(cells["reference_timestamp"]?.let { parseTimestamp(it) }, cells)
        }
    }

    /** "06.10.2026 15:00" (UTC). */
    fun parseTimestamp(text: String): Instant? {
        val halves = text.split(' ').filter { it.isNotEmpty() }
        if (halves.size != 2) return null
        val d = halves[0].split('.').filter { it.isNotEmpty() }.mapNotNull { it.toIntOrNull() }
        val t = halves[1].split(':').filter { it.isNotEmpty() }.mapNotNull { it.toIntOrNull() }
        if (d.size != 3 || t.size < 2) return null
        val days = PlaceTime.daysFromCivil(d[2], d[1], d[0])
        return Instant.ofEpochSecond(days * 86_400L + t[0] * 3600 + t[1] * 60)
    }

    private fun distanceKm(lat1: Double, lon1: Double, lat2: Double, lon2: Double): Double {
        val dLat = (lat2 - lat1) * Math.PI / 180
        val dLon = (lon2 - lon1) * Math.PI / 180
        val a = sin(dLat / 2) * sin(dLat / 2) +
            cos(lat1 * Math.PI / 180) * cos(lat2 * Math.PI / 180) * sin(dLon / 2) * sin(dLon / 2)
        return 2 * 6371.0 * asin(min(1.0, sqrt(a)))
    }
}
