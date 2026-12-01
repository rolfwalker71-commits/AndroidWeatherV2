package ch.rolfwalker.wetter.core.logic

import ch.rolfwalker.wetter.core.model.WeatherBundle
import kotlin.math.max
import kotlin.math.pow

data class ComfortAdvice(
    val apparent: Double,
    val indexName: String,
    val indexValue: Double,
    val recommendation: String,
    val detail: String,
)

/** "Draussen" advice: perceived temperature index and clothing recommendation (`comfort.ts`). */
object Comfort {
    private fun windChill(tempC: Double, windKmh: Double): Double {
        val v = max(windKmh, 4.8)
        return 13.12 + 0.6215 * tempC - 11.37 * v.pow(0.16) + 0.3965 * tempC * v.pow(0.16)
    }

    private fun heatIndex(tempC: Double, rh: Double): Double {
        val t = (tempC * 9) / 5 + 32
        val hi = -42.379 + 2.04901523 * t + 10.14333127 * rh - 0.22475541 * t * rh - 6.83783e-3 * t.pow(2) -
            5.481717e-2 * rh.pow(2) + 1.22874e-3 * t.pow(2) * rh + 8.5282e-4 * t * rh.pow(2) - 1.99e-6 * t.pow(2) * rh.pow(2)
        return ((hi - 32) * 5) / 9
    }

    fun advice(bundle: WeatherBundle): ComfortAdvice? {
        val c = bundle.current
        val hour = bundle.hours.firstOrNull()
        val temp = c.temperature
        val apparent = c.apparentTemperature
        val wind = c.windSpeed
        val rh = c.humidity
        val uv = hour?.uv ?: bundle.days.firstOrNull()?.uvMax
        val precipNow = c.precipitation + (hour?.precipMm ?: 0.0)
        val first3 = bundle.hours.take(3)
        val precipSoon = first3.sumOf { it.precipMm }
        val precipProb = first3.firstNotNullOfOrNull { it.precipProb }

        var indexName = "gefühlte Temperatur"
        var indexValue = apparent
        if (temp <= 10 && wind >= 8) {
            indexName = "Windchill"
            indexValue = windChill(temp, wind)
        } else if (temp >= 27 && rh >= 40) {
            indexName = "Hitzeindex"
            indexValue = heatIndex(temp, rh)
        }

        val recommendation = when {
            precipNow >= 0.4 || (precipSoon >= 0.8 && precipProb != null && precipProb >= 50) -> "Schirm"
            uv != null && uv >= 6 && c.isDay == 1 -> "Sonnencreme"
            indexValue <= 8 || temp <= 10 -> "Jacke"
            indexValue <= 14 || wind >= 28 -> "leichte Jacke"
            else -> "leichte Kleidung reicht"
        }
        val rounded = Format.jsRound(indexValue)
        return ComfortAdvice(apparent, indexName, indexValue, recommendation, "$indexName ${Format.plain(rounded)}° · $recommendation")
    }
}
