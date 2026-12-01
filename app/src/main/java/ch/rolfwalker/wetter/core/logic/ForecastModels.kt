package ch.rolfwalker.wetter.core.logic

import ch.rolfwalker.wetter.core.model.DayPoint
import ch.rolfwalker.wetter.core.model.HourPoint
import ch.rolfwalker.wetter.core.model.Place
import ch.rolfwalker.wetter.core.model.WeatherBundle
import ch.rolfwalker.wetter.core.model.WindUnit
import java.time.Instant
import kotlin.math.max

// View-model computations of the forecast components (hourly strip, daily trend, day / hour detail,
// Verlauf charts, hero card). See CardModels.kt for the idea.

private fun regenSuffix(prob: Double?) = prob?.let { ", Regen ${Format.percent(it)}" } ?: ""

/** One hour tile (HourlyForecast / DayDetail strips). */
data class HourCell(
    val hour: HourPoint,
    /** "Jetzt" for the first tile of the live strip, else "08 Uhr". */
    val label: String,
    val accessibilityLabel: String,
    val temperature: String,
    val mood: WeatherMood,
    val glyph: WeatherGlyph,
    /** Rain bar height in percent of the strip's maximum (at least 8). */
    val barPercent: Double,
    /** "40 %" */
    val probability: String?,
    val isNow: Boolean,
    /** Hour already over (DayDetail dims it). */
    val isPast: Boolean,
) {
    companion object {
        fun of(hour: HourPoint, label: String, maxPrecip: Double, isNow: Boolean = false, isPast: Boolean = false) = HourCell(
            hour = hour,
            label = label,
            accessibilityLabel = "$label, ${Format.temp(hour.temperature)}${regenSuffix(hour.precipProb)}",
            temperature = Format.temp(hour.temperature),
            mood = WMO.mood(hour.code, hour.isDay),
            glyph = WMO.glyph(hour.code, hour.isDay),
            barPercent = max(8.0, (hour.precipMm / maxPrecip) * 100),
            probability = hour.precipProb?.let { Format.percent(it) },
            isNow = isNow,
            isPast = isPast,
        )
    }
}

// region Nächste 24 Stunden (HourlyForecast.svelte)

data class HourlyForecastModel(
    val title: String,
    /** "Regen lässt nach · Nullgradgrenze 2650 m" (only on the full strip) */
    val subtitle: String?,
    val cells: List<HourCell>,
    /** Compact strip (4 equal columns) instead of the horizontal scroller. */
    val compact: Boolean,
) {
    companion object {
        /**
         * @param embedded strip embedded in the Verlauf page ("24 Stunden", no subtitle)
         * @param limit cap on visible hours (4 on Jetzt)
         */
        fun of(bundle: WeatherBundle, embedded: Boolean = false, limit: Int? = null, now: Instant = Instant.now()): HourlyForecastModel {
            val hours = limit?.let { bundle.hours.take(it) } ?: bundle.hours
            val compact = limit?.let { it <= 4 } ?: false
            val title = if (embedded) "24 Stunden" else if (compact) "Nächste 4 Stunden" else "Nächste 24 Stunden"
            val line = Insights.insightLine(bundle, now)
            val snow = Insights.snowFrost(bundle).snowLabel
            val subtitle = if (!embedded && (line != null || snow != null)) {
                (line ?: "") + (if (line != null && snow != null) " · " else "") + (snow ?: "")
            } else null
            val maxPrecip = max(1.0, hours.maxOfOrNull { it.precipMm } ?: 1.0)
            val cells = hours.mapIndexed { i, h ->
                HourCell.of(h, if (i == 0) "Jetzt" else Format.hourLabel(h.time), maxPrecip, isNow = i == 0)
            }
            return HourlyForecastModel(title, subtitle, cells, compact)
        }
    }
}

// endregion
// region Tages-Trend (DailyForecast.svelte)

