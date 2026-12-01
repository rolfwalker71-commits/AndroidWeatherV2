package ch.rolfwalker.wetter.core.api

import ch.rolfwalker.wetter.core.model.AirQualityResponse
import ch.rolfwalker.wetter.core.model.AirTrendPoint
import ch.rolfwalker.wetter.core.model.CoreJson
import ch.rolfwalker.wetter.core.model.DayPoint
import ch.rolfwalker.wetter.core.model.ElevationSnapshot
import ch.rolfwalker.wetter.core.model.ForecastHourly
import ch.rolfwalker.wetter.core.model.ForecastResponse
import ch.rolfwalker.wetter.core.model.GeocodingResponse
import ch.rolfwalker.wetter.core.model.HourPoint
import ch.rolfwalker.wetter.core.model.LakeSnapshot
import ch.rolfwalker.wetter.core.model.MinutePoint
import ch.rolfwalker.wetter.core.model.Place
import ch.rolfwalker.wetter.core.model.PollenLevels
import ch.rolfwalker.wetter.core.model.StationObservation
import ch.rolfwalker.wetter.core.model.WeatherBundle
import kotlinx.coroutines.async
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.withTimeoutOrNull
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonElement
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.contentOrNull
import kotlinx.serialization.json.doubleOrNull
import java.time.Instant
import java.time.ZoneId

/**
 * Port of api.ts: Open-Meteo forecast / air quality / geocoding / marine, BigDataCloud reverse geocoding,
 * and normalisation into [WeatherBundle]. URLs, parameters, fallbacks and error semantics follow the PWA.
 */
object WeatherApi {
    val BERN: Place = Place.BERN

    /** Per-favourite budget around [fetchWeatherHero] (`FAVORITE_FETCH_MS`), seconds. */
    const val FAVORITE_FETCH_TIMEOUT = 12.0

    /** How long the hero bundle waits for the station after the forecast arrived, seconds. */
    const val HERO_STATION_TIMEOUT = 3.5

    private const val FORECAST_URL = "https://api.open-meteo.com/v1/forecast"
    private const val GEO_URL = "https://geocoding-api.open-meteo.com/v1/search"
    private const val REVERSE_URL = "https://api.bigdatacloud.net/data/reverse-geocode-client"
    private const val AIR_URL = "https://air-quality-api.open-meteo.com/v1/air-quality"
    private const val MARINE_URL = "https://marine-api.open-meteo.com/v1/marine"

    // region Geocoding

    suspend fun searchPlaces(query: String): List<Place> {
        val name = query.trim()
        if (name.length < 2) return emptyList()
        val url = QueryUrl(GEO_URL).set("name", name).set("count", "8").set("language", "de").set("format", "json")
        return Http.json(GeocodingResponse.serializer(), url.toString()).results ?: emptyList()
    }

    /** Place for coordinates; falls back to "Aktueller Standort" when the service fails (only cancellation is rethrown). */
    suspend fun reverseGeocode(latitude: Double, longitude: Double): Place {
        val url = QueryUrl(REVERSE_URL)
            .set("latitude", jsNumberString(latitude))
            .set("longitude", jsNumberString(longitude))
            .set("localityLanguage", "de")
        return try {
            val data = CoreJson.parseToJsonElement(Http.text(url.toString())) as JsonObject
            fun str(key: String) = (data[key] as? JsonPrimitive)?.takeIf { it.isString }?.contentOrNull
            // `||` semantics: empty strings fall through to the next candidate.
            val name = listOfNotNull(str("city"), str("locality")).firstOrNull { it.isNotEmpty() } ?: "Aktueller Standort"
            Place(
                name = name, latitude = latitude, longitude = longitude,
                country = str("countryName"), countryCode = str("countryCode"), admin1 = str("principalSubdivision"),
            )
        } catch (e: Exception) {
            if (Http.isCancellation(e)) throw e
            Place(name = "Aktueller Standort", latitude = latitude, longitude = longitude)
        }
    }

    // endregion
    // region Normalisation

    private fun <T> List<T?>?.at(index: Int): T? = this?.getOrNull(index)

