package ch.rolfwalker.wetter.core.logic

import ch.rolfwalker.wetter.core.model.AlertItem
import ch.rolfwalker.wetter.core.model.AvalancheBulletin
import ch.rolfwalker.wetter.core.model.PassObservation
import ch.rolfwalker.wetter.core.model.Place
import ch.rolfwalker.wetter.core.model.WeatherBundle
import ch.rolfwalker.wetter.core.model.WindUnit
import java.time.Instant
import kotlin.math.max

// View-model computations of the topic / card components (the PWA's Svelte `<script>` blocks).
// Plain values: build them from a WeatherBundle, render with Compose. Strings are final German display text.

// region Luft & Pollen (AirQuality.svelte)

data class AirCardModel(
    val aqiValue: Double?,
    val aqi: ScaleLevel,
    /** "23 · Gut" */
    val aqiText: String?,
    /** Fill of the AQI bar in percent (at least 6). */
    val aqiBarPercent: Double,
    /** "PM2.5 12.3 µg/m³ · PM10 20.1 µg/m³" */
    val particulateLine: String?,
    val pollen: List<PollenRow>,
    val trend: List<TrendBar>,
    /** "CAPE 120 J/kg · Modell Open-Meteo" */
    val capeLine: String?,
    /** Card is shown at all (on the Luft page an empty placeholder is shown otherwise). */
    val visible: Boolean,
) {
    data class PollenRow(val name: String, val level: ScaleLevel)

    data class TrendBar(
        val time: String,
        val pm25: Double,
        /** Bar height in percent of the row (10 … 100). */
        val heightPercent: Double,
        /** "PM2.5 12.3" */
        val title: String,
    )

    val hasPollen: Boolean get() = pollen.isNotEmpty()

    /** Two-column layout on wide pages: air and pollen side by side. */
    fun isSplit(page: Boolean): Boolean = page && (aqiValue != null || trend.isNotEmpty()) && hasPollen

    companion object {
        fun of(bundle: WeatherBundle?): AirCardModel {
            val air = bundle?.air
            val value = air?.europeanAqi
            val pm = listOfNotNull(
                air?.pm25?.let { "PM2.5 ${Format.fixed(it, 1)} µg/m³" },
                air?.pm10?.let { "PM10 ${Format.fixed(it, 1)} µg/m³" },
            )
            val rows = listOfNotNull(
                bundle?.pollen?.alder?.let { PollenRow("Erle", AQI.pollenLevel(it)) },
                bundle?.pollen?.birch?.let { PollenRow("Birke", AQI.pollenLevel(it)) },
                bundle?.pollen?.grass?.let { PollenRow("Gräser", AQI.pollenLevel(it)) },
            )
            val points = (bundle?.airTrend ?: emptyList()).filter { it.pm25 != null }
            val maxPm = max(8.0, points.maxOfOrNull { it.pm25 ?: 0.0 } ?: 0.0)
            val trend = points.map {
                val v = it.pm25 ?: 0.0
                TrendBar(it.time, v, max(10.0, (v / maxPm) * 100), "PM2.5 ${Format.fixed(v, 1)}")
            }
            val cape = bundle?.hours?.firstOrNull()?.cape
            return AirCardModel(
                aqiValue = value,
                aqi = AQI.europeanAqi(value),
                aqiText = value?.let { "${Format.plain(it)} · ${AQI.europeanAqi(it).label}" },
                aqiBarPercent = max(6.0, AQI.europeanAqi(value).ratio * 100),
                particulateLine = pm.takeIf { it.isNotEmpty() }?.joinToString(" · "),
                pollen = rows,
                trend = trend,
                capeLine = cape?.let { "CAPE ${Format.plain(Format.jsRound(it))} J/kg · Modell Open-Meteo" },
                visible = value != null || rows.isNotEmpty() || points.isNotEmpty() || cape != null,
            )
        }
    }
}

// endregion
// region Höhen (AlpsCard.svelte)

