package ch.rolfwalker.wetter.core.model

import ch.rolfwalker.wetter.core.logic.fixed
import kotlinx.serialization.SerialName
import kotlinx.serialization.Serializable
import kotlinx.serialization.json.Json

// Kotlin port of Models.swift (= the PWA's types.ts). JSON field names keep the Open-Meteo / PWA spelling,
// so Open-Meteo responses, push-api payloads and cached bundles decode directly. Times are provider strings
// ("2026-10-02T14:00", local to the place's time zone); parse and format them with `PlaceTime`.

/** Shared JSON configuration for network responses and the on-disk cache. */
val CoreJson: Json = Json {
    ignoreUnknownKeys = true
    explicitNulls = false
    coerceInputValues = true
    isLenient = true
    encodeDefaults = true
}

// region Place

@Serializable
data class Place(
    val id: Long? = null,
    val name: String,
    val latitude: Double,
    val longitude: Double,
    val country: String? = null,
    @SerialName("country_code") val countryCode: String? = null,
    val admin1: String? = null,
    val timezone: String? = null,
) {
    /** Stable key, same rounding as the PWA's `favoriteKey` (3 decimals). */
    val key: String get() = "${fixed(latitude, 3)},${fixed(longitude, 3)}"

    companion object {
        val BERN = Place(
            id = 2_661_552, name = "Bern", latitude = 46.948, longitude = 7.4474,
            country = "Schweiz", countryCode = "CH", admin1 = "Bern", timezone = "Europe/Zurich",
        )
    }
}

// endregion
// region Open-Meteo raw responses

@Serializable
data class ForecastCurrent(
    val time: String,
    @SerialName("temperature_2m") val temperature: Double,
    @SerialName("relative_humidity_2m") val humidity: Double,
    @SerialName("apparent_temperature") val apparentTemperature: Double,
    @SerialName("weather_code") val weatherCode: Int,
    @SerialName("wind_speed_10m") val windSpeed: Double,
    @SerialName("wind_direction_10m") val windDirection: Double,
    @SerialName("wind_gusts_10m") val windGusts: Double,
    @SerialName("is_day") val isDay: Int,
    val precipitation: Double,
    @SerialName("pressure_msl") val pressure: Double,
    @SerialName("cloud_cover") val cloudCover: Double,
)

@Serializable
data class ForecastHourly(
    val time: List<String>,
    @SerialName("temperature_2m") val temperature: List<Double?> = emptyList(),
    @SerialName("weather_code") val weatherCode: List<Int?> = emptyList(),
    @SerialName("precipitation_probability") val precipitationProbability: List<Double?> = emptyList(),
    val precipitation: List<Double?> = emptyList(),
    @SerialName("wind_speed_10m") val windSpeed: List<Double?> = emptyList(),
    @SerialName("wind_direction_10m") val windDirection: List<Double?>? = null,
    @SerialName("wind_gusts_10m") val windGusts: List<Double?>? = null,
    @SerialName("is_day") val isDay: List<Int?> = emptyList(),
    @SerialName("relative_humidity_2m") val humidity: List<Double?> = emptyList(),
    @SerialName("apparent_temperature") val apparentTemperature: List<Double?> = emptyList(),
    @SerialName("uv_index") val uvIndex: List<Double?> = emptyList(),
    @SerialName("cloud_cover") val cloudCover: List<Double?>? = null,
    val visibility: List<Double?>? = null,
    val cape: List<Double?>? = null,
    @SerialName("freezing_level_height") val freezingLevel: List<Double?>? = null,
    val snowfall: List<Double?>? = null,
    @SerialName("dew_point_2m") val dewPoint: List<Double?>? = null,
    /** Metres. */
    @SerialName("snow_depth") val snowDepth: List<Double?>? = null,
)

