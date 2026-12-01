package ch.rolfwalker.wetter.core

import ch.rolfwalker.wetter.core.logic.DataFreshness
import ch.rolfwalker.wetter.core.logic.PlaceTime
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Test

class DataFreshnessTest {
    // Naive strings avoid any dependency on the device time zone (shown as written, parsed as UTC for the age).
    private val now = PlaceTime.parseInstant("2026-11-25T14:30:00Z")!!

    @Test fun freshWithin30Minutes() {
        val s = DataFreshness.status("2026-11-25T14:25", stale = false, offline = false, now = now)
        assertEquals(DataFreshness.Level.FRESH, s.level)
        assertEquals("Aktualisiert vor 5 Min. · 14:25", s.label)
        assertNull(s.icon)
        assertFalse(s.isWarning)
    }

    @Test fun outdatedAfter30Minutes() {
        val s = DataFreshness.status("2026-11-25T13:45", stale = false, offline = false, now = now)
        assertEquals(DataFreshness.Level.OUTDATED, s.level)
        assertEquals("Veraltet · Stand 13:45 (vor 45 Min.)", s.label)
        assertEquals(DataFreshness.Icon.WARNING, s.icon)
    }

    @Test fun boundaryAt30Minutes() {
        assertEquals(DataFreshness.Level.FRESH, DataFreshness.level("2026-11-25T14:01", false, false, now))
        assertEquals(DataFreshness.Level.OUTDATED, DataFreshness.level("2026-11-25T14:00", false, false, now))
    }

    @Test fun offlineWinsAndShowsAge() {
        val s = DataFreshness.status("2026-11-25T12:30", stale = true, offline = true, now = now)
        assertEquals(DataFreshness.Level.OFFLINE, s.level)
        assertEquals("Offline · Stand 12:30 (vor 2 Std.)", s.label)
        assertEquals(DataFreshness.Icon.OFFLINE, s.icon)
    }

    @Test fun recentCacheIsMarkedCached() {
        val s = DataFreshness.status("2026-11-25T14:20", stale = true, offline = false, now = now)
        assertEquals(DataFreshness.Level.CACHED, s.level)
        assertEquals("Zwischengespeichert · Stand 14:20 (vor 10 Min.)", s.label)
    }

    @Test fun futureTimestampIsNotNegative() {
        assertEquals(0, DataFreshness.ageMinutes("2026-11-25T15:00", now))
        assertNull(DataFreshness.ageMinutes("unsinn", now))
    }
}
