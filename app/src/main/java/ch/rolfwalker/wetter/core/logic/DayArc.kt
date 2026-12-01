package ch.rolfwalker.wetter.core.logic

import ch.rolfwalker.wetter.core.model.WeatherBundle
import java.time.Duration
import java.time.Instant

/** Data behind the 24-hour arc on Jetzt: temperature curve, rain bars, sunrise / sunset and wind extremes. */
class DayArc private constructor(
    val points: List<Point>,
    val suns: List<SunEvent>,
    val timeZone: String,
    /** Full-hour dates every three hours, for the x axis. */
    val ticks: List<Instant>,
    val tMin: Point,
    val tMax: Point,
    val maxMm: Double,
    val windMax: Double,
    val gustMax: Double,
) {
    data class Point(
        val date: Instant,
        val temperature: Double,
        val mm: Double,
        val probability: Double?,
        val code: Int,
        val isDay: Boolean,
        val wind: Double,
        val gust: Double,
        val windDirection: Double?,
    )

    data class SunEvent(val date: Instant, val rise: Boolean, val label: String)

    /** The point closest in time to [date]. */
    fun nearest(date: Instant): Point =
        points.minByOrNull { kotlin.math.abs(Duration.between(date, it.date).toMillis()) } ?: points[0]

    /** "Jetzt", "Heute 14:00" or "Mi 02:00" for the readout of a point. */
    fun readoutTitle(point: Point, isFirst: Boolean): String {
        if (isFirst) return "Jetzt"
        val parts = PlaceTime.parts(point.date, timeZone)
        val now = PlaceTime.parts(points[0].date, timeZone)
        val day = if (parts.dateKey == now.dateKey) "Heute" else Format.weekday(parts.dateKey)
        return "$day ${parts.clock}"
    }

    /** "14" for the axis label of a tick. */
    fun hourLabel(date: Instant): String = PlaceTime.twoDigits(PlaceTime.parts(date, timeZone).hour)

    companion object {
        fun of(bundle: WeatherBundle): DayArc? {
            val zone = PlaceTime.zoneId(bundle)
            val points = bundle.hours.mapNotNull { h ->
                val date = PlaceTime.date(h.time, zone) ?: return@mapNotNull null
                Point(date, h.temperature, h.precipMm, h.precipProb, h.code, h.isDay, h.wind, h.gusts ?: h.wind, h.windDir)
            }.toMutableList()
            val c = bundle.current
            val nowDate = PlaceTime.date(c.time, zone)
            val firstHour = points.firstOrNull()
            if (nowDate != null && firstHour != null && Duration.between(nowDate, firstHour.date).seconds > 60) {
                points.add(
                    0,
                    Point(nowDate, c.temperature, c.precipitation, bundle.hours.firstOrNull()?.precipProb, c.weatherCode,
                        c.isDay == 1, c.windSpeed, c.windGusts, c.windDirection),
                )
            }
            if (points.size < 6) return null
            val first = points.first()
            val last = points.last()
            val low = points.minBy { it.temperature }
            val high = points.maxBy { it.temperature }
            val suns = ArrayList<SunEvent>()
            for (day in bundle.days.take(3)) {
                for ((iso, rise) in listOf(day.sunrise to true, day.sunset to false)) {
                    val date = PlaceTime.date(iso, zone) ?: continue
                    if (date > first.date && date < last.date) suns += SunEvent(date, rise, Format.time(date, zone))
                }
            }
            val ticks = points.mapIndexedNotNull { i, p ->
                if (PlaceTime.parts(p.date, zone).hour % 3 == 0 && i > 0) p.date else null
            }
            return DayArc(
                points = points,
                suns = suns.sortedBy { it.date },
                timeZone = zone,
                ticks = ticks,
                tMin = low,
                tMax = high,
                maxMm = points.maxOf { it.mm },
                windMax = bundle.hours.maxOfOrNull { it.wind } ?: 0.0,
                gustMax = bundle.hours.mapNotNull { it.gusts }.maxOrNull() ?: 0.0,
            )
        }
    }
}
