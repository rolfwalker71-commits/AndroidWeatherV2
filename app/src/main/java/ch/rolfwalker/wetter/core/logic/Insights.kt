package ch.rolfwalker.wetter.core.logic

import ch.rolfwalker.wetter.core.model.HourPoint
import ch.rolfwalker.wetter.core.model.MinutePoint
import ch.rolfwalker.wetter.core.model.WeatherBundle
import java.time.Instant
import kotlin.math.atan2
import kotlin.math.cos
import kotlin.math.max
import kotlin.math.sin

data class PrecipNowSummary(val mm: Double, val headline: String, val detail: String?)

data class SnowFrostInfo(
    val freezingLevel: Double?,
    val frost: Boolean,
    val frostLabel: String?,
    val snowLabel: String?,
)

/** 30-minute precipitation bar built from two 15-minute points. */
data class NowcastBar(val time: String, val precipMm: Double, val intervalMin: Int = 30, val code: Int? = null)

/** Input of [Insights.thunderNowcast]: minutely points or [NowcastBar]s. */
data class NowcastPoint(val precipMm: Double?, val code: Int?, val intervalMin: Int? = null) {
    constructor(point: MinutePoint) : this(point.precipMm, point.code)
    constructor(bar: NowcastBar) : this(bar.precipMm, bar.code, bar.intervalMin)
}

data class ThunderNowcast(val nextMm: Double?, val windowMin: Int, val label: String?)

data class WindBar(
    val time: String,
    val speed: Double,
    val direction: Double,
    val gusts: Double?,
    val intervalMin: Int,
    val source: Source,
) {
    enum class Source { MINUTELY15, HOURLY }
}

/** Rain / wind / clothing one-liners and nowcast bars (`insights.ts`). */
object Insights {
    private const val WET_HOUR_MM = 0.4
    private const val WET_MINUTE_MM = 0.1
    private const val DRY_MM = 0.25
    private const val STEP15_SECONDS = 15.0 * 60
    private const val NOWCAST_BIN_MIN = 30
    private const val NOWCAST_HORIZON_MIN = 360

    // region One-liners

    /** "Niederschlag jetzt" / "Niederschlag ab 14:00" / null. */
    fun nextPrecipLine(bundle: WeatherBundle): String? {
        val wet = bundle.hours.firstOrNull { it.precipMm >= 0.3 } ?: return null
        val now = bundle.hours.firstOrNull()
        if (now != null && now.precipMm >= 0.3) return "Niederschlag jetzt"
        return "Niederschlag ab ${Format.time(wet.time)}"
    }

    /** Short "what changes next" line for the hero. [clock] is only used to find the next clear hour. */
    fun insightLine(bundle: WeatherBundle, clock: Instant = Instant.now()): String? {
        val hours = bundle.hours
        val now = hours.firstOrNull() ?: return WMO.label(bundle.current.weatherCode, bundle.current.isDay == 1)
        val later = if (hours.size > 2) hours[2] else hours.getOrNull(1)
        val phrases = mutableListOf<String>()
        val laterPrecip = later?.precipMm
        val laterProb = later?.precipProb

        if (now.precipMm >= 0.3 && laterPrecip != null && laterPrecip < now.precipMm * 0.45) {
            phrases += "Regen lässt nach"
        } else if (now.precipMm < 0.15 && laterPrecip != null && laterPrecip >= 0.5 &&
            (laterProb == null || laterProb >= 45) && later != null
        ) {
            phrases += "ab ${Format.time(later.time)} Regen"
        } else if ((now.snowfall ?: -1.0) >= 0.2) {
            phrases += "Schnee im Gang"
        }

        val cloudNow = now.cloud ?: bundle.current.cloudCover
        val clearHour = hours.firstOrNull { h ->
            val cloud = h.cloud ?: return@firstOrNull false
            if (cloud > 25 || h.code > 1) return@firstOrNull false
            val at = PlaceTime.date(h.time, bundle.timezone) ?: return@firstOrNull false
            at > clock
        }
        if (clearHour != null && cloudNow >= 55) {
            phrases += "ab ${Format.time(clearHour.time)} klar"
        } else if (cloudNow <= 25 && now.code <= 1) {
            phrases += "weiterhin klar"
        }

        if (now.code >= 95) phrases += WMO.label(now.code, now.isDay)

        if (later != null && later.temperature - now.temperature >= 3) {
            phrases += "es wird milder"
        } else if (later != null && now.temperature - later.temperature >= 3) {
            phrases += "es kühlt ab"
        }

        val unique = phrases.distinct().take(2)
        if (unique.isNotEmpty()) return unique.joinToString(" · ")
        return "${WMO.label(now.code, now.isDay)} bleibt vorerst ähnlich"
    }