    private fun mapHour(h: ForecastHourly, i: Int) = HourPoint(
        time = h.time[i],
        temperature = h.temperature.at(i) ?: 0.0,
        feelsLike = h.apparentTemperature.at(i) ?: 0.0,
        code = h.weatherCode.at(i) ?: 0,
        precipProb = h.precipitationProbability.at(i),
        precipMm = h.precipitation.at(i) ?: 0.0,
        wind = h.windSpeed.at(i) ?: 0.0,
        humidity = h.humidity.at(i) ?: 0.0,
        isDay = h.isDay.at(i) == 1,
        uv = h.uvIndex.at(i),
        windDir = h.windDirection.at(i),
        gusts = h.windGusts.at(i),
        cloud = h.cloudCover.at(i),
        visibility = h.visibility.at(i),
        cape = h.cape.at(i),
        freezingLevel = h.freezingLevel.at(i),
        snowfall = h.snowfall.at(i),
        dewPoint = h.dewPoint.at(i),
        snowDepth = h.snowDepth.at(i),
    )

    /** Index of the first entry at or after [now] (0 when none), the PWA's `findIndex(...) < 0 → 0`. */
    private fun startIndex(times: List<String>, now: Double?, zone: ZoneId): Int {
        if (now == null) return 0
        val i = times.indexOfFirst { t -> ServiceTime.providerMillis(t, zone)?.let { it >= now } ?: false }
        return if (i < 0) 0 else i
    }

    private fun <T> List<T>.slice(start: Int, count: Int): List<T> =
        subList(minOf(start, size), minOf(start + count, size))

    private fun mapMinutes(f: ForecastResponse, zone: ZoneId): List<MinutePoint> {
        val m = f.minutely15 ?: return emptyList()
        if (m.time.isEmpty()) return emptyList()
        val now = ServiceTime.providerMillis(f.current.time, zone)
        val points = m.time.mapIndexed { i, time ->
            MinutePoint(
                time = time,
                temperature = m.temperature.at(i),
                precipMm = m.precipitation.at(i),
                wind = m.windSpeed.at(i),
                windDir = m.windDirection.at(i),
                gusts = m.windGusts.at(i),
                cape = m.cape.at(i),
                code = m.weatherCode.at(i),
                snowfall = m.snowfall.at(i),
            )
        }
        // 6 h of delivered 15-min steps (Radar / insights may pair into 30-min bins).
        return points.slice(startIndex(points.map { it.time }, now, zone), 24)
    }

    private fun mapDays(f: ForecastResponse): List<DayPoint> {
        val d = f.daily
        val days = ArrayList<DayPoint>()
        for (i in 0 until minOf(10, d.time.size)) {
            val date = d.time[i]
            val tMax = d.temperatureMax.at(i)
            val tMin = d.temperatureMin.at(i)
            val code = d.weatherCode.at(i)
            if (date.isEmpty() || tMax == null || tMin == null || code == null) continue
            days += DayPoint(
                date = date, code = code, tMax = tMax, tMin = tMin,
                precipMm = d.precipitationSum.at(i) ?: 0.0,
                precipProb = d.precipitationProbabilityMax.at(i),
                sunrise = d.sunrise.at(i) ?: "",
                sunset = d.sunset.at(i) ?: "",
                uvMax = d.uvIndexMax.at(i),
                windMax = d.windSpeedMax.at(i) ?: 0.0,
            )
        }
        return days
    }

    private fun currentPollen(air: AirQualityResponse?, now: Double, zone: ZoneId): PollenLevels {
        val h = air?.hourly ?: return PollenLevels.EMPTY
        if (h.time.isEmpty()) return PollenLevels.EMPTY
        val idx = startIndex(h.time, now, zone)
        return PollenLevels(h.alderPollen.at(idx), h.birchPollen.at(idx), h.grassPollen.at(idx))
    }

    private fun mapAirTrend(air: AirQualityResponse?, now: Double, zone: ZoneId): List<AirTrendPoint> {
        val h = air?.hourly ?: return emptyList()
        if (h.time.isEmpty()) return emptyList()
        val idx = startIndex(h.time, now, zone)
        return h.time.slice(idx, 12).mapIndexed { off, time ->
            AirTrendPoint(time, h.europeanAqi.at(idx + off), h.pm25.at(idx + off))
        }
    }