data class AlpsCardModel(
    /** "Nullgradgrenze 2650 m" */
    val snowLabel: String?,
    val bands: List<Band>,
) {
    data class Band(
        val elevation: Double,
        /** "1500 m" */
        val title: String,
        val temperature: String?,
        /** "12 km/h NW" */
        val wind: String?,
    )

    val visible: Boolean get() = bands.isNotEmpty() || snowLabel != null

    companion object {
        fun of(bundle: WeatherBundle, unit: WindUnit): AlpsCardModel = AlpsCardModel(
            snowLabel = Insights.snowFrost(bundle).snowLabel,
            bands = bundle.elevations.filter { it.temperature != null || it.wind != null }.map { b ->
                val wind = b.wind?.let { w -> Format.wind(w, unit) + (b.windDir?.let { " " + Format.windDirection(it) } ?: "") }
                Band(b.elevation, "${Format.plain(b.elevation)} m", b.temperature?.let { Format.temp(it) }, wind)
            },
        )
    }
}

// endregion
// region Seen (LakesCard.svelte)

data class LakesCardModel(val lakes: List<Row>) {
    data class Row(
        val id: String,
        val name: String,
        /** "12 km entfernt" */
        val distance: String,
        /** "Wassertemp. 18.5°" */
        val waterTemp: String?,
        val tempSource: String?,
        /** "Wellen 0.3 m" */
        val waves: String?,
    )

    val visible: Boolean get() = lakes.isNotEmpty()

    companion object {
        fun of(bundle: WeatherBundle): LakesCardModel = LakesCardModel(
            bundle.lakes.filter { it.waterTemp != null || it.waveHeight != null }.map { l ->
                Row(
                    id = l.id,
                    name = l.name,
                    distance = "${Format.plain(Format.jsRound(l.distanceKm))} km entfernt",
                    waterTemp = l.waterTemp?.let { "Wassertemp. ${Format.fixed(it, 1)}°" },
                    tempSource = if (l.waterTemp != null) l.tempSource?.takeIf { it.isNotEmpty() } else null,
                    waves = l.waveHeight?.let { "Wellen ${Format.fixed(it, 1)} m" },
                )
            },
        )
    }
}

// endregion
// region Pässe (PassesCard.svelte)

data class PassesCardModel(val rows: List<Row>) {
    data class Row(
        val id: String,
        val name: String,
        /** "12 km entfernt · SMA" */
        val distanceLine: String,
        val temperature: String?,
        /** "30 km/h NW" */
        val wind: String?,
        val observedAt: String?,
    )

    companion object {
        const val SUBTITLE = "SwissMetNet, im Umkreis von 80 km"

        fun of(passes: List<PassObservation>, unit: WindUnit): PassesCardModel = PassesCardModel(
            passes.map { p ->
                Row(
                    id = p.id,
                    name = p.name,
                    distanceLine = "${Format.plain(Format.jsRound(p.distanceKm))} km entfernt · ${p.id}",
                    temperature = p.temperature?.let { Format.temp(it) },
                    wind = p.windKmh?.let { w -> Format.wind(w, unit) + (p.windDir?.let { " " + Format.windDirection(it) } ?: "") },
                    observedAt = p.observedAt?.takeIf { it.isNotEmpty() }?.let { Format.time(it) },
                )
            },
        )
    }
}

// endregion
// region Wind jetzt (WindCard.svelte)

data class WindCardModel(
    /** "12 km/h" */
    val speed: String,
    /** "aus NW · Böen 30 km/h" */
    val detail: String,
    /** "CAPE 120 J/kg · Modell" (full card only) */
    val capeLine: String?,
    /** Böen (Stunde), Luftfeuchtigkeit, Luftdruck, Bewölkung (full card only) */
    val tiles: List<Tile>,
) {
    data class Tile(val label: String, val value: String)

    companion object {
        fun of(bundle: WeatherBundle, unit: WindUnit, compact: Boolean = false): WindCardModel {
            val c = bundle.current
            val hour = bundle.hours.firstOrNull()
            val speed = Format.wind(c.windSpeed, unit)
            val detail = "aus ${Format.windDirection(c.windDirection)} · Böen ${Format.wind(c.windGusts, unit)}"
            if (compact) return WindCardModel(speed, detail, null, emptyList())
            val tiles = listOfNotNull(
                hour?.gusts?.let { Tile("Böen (Stunde)", Format.wind(it, unit)) },
                Tile("Luftfeuchtigkeit", Format.percent(c.humidity)),
                Tile("Luftdruck", "${Format.plain(Format.jsRound(c.pressure))} hPa"),
                Tile("Bewölkung", "${Format.plain(Format.jsRound(c.cloudCover))} %"),
            )
            return WindCardModel(speed, detail, hour?.cape?.let { "CAPE ${Format.plain(Format.jsRound(it))} J/kg · Modell" }, tiles)
        }
    }
}

