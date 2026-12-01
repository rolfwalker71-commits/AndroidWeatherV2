package ch.rolfwalker.wetter.core

import ch.rolfwalker.wetter.core.api.QueryUrl
import ch.rolfwalker.wetter.core.api.ServiceTime
import ch.rolfwalker.wetter.core.api.StationApi
import ch.rolfwalker.wetter.core.api.WeatherApi
import ch.rolfwalker.wetter.core.api.jsNumberString
import ch.rolfwalker.wetter.core.logic.DaySummary
import ch.rolfwalker.wetter.core.logic.Nav
import ch.rolfwalker.wetter.core.logic.Proactivity
import ch.rolfwalker.wetter.core.logic.ProactivityChange
import ch.rolfwalker.wetter.core.logic.SectionID
import ch.rolfwalker.wetter.core.model.CoreJson
import ch.rolfwalker.wetter.core.model.ForecastResponse
import ch.rolfwalker.wetter.core.model.Place
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test
import java.time.ZoneId

class MiscLogicTest {
    @Test fun queryEncodingMatchesSearchParams() {
        val url = QueryUrl("https://x/y").set("name", "Zürich Hb").set("a", "1,2").set("name", "Bern").toString()
        assertEquals("https://x/y?a=1%2C2&name=Bern", url)
        assertEquals("Z%C3%BCrich+Hb", QueryUrl.encode("Zürich Hb"))
        assertEquals("8", jsNumberString(8.0))
        assertEquals("7.4474", jsNumberString(7.4474))
    }

    @Test fun providerMillisInZone() {
        val ms = ServiceTime.providerMillis("2026-07-01T14:00", ZoneId.of("Europe/Zurich"))
        assertEquals(1_782_907_200_000.0, ms!!, 0.0)
        assertNull(ServiceTime.providerMillis("2026-07-01", ZoneId.of("UTC")))
    }

    @Test fun vqhaParsing() {
        val csv = "Station/Location;Date;tre200s0;fu3010z0;dkl010z0\nBER;202607011200;21.5;3.6;270\nXXX;202607011200;-;-;-\n"
        val obs = StationApi.parseVqha80(csv)
        assertEquals(1, obs.size)
        val ber = obs.getValue("BER")
        assertEquals(21.5, ber.temperature!!, 0.0)
        assertEquals(12.96, ber.windKmh!!, 1e-9)
        assertEquals("2026-07-01T12:00:00Z", ber.observedAt)
    }

    @Test fun forecastDecodesAndBuildsBundle() {
        val json = """{"latitude":46.94,"longitude":7.44,"timezone":"Europe/Zurich","elevation":540,
            "current":{"time":"2026-07-01T14:00","temperature_2m":21.3,"relative_humidity_2m":55,"apparent_temperature":21,
              "weather_code":2,"wind_speed_10m":8,"wind_direction_10m":250,"wind_gusts_10m":20,"is_day":1,"precipitation":0,
              "pressure_msl":1015.2,"cloud_cover":40,"interval":900},
            "hourly":{"time":["2026-07-01T13:00","2026-07-01T14:00","2026-07-01T15:00"],"temperature_2m":[20,21,null],
              "weather_code":[1,2,3],"precipitation_probability":[0,10,20],"precipitation":[0,0,0.2],"wind_speed_10m":[5,8,9],
              "is_day":[1,1,1],"relative_humidity_2m":[50,55,60],"apparent_temperature":[20,21,22],"uv_index":[5,6,4]},
            "daily":{"time":["2026-07-01"],"weather_code":[2],"temperature_2m_max":[25],"temperature_2m_min":[14],
              "precipitation_sum":[0.2],"precipitation_probability_max":[20],"sunrise":["2026-07-01T05:35"],
              "sunset":["2026-07-01T21:30"],"uv_index_max":[6.5],"wind_speed_10m_max":[15]}}"""
        val forecast = CoreJson.decodeFromString(ForecastResponse.serializer(), json)
        val bundle = WeatherApi.buildBundle(Place.BERN, forecast, null, emptyList(), emptyList(), null)
        assertEquals(2, bundle.hours.size)
        assertEquals("2026-07-01T14:00", bundle.hours[0].time)
        assertEquals(0.0, bundle.hours[1].temperature, 0.0)
        assertEquals(1, bundle.days.size)
        assertEquals(6.5, bundle.days[0].uvMax!!, 0.0)
    }

    @Test fun daySummaryRainLater() {
        val hours = Fixtures.hours(listOf(0.0, 0.0, 0.5, 0.6, 0.0) + List(19) { 0.0 })
        assertEquals("Trocken bis 16 Uhr, dann Regen bis ca. 18 Uhr", DaySummary.make(Fixtures.bundle(hours))!!.text)
        assertEquals("Die nächsten 24 Stunden bleiben trocken", DaySummary.make(Fixtures.bundle())!!.text)
    }

    @Test fun proactivityDetectsNewRain() {
        Proactivity.store = MemoryStore()
        val dry = Fixtures.bundle()
        assertNull(Proactivity.applyProactivity(Place.BERN, dry))
        val wet = Fixtures.bundle(Fixtures.hours(listOf(0.0, 0.0, 1.2) + List(21) { 0.0 }))
        val snapshotChange = Proactivity.diffForecastSnapshots(
            Proactivity.buildForecastSnapshot(dry), Proactivity.buildForecastSnapshot(wet), "Europe/Zurich",
        )
        assertEquals(ProactivityChange.Kind.RAIN_NEW, snapshotChange!!.kind)
        assertEquals("Wetteränderung: Neu: Regen ab 16:00", Proactivity.applyProactivity(Place.BERN, wet)!!.line)
    }

    @Test fun routeParsing() {
        assertEquals(SectionID.LUFT, Nav.parseRoute("https://host/#luft").section)
        assertEquals(SectionID.MEHR, Nav.parseRoute("wetter://draussen").section)
        assertEquals(SectionID.VERLAUF, Nav.parseRouteHash("#Prognose").section)
        assertEquals(SectionID.JETZT, Nav.parseRouteHash("#unbekannt").section)
    }
}