    /** Assemble the bundle from the raw responses; provider times are interpreted in the forecast's time zone. */
    fun buildBundle(
        place: Place,
        forecast: ForecastResponse,
        air: AirQualityResponse?,
        elevations: List<ElevationSnapshot>,
        lakes: List<LakeSnapshot>,
        station: StationObservation?,
        now: Instant = ServiceTime.now(),
    ): WeatherBundle {
        val zone = ServiceTime.zone(forecast.timezone)
        val nowMs = now.toEpochMilli().toDouble()
        val allHours = forecast.hourly.time.indices.map { mapHour(forecast.hourly, it) }
        val start = startIndex(allHours.map { it.time }, ServiceTime.providerMillis(forecast.current.time, zone), zone)
        return WeatherBundle(
            place = place,
            timezone = forecast.timezone,
            current = forecast.current,
            hours = allHours.slice(start, 24),
            allHours = allHours,
            minutes = mapMinutes(forecast, zone),
            days = mapDays(forecast),
            air = air?.current,
            pollen = currentPollen(air, nowMs, zone),
            airTrend = mapAirTrend(air, nowMs, zone),
            elevations = elevations,
            lakes = lakes,
            station = station,
            fetchedAt = ServiceTime.isoString(now),
        )
    }

    // endregion
    // region Requests

    private fun forecastQuery(place: Place) = QueryUrl(FORECAST_URL)
        .set("latitude", jsNumberString(place.latitude))
        .set("longitude", jsNumberString(place.longitude))
        .set(
            "current",
            "temperature_2m,relative_humidity_2m,apparent_temperature,weather_code,wind_speed_10m,wind_direction_10m," +
                "wind_gusts_10m,is_day,precipitation,pressure_msl,cloud_cover",
        )
        .set(
            "hourly",
            "temperature_2m,weather_code,precipitation_probability,precipitation,wind_speed_10m,wind_direction_10m," +
                "wind_gusts_10m,is_day,relative_humidity_2m,apparent_temperature,uv_index,cloud_cover,visibility,cape," +
                "freezing_level_height,snowfall,dew_point_2m,snow_depth",
        )
        .set(
            "minutely_15",
            "temperature_2m,precipitation,weather_code,wind_speed_10m,wind_direction_10m,wind_gusts_10m,cape,snowfall",
        )
        .set(
            "daily",
            "weather_code,temperature_2m_max,temperature_2m_min,precipitation_sum,precipitation_probability_max," +
                "sunrise,sunset,uv_index_max,wind_speed_10m_max",
        )
        .set("timezone", "auto")
        .set("forecast_days", "10")
        .set("wind_speed_unit", "kmh")
        .set("models", "best_match")

    /** Forecast, retried once without `minutely_15` when the first request fails. */
    private suspend fun loadForecast(place: Place): ForecastResponse {
        val query = forecastQuery(place)
        return try {
            Http.json(ForecastResponse.serializer(), query.toString())
        } catch (e: Exception) {
            if (Http.isCancellation(e)) throw e
            Http.json(ForecastResponse.serializer(), query.remove("minutely_15").toString())
        }
    }

    /** Lenient: any missing key just means "no data"; a failure yields null. */
    private suspend fun loadAir(place: Place): AirQualityResponse? {
        val url = QueryUrl(AIR_URL)
            .set("latitude", jsNumberString(place.latitude))
            .set("longitude", jsNumberString(place.longitude))
            .set("current", "european_aqi,pm2_5,pm10,uv_index")
            .set("hourly", "european_aqi,pm2_5,alder_pollen,birch_pollen,grass_pollen")
            .set("timezone", "auto")
            .set("forecast_days", "2")
        return runCatchingNonCancel { Http.json(AirQualityResponse.serializer(), url.toString()) }
    }

    /** Open-Meteo answers a single location with an object and several with an array. */
    private suspend fun decodeList(url: String): List<JsonObject> =
        when (val root = CoreJson.parseToJsonElement(Http.text(url))) {
            is JsonArray -> root.mapNotNull { it as? JsonObject }
            is JsonObject -> listOf(root)
            else -> emptyList()
        }

    private fun JsonElement?.num(key: String): Double? =
        ((this as? JsonObject)?.get(key) as? JsonPrimitive)?.takeIf { !it.isString }?.doubleOrNull

    private val ELEVATION_LEVELS = listOf(800.0, 1500.0, 2500.0)