// endregion
// region Kennzahlen (MetricGrid.svelte)

data class MetricGridModel(val tiles: List<Tile>) {
    enum class Kind { UV, AQI, SUN, RAIN, PRESSURE }

    data class Tile(
        val kind: Kind,
        val title: String,
        val icon: AppIconName,
        /** Scale tone (UV / AQI tiles) or accent of the tile (`wx-chip-*`). */
        val tone: ScaleTone?,
        val accent: AccentTone?,
        val value: String,
        val subtitle: String?,
        /** Sunset line carries its own icon (`sunset`). */
        val subtitleIcon: AppIconName? = null,
    )

    companion object {
        /** Empty when the bundle has no current / today data (the PWA renders nothing then). */
        fun of(bundle: WeatherBundle?): MetricGridModel {
            val today = bundle?.days?.firstOrNull() ?: return MetricGridModel(emptyList())
            val c = bundle.current
            val hour = bundle.hours.firstOrNull()
            val list = ArrayList<Tile>()
            (hour?.uv ?: bundle.air?.uvIndex ?: today.uvMax)?.let { v ->
                val uv = AQI.uvLevel(v)
                list += Tile(Kind.UV, "UV-Index", AppIconName.SUN, uv.tone, null, Format.fixed(v, 1), uv.label)
            }
            bundle.air?.europeanAqi?.let { v ->
                val aqi = AQI.europeanAqi(v)
                list += Tile(Kind.AQI, "Luftqualität", AppIconName.GAUGE, aqi.tone, null, Format.plain(v), aqi.label)
            }
            if (today.sunrise.isNotEmpty() && today.sunset.isNotEmpty()) {
                list += Tile(Kind.SUN, "Sonnenaufgang", AppIconName.SUNRISE, null, AccentTone.CLEAR, Format.time(today.sunrise),
                    "Untergang ${Format.time(today.sunset)}", AppIconName.SUNSET)
            }
            val prob = today.precipProb
            list += if (prob != null) {
                Tile(Kind.RAIN, "Regenrisiko", AppIconName.DROP, null, AccentTone.RAIN, Format.percent(prob),
                    "${Format.fixed(today.precipMm, 1)} mm heute")
            } else {
                Tile(Kind.RAIN, "Niederschlag", AppIconName.DROP, null, AccentTone.RAIN, "${Format.fixed(today.precipMm, 1)} mm", null)
            }
            list += Tile(Kind.PRESSURE, "Druck & Feuchte", AppIconName.EYE, null, AccentTone.FOG, Format.hpa(c.pressure),
                "${Format.percent(c.humidity)} relative Feuchte")
            return MetricGridModel(list)
        }
    }
}

// endregion
// region Warnungen (WarningsCard.svelte)

object WarningsLogic {
    /** Tone of an alert tile. */
    fun tone(severity: AlertItem.Severity): ScaleTone = when (severity) {
        AlertItem.Severity.EXTREME, AlertItem.Severity.SEVERE -> ScaleTone.BAD
        AlertItem.Severity.MODERATE -> ScaleTone.WARN
        AlertItem.Severity.MINOR -> ScaleTone.FAIR
        AlertItem.Severity.UNKNOWN -> ScaleTone.NEUTRAL
    }