data class DailyForecastModel(
    /** "7-Tage-Trend" / "Tages-Trend" */
    val title: String,
    val rows: List<Row>,
) {
    data class Row(
        val day: DayPoint,
        /** "Heute" or "Fr" */
        val label: String,
        /** "2. Okt." */
        val dayMonth: String,
        val mood: WeatherMood,
        val glyph: WeatherGlyph,
        val accessibilityLabel: String,
        /** "8° / 17°" */
        val range: String,
        val probability: String?,
        /** Temperature bar: left offset and width in percent of the row (width at least 8). */
        val barLeftPercent: Double,
        val barWidthPercent: Double,
    )

    companion object {
        fun of(bundle: WeatherBundle): DailyForecastModel {
            val days = bundle.days
            val minT = days.minOfOrNull { it.tMin } ?: 0.0
            val maxT = days.maxOfOrNull { it.tMax } ?: 0.0
            val span = max(1.0, maxT - minT)
            val rows = days.mapIndexed { i, d ->
                Row(
                    day = d,
                    label = if (i == 0) "Heute" else Format.weekday(d.date),
                    dayMonth = Format.dayMonth(d.date),
                    mood = WMO.mood(d.code, true),
                    glyph = WMO.glyph(d.code, true),
                    accessibilityLabel = "${if (i == 0) "Heute" else Format.weekdayLong(d.date)}, ${Format.temp(d.tMin)} bis " +
                        "${Format.temp(d.tMax)}${regenSuffix(d.precipProb)}, Details öffnen",
                    range = "${Format.temp(d.tMin)} / ${Format.temp(d.tMax)}",
                    probability = d.precipProb?.let { Format.percent(it) },
                    barLeftPercent = ((d.tMin - minT) / span) * 100,
                    barWidthPercent = max(8.0, ((d.tMax - d.tMin) / span) * 100),
                )
            }
            return DailyForecastModel(if (days.isEmpty()) "Tages-Trend" else "${days.size}-Tage-Trend", rows)
        }
    }
}

// endregion
// region Tagesdetail (DayDetail.svelte)

data class UvValue(
    /** "6.2" */
    val value: String,
    val tone: ScaleTone,
)

data class DayDetailModel(
    val day: DayPoint,
    val isToday: Boolean,
    /** "2. Okt." */
    val dateLabel: String,
    /** "Heute · Leichter Regen" */
    val title: String,
    val wmoLabel: String,
    val glyph: WeatherGlyph,
    val mood: WeatherMood,
    val atmosphere: HeroAtmosphere,
    val scene: SkyScene,
    /** "8° / 17°" */
    val range: String,
    /** "60 % · 2.4 mm" */
    val precipitation: String,
    /** "Wind max" value */
    val windMax: String,
    val uv: UvValue?,
    /** "06:50 – 19:12" */
    val sun: String,
    val dayChips: List<DayChip>,
    /** Hours of that day (from `allHours`, else `hours`); empty before the next refresh. */
    val hourList: HourListModel,
) {
    data class DayChip(
        val date: String,
        /** "Heute" or "Fr" */
        val label: String,
    )

    companion object {
        fun of(day: DayPoint, bundle: WeatherBundle, unit: WindUnit): DayDetailModel {
            val todayDate = bundle.days.firstOrNull()?.date
            val dayHours = Format.hoursOnDay(bundle.allHours ?: bundle.hours, day.date)
            val nowSeconds = PlaceTime.wallSeconds(bundle.current.time) ?: Instant.now().epochSecondsD
            val wmo = WMO.info(day.code, true)
            val isToday = day.date == todayDate
            return DayDetailModel(
                day = day,
                isToday = isToday,
                dateLabel = Format.dayMonth(day.date),
                title = "${if (isToday) "Heute" else Format.weekdayLong(day.date)} · ${wmo.label}",
                wmoLabel = wmo.label,
                glyph = wmo.glyph,
                mood = WMO.mood(day.code, true),
                atmosphere = WMO.heroAtmosphere(day.code, true),
                scene = SkyScene.of(day.code, true),
                range = "${Format.temp(day.tMin)} / ${Format.temp(day.tMax)}",
                precipitation = (day.precipProb?.let { "${Format.percent(it)} · " } ?: "") + Format.mm(day.precipMm),
                windMax = Format.wind(day.windMax, unit),
                uv = day.uvMax?.let { UvValue(Format.fixed(it, 1), AQI.uvLevel(it).tone) },
                sun = "${Format.time(day.sunrise)} – ${Format.time(day.sunset)}",
                dayChips = bundle.days.mapIndexed { i, item ->
                    DayChip(item.date, if (i == 0 || item.date == todayDate) "Heute" else Format.weekday(item.date))
                },
                hourList = HourListModel(dayHours, unit, live = false, dayHeaders = false, now = nowSeconds),
            )
        }
    }
}

// endregion
// region Stundendetail (HourDetail.svelte)

