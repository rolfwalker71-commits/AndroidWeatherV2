package ch.rolfwalker.wetter.core

import ch.rolfwalker.wetter.core.logic.Format
import ch.rolfwalker.wetter.core.logic.Geo
import ch.rolfwalker.wetter.core.logic.PlaceTime
import ch.rolfwalker.wetter.core.model.Place
import ch.rolfwalker.wetter.core.model.WindUnit
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class FormatTest {
    @Test fun integerGroupingUsesSwissApostrophe() {
        assertEquals("1’234’567", Format.integer(1_234_567.0))
        assertEquals("999", Format.integer(999.0))
    }

    @Test fun decimalPoint() {
        assertEquals("12.5", Format.oneDecimal(12.5))
        assertEquals("1.3 mm", Format.mm(1.26))
        assertEquals("0.1", Format.oneDecimal(0.05))
    }

    @Test fun temperatureRoundsHalfUp() {
        assertEquals("22°", Format.temp(21.5))
        assertEquals("-2°", Format.temp(-2.5))
        assertEquals("-7°", Format.temp(-7.2))
        assertEquals("18°", Format.tempExact(18.04))
        assertEquals("18.3°", Format.tempExact(18.26))
    }

    @Test fun negativeZeroQuirk() {
        assertEquals("-0°", Format.temp(-0.4))
    }

    @Test fun windUnits() {
        assertEquals("24 km/h", Format.wind(23.6))
        assertEquals("10 m/s", Format.wind(36.0, WindUnit.MS))
        assertEquals("m/s", Format.windUnitLabel(WindUnit.MS))
    }

    @Test fun windDirectionCompass() {
        assertEquals("N", Format.windDirection(0.0))
        assertEquals("O", Format.windDirection(90.0))
        assertEquals("SW", Format.windDirection(225.0))
        assertEquals("N", Format.windDirection(350.0))
    }

    @Test fun percentAndPressure() {
        assertEquals("56 %", Format.percent(55.5))
        assertEquals("1’013 hPa", Format.hpa(1013.4))
    }

    @Test fun fixedAndPlainLikeJavaScript() {
        // toFixed works on the exact binary value: 0.95 is 0.94999…, 2.45 is 2.45000…18, 1.005 is 1.00499…
        assertEquals("0.9", Format.fixed(0.95, 1))
        assertEquals("2.5", Format.fixed(2.45, 1))
        assertEquals("1.00", Format.fixed(1.005, 2))
        assertEquals("-1.5", Format.fixed(-1.5, 1))
        assertEquals("23", Format.plain(23.0))
        assertEquals("23.5", Format.plain(23.5))
        assertEquals("0.001", Format.plain(0.001))
    }

    @Test fun dateLabels() {
        assertEquals("Mi., 25. Nov.", Format.weekdayDayMonth(2026, 11, 25))
        assertEquals("2. März", Format.dayMonth("2026-03-02T10:00"))
        assertEquals("Mittwoch", Format.weekdayLong("2026-11-25T10:00"))
        assertEquals("Mi", Format.weekday("2026-11-25"))
        assertEquals("08 Uhr", Format.hourLabel("2026-11-25T08:00"))
    }

    @Test fun relativeAgeLabels() {
        val now = PlaceTime.parseInstant("2026-11-25T12:00:00Z")!!
        assertEquals("gerade eben", Format.updatedRelative("2026-11-25T12:00:00Z", now))
        assertEquals("vor 5 Min.", Format.updatedRelative("2026-11-25T11:55:00Z", now))
        assertEquals("vor 1 Std.", Format.updatedRelative("2026-11-25T11:00:00Z", now))
        assertEquals("vor 2 Std.", Format.updatedRelative("2026-11-25T10:00:00Z", now))
        assertEquals("vor 1 Tag", Format.updatedRelative("2026-11-24T12:00:00Z", now))
        assertEquals("vor 3 Tagen", Format.updatedRelative("2026-11-22T12:00:00Z", now))
        assertEquals("", Format.updatedRelative("kaputt", now))
    }

    @Test fun alertValidity() {
        assertEquals("gültig 2. Okt. 14:00 – 3. Okt. 06:00",
            Format.alertValidity("2026-10-02T12:00:00Z", "2026-10-03T04:00:00Z", "Europe/Zurich"))
        assertEquals("gültig bis 3. Okt. 06:00", Format.alertValidity(null, "2026-10-03T06:00", null))
        assertNull(Format.alertValidity(null, null))
    }

    @Test fun placeLabels() {
        assertEquals("Bern, Schweiz", Format.placeLabel(Place.BERN))
        val zurich = Place(name = "Zürich", latitude = 47.37, longitude = 8.54, countryCode = "CH", admin1 = "Zürich")
        assertEquals("Zürich, CH", Format.placeShort(zurich))
    }

    @Test fun placeKeyRoundsToThreeDecimals() {
        assertEquals("46.948,7.447", Place(name = "A", latitude = 46.94801, longitude = 7.44744).key)
        assertEquals("46.948,7.447", Place.BERN.key)
    }

    @Test fun haversineBernZurich() {
        assertEquals(95.0, Geo.haversineKm(46.948, 7.4474, 47.3769, 8.5417), 3.0)
        assertEquals(0.0, Geo.haversineKm(46.9, 7.4, 46.9, 7.4), 0.0001)
    }

    @Test fun switzerlandDetection() {
        assertTrue(Geo.isSwitzerland(Place.BERN))
        assertFalse(Geo.isSwitzerland(Place(name = "Paris", latitude = 48.85, longitude = 2.35, countryCode = "FR")))
        assertTrue(Geo.southOfAlps(46.0))
        assertFalse(Geo.southOfAlps(47.0))
    }
}
