package ch.rolfwalker.wetter.notify

import ch.rolfwalker.wetter.core.logic.Format
import ch.rolfwalker.wetter.core.logic.PlaceTime
import ch.rolfwalker.wetter.core.model.AlertItem
import ch.rolfwalker.wetter.core.model.MinutePoint
import java.time.Instant
import kotlin.math.roundToInt

/** The two ongoing notifications (iOS Live Activities). */
enum class LiveKind(val key: String, val title: String, val endHeadline: String) {
    RAIN("rain", "Regen im Anmarsch", "Regen vorbei"),
    WARNING("warning", "Unwetter aktiv", "Warnung beendet"),
}

/** One 15-minute step of the ongoing rain notification. */
data class LiveStep(val at: Instant, val mm: Double)

/** Content of an ongoing notification (`WeatherActivityAttributes.ContentState`). */
data class LiveState(
    val kind: LiveKind,
    val headline: String,
    val detail: String,
    /** Rain begins (null: raining now). */
    val startsAt: Instant? = null,
    /** Rain dry again / warning expires. */
    val endsAt: Instant? = null,
    /** Next two hours in 15-minute steps (rain), empty for warnings. */
    val steps: List<LiveStep> = emptyList(),
    val level: Int = 0,
    val snow: Boolean = false,
    /** Short status-bar chip text ("14:25", "jetzt", "Stufe 3"). */
    val chip: String = "",
) {
    /** What the user sees; a change here alerts again only when the episode is new. */
    val contentKey: String get() = listOf(headline, detail, startsAt?.epochSecond, endsAt?.epochSecond, steps.map { it.mm }, level).toString()
}

/** Port of `LiveActivitySync.rainActivityState` / `warningActivityState` (iOS) and liveactivity.js (push-api). */
object LiveLogic {
    private const val WET_MM = 0.1
    private const val STEP_SECONDS = 15 * 60L
    private const val RAIN_LEAD_SECONDS = 60 * 60L

    private fun intensity(mmPerHour: Double) = when {
        mmPerHour < 1 -> "leicht"
        mmPerHour < 4 -> "mässig"
        else -> "stark"
    }

    private fun isSnow(p: MinutePoint): Boolean {
        val code = p.code ?: 0
        return (p.snowfall ?: 0.0) > 0 || code in 71..77 || code == 85 || code == 86
    }

    /** «Regen im Anmarsch», or null when the next hour stays dry. [zone] is the place zone of the provider times. */
    fun rainState(minutes: List<MinutePoint>, zone: String, now: Instant): LiveState? {
        val upcoming = minutes.mapNotNull { p ->
            if (p.precipMm == null) return@mapNotNull null
            val at = PlaceTime.date(p.time, zone) ?: return@mapNotNull null
            if (at.epochSecond + STEP_SECONDS > now.epochSecond) p to at else null
        }.take(8)
        if (upcoming.isEmpty()) return null
        fun wet(item: Pair<MinutePoint, Instant>) = (item.first.precipMm ?: 0.0) >= WET_MM
        val firstIndex = upcoming.indexOfFirst(::wet)
        if (firstIndex < 0 || upcoming[firstIndex].second.epochSecond - now.epochSecond > RAIN_LEAD_SECONDS) return null
        val first = upcoming[firstIndex]
        val rainingNow = first.second <= now
        val dryIndex = (firstIndex until upcoming.size).firstOrNull { !wet(upcoming[it]) }
        val dryAfter = dryIndex?.let { upcoming[it] }
        val wetPoints = upcoming.subList(firstIndex, dryIndex ?: upcoming.size).map { it.first }
        val totalMm = wetPoints.sumOf { it.precipMm ?: 0.0 }
        val peakPerHour = wetPoints.maxOfOrNull { (it.precipMm ?: 0.0) * 4 } ?: 0.0
        val snow = wetPoints.any(::isSnow)
        val noun = if (snow) "Schnee" else "Regen"
        val amount = if (totalMm >= 0.5) " · etwa ${totalMm.roundToInt()} mm" else ""
        val dry = dryAfter?.let { ", trocken ab ${Format.time(it.second, zone)}" } ?: ""
        val start = Format.time(first.second, zone)
        return LiveState(
            kind = LiveKind.RAIN,
            headline = if (rainingNow) "$noun jetzt" else "$noun ab $start",
            detail = "${intensity(peakPerHour)}$amount$dry",
            startsAt = if (rainingNow) null else first.second,
            endsAt = dryAfter?.second,
            steps = upcoming.map { LiveStep(it.second, ((it.first.precipMm ?: 0.0) * 10).roundToInt() / 10.0) },
            snow = snow,
            chip = if (rainingNow) "jetzt" else start,
        )
    }

    /** «Unwetter aktiv»: the strongest orange/red warning in force now or within the hour. */
    fun warningState(alerts: List<AlertItem>, now: Instant): LiveState? {
        val hourAhead = now.plusSeconds(3600)
        var top: AlertItem? = null
        for (alert in alerts) {
            val level = alert.severity.level
            if (level < 3) continue
            val onset = alert.onset?.let { PlaceTime.parseInstant(it) }
            if (alert.onset != null && (onset == null || onset > hourAhead)) continue
            val expires = alert.expires?.let { PlaceTime.parseInstant(it) }
            if (alert.expires != null && (expires == null || expires <= now)) continue
            if (level > (top?.severity?.level ?: 0)) top = alert
        }
        val alert = top ?: return null
        val level = alert.severity.level
        return LiveState(
            kind = LiveKind.WARNING,
            headline = alert.event.ifEmpty { "Unwetter" },
            detail = "Stufe $level${if (alert.headline.isEmpty()) "" else " · ${alert.headline}"}",
            endsAt = alert.expires?.let { PlaceTime.parseInstant(it) },
            level = level,
            chip = "Stufe $level",
        )
    }
}