    private fun isWetHour(h: HourPoint) = h.precipMm >= WET_HOUR_MM

    private fun isWetMinute(p: MinutePoint): Boolean = (p.precipMm ?: return false) >= WET_MINUTE_MM

    private fun precipOnsetTime(bundle: WeatherBundle): String? {
        val hourOnset = bundle.hours.firstOrNull { isWetHour(it) }
        val minuteOnset = bundle.minutes.firstOrNull { isWetMinute(it) }
        if (hourOnset == null) return minuteOnset?.time
        if (minuteOnset == null) return hourOnset.time
        val m = PlaceTime.wallSeconds(minuteOnset.time) ?: 0.0
        val h = PlaceTime.wallSeconds(hourOnset.time) ?: 0.0
        return if (m <= h) minuteOnset.time else hourOnset.time
    }

    /** Compact "Regen jetzt" from Open-Meteo current + onset — no chart, no invented values. */
    fun precipNowSummary(bundle: WeatherBundle): PrecipNowSummary {
        val mm = bundle.current.precipitation
        val firstMinute = bundle.minutes.firstOrNull()
        val minuteWet = firstMinute?.let { isWetMinute(it) } ?: false
        val hourWet = (bundle.hours.firstOrNull()?.precipMm ?: 0.0) >= WET_HOUR_MM
        val rainingNow = mm >= WET_MINUTE_MM || minuteWet || hourWet
        if (rainingNow) {
            val minuteMm = firstMinute?.precipMm
            val detail = when {
                mm >= WET_MINUTE_MM -> null
                minuteWet && firstMinute != null && minuteMm != null ->
                    "15-Min ${Format.time(firstMinute.time)} · ${Format.mm(minuteMm)}"
                else -> nextPrecipLine(bundle)
            }
            return PrecipNowSummary(mm, if (mm >= WET_MINUTE_MM) Format.mm(mm) else "Niederschlag jetzt", detail)
        }
        val onset = precipOnsetTime(bundle)
        return PrecipNowSummary(mm, "trocken", onset?.let { "Niederschlag ab ${Format.time(it)}" })
    }

    fun clothingLine(bundle: WeatherBundle): String? {
        val comfort = Comfort.advice(bundle) ?: return null
        val nowMm = bundle.hours.firstOrNull()?.precipMm ?: 0.0
        val parts = mutableListOf(if (comfort.recommendation == "Schirm") "Schirm einpacken" else comfort.recommendation)
        val rainingNow = nowMm >= WET_HOUR_MM || (bundle.minutes.firstOrNull()?.let { isWetMinute(it) } ?: false)
        if (nowMm < DRY_MM && !rainingNow) {
            val onset = precipOnsetTime(bundle)
            parts += if (onset != null) "trocken bis ${Format.time(onset)}" else "trocken"
        } else if (rainingNow) {
            parts += "jetzt nass"
        }
        return parts.joinToString(", ")
    }

    fun snowFrost(bundle: WeatherBundle): SnowFrostInfo {
        val freezingLevel = bundle.hours.firstOrNull()?.freezingLevel
        val frost = bundle.days.firstOrNull()?.let { it.tMin <= 1 } ?: false
        return SnowFrostInfo(
            freezingLevel = freezingLevel,
            frost = frost,
            frostLabel = null,
            snowLabel = freezingLevel?.let { "Nullgradgrenze ${Format.plain(Format.jsRound(it / 50) * 50)} m" },
        )
    }

    // endregion
    // region Nowcast

    private fun higher(a: Int?, b: Int?): Int? = if (a == null) b else if (b == null) a else max(a, b)

    private fun higher(a: Double?, b: Double?): Double? = if (a == null) b else if (b == null) a else max(a, b)

    private fun isStep15(first: String, second: String): Boolean {
        val a = PlaceTime.wallSeconds(first) ?: return false
        val b = PlaceTime.wallSeconds(second) ?: return false
        return b - a == STEP15_SECONDS
    }

