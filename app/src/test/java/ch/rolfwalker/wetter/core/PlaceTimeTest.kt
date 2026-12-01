package ch.rolfwalker.wetter.core

import ch.rolfwalker.wetter.core.logic.Format
import ch.rolfwalker.wetter.core.logic.PlaceTime
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

// Expected values from iosweather/Tests/LogicTests (derived by hand, not by calling the code).
class PlaceTimeTest {
    @Test fun daysFromCivilEpochAndKnownDates() {
        assertEquals(0, PlaceTime.daysFromCivil(1970, 1, 1))
        assertEquals(11017, PlaceTime.daysFromCivil(2000, 3, 1))
        assertEquals(20635, PlaceTime.daysFromCivil(2026, 7, 1))
    }

    @Test fun civilFromDaysRoundTrip() {
        assertEquals(PlaceTime.YMD(2000, 3, 1), PlaceTime.civilFromDays(11017))
        assertEquals(PlaceTime.YMD(2028, 2, 29), PlaceTime.civilFromDays(PlaceTime.daysFromCivil(2028, 2, 29)))
    }

    @Test fun parseInstantZuluAndOffsetAgree() {
        val z = PlaceTime.parseInstant("2026-07-01T12:00:00Z")
        assertEquals(1_782_907_200L, z?.epochSecond)
        assertEquals(z, PlaceTime.parseInstant("2026-07-01T14:00:00+02:00"))
        assertEquals(z, PlaceTime.parseInstant("2026-07-01T07:00-05:00"))
    }

    @Test fun parseInstantFractionalSeconds() {
        assertEquals(1_782_907_200_123L, PlaceTime.parseInstant("2026-07-01T12:00:00.123Z")?.toEpochMilli())
    }

    @Test fun parseInstantRejectsGarbage() {
        assertNull(PlaceTime.parseInstant("heute"))
        assertNull(PlaceTime.parseInstant("2026-13-01T10:00Z"))
    }

    @Test fun zurichSummerAndWinterOffset() {
        val summer = PlaceTime.parts(PlaceTime.parseInstant("2026-07-01T12:00:00Z")!!, "Europe/Zurich")
        assertEquals("14:00", summer.clock)
        assertEquals("2026-07-01", summer.dateKey)
        val winter = PlaceTime.parts(PlaceTime.parseInstant("2026-01-15T12:00:00Z")!!, "Europe/Zurich")
        assertEquals("13:00", winter.clock)
    }

    @Test fun dstSwitchDay() {
        // Spring forward 2026-03-29 01:00 UTC: 01:30Z is already 03:30 CEST.
        assertEquals("03:30", PlaceTime.parts(PlaceTime.parseInstant("2026-03-29T01:30:00Z")!!, "Europe/Zurich").clock)
    }

    @Test fun naiveProviderTimeIsNeverShifted() {
        assertTrue(PlaceTime.isNaiveLocal("2026-07-01T14:00"))
        assertFalse(PlaceTime.isNaiveLocal("2026-07-01T14:00Z"))
        assertEquals("14:00", Format.time("2026-07-01T14:00", "Asia/Tokyo"))
        assertEquals("14:00", Format.time("2026-07-01T14:00", "America/New_York"))
    }

    @Test fun naiveStringReadInPlaceZone() {
        val instant = PlaceTime.date("2026-07-01T14:00", "Europe/Zurich")
        assertEquals(PlaceTime.parseInstant("2026-07-01T12:00:00Z"), instant)
    }

    @Test fun addDaysAcrossMonthAndLeapYear() {
        assertEquals("2026-03-01", PlaceTime.addDays("2026-02-28", 1))
        assertEquals("2028-02-29", PlaceTime.addDays("2028-02-28", 1))
        assertEquals("2025-12-31", PlaceTime.addDays("2026-01-01", -1))
    }

    @Test fun addingMinutesCrossesMidnight() {
        assertEquals("2026-07-02T00:10", PlaceTime.addingMinutes("2026-07-01T23:15", 55))
        assertEquals("2026-06-30T23:05", PlaceTime.addingMinutes("2026-07-01T00:00", -55))
    }

    @Test fun weekday() {
        assertEquals(3, PlaceTime.weekday(2026, 11, 25)) // Mittwoch
        assertEquals(4, PlaceTime.weekday(1970, 1, 1)) // Donnerstag
    }

    @Test fun isoStringMatchesJavaScript() {
        assertEquals("2026-07-01T12:00:00.123Z", PlaceTime.isoString(PlaceTime.parseInstant("2026-07-01T12:00:00.123Z")!!))
    }
}
