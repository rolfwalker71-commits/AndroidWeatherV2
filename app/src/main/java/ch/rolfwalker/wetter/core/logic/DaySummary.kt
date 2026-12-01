package ch.rolfwalker.wetter.core.logic

import ch.rolfwalker.wetter.core.model.HourPoint
import ch.rolfwalker.wetter.core.model.WeatherBundle

/** One sentence for the next 24 hours: when it rains and when it is dry again. */
data class DaySummary(val text: String, val glyph: WeatherGlyph) {
    companion object {
        private const val WET_PROB = 50.0
        private const val WET_MM = 0.3

        private fun noun(h: HourPoint) = when {
            h.code >= 95 -> "Gewitter"
            h.code in 71..77 || h.code == 85 || h.code == 86 -> "Schnee"
            else -> "Regen"
        }

        private fun glyph(h: HourPoint) = WMO.info(h.code, h.isDay).glyph

        fun make(bundle: WeatherBundle): DaySummary? {
            val hours = bundle.hours
            if (hours.isEmpty()) return null
            val wet = hours.map { (it.precipProb ?: 0.0) >= WET_PROB || it.precipMm >= WET_MM }
            val rainingNow = bundle.current.precipitation >= WET_MM || wet[0]
            if (rainingNow) {
                val first = hours[0]
                val dry = wet.indexOfFirst { !it }
                if (dry >= 0) {
                    return DaySummary("${noun(first)} bis ca. ${Format.hourLabel(hours[dry].time)}, danach trocken", glyph(first))
                }
                return DaySummary("${noun(first)} hält in den nächsten 24 Stunden an", glyph(first))
            }
            val start = wet.indexOf(true)
            if (start >= 0) {
                val hour = hours[start]
                var text = "Trocken bis ${Format.hourLabel(hour.time)}, dann ${noun(hour)}"
                val end = (start until wet.size).firstOrNull { !wet[it] }
                if (end != null) text += " bis ca. ${Format.hourLabel(hours[end].time)}"
                return DaySummary(text, glyph(hour))
            }
            val sunny = hours[0].isDay && hours[0].code <= 1
            return DaySummary("Die nächsten 24 Stunden bleiben trocken", if (sunny) WeatherGlyph.SUNNY else glyph(hours[0]))
        }
    }
}