    /** "gültig 2. Okt. 14:00 – 3. Okt. 06:00" in the place's zone. */
    fun validity(alert: AlertItem, bundle: WeatherBundle?, place: Place): String? {
        val zone = bundle?.timezone?.takeIf { it.isNotEmpty() } ?: place.timezone
        return Format.alertValidity(alert.onset, alert.expires, zone)
    }

    /** Headline is only shown when it adds something to the event name. */
    fun shownHeadline(alert: AlertItem): String? = alert.headline.takeIf { it.isNotEmpty() && it != alert.event }

    /** Avalanche bulletin only counts as a warning when it is available and has a level. */
    fun shownAvalanche(bulletin: AvalancheBulletin?): AvalancheBulletin? =
        bulletin?.takeIf { it.available && it.level != null }

    fun isVisible(alerts: List<AlertItem>, avalanche: AvalancheBulletin?): Boolean =
        alerts.isNotEmpty() || shownAvalanche(avalanche) != null
}

// endregion
// region Small card summaries

/** Vergleich column / compact widget view: current conditions of one place. */
data class PlaceSummary(
    val name: String,
    val temperature: String,
    val conditionLabel: String,
    val glyph: WeatherGlyph,
    val isDay: Boolean,
    val code: Int,
    /** "Station SMA · Zürich / Fluntern" */
    val stationLine: String?,
    /** "Niederschlag ab 14:00" */
    val rainLine: String?,
    /** "Modell Open-Meteo · Station SMA 12:50" */
    val sourceLine: String,
) {
    companion object {
        fun of(bundle: WeatherBundle, placeName: String? = null): PlaceSummary {
            val c = bundle.current
            val isDay = c.isDay == 1
            val wmo = WMO.info(c.weatherCode, isDay)
            val st = bundle.station
            return PlaceSummary(
                name = placeName ?: bundle.place.name,
                temperature = Format.temp(c.temperature),
                conditionLabel = wmo.label,
                glyph = wmo.glyph,
                isDay = isDay,
                code = c.weatherCode,
                stationLine = st?.let { if (it.name.isEmpty()) "Station ${it.id}" else "Station ${it.id} · ${it.name}" },
                rainLine = Insights.nextPrecipLine(bundle),
                sourceLine = Format.sourceLine(st, bundle.timezone),
            )
        }
    }
}

/** Commute start / destination tiles (`CommuteCard.svelte`). */
data class CommuteSummary(
    val startName: String,
    val startTemperature: String,
    val destinationName: String,
    /** Destination temperature, "…" while loading, "–" when unavailable. */
    val destinationTemperature: String,
    val hint: String?,
) {
    companion object {
        fun of(home: WeatherBundle, destination: Place, destinationBundle: WeatherBundle?, loading: Boolean) = CommuteSummary(
            startName = home.place.name,
            startTemperature = Format.temp(home.current.temperature),
            destinationName = destination.name,
            destinationTemperature = destinationBundle?.let { Format.temp(it.current.temperature) } ?: if (loading) "…" else "–",
            hint = destinationBundle?.let { Lifestyle.commuteHint(home, it) },
        )
    }
}

/** App header subtitle (`AppHeader.svelte`). */
object HeaderLogic {
    fun updatedLabel(bundle: WeatherBundle?, stale: Boolean, offline: Boolean, now: Instant = Instant.now()): String =
        status(bundle, stale, offline, now)?.label ?: "Wetter"

    /** Freshness of the shown data (label, level, optional warning icon); null before data arrives. */
    fun status(bundle: WeatherBundle?, stale: Boolean, offline: Boolean, now: Instant = Instant.now()): DataFreshness.Status? =
        bundle?.let { DataFreshness.status(it.fetchedAt, stale, offline, now) }
}

/** Place search behaviour (`CitySearch.svelte`, `CommuteCard.svelte`). */
object SearchLogic {
    /** Queries shorter than this (trimmed) show recents instead of searching. */
    const val MIN_QUERY_LENGTH = 2
    const val DEBOUNCE_MILLISECONDS = 220L

    fun shouldSearch(query: String): Boolean = query.trim().length >= MIN_QUERY_LENGTH
}

// endregion
