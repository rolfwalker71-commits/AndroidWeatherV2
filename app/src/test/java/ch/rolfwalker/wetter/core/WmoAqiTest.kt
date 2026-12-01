package ch.rolfwalker.wetter.core

import ch.rolfwalker.wetter.core.logic.AQI
import ch.rolfwalker.wetter.core.logic.HeroAtmosphere
import ch.rolfwalker.wetter.core.logic.RadarLogic
import ch.rolfwalker.wetter.core.logic.ScaleTone
import ch.rolfwalker.wetter.core.logic.SkyScene
import ch.rolfwalker.wetter.core.logic.WMO
import ch.rolfwalker.wetter.core.logic.WeatherGlyph
import ch.rolfwalker.wetter.core.logic.WeatherMood
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class WmoAqiTest {
    @Test fun knownLabelsAndNightGlyph() {
        assertEquals("Klarer Himmel", WMO.label(0))
        assertEquals(WeatherGlyph.SUNNY, WMO.info(0, true).glyph)
        assertEquals(WeatherGlyph.NIGHTLIGHT, WMO.info(0, false).glyph)
    }

    @Test fun unknownCodesAreInferred() {
        assertEquals("Dunst oder Nebel", WMO.label(12))
        assertEquals("Regenschauer", WMO.label(83))
        assertEquals("Gewitter", WMO.label(97))
        assertEquals(WeatherGlyph.PARTLY_CLOUDY_NIGHT, WMO.glyph(2, false))
    }

    @Test fun moodAndAtmosphere() {
        assertEquals(WeatherMood.NIGHT, WMO.mood(1, false))
        assertEquals(WeatherMood.SNOW, WMO.mood(85, true))
        assertEquals(WeatherMood.FOG, WMO.mood(45, true))
        assertEquals(WeatherMood.RAIN, WMO.mood(61, true))
        assertEquals(HeroAtmosphere.HAIL, WMO.heroAtmosphere(99, true))
        assertEquals(HeroAtmosphere.PARTLY, WMO.heroAtmosphere(2, true))
        assertEquals(SkyScene.STORM, WMO.skyScene(95, true))
    }

    @Test fun aqiBands() {
        assertEquals("Gut", AQI.europeanAqi(20.0).label)
        assertEquals(ScaleTone.FAIR, AQI.europeanAqi(21.0).tone)
        assertEquals("Sehr ungesund", AQI.europeanAqi(100.0).label)
        assertEquals("Extrem", AQI.europeanAqi(101.0).label)
        assertEquals("Keine Daten", AQI.europeanAqi(null).label)
    }

    @Test fun uvAndPollenBands() {
        assertEquals("Niedrig", AQI.uvLevel(2.9).label)
        assertEquals("Hoch", AQI.uvLevel(6.0).label)
        assertEquals(1.0, AQI.uvLevel(12.0).ratio, 0.0)
        assertEquals("Mässig", AQI.pollenLevel(50.0).label)
        assertEquals(ScaleTone.EXTREME, AQI.pollenLevel(300.0).tone)
    }

    @Test fun radarRangeLabelCountsFrames() {
        val times = (0 until 25).map { 1_782_907_200.0 + it * 300 }
        val flags = (0 until 25).map { it >= 13 }
        val label = RadarLogic.rangeLabel(times, flags)
        val nbsp = " "
        assertTrue(label.contains("25${nbsp}Bilder"))
        assertTrue(label.contains("13${nbsp}Vergangenheit"))
        assertTrue(label.contains("12${nbsp}Prognose"))
    }

    @Test fun radarRangeLabelEmptyAndFrameLabel() {
        assertEquals("", RadarLogic.rangeLabel(emptyList(), emptyList()))
        assertTrue(RadarLogic.frameLabel(1_782_907_200.0, true).endsWith(" · Prognose"))
        assertFalse(RadarLogic.frameLabel(1_782_907_200.0, false).contains("Prognose"))
    }
}