@Serializable
data class ForecastMinutely(
    val time: List<String>,
    @SerialName("temperature_2m") val temperature: List<Double?>? = null,
    val precipitation: List<Double?>? = null,
    @SerialName("weather_code") val weatherCode: List<Int?>? = null,
    @SerialName("wind_speed_10m") val windSpeed: List<Double?>? = null,
    @SerialName("wind_direction_10m") val windDirection: List<Double?>? = null,
    @SerialName("wind_gusts_10m") val windGusts: List<Double?>? = null,
    val cape: List<Double?>? = null,
    val snowfall: List<Double?>? = null,
)

@Serializable
data class ForecastDaily(
    val time: List<String>,
    @SerialName("weather_code") val weatherCode: List<Int?> = emptyList(),
    @SerialName("temperature_2m_max") val temperatureMax: List<Double?> = emptyList(),
    @SerialName("temperature_2m_min") val temperatureMin: List<Double?> = emptyList(),
    @SerialName("precipitation_sum") val precipitationSum: List<Double?> = emptyList(),
    @SerialName("precipitation_probability_max") val precipitationProbabilityMax: List<Double?> = emptyList(),
    val sunrise: List<String?> = emptyList(),
    val sunset: List<String?> = emptyList(),
    @SerialName("uv_index_max") val uvIndexMax: List<Double?> = emptyList(),
    @SerialName("wind_speed_10m_max") val windSpeedMax: List<Double?> = emptyList(),
)

@Serializable
data class ForecastResponse(
    val latitude: Double,
    val longitude: Double,
    val timezone: String,
    val elevation: Double? = null,
    val current: ForecastCurrent,
    val hourly: ForecastHourly,
    @SerialName("minutely_15") val minutely15: ForecastMinutely? = null,
    val daily: ForecastDaily,
)

@Serializable
data class AirQualityCurrent(
    val time: String = "",
    @SerialName("european_aqi") val europeanAqi: Double? = null,
    @SerialName("pm2_5") val pm25: Double? = null,
    val pm10: Double? = null,
    @SerialName("uv_index") val uvIndex: Double? = null,
)

@Serializable
data class AirQualityHourly(
    val time: List<String> = emptyList(),
    @SerialName("european_aqi") val europeanAqi: List<Double?> = emptyList(),
    @SerialName("pm2_5") val pm25: List<Double?> = emptyList(),
    @SerialName("alder_pollen") val alderPollen: List<Double?> = emptyList(),
    @SerialName("birch_pollen") val birchPollen: List<Double?> = emptyList(),
    @SerialName("grass_pollen") val grassPollen: List<Double?> = emptyList(),
)

@Serializable
data class AirQualityResponse(
    val current: AirQualityCurrent? = null,
    val hourly: AirQualityHourly? = null,
)

@Serializable
data class GeocodingResponse(val results: List<Place>? = null)

// endregion
// region Normalised points used by the UI

@Serializable
data class HourPoint(
    val time: String,
    val temperature: Double,
    val feelsLike: Double,
    val code: Int,
    val precipProb: Double? = null,
    val precipMm: Double,
    val wind: Double,
    val humidity: Double,
    val isDay: Boolean,
    val uv: Double? = null,
    val windDir: Double? = null,
    val gusts: Double? = null,
    val cloud: Double? = null,
    val visibility: Double? = null,
    val cape: Double? = null,
    val freezingLevel: Double? = null,
    val snowfall: Double? = null,
    val dewPoint: Double? = null,
    /** Snow depth on the ground in metres. */
    val snowDepth: Double? = null,
) {
    val id: String get() = time
}

@Serializable
data class MinutePoint(
    val time: String,
    val temperature: Double? = null,
    val precipMm: Double? = null,
    val wind: Double? = null,
    val windDir: Double? = null,
    val gusts: Double? = null,
    val cape: Double? = null,
    val code: Int? = null,
    val snowfall: Double? = null,
) {
    val id: String get() = time
}

@Serializable
data class DayPoint(
    val date: String,
    val code: Int,
    val tMax: Double,
    val tMin: Double,
    val precipMm: Double,
    val precipProb: Double? = null,
    val sunrise: String,
    val sunset: String,
    val uvMax: Double? = null,
    val windMax: Double,
) {
    val id: String get() = date
}

