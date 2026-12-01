package ch.rolfwalker.wetter.core

import ch.rolfwalker.wetter.core.logic.PlaceTime
import ch.rolfwalker.wetter.core.logic.PollenClass
import ch.rolfwalker.wetter.core.logic.SwissPollen
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class SwissPollenTest {
    private val birch = SwissPollen.SPECIES.first { it.id == "birch" }
    private val grass = SwissPollen.SPECIES.first { it.id == "grass" }

    @Test fun classBoundariesBirch() {
        assertEquals(PollenClass.NONE, birch.classify(null))
        assertEquals(PollenClass.NONE, birch.classify(0.9))
        assertEquals(PollenClass.WEAK, birch.classify(1.0))
        assertEquals(PollenClass.WEAK, birch.classify(10.9))
        assertEquals(PollenClass.MODERATE, birch.classify(11.0))
        assertEquals(PollenClass.STRONG, birch.classify(70.0))
        assertEquals(PollenClass.VERY_STRONG, birch.classify(300.0))
    }

    @Test fun classBoundariesGrassDiffer() {
        assertEquals(PollenClass.MODERATE, grass.classify(20.0))
        assertEquals(PollenClass.STRONG, grass.classify(50.0))
        assertEquals(PollenClass.STRONG, grass.classify(149.0))
        assertEquals(PollenClass.VERY_STRONG, grass.classify(150.0))
    }

    @Test fun classOrderAndLabels() {
        assertTrue(PollenClass.WEAK < PollenClass.STRONG)
        assertEquals("Sehr stark", PollenClass.VERY_STRONG.label)
        assertEquals("Mässig", PollenClass.MODERATE.label)
    }

    @Test fun nearestStation() {
        val bern = SwissPollen.nearestStation(46.95, 7.44)
        assertEquals("pbe", bern?.station?.abbr)
        assertTrue((bern?.km ?: 99.0) < 2)
        assertEquals("plz", SwissPollen.nearestStation(47.0, 8.9)?.station?.abbr)
        assertEquals("plo", SwissPollen.nearestStation(46.2, 8.8)?.station?.abbr)
    }

    @Test fun noStationFarAway() {
        assertNull(SwissPollen.nearestStation(48.85, 2.35)) // Paris
    }

    @Test fun timestampParsing() {
        assertEquals(PlaceTime.parseInstant("2026-10-06T15:00:00Z"), SwissPollen.parseTimestamp("06.10.2026 15:00"))
        assertNull(SwissPollen.parseTimestamp("2026-10-06"))
    }

    @Test fun csvReport() {
        val hourly = """
            station_abbr;reference_timestamp;kabetuh0;khpoach0;kacoryh0
            PBE;06.10.2026 13:00;5;0;
            PBE;06.10.2026 14:00;80;22;
        """.trimIndent()
        val daily = """
            station_abbr;reference_timestamp;kabetud1;khpoacd1;kacoryd1
            PBE;04.10.2026 00:00;120;0;
            PBE;05.10.2026 00:00;40;3;
        """.trimIndent()
        val station = SwissPollen.STATIONS.first { it.abbr == "pbe" }
        val report = SwissPollen.report(station, 1.2, hourly, daily)
        assertEquals(PlaceTime.parseInstant("2026-10-06T14:00:00Z"), report.updated)
        val b = report.readings.first { it.id == "birch" }
        assertEquals(80.0, b.current!!, 0.0)
        assertEquals(PollenClass.STRONG, b.currentClass)
        assertEquals(120.0, b.peak!!.mean, 0.0)
        assertEquals(2, b.year.size)
        assertEquals(2, b.hours.size)
        val g = report.readings.first { it.id == "grass" }
        assertEquals(PollenClass.MODERATE, g.currentClass)
        assertEquals(3.0, g.lastSeen!!.mean, 0.0)
        assertNull(report.readings.first { it.id == "hazel" }.current)
        assertEquals(listOf("birch", "grass"), report.active.map { it.id }) // strong before moderate
    }

    @Test fun windowsLineEndings() {
        val hourly = "station_abbr;reference_timestamp;kabetuh0\r\nPBE;06.10.2026 14:00;12\r\n"
        val report = SwissPollen.report(SwissPollen.STATIONS[0], 0.0, hourly, "")
        assertEquals(12.0, report.readings.first { it.id == "birch" }.current!!, 0.0)
    }

    @Test fun emptyCsvGivesNoReadings() {
        val report = SwissPollen.report(SwissPollen.STATIONS[0], 0.0, "", "")
        assertNull(report.updated)
        assertTrue(report.active.isEmpty())
    }
}
