package ch.rolfwalker.wetter.core.logic

import ch.rolfwalker.wetter.core.KeyValueStore
import ch.rolfwalker.wetter.core.model.CoreJson
import ch.rolfwalker.wetter.core.model.Place
import ch.rolfwalker.wetter.core.model.WeatherBundle
import kotlinx.serialization.Serializable
import kotlinx.serialization.builtins.ListSerializer
import java.time.Duration
import java.time.Instant
import kotlin.math.abs
import kotlin.math.max

/** Comparable plan snapshot of the next hours, built from provider fields only. */
@Serializable
data class ForecastSnapshot(
    val dayKey: String,
    val precipOnsetIso: String? = null,
    val precipNext6Mm: Double,
    val maxWindKmh: Double? = null,
    val maxGustKmh: Double? = null,
    val todayMax: Double? = null,
    val todayMin: Double? = null,
    val todayCode: Int? = null,
)

data class ProactivityChange(
    val kind: Kind,
    val fingerprint: String,
    /** Short German line for the hero (without «Wetteränderung:» prefix). */
    val detail: String,
    val title: String,
    val body: String,
) {
    enum class Kind { RAIN_EARLIER, RAIN_NEW, RAIN_CANCEL, WIND_JUMP, TEMP_SWING }
}

/** Persisted hero notice ("Wetteränderung: …"), valid for 6 hours. */
@Serializable
data class ProactivityNotice(
    val placeKey: String,
    val line: String,
    val fingerprint: String,
    /** ISO-8601 instant (UTC). */
    val at: String,
)

/**
 * Rule-based forecast-change notices (`proactivity.ts`). Snapshots and the last notice are persisted in
 * [store] (keys as in the PWA's localStorage).
 */
object Proactivity {
    /** Storage for snapshots and notices; tests may swap it for a `MemoryStore`. */
    var store: KeyValueStore? = null
        get() = field ?: KeyValueStore.app

    private const val SNAPSHOT_KEY = "weather.forecastSnapshots"
    private const val NOTICE_KEY = "weather.proactivityNotice"
    private val NOTICE_TTL: Duration = Duration.ofHours(6)

    private const val WET_MM = 0.4
    private const val DRY_PLAN_MM = 0.35
    private const val NEW_RAIN_MM = 0.8
    private const val EARLIER_SECONDS = 60.0 * 60
    private const val TEMP_SWING = 3.5
    private const val WIND_JUMP = 15.0
    private const val GUST_JUMP = 20.0
    private const val WIND_MIN = 35.0
    private const val GUST_MIN = 45.0
    private const val HORIZON_HOURS = 12
    private const val PRECIP_SUM_HOURS = 6
    private const val MAX_SNAPSHOTS = 12

    /** Stable place key (3 decimals), same as `favoriteKey`. */
    fun placeKey(place: Place): String {
        if (!place.latitude.isFinite() || !place.longitude.isFinite()) return "invalid:${place.name}"
        return "${Format.fixed(place.latitude, 3)},${Format.fixed(place.longitude, 3)}"
    }

    private fun dayKeyInZone(iso: String, timeZone: String?) = PlaceTime.parts(iso, timeZone)?.dateKey ?: PlaceTime.dayKey(iso)

    private fun hourLabel(iso: String?, timeZone: String?) = if (iso == null) "" else Format.time(iso, timeZone)

    private fun isWet(mm: Double?) = mm != null && mm >= WET_MM

    /** Build a comparable plan snapshot from provider fields only. */
    fun buildForecastSnapshot(bundle: WeatherBundle): ForecastSnapshot {
        val hours = bundle.hours.take(HORIZON_HOURS)
        val onset = hours.firstOrNull { isWet(it.precipMm) }?.time
            ?: bundle.minutes.firstOrNull { (it.precipMm ?: -1.0) >= 0.1 }?.time
        var maxWind: Double? = null
        var maxGust: Double? = null
        for (h in hours) {
            if (h.wind.isFinite()) maxWind = maxWind?.let { max(it, h.wind) } ?: h.wind
            h.gusts?.takeIf { it.isFinite() }?.let { g -> maxGust = maxGust?.let { max(it, g) } ?: g }
        }
        val today = bundle.days.firstOrNull()
        val timeSource = bundle.current.time.ifEmpty { bundle.fetchedAt }
        return ForecastSnapshot(
            dayKey = dayKeyInZone(timeSource, bundle.timezone),
            precipOnsetIso = onset,
            precipNext6Mm = bundle.hours.take(PRECIP_SUM_HOURS).sumOf { it.precipMm },
            maxWindKmh = maxWind,
            maxGustKmh = maxGust,
            todayMax = today?.tMax?.takeIf { it.isFinite() },
            todayMin = today?.tMin?.takeIf { it.isFinite() },
            todayCode = today?.code ?: bundle.current.weatherCode,
        )
    }

