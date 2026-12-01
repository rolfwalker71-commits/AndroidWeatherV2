package ch.rolfwalker.wetter.core.logic

import ch.rolfwalker.wetter.core.model.Place
import ch.rolfwalker.wetter.core.model.WeatherBundle
import kotlin.math.abs

data class NamedWind(val name: String, val detail: String, val confidence: Confidence, val uncertain: Boolean) {
    enum class Confidence(val label: String) { HOCH("hoch"), MITTEL("mittel"), NIEDRIG("niedrig") }
}

/** Heuristic regional wind names for Switzerland: Bise, Föhn, Talwind … (`wind-situation.ts`). */
object WindSituation {
    private fun dirBetween(degrees: Double, from: Double, to: Double): Boolean {
        val d = ((degrees % 360) + 360) % 360
        return if (from <= to) d in from..to else d >= from || d <= to
    }

    fun namedWind(place: Place, bundle: WeatherBundle): NamedWind {
        val c = bundle.current
        val dir = c.windDirection
        val speed = c.windSpeed
        val gusts = c.windGusts
        val hour = bundle.hours.firstOrNull()
        val humidity = c.humidity

        if (!Geo.isSwitzerland(place)) {
            return NamedWind("kein regionaler Name", "Föhn, Bise und Talwind sind Heuristiken für die Schweiz.",
                NamedWind.Confidence.NIEDRIG, true)
        }
        val mittelland = Geo.inMittelland(place.latitude, place.longitude)
        val south = Geo.southOfAlps(place.latitude)

        if (mittelland && speed >= 14 && dirBetween(dir, 30.0, 90.0)) {
            return NamedWind("Bise", "Nordostwind über dem Mittelland — oft kühl und trocken. Heuristik aus Richtung und Stärke.",
                if (speed >= 22) NamedWind.Confidence.HOCH else NamedWind.Confidence.MITTEL, speed < 22)
        }
        if (!south && speed >= 18 && dirBetween(dir, 150.0, 210.0) && (gusts >= 28 || humidity <= 55)) {
            return NamedWind("Südföhn", "Südströmung, böig und oft milder. Keine offizielle Föhndiagnose.",
                if (gusts >= 40 && humidity <= 45) NamedWind.Confidence.HOCH else NamedWind.Confidence.MITTEL, true)
        }
        if (south && speed >= 16 && dirBetween(dir, 330.0, 30.0) && humidity <= 60) {
            return NamedWind("Nordföhn", "Nordströmung südlich der Alpen — meist klarer und trockener. Heuristik.",
                NamedWind.Confidence.MITTEL, true)
        }
        val hourOfDay = PlaceTime.hour(c.time, bundle.timezone)
        val alpine = !mittelland && place.latitude >= 45.85 && place.latitude <= 47.1
        if (alpine && speed >= 6 && speed <= 22 && gusts < 35 && hourOfDay != null) {
            if (hourOfDay in 10..17 && dirBetween(dir, 160.0, 220.0)) {
                return NamedWind("Talwind", "Tageswind talaufwärts möglich — unsicher ohne lokale Talachse.",
                    NamedWind.Confidence.NIEDRIG, true)
            }
            if ((hourOfDay >= 20 || hourOfDay <= 7) && dirBetween(dir, 330.0, 30.0)) {
                return NamedWind("Bergwind", "Nächtlicher Abfluss talabwärts möglich. Heuristik.", NamedWind.Confidence.NIEDRIG, true)
            }
        }
        val hourDir = hour?.windDir
        if (hourDir != null && abs(hourDir - dir) > 50 && speed >= 10) {
            return NamedWind("drehender Wind", "Richtung ändert sich — noch keine klare Lage.", NamedWind.Confidence.NIEDRIG, true)
        }
        return NamedWind("kein markanter Lagewind", "Keine Bise-, Föhn- oder Talwindlage aus Richtung und Stärke ableitbar.",
            NamedWind.Confidence.MITTEL, true)
    }
}
