package ch.rolfwalker.wetter.core.logic

import ch.rolfwalker.wetter.core.model.HourPoint
import ch.rolfwalker.wetter.core.model.WindUnit
import kotlin.math.max
import kotlin.math.min

// View-model of the vertical hour list (Jetzt, Verlauf, day sheet): one row per hour with temperature,
// rain and wind side by side, grouped by calendar day.

/** One row of the hour list. */
data class HourRow(
    val hour: HourPoint,
    /** "Jetzt" for the live first row, else "08:00". */
    val time: String,
    val condition: String,
    val glyph: WeatherGlyph,
    val mood: WeatherMood,
    val temperature: String,
    val feelsLike: String,
    val humidity: String,
    /** Rain bar length, 0…1 of the list's maximum. */
    val rainFraction: Double,
    /** "40 % · 0.3 mm", null when dry. */
    val rainLabel: String?,
    /** Numeric speed in the chosen unit. */
    val windSpeed: String,
    /** Gust value, only when it clearly exceeds the speed. */
    val gustLabel: String?,
    /** Degrees the wind blows from, null when the provider sent none. */
    val windDirection: Double?,
    val compass: String?,
    /** Wind / gust bar lengths, 0…1 of the list's maximum (at least 30 km/h scale). */
    val windFraction: Double,
    val gustFraction: Double,
    /** 0…1 wind strength for tinting (strong gusts stand out). */
    val windStrength: Double,
    val isNow: Boolean,
    val isPast: Boolean,
    val details: List<Detail>,
    val accessibilityLabel: String,
) {
    data class Detail(val title: String, val value: String)

    val id: String get() = hour.time

    companion object {
        fun of(hour: HourPoint, unit: WindUnit, maxPrecip: Double, maxWind: Double, isNow: Boolean, isPast: Boolean): HourRow {
            val wmo = WMO.info(hour.code, hour.isDay)
            val time = if (isNow) "Jetzt" else Format.hour(hour.time)
            val temperature = Format.temp(hour.temperature)
            val rainFraction = if (hour.precipMm > 0) max(0.08, min(1.0, hour.precipMm / maxPrecip)) else 0.0
            val wet = hour.precipMm >= 0.05
            val probability = hour.precipProb?.takeIf { it >= 10 }?.let { Format.percent(it) }
            val rainLabel = when {
                probability != null && wet -> "$probability · ${Format.mm(hour.precipMm)}"
                probability != null -> probability
                wet -> Format.mm(hour.precipMm)
                else -> null
            }
            val windSpeed = Format.windValue(hour.wind, unit)
            val gust = hour.gusts?.let { Format.windValue(it, unit) }
            val gustLabel = if (gust != null && gust != windSpeed && (hour.gusts ?: 0.0) > hour.wind) gust else null
            val compass = hour.windDir?.let { Format.windDirection(it) }
            val details = mutableListOf(
                Detail("Gefühlt", Format.temp(hour.feelsLike)),
                Detail("Feuchte", Format.percent(hour.humidity)),
                Detail("Regen", (hour.precipProb?.let { "${Format.percent(it)} · " } ?: "") + Format.mm(hour.precipMm)),
                Detail("Wind", Format.wind(hour.wind, unit) + (compass?.let { " aus $it" } ?: "")),
            )
            hour.gusts?.let { details += Detail("Böen", Format.wind(it, unit)) }
            hour.uv?.takeIf { it >= 0.5 }?.let { details += Detail("UV-Index", Format.fixed(it, 1)) }
            hour.cloud?.let { details += Detail("Bewölkung", Format.percent(it)) }
            val a11y = "$time, ${wmo.label}, $temperature, " +
                (rainLabel?.let { "Regen $it, " } ?: "kein Regen, ") +
                "Wind ${Format.wind(hour.wind, unit)}" + (compass?.let { " aus $it" } ?: "") +
                (gustLabel?.let { ", Böen $it" } ?: "")
            return HourRow(
                hour = hour, time = time, condition = wmo.label, glyph = wmo.glyph, mood = WMO.mood(hour.code, hour.isDay),
                temperature = temperature, feelsLike = Format.temp(hour.feelsLike), humidity = Format.percent(hour.humidity),
                rainFraction = rainFraction, rainLabel = rainLabel, windSpeed = windSpeed, gustLabel = gustLabel,
                windDirection = hour.windDir, compass = compass,
                windFraction = min(1.0, max(0.04, hour.wind / maxWind)),
                gustFraction = hour.gusts?.let { min(1.0, it / maxWind) } ?: 0.0,
                windStrength = min(1.0, max(hour.wind, hour.gusts ?: 0.0) / 80),
                isNow = isNow, isPast = isPast, details = details, accessibilityLabel = a11y,
            )
        }
    }
}

/** A run of rows on one calendar day. */
data class HourListSection(
    /** "Heute", "Morgen", "Montag"; null when the list does not cross midnight. */
    val title: String?,
    /** "3. Okt." */
    val subtitle: String?,
    val rows: List<HourRow>,
) {
    val id: String get() = rows.firstOrNull()?.id ?: "empty"
}

/**
 * @param live the first hour is "Jetzt" (the live forecast); the day sheet passes false and dims past hours.
 * @param dayHeaders label each day when the list spans more than one.
 */
class HourListModel(hours: List<HourPoint>, unit: WindUnit, live: Boolean, dayHeaders: Boolean, now: Double? = null) {
    val sections: List<HourListSection>

    /** Any rain or rain probability in the list; a dry list drops the rain column. */
    val hasRain: Boolean get() = sections.any { s -> s.rows.any { it.rainLabel != null } }
    val isEmpty: Boolean get() = sections.all { it.rows.isEmpty() }

    init {
        val maxPrecip = max(1.0, hours.maxOfOrNull { it.precipMm } ?: 1.0)
        val maxWind = max(30.0, hours.flatMap { listOf(it.wind, it.gusts ?: 0.0) }.maxOrNull() ?: 30.0)
        val nowSeconds = now ?: PlaceTime.wallSeconds(hours.firstOrNull()?.time ?: "") ?: 0.0
        val groups = ArrayList<MutableList<HourRow>>()
        hours.forEachIndexed { index, hour ->
            val past = !live && (PlaceTime.wallSeconds(hour.time) ?: Double.POSITIVE_INFINITY) + 3600 <= nowSeconds
            val row = HourRow.of(hour, unit, maxPrecip, maxWind, live && index == 0, past)
            val last = groups.lastOrNull()?.lastOrNull()
            if (last != null && Format.isSameCalendarDay(last.hour.time, hour.time)) groups.last() += row
            else groups += mutableListOf(row)
        }
        val labelled = dayHeaders && groups.size > 1
        sections = groups.mapIndexed { index, rows ->
            val first = rows.firstOrNull()
            if (!labelled || first == null) HourListSection(null, null, rows)
            else HourListSection(
                when (index) { 0 -> "Heute"; 1 -> "Morgen"; else -> Format.weekdayLong(first.hour.time) },
                Format.dayMonth(first.hour.time),
                rows,
            )
        }
    }
}