@Serializable
data class ElevationSnapshot(
    val elevation: Double,
    val temperature: Double? = null,
    val wind: Double? = null,
    val windDir: Double? = null,
    val humidity: Double? = null,
)

@Serializable
data class LakeSnapshot(
    val id: String,
    val name: String,
    val distanceKm: Double,
    val waterTemp: Double? = null,
    val waveHeight: Double? = null,
    val tempSource: String? = null,
)

@Serializable
data class AirTrendPoint(
    val time: String,
    val aqi: Double? = null,
    val pm25: Double? = null,
)

@Serializable
data class StationObservation(
    val id: String,
    val name: String,
    val temperature: Double,
    val observedAt: String? = null,
    val distanceKm: Double,
    val source: Source,
) {
    @Serializable
    enum class Source { @SerialName("meteoswiss") METEOSWISS, @SerialName("metar") METAR }
}

@Serializable
data class PollenLevels(
    val alder: Double? = null,
    val birch: Double? = null,
    val grass: Double? = null,
) {
    companion object { val EMPTY = PollenLevels() }
}

@Serializable
data class WeatherBundle(
    val place: Place,
    val timezone: String,
    val current: ForecastCurrent,
    /** Next 24 h (UI strip). `allHours` holds the full series (Verlauf, detail sheets). */
    val hours: List<HourPoint>,
    val allHours: List<HourPoint>? = null,
    val minutes: List<MinutePoint> = emptyList(),
    val days: List<DayPoint>,
    val air: AirQualityCurrent? = null,
    val pollen: PollenLevels = PollenLevels.EMPTY,
    val airTrend: List<AirTrendPoint> = emptyList(),
    val elevations: List<ElevationSnapshot> = emptyList(),
    val lakes: List<LakeSnapshot> = emptyList(),
    val station: StationObservation? = null,
    /** ISO-8601 instant (UTC) when the bundle was fetched. */
    val fetchedAt: String,
)

// endregion
// region Preferences & misc

@Serializable
enum class ThemePreference(val raw: String) {
    @SerialName("light") LIGHT("light"),
    @SerialName("dark") DARK("dark"),
    @SerialName("system") SYSTEM("system");

    companion object { fun from(raw: String?): ThemePreference? = entries.firstOrNull { it.raw == raw } }
}

@Serializable
enum class WindUnit(val raw: String) {
    @SerialName("kmh") KMH("kmh"),
    @SerialName("ms") MS("ms");
}

@Serializable
data class PassObservation(
    val id: String,
    val name: String,
    val temperature: Double? = null,
    val windKmh: Double? = null,
    val windDir: Double? = null,
    val observedAt: String? = null,
    val distanceKm: Double,
)

@Serializable
data class NotifyPrefs(
    val rainSoon: Boolean = false,
    val warnings: Boolean = false,
    val frost: Boolean = false,
    val uv: Boolean = false,
    val air: Boolean = false,
    val dailyBrief: Boolean = false,
    val forecastChange: Boolean = false,
    val pollen: Boolean = false,
)

@Serializable
data class AlertItem(
    val id: String,
    val event: String,
    val headline: String,
    val severity: Severity = Severity.UNKNOWN,
    val onset: String? = null,
    val expires: String? = null,
    val area: String? = null,
    val source: String,
) {
    @Serializable
    enum class Severity(
        /** 0 unknown … 4 extreme; matches `SEVERITY_LEVEL` in live-activities.ts. */
        val level: Int,
    ) {
        @SerialName("minor") MINOR(1),
        @SerialName("moderate") MODERATE(2),
        @SerialName("severe") SEVERE(3),
        @SerialName("extreme") EXTREME(4),
        @SerialName("unknown") UNKNOWN(0),
    }
}

@Serializable
data class AvalancheBulletin(
    val available: Boolean,
    val level: Int? = null,
    val label: String,
    val validUntil: String? = null,
    val source: String,
    val note: String,
)

// endregion
