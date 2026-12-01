package ch.rolfwalker.wetter.core.logic

import ch.rolfwalker.wetter.core.model.WeatherBundle
import ch.rolfwalker.wetter.core.model.WindUnit
import kotlin.math.abs

/** Option lists of the Einstellungen page. Notification toggle metadata is [ch.rolfwalker.wetter.core.store.NotifyPrefKey]. */
object SettingsMeta {
    /** [id] is the key of the ongoing-notification preference ("rain" / "warning"; iOS: Live Activity). */
    data class LiveActivityOption(val id: String, val label: String, val hint: String)

    val liveActivityOptions: List<LiveActivityOption> = listOf(
        LiveActivityOption("rain", "Regen im Anmarsch", "Countdown und Regenkurve, sobald es in der nächsten Stunde nass wird"),
        LiveActivityOption("warning", "Unwetter aktiv", "Orange und rote Warnungen, solange sie gelten"),
    )

    data class WindUnitOption(val id: WindUnit, val label: String)

    val windUnitOptions: List<WindUnitOption> = listOf(WindUnitOption(WindUnit.KMH, "km/h"), WindUnitOption(WindUnit.MS, "m/s"))
}

/** Short spoken-style answers for App Shortcuts / assistant, built from a bundle. */
object IntentAnswers {
    private const val WET_PROB = 50.0
    private const val WET_MM = 0.3
    private const val SHOWER_PROB = 30.0
    private const val LOOK_AHEAD_HOURS = 12

    /** "Bern: 11°, Nebel, gefühlt 11°. Heute 10° bis 22°." */
    fun now(bundle: WeatherBundle): String {
        val c = bundle.current
        var text = "${bundle.place.name}: ${Format.temp(c.temperature)}, ${WMO.label(c.weatherCode, c.isDay == 1)}"
        if (abs(c.apparentTemperature - c.temperature) >= 2) text += ", gefühlt ${Format.temp(c.apparentTemperature)}"
        text += "."
        bundle.days.firstOrNull()?.let { text += " Heute ${Format.temp(it.tMin)} bis ${Format.temp(it.tMax)}." }
        return text
    }

    /** "Ja, ab 15 Uhr Regen (70 %)." / "Nein, in den nächsten 12 Stunden bleibt es in Bern trocken." */
    fun umbrella(bundle: WeatherBundle): String {
        val place = bundle.place.name
        val hours = bundle.hours.take(LOOK_AHEAD_HOURS)
        if (bundle.current.precipitation >= WET_MM) return "Ja, es regnet gerade in $place."
        hours.firstOrNull { (it.precipProb ?: 0.0) >= WET_PROB || it.precipMm >= WET_MM }?.let { wet ->
            val prob = wet.precipProb?.let { " (${Format.percent(it)})" } ?: ""
            return "Ja, in $place ab ${Format.hourLabel(wet.time)} Regen$prob."
        }
        val peak = hours.mapNotNull { it.precipProb }.maxOrNull() ?: 0.0
        if (peak >= SHOWER_PROB) return "Eher nicht, aber in $place ist ein Schauer möglich (${Format.percent(peak)})."
        return "Nein, in den nächsten $LOOK_AHEAD_HOURS Stunden bleibt es in $place trocken."
    }
}
