package ch.rolfwalker.wetter.core

import ch.rolfwalker.wetter.core.logic.Insights
import ch.rolfwalker.wetter.core.logic.NowcastOutlook
import ch.rolfwalker.wetter.core.logic.NowcastStep
import ch.rolfwalker.wetter.core.logic.PlaceTime
import ch.rolfwalker.wetter.core.logic.RainOutlook
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class NowcastTest {
    private val zone = "Europe/Zurich"
    private val at = PlaceTime.date(Fixtures.START, zone)!!

    private fun steps(vararg mm: Double) = mm.mapIndexed { i, v -> NowcastStep(at.plusSeconds(i * 900L), v) }

    @Test fun dryNowcast() {
        val o = NowcastOutlook.of(steps(0.0, 0.0, 0.0, 0.0, 0.0), at, zone, snow = false)!!
        assertFalse(o.isWet)
        assertEquals("Trocken · nächste 2 Std.", o.headline)
    }

    @Test fun rainStartsLater() {
        val o = NowcastOutlook.of(steps(0.0, 0.0, 0.3, 0.5, 0.2, 0.0), at, zone, snow = false)!!
        assertTrue(o.isWet)
        assertFalse(o.rainingNow)
        assertEquals("Regen ab 14:30", o.headline)
        assertEquals(1.0, o.totalMm, 1e-9)
    }

    @Test fun rainingNowEndsAndSnowNoun() {
        val o = NowcastOutlook.of(steps(0.4, 0.2, 0.0, 0.0), at, zone, snow = true)!!
        assertTrue(o.rainingNow)
        assertEquals("Schnee bis 14:30", o.headline)
        val endless = NowcastOutlook.of(steps(0.4, 0.4, 0.4, 0.4), at, zone, snow = false)!!
        assertEquals("Regen hält an", endless.headline)
    }

    @Test fun needsAnHourOfSteps() {
        assertNull(NowcastOutlook.of(steps(0.0, 0.0, 0.0), at, zone, snow = false))
        // Past steps drop out: from 14:30 on only two steps remain.
        assertNull(NowcastOutlook.of(steps(0.0, 0.0, 0.0, 0.0), at.plusSeconds(1800), zone, snow = false))
        assertEquals(8, NowcastOutlook.of(steps(*DoubleArray(12)), at, zone, snow = false)!!.steps.size)
    }

    @Test fun bundleStepsUsePlaceZone() {
        val bundle = Fixtures.bundle(minutes = Fixtures.minutes(listOf(0.0, null, 0.2, 0.3, 0.0)))
        val steps = NowcastStep.of(bundle)
        assertEquals(4, steps.size)
        assertEquals(at, steps.first().date)
        assertEquals("Regen ab 14:30", NowcastOutlook.of(bundle, at)!!.headline)
    }

    @Test fun rainOutlookSummary() {
        val dry = Fixtures.hours(List(13) { 0.0 })
        assertEquals("Trocken bis 02 Uhr", RainOutlook.summary(dry[0], dry.drop(1)))
        val later = Fixtures.hours(listOf(0.0, 0.0, 0.0, 0.5, 0.0), listOf(null, null, 20.0, 60.0, null))
        assertEquals("Regen ab 17 Uhr", RainOutlook.summary(later[0], later.drop(1)))
        val wet = Fixtures.hours(listOf(0.5, 0.5, 0.0))
        assertEquals("Regen bis 16 Uhr", RainOutlook.summary(wet[0], wet.drop(1)))
        assertEquals("Kein Regen erwartet", RainOutlook.summary(dry[0], emptyList()))
    }

    @Test fun nowcast30BarsPairQuarterHours() {
        val bars = Insights.nowcast30Bars(Fixtures.minutes(listOf(0.1, 0.2, 0.3, 0.4, 0.5)))
        assertEquals(2, bars.size)
        assertEquals(0.3, bars[0].precipMm, 1e-9)
        assertEquals("2026-07-01T14:30", bars[1].time)
        assertEquals("1 Std.", Insights.nowcastTitle(bars))
        assertEquals("Niederschlag nächste 1 Stunden, 30-Minuten-Stufen aus 15-Minuten-Werten", Insights.nowcastAriaLabel(bars))
    }

    @Test fun thunderNowcast() {
        val t = Insights.thunderNowcast(Fixtures.minutes(listOf(0.1, 0.2)).map { ch.rolfwalker.wetter.core.logic.NowcastPoint(it) })
        assertEquals(0.3, t.nextMm!!, 1e-9)
        assertEquals(30, t.windowMin)
        assertNull(t.label)
    }
}