    private fun wasDryPlan(s: ForecastSnapshot) = s.precipOnsetIso == null && s.precipNext6Mm < DRY_PLAN_MM

    private fun isWetPlan(s: ForecastSnapshot) = s.precipOnsetIso != null || s.precipNext6Mm >= NEW_RAIN_MM

    /** Diff previous vs current plan. Returns the highest-priority meaningful change, or null. */
    fun diffForecastSnapshots(previous: ForecastSnapshot?, current: ForecastSnapshot, timeZone: String? = null): ProactivityChange? {
        if (previous == null || previous.dayKey != current.dayKey) return null
        val changes = ArrayList<ProactivityChange>()
        val curOnset = current.precipOnsetIso
        val prevOnset = previous.precipOnsetIso
        val prevAt = prevOnset?.let { PlaceTime.wallSeconds(it) }
        val curAt = curOnset?.let { PlaceTime.wallSeconds(it) }

        if (isWetPlan(previous) && wasDryPlan(current)) {
            changes += ProactivityChange(ProactivityChange.Kind.RAIN_CANCEL, "rain-cancel-${current.dayKey}", "Regen fällt aus",
                "Wetteränderung", "Regen fällt aus — die Prognose ist wieder trocken.")
        } else if (wasDryPlan(previous) && isWetPlan(current) && curOnset != null) {
            val w = hourLabel(curOnset, timeZone)
            changes += ProactivityChange(ProactivityChange.Kind.RAIN_NEW, "rain-new-${curOnset.take(13)}",
                if (w.isEmpty()) "Neu: Regen in Sicht" else "Neu: Regen ab $w", "Wetteränderung",
                if (w.isEmpty()) "Neu: Regen in der Prognose." else "Neu: Regen ab $w.")
        } else if (prevAt != null && curAt != null && curOnset != null && curAt <= prevAt - EARLIER_SECONDS) {
            val w = hourLabel(curOnset, timeZone)
            changes += ProactivityChange(ProactivityChange.Kind.RAIN_EARLIER, "rain-earlier-${curOnset.take(13)}",
                if (w.isEmpty()) "Regen kommt früher" else "Regen ab $w (früher als gedacht)", "Wetteränderung",
                if (w.isEmpty()) "Regen kommt früher als zuvor erwartet." else "Regen ab $w — früher als gedacht.")
        }

        val pg = previous.maxGustKmh
        val ng = current.maxGustKmh
        val gustJumped = pg != null && ng != null && ng - pg >= GUST_JUMP && ng >= GUST_MIN
        val pw = previous.maxWindKmh
        val nw = current.maxWindKmh
        val windJumped = pw != null && nw != null && nw - pw >= WIND_JUMP && nw >= WIND_MIN
        if (gustJumped || windJumped) {
            val peak = if (gustJumped && ng != null) Format.jsRound(ng).toInt() else Format.jsRound(nw ?: 0.0).toInt()
            val label = if (gustJumped) "Böen bis $peak km/h" else "Wind bis $peak km/h"
            changes += ProactivityChange(ProactivityChange.Kind.WIND_JUMP, "wind-${current.dayKey}-$peak",
                "Stärkerer Wind: $label", "Wetteränderung", "Stärkerer Wind in der Prognose: $label.")
        }

        val pMax = previous.todayMax
        val cMax = current.todayMax
        val pMin = previous.todayMin
        val cMin = current.todayMin
        if (pMax != null && cMax != null && abs(cMax - pMax) >= TEMP_SWING) {
            val dir = if (cMax > pMax) "höher" else "tiefer"
            changes += ProactivityChange(ProactivityChange.Kind.TEMP_SWING,
                "tmax-${current.dayKey}-${Format.plain(Format.jsRound(cMax))}",
                "Höchsttemperatur neu ${Format.temp(cMax)} ($dir als gedacht)", "Wetteränderung",
                "Höchsttemperatur neu ${Format.temp(cMax)} (vorher ${Format.temp(pMax)}).")
        } else if (pMin != null && cMin != null && abs(cMin - pMin) >= TEMP_SWING) {
            val dir = if (cMin > pMin) "höher" else "tiefer"
            changes += ProactivityChange(ProactivityChange.Kind.TEMP_SWING,
                "tmin-${current.dayKey}-${Format.plain(Format.jsRound(cMin))}",
                "Tiefsttemperatur neu ${Format.temp(cMin)} ($dir als gedacht)", "Wetteränderung",
                "Tiefsttemperatur neu ${Format.temp(cMin)} (vorher ${Format.temp(pMin)}).")
        }

        val priority = listOf(ProactivityChange.Kind.RAIN_CANCEL, ProactivityChange.Kind.RAIN_EARLIER,
            ProactivityChange.Kind.RAIN_NEW, ProactivityChange.Kind.WIND_JUMP, ProactivityChange.Kind.TEMP_SWING)
        for (k in priority) changes.firstOrNull { it.kind == k }?.let { return it }
        return null
    }