data class HourDetailModel(
    val hour: HourPoint,
    /** "14:00 · Leichter Regen" */
    val title: String,
    val wmoLabel: String,
    val glyph: WeatherGlyph,
    val mood: WeatherMood,
    val atmosphere: HeroAtmosphere,
    val scene: SkyScene,
    val temperature: String,
    val feelsLike: String,
    val wind: String,
    /** "40 % · 0.3 mm" */
    val rain: String,
    val humidity: String,
    val uv: UvValue?,
) {
    companion object {
        fun of(hour: HourPoint, unit: WindUnit): HourDetailModel {
            val wmo = WMO.info(hour.code, hour.isDay)
            return HourDetailModel(
                hour = hour,
                title = "${Format.time(hour.time)} · ${wmo.label}",
                wmoLabel = wmo.label,
                glyph = wmo.glyph,
                mood = WMO.mood(hour.code, hour.isDay),
                atmosphere = WMO.heroAtmosphere(hour.code, hour.isDay),
                scene = SkyScene.of(hour.code, hour.isDay),
                temperature = Format.temp(hour.temperature),
                feelsLike = Format.temp(hour.feelsLike),
                wind = Format.wind(hour.wind, unit),
                rain = (hour.precipProb?.let { "${Format.percent(it)} · " } ?: "") + "${Format.fixed(hour.precipMm, 1)} mm",
                humidity = Format.percent(hour.humidity),
                uv = hour.uv?.let { UvValue(Format.fixed(it, 1), AQI.uvLevel(it).tone) },
            )
        }
    }
}

// endregion
// region Regen + Wind (VerlaufCharts.svelte)

data class VerlaufChartsModel(
    val rainBars: List<RainBar>,
    /** "Nächste Stunde 0.3 mm · Wahrscheinlichkeit 40 %" */
    val rainFooter: String?,
    val windBars: List<WindBarItem>,
    val windAriaLabel: String,
    val hasGusts: Boolean,
    /** "Zahl Wind · kleiner Böen · km/h" */
    val windFooter: String,
) {
    data class RainBar(
        val time: String,
        /** "08:00" */
        val hourLabel: String,
        val mm: Double,
        /** Bar height in percent (at least 10). */
        val heightPercent: Double,
        /** "08:00 · 0.3 mm" */
        val title: String,
    )

    data class WindBarItem(
        val bar: WindBar,
        val hourLabel: String,
        /** Numeric speed in the chosen unit. */
        val speedLabel: String,
        val gustLabel: String?,
        /** Gust label is only shown when it differs from the speed label. */
        val showsGust: Boolean,
        val speedHeightPercent: Double,
        val gustHeightPercent: Double?,
        /** "NW" */
        val compass: String,
        /** "08:00 · 12 km/h aus NW · Böen 30 km/h" */
        val title: String,
    )

    companion object {
        const val RAIN_ARIA_LABEL = "Niederschlag nächste 12 Stunden, stündlich"

        fun of(bundle: WeatherBundle, unit: WindUnit): VerlaufChartsModel {
            val hours = bundle.hours.take(12)
            val maxPrecip = max(0.2, hours.maxOfOrNull { it.precipMm } ?: 0.2)
            val rainBars = hours.map {
                RainBar(it.time, Format.hour(it.time), it.precipMm, max(10.0, (it.precipMm / maxPrecip) * 100),
                    "${Format.hour(it.time)} · ${Format.mm(it.precipMm)}")
            }
            val first = hours.firstOrNull()
            val rainFooter = first?.let { f ->
                "Nächste Stunde ${Format.mm(f.precipMm)}" + (f.precipProb?.let { " · Wahrscheinlichkeit ${Format.percent(it)}" } ?: "")
            }
            val bars = Insights.windHourBars(bundle.hours, 12)
            val maxWind = max(1.0, bars.flatMap { listOf(it.speed, it.gusts ?: 0.0) }.maxOrNull() ?: 1.0)
            val hasGusts = bars.any { it.gusts != null }
            val windBars = bars.map { bar ->
                val speed = Format.windValue(bar.speed, unit)
                val gust = bar.gusts?.let { Format.windValue(it, unit) }
                val compass = Format.windDirection(bar.direction)
                WindBarItem(
                    bar = bar,
                    hourLabel = Format.hour(bar.time),
                    speedLabel = speed,
                    gustLabel = gust,
                    showsGust = gust != null && gust != speed,
                    speedHeightPercent = max(8.0, (bar.speed / maxWind) * 100),
                    gustHeightPercent = bar.gusts?.let { max(8.0, (it / maxWind) * 100) },
                    compass = compass,
                    title = "${Format.time(bar.time)} · ${Format.wind(bar.speed, unit)} aus $compass" +
                        (bar.gusts?.let { " · Böen ${Format.wind(it, unit)}" } ?: ""),
                )
            }
            return VerlaufChartsModel(
                rainBars = rainBars,
                rainFooter = rainFooter,
                windBars = windBars,
                windAriaLabel = Insights.windChartAriaLabel(bars),
                hasGusts = hasGusts,
                windFooter = "Zahl Wind${if (hasGusts) " · kleiner Böen" else ""} · ${Format.windUnitLabel(unit)}",
            )
        }
    }
}

// endregion
// region Hero (CurrentHero.svelte)

