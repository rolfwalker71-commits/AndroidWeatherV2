package ch.rolfwalker.wetter.core.logic

import ch.rolfwalker.wetter.core.model.WeatherBundle
import java.time.Instant

data class SkyWatch(
    /** Provider wall-clock strings of the place ("yyyy-MM-ddTHH:mm"). */
    val goldenStart: String?,
    val goldenEnd: String?,
    val goldenLabel: String?,
    val starsLabel: String?,
    val moonLabel: String,
)

/** "Himmel" card and commute hint (`lifestyle.ts`). */
object Lifestyle {
    fun skyWatch(bundle: WeatherBundle): SkyWatch {
        val today = bundle.days.firstOrNull()
        val at = PlaceTime.date(bundle.current.time, bundle.timezone) ?: Instant.now()
        val moon = Moon.info(at)
        if (today == null || today.sunrise.isEmpty() || today.sunset.isEmpty()) {
            return SkyWatch(null, null, null, null, moon.label)
        }
        val eveningStart = PlaceTime.addingMinutes(today.sunset, -55)
            ?: PlaceTime.date(today.sunset, bundle.timezone)?.let {
                PlaceTime.providerString(it.minusSeconds(55 * 60), bundle.timezone)
            }
            ?: today.sunset
        val cloud = bundle.hours.firstOrNull()?.cloud ?: bundle.current.cloudCover
        val goldOk = cloud <= 55
        val starsOk = cloud <= 30 && moon.illumination < 0.75
        return SkyWatch(
            goldenStart = eveningStart,
            goldenEnd = today.sunset,
            goldenLabel = if (goldOk) "Goldene Stunde gegen ${Format.time(eveningStart)}" else "Goldene Stunde hinter Wolken",
            starsLabel = if (starsOk) "Wenig Bewölkung, Mond nicht voll" else if (cloud > 45) "Bewölkt" else moon.label,
            moonLabel = "${moon.label} · ${Format.jsRound(moon.illumination * 100).toInt()} % beleuchtet",
        )
    }

    /** One line comparing start and destination weather for the commute (Pendeln). */
    fun commuteHint(home: WeatherBundle, dest: WeatherBundle): String? {
        val a = Insights.clothingLine(home) ?: return null
        val b = Insights.clothingLine(dest) ?: return null
        val rainHome = home.hours.take(4).sumOf { it.precipMm }
        val rainDest = dest.hours.take(4).sumOf { it.precipMm }
        if (rainHome < 0.3 && rainDest >= 0.6) return "Start trocken, Ziel nass — $b"
        if (rainHome >= 0.6 && rainDest < 0.3) return "Start nass, Ziel trockener — $a"
        Comfort.advice(dest)?.let { return "${home.place.name}: $a. ${dest.place.name}: ${it.detail}" }
        return "$a. $b"
    }
}