    /** Pair adjacent Open-Meteo 15-min points into 30-min bars. Does not invent values. */
    fun nowcast30Bars(minutes: List<MinutePoint>, horizonMin: Int = NOWCAST_HORIZON_MIN): List<NowcastBar> {
        val bars = ArrayList<NowcastBar>()
        var i = 0
        while (i + 1 < minutes.size && bars.size * NOWCAST_BIN_MIN < horizonMin) {
            val first = minutes[i]
            val second = minutes[i + 1]
            val a = first.precipMm
            val b = second.precipMm
            if (a == null || b == null || !isStep15(first.time, second.time)) {
                i += 1
                continue
            }
            bars += NowcastBar(first.time, a + b, NOWCAST_BIN_MIN, higher(first.code, second.code))
            i += 2
        }
        return bars
    }

    fun nowcastTitle(bars: List<NowcastBar>): String {
        val spanMin = bars.sumOf { it.intervalMin }
        if (spanMin <= 0) return ""
        if (spanMin % 60 == 0) return "${spanMin / 60} Std."
        if (spanMin > 60) return "${Format.fixed(spanMin / 60.0, 1).replace('.', ',')} Std."
        return "$spanMin Min."
    }

    private fun windowText(spanMin: Int) =
        if (spanMin >= 60 && spanMin % 60 == 0) "nächste ${spanMin / 60} Stunden" else "nächste $spanMin Minuten"

    fun nowcastAriaLabel(bars: List<NowcastBar>): String =
        "Niederschlag ${windowText(bars.sumOf { it.intervalMin })}, 30-Minuten-Stufen aus 15-Minuten-Werten"

    fun thunderNowcast(points: List<NowcastPoint>): ThunderNowcast {
        val windowMin = points.sumOf { it.intervalMin ?: 15 }
        if (points.isEmpty()) return ThunderNowcast(null, 0, null)
        val values = points.mapNotNull { it.precipMm }
        if (values.isEmpty()) return ThunderNowcast(null, windowMin, null)
        val storm = points.any { (it.code ?: 0) >= 95 }
        return ThunderNowcast(values.sum(), windowMin, if (storm) "Gewitter-Wettercode in den Minutenwerten" else null)
    }

    // endregion
    // region Wind bars

    private fun meanDirection(a: Double, b: Double): Double {
        val ra = a * Math.PI / 180
        val rb = b * Math.PI / 180
        val deg = atan2(sin(ra) + sin(rb), cos(ra) + cos(rb)) * 180 / Math.PI
        return (deg + 360) % 360
    }

    /** Pair adjacent 15-min points that already have speed and direction. Does not invent values. */
    private fun wind30Bars(minutes: List<MinutePoint>, horizonMin: Int = NOWCAST_HORIZON_MIN): List<WindBar> {
        val bars = ArrayList<WindBar>()
        var i = 0
        while (i + 1 < minutes.size && bars.size * NOWCAST_BIN_MIN < horizonMin) {
            val f = minutes[i]
            val s = minutes[i + 1]
            val w1 = f.wind
            val w2 = s.wind
            val d1 = f.windDir
            val d2 = s.windDir
            if (w1 == null || w2 == null || d1 == null || d2 == null || !isStep15(f.time, s.time)) {
                i += 1
                continue
            }
            bars += WindBar(f.time, (w1 + w2) / 2, meanDirection(d1, d2), higher(f.gusts, s.gusts), 30, WindBar.Source.MINUTELY15)
            i += 2
        }
        return bars
    }

    /** Hourly wind bars from Open-Meteo only — used for Radar Verlauf (e.g. 12 h). */
    fun windHourBars(hours: List<HourPoint>, count: Int = 12): List<WindBar> {
        val bars = ArrayList<WindBar>()
        for (h in hours) {
            if (bars.size >= count) break
            val dir = h.windDir ?: continue
            if (!h.wind.isFinite()) continue
            bars += WindBar(h.time, h.wind, dir, h.gusts, 60, WindBar.Source.HOURLY)
        }
        return bars
    }

    fun windBars(minutes: List<MinutePoint>, hours: List<HourPoint>): List<WindBar> =
        wind30Bars(minutes).ifEmpty { windHourBars(hours, 6) }

    fun windChartAriaLabel(bars: List<WindBar>): String {
        val first = bars.firstOrNull() ?: return "Windverlauf"
        val window = windowText(bars.sumOf { it.intervalMin })
        return if (first.source == WindBar.Source.MINUTELY15) "Wind $window, 30-Minuten-Stufen aus 15-Minuten-Werten"
        else "Wind $window, stündlich"
    }

    // endregion
}