data class CurrentHeroModel(
    val placeName: String,
    /** "Bern, Schweiz" */
    val placeLabel: String,
    /** "Aktualisiert vor 3 Min. · 12:50" */
    val refreshStatus: String,
    val temperature: String,
    val conditionLabel: String,
    val glyph: WeatherGlyph,
    val isDay: Boolean,
    val code: Int,
    val mood: WeatherMood,
    val atmosphere: HeroAtmosphere,
    val scene: SkyScene,
    /** "Gefühlt 12°" */
    val feelsLike: String,
    /** "Station Zürich 12.3° · gemessen 12:50" */
    val stationLine: String?,
    /** "Wetteränderung: …" (Jetzt page only) */
    val proactiveLine: String?,
    val insight: String?,
    val clothing: String?,
    /** Rain / wind / metrics strip (Jetzt page only) */
    val details: Details?,
    /** Moon phase line of the Favoriten hero ("Zunehmender Mond · Mond ↑ 12:00") */
    val moon: MoonLine?,
    /** "Heute 8° bis 17°" */
    val todayRange: String?,
) {
    data class Details(
        val precip: PrecipNowSummary,
        /** "12 km/h" */
        val wind: String,
        /** "aus NW · Böen 30 km/h" */
        val windDetail: String,
        /** "Feuchte 55 % · Druck 1’013 hPa · Bewölkung 50 %" */
        val metrics: String?,
        /** "Sonne 06:50 – 19:12" */
        val sunLine: String?,
    )

    data class MoonLine(
        val cycle: Double,
        val southern: Boolean,
        val label: String,
        /** "Mond ↓ 01:00 · ↑ 17:16" */
        val timesLine: String,
    )

    companion object {
        /**
         * @param lean Favoriten hero (tapping opens Jetzt): no now-details, moon line instead
         * @param proactivity stored notice of this place (shown on Jetzt only)
         */
        fun of(
            bundle: WeatherBundle,
            place: Place,
            unit: WindUnit,
            stale: Boolean = false,
            offline: Boolean = false,
            lean: Boolean = false,
            proactivity: ProactivityNotice? = null,
            now: Instant = Instant.now(),
        ): CurrentHeroModel {
            val c = bundle.current
            val isDay = c.isDay == 1
            val wmo = WMO.info(c.weatherCode, isDay)
            val today = bundle.days.firstOrNull()
            val tz = bundle.timezone
            var details: Details? = null
            var moon: MoonLine? = null
            if (lean) {
                val view = MoonViewModel.make(bundle, now)
                moon = MoonLine(view.info.cycle, view.southern, view.info.label, MoonViewModel.timesLine(view.today))
            } else {
                val metrics = listOf(
                    "Feuchte ${Format.percent(c.humidity)}",
                    "Druck ${Format.hpa(c.pressure)}",
                    "Bewölkung ${Format.percent(c.cloudCover)}",
                )
                val sunLine = if (today != null && today.sunrise.isNotEmpty() && today.sunset.isNotEmpty()) {
                    "Sonne ${Format.time(today.sunrise, tz)} – ${Format.time(today.sunset, tz)}"
                } else null
                details = Details(
                    precip = Insights.precipNowSummary(bundle),
                    wind = Format.wind(c.windSpeed, unit),
                    windDetail = "aus ${Format.windDirection(c.windDirection)} · Böen ${Format.wind(c.windGusts, unit)}",
                    // Non-breaking spaces inside a metric: the line wraps between metrics, never between "84" and "%".
                    metrics = metrics.joinToString(" · ") { it.replace(" ", " ") },
                    sunLine = sunLine,
                )
            }
            return CurrentHeroModel(
                placeName = place.name,
                placeLabel = Format.placeLabel(place),
                refreshStatus = Format.refreshStatus(bundle.fetchedAt, stale, now, offline),
                temperature = Format.temp(c.temperature),
                conditionLabel = wmo.label,
                glyph = wmo.glyph,
                isDay = isDay,
                code = c.weatherCode,
                mood = WMO.mood(c.weatherCode, isDay),
                atmosphere = WMO.heroAtmosphere(c.weatherCode, isDay),
                scene = SkyScene.of(c.weatherCode, isDay),
                feelsLike = "Gefühlt ${Format.temp(c.apparentTemperature)}",
                stationLine = bundle.station?.let { Format.stationLine(it, tz) },
                proactiveLine = if (lean) null else proactivity?.line,
                insight = Insights.insightLine(bundle, now),
                clothing = Insights.clothingLine(bundle),
                details = details,
                moon = moon,
                todayRange = today?.let { "Heute ${Format.temp(it.tMin)} bis ${Format.temp(it.tMax)}" },
            )
        }
    }
}

// endregion
