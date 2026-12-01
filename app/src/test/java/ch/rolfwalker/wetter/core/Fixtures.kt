package ch.rolfwalker.wetter.core

import ch.rolfwalker.wetter.core.logic.PlaceTime
import ch.rolfwalker.wetter.core.model.DayPoint
import ch.rolfwalker.wetter.core.model.ForecastCurrent
import ch.rolfwalker.wetter.core.model.HourPoint
import ch.rolfwalker.wetter.core.model.MinutePoint
import ch.rolfwalker.wetter.core.model.Place
import ch.rolfwalker.wetter.core.model.WeatherBundle

/** Small hand-made bundles for logic tests (Bern, Europe/Zurich, starting 2026-07-01T14:00). */
object Fixtures {
    const val START = "2026-07-01T14:00"

    fun hour(time: String, precipMm: Double = 0.0, prob: Double? = null, code: Int = 1, temp: Double = 20.0) = HourPoint(
        time = time, temperature = temp, feelsLike = temp, code = code, precipProb = prob, precipMm = precipMm,
        wind = 10.0, humidity = 60.0, isDay = true, windDir = 270.0, gusts = 20.0, cloud = 30.0,
    )

    fun hours(mm: List<Double>, probs: List<Double?> = mm.map { null }) =
        mm.indices.map { hour(PlaceTime.addingMinutes(START, it * 60)!!, mm[it], probs[it]) }

    fun minutes(mm: List<Double?>) = mm.indices.map { MinutePoint(time = PlaceTime.addingMinutes(START, it * 15)!!, precipMm = mm[it]) }

    fun bundle(
        hours: List<HourPoint> = hours(List(24) { 0.0 }),
        minutes: List<MinutePoint> = emptyList(),
        code: Int = 1,
        precipitation: Double = 0.0,
    ) = WeatherBundle(
        place = Place.BERN,
        timezone = "Europe/Zurich",
        current = ForecastCurrent(
            time = START, temperature = 20.0, humidity = 60.0, apparentTemperature = 20.0, weatherCode = code,
            windSpeed = 10.0, windDirection = 270.0, windGusts = 20.0, isDay = 1, precipitation = precipitation,
            pressure = 1013.0, cloudCover = 30.0,
        ),
        hours = hours,
        allHours = hours,
        minutes = minutes,
        days = listOf(
            DayPoint(date = "2026-07-01", code = code, tMax = 24.0, tMin = 14.0, precipMm = 0.0, precipProb = 10.0,
                sunrise = "2026-07-01T05:35", sunset = "2026-07-01T21:30", uvMax = 7.0, windMax = 20.0),
        ),
        fetchedAt = "2026-07-01T12:00:00.000Z",
    )
}