    private suspend fun fetchElevations(place: Place): List<ElevationSnapshot> {
        val url = QueryUrl(FORECAST_URL)
            .set("latitude", ELEVATION_LEVELS.joinToString(",") { jsNumberString(place.latitude) })
            .set("longitude", ELEVATION_LEVELS.joinToString(",") { jsNumberString(place.longitude) })
            .set("elevation", ELEVATION_LEVELS.joinToString(",") { jsNumberString(it) })
            .set("current", "temperature_2m,wind_speed_10m,wind_direction_10m,relative_humidity_2m")
            .set("wind_speed_unit", "kmh")
            .set("models", "best_match")
        val points = runCatchingNonCancel { decodeList(url.toString()) } ?: emptyList()
        return ELEVATION_LEVELS.mapIndexed { i, elevation ->
            val c = points.getOrNull(i)?.get("current")
            ElevationSnapshot(
                elevation = elevation,
                temperature = c.num("temperature_2m"),
                wind = c.num("wind_speed_10m"),
                windDir = c.num("wind_direction_10m"),
                humidity = c.num("relative_humidity_2m"),
            )
        }
    }

    private suspend fun fetchLakes(place: Place): List<LakeSnapshot> = coroutineScope {
        val nearby = Lakes.nearest(place)
        if (nearby.isEmpty()) return@coroutineScope emptyList()
        val url = QueryUrl(MARINE_URL)
            .set("latitude", nearby.joinToString(",") { jsNumberString(it.lake.latitude) })
            .set("longitude", nearby.joinToString(",") { jsNumberString(it.lake.longitude) })
            .set("current", "wave_height,sea_surface_temperature")
            .set("timezone", "auto")
        val stationIds = nearby.mapNotNull { it.lake.tempStationId }
        val marineTask = async { runCatchingNonCancel { decodeList(url.toString()) } ?: emptyList() }
        val bafuTask = async { Lakes.fetchBafuTemps(stationIds) }
        val marine = marineTask.await()
        val bafu = bafuTask.await()
        nearby.mapIndexedNotNull { i, lake ->
            val c = marine.getOrNull(i)?.get("current")
            Lakes.snapshot(
                lake,
                marineTemp = c.num("sea_surface_temperature"),
                waveHeight = c.num("wave_height"),
                bafuTemp = lake.lake.tempStationId?.let { bafu[it] },
            )
        }
    }

    // endregion
    // region Public fetches

    /** Full bundle: forecast + air + elevations + lakes + station. Only a failing forecast throws. */
    suspend fun fetchWeather(place: Place): WeatherBundle = coroutineScope {
        val forecastTask = async { loadForecast(place) }
        val airTask = async { loadAir(place) }
        val forecast = forecastTask.await()
        val air = airTask.await()
        val elevations = async { fetchElevations(place) }
        val lakes = async { fetchLakes(place) }
        val station = async { StationApi.fetchNearestStation(place) }
        buildBundle(place, forecast, air, elevations.await(), lakes.await(), station.await())
    }

    /** Forecast only (no air, lakes, elevations, station): commute destination, widgets, background checks. */
    suspend fun fetchWeatherLite(place: Place): WeatherBundle {
        val forecast = Http.json(ForecastResponse.serializer(), forecastQuery(place).toString())
        return buildBundle(place, forecast, null, emptyList(), emptyList(), null)
    }

    /** Favourite card payload: forecast + station (waits at most [HERO_STATION_TIMEOUT] for the station). */
    suspend fun fetchWeatherHero(place: Place): WeatherBundle = coroutineScope {
        val stationTask = async { StationApi.fetchNearestStation(place) }
        val forecast = try {
            loadForecast(place)
        } catch (e: Throwable) {
            stationTask.cancel()
            throw e
        }
        val station = withTimeoutOrNull((HERO_STATION_TIMEOUT * 1000).toLong()) { stationTask.await() }
        stationTask.cancel()
        buildBundle(place, forecast, null, emptyList(), emptyList(), station)
    }

    /** Fills optional series and drops unusable parts of a cached bundle (`emptyExtras`). */
    fun emptyExtras(bundle: WeatherBundle): WeatherBundle = bundle.copy(
        lakes = bundle.lakes.filter { it.waterTemp != null || it.waveHeight != null },
        allHours = bundle.allHours ?: bundle.hours,
        station = bundle.station?.takeIf { it.temperature.isFinite() },
    )

    // endregion
}
