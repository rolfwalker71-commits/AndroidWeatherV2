package ch.rolfwalker.wetter.core.logic

import ch.rolfwalker.wetter.core.model.HourPoint
import ch.rolfwalker.wetter.core.model.WeatherBundle
import java.time.Instant

/** One 15-minute precipitation step of the nowcast (mm per step). */
data class NowcastStep(val date: Instant, val mm: Double) {
    companion object {
        /** Steps of the bundle's `minutely_15` series (place zone), skipping missing values. */
        fun of(bundle: WeatherBundle): List<NowcastStep> {
            val zone = PlaceTime.zoneId(bundle)
            return bundle.minutes.mapNotNull { m ->
                val mm = m.precipMm ?: return@mapNotNull null
                val date = PlaceTime.date(m.time, zone) ?: return@mapNotNull null
                NowcastStep(date, mm)
            }
        }
    }
}

/** Widget / notification rain line for the next 12 hours (`RainOutlook` of WeatherCore.swift). */
object RainOutlook {
    /** An hour counts as wet from 0.1 mm or a 40 % chance, matching how the app phrases rain. */
    fun isWet(hour: HourPoint): Boolean = hour.precipMm >= 0.1 || (hour.precipProb ?: 0.0) >= 40

    /** One short line for the next 12 hours, e.g. "Regen ab 22 Uhr" or "Trocken bis 08 Uhr". */
    fun summary(now: HourPoint, upcoming: List<HourPoint>): String {
        val window = upcoming.take(12)
        if (isWet(now) || now.precipMm > 0) {
            val dry = window.firstOrNull { !isWet(it) }
            return if (dry != null) "Regen bis ${Format.hourLabel(dry.time)}" else "Regen hält an"
        }
        window.firstOrNull { isWet(it) }?.let { return "Regen ab ${Format.hourLabel(it.time)}" }
        window.lastOrNull()?.let { return "Trocken bis ${Format.hourLabel(it.time)}" }
        return "Kein Regen erwartet"
    }

    /** [summary] for a bundle: the current hour against the following ones. */
    fun summary(bundle: WeatherBundle): String? {
        val now = bundle.hours.firstOrNull() ?: return null
        return summary(now, bundle.hours.drop(1))
    }
}

/** The next two hours of the 15-minute nowcast, seen from one moment (`NowcastOutlook` of WeatherCore.swift). */
class NowcastOutlook private constructor(
    val steps: List<NowcastStep>,
    /** IANA zone id of the place, for the clock labels. */
    val zoneId: String,
    val snow: Boolean,
) {
    val values: List<Double> get() = steps.map { it.mm }
    val isWet: Boolean get() = steps.any { it.mm >= WET_MM }
    val rainingNow: Boolean get() = (steps.firstOrNull()?.mm ?: 0.0) >= WET_MM
    val firstWet: NowcastStep? get() = steps.firstOrNull { it.mm >= WET_MM }
    val totalMm: Double get() = steps.sumOf { it.mm }
    val noun: String get() = if (snow) "Schnee" else "Regen"

    /** First dry step after the rain began. */
    val dryFrom: Instant?
        get() {
            val first = firstWet ?: return null
            val index = steps.indexOf(first)
            return steps.drop(index).firstOrNull { it.mm < WET_MM }?.date
        }

    /** "Regen ab 14:25", "Regen bis 15:40", "Regen hält an", "Trocken · nächste 2 Std." */
    val headline: String
        get() {
            val first = firstWet ?: return "Trocken · nächste 2 Std."
            if (rainingNow) return dryFrom?.let { "$noun bis ${Format.time(it, zoneId)}" } ?: "$noun hält an"
            return "$noun ab ${Format.time(first.date, zoneId)}"
        }

    companion object {
        /** mm per step at least this much counts as rain. */
        const val WET_MM = 0.1

        /** Needs at least an hour of steps from [at] on; callers fall back to [RainOutlook] otherwise. */
        fun of(nowcast: List<NowcastStep>, at: Instant, zoneId: String, snow: Boolean): NowcastOutlook? {
            val upcoming = nowcast.filter { it.date.plusSeconds(15 * 60) > at }.take(8)
            if (upcoming.size < 4) return null
            return NowcastOutlook(upcoming, zoneId, snow)
        }

        /** Outlook of a bundle at [at]; snow when the current weather code is a snow code. */
        fun of(bundle: WeatherBundle, at: Instant = Instant.now()): NowcastOutlook? {
            val code = bundle.current.weatherCode
            val snow = code in 71..77 || code == 85 || code == 86
            return of(NowcastStep.of(bundle), at, PlaceTime.zoneId(bundle), snow)
        }
    }
}
