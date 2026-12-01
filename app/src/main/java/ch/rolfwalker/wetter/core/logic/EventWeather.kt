package ch.rolfwalker.wetter.core.logic

import ch.rolfwalker.wetter.core.model.HourPoint
import ch.rolfwalker.wetter.core.model.WeatherBundle
import java.time.Instant
import kotlin.math.max
import kotlin.math.min

/** Weather during one calendar event: what the hours it spans bring, as short German lines. */
data class EventSummary(
    /** Glyph of the most significant hour. */
    val glyph: WeatherGlyph,
    val mood: WeatherMood,
    val condition: String,
    /** "12°" or "9–14°" */
    val temperature: String,
    /** "Regen 70 % · 1.2 mm", null when it stays dry. */
    val rain: String?,
    /** "Schirm mitnehmen" — one hint at most. */
    val advice: String?,
    /** Worth a mention outside the Termine list (rain, storm, snow, strong wind, heat, frost). */
    val notable: Boolean,
)

/** Weather for the time span of a calendar event (`Termine`). Pure: bundle in, summary out. */
object EventWeather {
    private const val RAIN_PROB_MIN = 30.0
    private const val RAIN_MM_MIN = 0.3
    private const val UMBRELLA_PROB = 50.0
    private const val UMBRELLA_MM = 1.0
    private const val GUST_WARN = 60.0
    private const val HOT = 30.0
    private const val UV_HIGH = 6.0
    private const val COLD = 3.0

    /** Events longer than this are only looked at for their first hours. */
    private const val MAX_SPAN_HOURS = 8

    fun summary(start: Instant, end: Instant, bundle: WeatherBundle): EventSummary? {
        val zone = PlaceTime.zoneId(bundle)
        val startWall = PlaceTime.wallSeconds(PlaceTime.providerString(start, zone)) ?: return null
        var endWall = PlaceTime.wallSeconds(PlaceTime.providerString(end, zone)) ?: return null
        endWall = min(max(endWall, startWall + 1), startWall + MAX_SPAN_HOURS * 3600.0)

        val hours = (bundle.allHours ?: bundle.hours).filter { h ->
            val t = PlaceTime.wallSeconds(h.time) ?: return@filter false
            t < endWall && t + 3600 > startWall
        }
        if (hours.isEmpty()) return null

        val tMin = hours.minOf { it.temperature }
        val tMax = hours.maxOf { it.temperature }
        val maxProb = hours.mapNotNull { it.precipProb }.maxOrNull() ?: 0.0
        val totalMm = hours.sumOf { it.precipMm }
        val maxGust = hours.maxOf { it.gusts ?: it.wind }
        val maxUV = hours.mapNotNull { it.uv }.maxOrNull() ?: 0.0
        val lead = hours.maxBy { weight(it) }
        val kind = precipitationKind(lead.code)
        val wet = maxProb >= RAIN_PROB_MIN || totalMm >= RAIN_MM_MIN

        val rain = if (wet) {
            val noun = when (kind) { Kind.SNOW -> "Schnee"; Kind.STORM -> "Gewitter"; else -> "Regen" }
            "$noun ${Format.percent(maxProb)}" + if (totalMm >= 0.1) " · ${Format.mm(totalMm)}" else ""
        } else null

        val (advice, notable) = when {
            kind == Kind.STORM -> "Gewitter möglich" to true
            kind == Kind.SNOW && wet -> "Schnee — warm anziehen" to true
            maxProb >= UMBRELLA_PROB || totalMm >= UMBRELLA_MM -> "Schirm mitnehmen" to true
            wet -> "Schirm griffbereit" to true
            maxGust >= GUST_WARN -> "Böen bis ${Format.kmh(maxGust)}" to true
            tMax >= HOT -> "Heiss — genug trinken" to true
            tMin <= 0 -> "Frost — Glätte möglich" to true
            maxUV >= UV_HIGH -> "UV hoch — Sonnenschutz" to false
            tMax <= COLD -> "Kalt — warme Jacke" to false
            else -> null to false
        }

        val info = WMO.info(lead.code, lead.isDay)
        val lo = Format.temp(tMin)
        val hi = Format.temp(tMax)
        return EventSummary(
            glyph = info.glyph,
            mood = WMO.mood(lead.code, lead.isDay),
            condition = info.label,
            temperature = if (lo == hi) lo else "${lo.dropLast(1)}–$hi",
            rain = rain,
            advice = advice,
            notable = notable,
        )
    }

    private enum class Kind { NONE, RAIN, SNOW, STORM }

    private fun precipitationKind(code: Int): Kind = when {
        code >= 95 -> Kind.STORM
        code in 71..77 || code == 85 || code == 86 -> Kind.SNOW
        code >= 51 -> Kind.RAIN
        else -> Kind.NONE
    }

    /** Which hour describes the event best: storm > snow > rain (heavier first) > fog > cloud > clear. */
    private fun weight(h: HourPoint): Double {
        val base = when (precipitationKind(h.code)) {
            Kind.STORM -> 50.0
            Kind.SNOW -> 40.0
            Kind.RAIN -> 30.0
            Kind.NONE -> if (h.code >= 40) 20.0 else if (h.code >= 2) 10.0 else 0.0
        }
        return base + h.code / 100.0 + h.precipMm
    }
}