    /** "Wetteränderung: …" hero line. */
    fun heroProactivityLine(change: ProactivityChange?): String? = change?.let { "Wetteränderung: ${it.detail}" }

    // region Persistence

    @Serializable
    private data class SnapshotEntry(val key: String, val snapshot: ForecastSnapshot)

    private val entriesSerializer = ListSerializer(SnapshotEntry.serializer())

    /** Insertion-ordered like the PWA's object map, so pruning drops the oldest places first. */
    private fun readSnapshots(): List<SnapshotEntry> =
        store?.getString(SNAPSHOT_KEY)?.let { runCatching { CoreJson.decodeFromString(entriesSerializer, it) }.getOrNull() }
            ?: emptyList()

    fun loadForecastSnapshot(place: Place): ForecastSnapshot? {
        val key = placeKey(place)
        return readSnapshots().firstOrNull { it.key == key }?.snapshot
    }

    fun saveForecastSnapshot(place: Place, snapshot: ForecastSnapshot) {
        val entries = readSnapshots().toMutableList()
        val key = placeKey(place)
        val i = entries.indexOfFirst { it.key == key }
        if (i >= 0) entries[i] = SnapshotEntry(key, snapshot) else entries += SnapshotEntry(key, snapshot)
        while (entries.size > MAX_SNAPSHOTS) entries.removeAt(0)
        store?.putString(SNAPSHOT_KEY, CoreJson.encodeToString(entriesSerializer, entries))
    }

    /** The stored notice if it belongs to [place] and is younger than 6 hours. */
    fun loadProactivityNotice(place: Place, now: Instant = Instant.now()): ProactivityNotice? {
        val notice = store?.getString(NOTICE_KEY)
            ?.let { runCatching { CoreJson.decodeFromString(ProactivityNotice.serializer(), it) }.getOrNull() } ?: return null
        if (notice.placeKey != placeKey(place)) return null
        val at = PlaceTime.parseInstant(notice.at) ?: return null
        if (Duration.between(at, now) > NOTICE_TTL) return null
        return notice
    }

    fun saveProactivityNotice(place: Place, change: ProactivityChange, now: Instant = Instant.now()): ProactivityNotice {
        val notice = ProactivityNotice(placeKey(place), heroProactivityLine(change) ?: "", change.fingerprint, PlaceTime.isoString(now))
        store?.putString(NOTICE_KEY, CoreJson.encodeToString(ProactivityNotice.serializer(), notice))
        return notice
    }

    fun clearProactivityNotice() {
        store?.remove(NOTICE_KEY)
    }

    /** Compare new bundle to stored plan; persist snapshot; return hero notice if any. */
    fun applyProactivity(place: Place, bundle: WeatherBundle, now: Instant = Instant.now()): ProactivityNotice? {
        val previous = loadForecastSnapshot(place)
        val current = buildForecastSnapshot(bundle)
        val change = diffForecastSnapshots(previous, current, bundle.timezone)
        saveForecastSnapshot(place, current)
        return if (change != null) saveProactivityNotice(place, change, now) else loadProactivityNotice(place, now)
    }

    // endregion
}
