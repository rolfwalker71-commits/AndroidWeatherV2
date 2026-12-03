package ch.rolfwalker.wetter.notify

import ch.rolfwalker.wetter.core.KeyValueStore
import ch.rolfwalker.wetter.core.logic.Format
import ch.rolfwalker.wetter.core.logic.Insights
import ch.rolfwalker.wetter.core.logic.PlaceTime
import ch.rolfwalker.wetter.core.logic.PollenClass
import ch.rolfwalker.wetter.core.logic.PollenReport
import ch.rolfwalker.wetter.core.logic.fixed
import ch.rolfwalker.wetter.core.model.AlertItem
import ch.rolfwalker.wetter.core.model.CoreJson
import ch.rolfwalker.wetter.core.model.HourPoint
import ch.rolfwalker.wetter.core.model.MinutePoint
import ch.rolfwalker.wetter.core.model.WeatherBundle
import kotlinx.serialization.builtins.MapSerializer
import kotlinx.serialization.builtins.serializer
import java.time.Duration
import java.time.Instant
import java.time.ZoneId
import kotlin.math.roundToInt

/** Quiet hours as minutes of the day on the device clock; [start] > [end] wraps over midnight (22:00–07:00). */
data class QuietHours(val enabled: Boolean, val start: Int, val end: Int) {
    fun isQuiet(minuteOfDay: Int): Boolean {
        if (!enabled || start == end) return false
        return if (start < end) minuteOfDay in start until end else minuteOfDay >= start || minuteOfDay < end
    }

    fun isQuiet(at: Instant, zone: ZoneId = ZoneId.systemDefault()): Boolean {
        val t = at.atZone(zone)
        return isQuiet(t.hour * 60 + t.minute)
    }

    /** The next moment after [at] at which the quiet hours end. */
    fun endAfter(at: Instant, zone: ZoneId = ZoneId.systemDefault()): Instant {
        val t = at.atZone(zone)
        val today = t.toLocalDate().atTime(end / 60, end % 60).atZone(zone)
        return (if (today.toInstant().isAfter(at)) today else t.toLocalDate().plusDays(1).atTime(end / 60, end % 60).atZone(zone)).toInstant()
    }
}

/** What the user switched on, plus the Android-only extras (warning level, brief time, quiet hours). */
data class NotifyConfig(
    val rainSoon: Boolean = false,
    val warnings: Boolean = false,
    /** Lowest Meteoalarm level to report: 2 mässig (push-api default), 3 erheblich, 4 gross. */
    val warningMinLevel: Int = 2,
    val dailyBrief: Boolean = false,
    /** Minute of the day (place time) of the daily report. */
    val briefMinute: Int = 7 * 60,
    val pollenAlerts: Boolean = false,
    val quiet: QuietHours = QuietHours(true, 22 * 60, 7 * 60),
) {
    val anyNotice: Boolean get() = rainSoon || warnings || dailyBrief || pollenAlerts
}

/**
 * Persistent dedupe log (push-api `send_cooldowns`): category + fingerprint → last send. Kept in a
 * [KeyValueStore] so the JVM tests can use a memory store.
 */
class SentLog(private val store: KeyValueStore, private val key: String = "notify.sentLog") {
    private val serializer = MapSerializer(String.serializer(), Long.serializer())

    private fun read(): Map<String, Long> =
        store.getString(key)?.let { runCatching { CoreJson.decodeFromString(serializer, it) }.getOrNull() } ?: emptyMap()

    fun wasRecentlySent(category: String, fingerprint: String, cooldownHours: Int, now: Instant): Boolean {
        val at = read()["$category|$fingerprint"] ?: return false
        return now.epochSecond - at < cooldownHours * 3600L
    }

    fun record(category: String, fingerprint: String, now: Instant) {
        val next = read().filterValues { now.epochSecond - it < PRUNE_SECONDS }.toMutableMap()
        next["$category|$fingerprint"] = now.epochSecond
        store.putString(key, CoreJson.encodeToString(serializer, next))
    }

    fun clear() = store.remove(key)

    companion object {
        /** Entries older than the longest cooldown are dropped (push-api `pruneSendLog`). */
        private const val PRUNE_SECONDS = 8 * 24 * 3600L
    }
}

/** Everything one check knows about the own place. Null parts were not asked or could not be loaded. */
data class CheckInput(
    val placeName: String,
    val bundle: WeatherBundle?,
    val alerts: List<AlertItem>?,
    val pollen: PollenReport?,
)

/** Result of [NotifyEngine.select]: notices to post now and those held back (quiet hours) or already sent. */
data class Selection(val post: List<Notice>, val held: List<Notice>, val duplicate: List<Notice>)

/**
 * The rules of push-api (`evaluateNotifications`, `rainNotice`, `warningNotice`, `briefNotice`) and iOS
 * `PollenAlerts`, run locally. Pure: no Android, no network — the worker feeds it and posts the result.
 */
object NotifyEngine {
    const val WARNING_COOLDOWN_HOURS = 7 * 24

    // region Weather view (push-api `fetchPlaceWeather` derived values)

    /** The parts of push-api's `weather` object the rules read, built from a bundle at [now]. */
    data class View(
        val zone: String,
        /** Hours starting at or after now (push-api `upcoming`, 8 hours). */
        val upcoming: List<HourPoint>,
        /** 15-minute slots starting at or after now (8 slots). */
        val minutes: List<MinutePoint>,
        val nextHourPrecip: Double?,
        val nextHourProb: Double?,
        val localMinute: Int,
        val today: String,
    )

    fun view(bundle: WeatherBundle, now: Instant): View {
        val zone = PlaceTime.zoneId(bundle)
        fun at(iso: String) = PlaceTime.date(iso, zone)
        val hours = bundle.allHours ?: bundle.hours
        var hourStart = hours.indexOfFirst { h -> at(h.time)?.let { it >= now } ?: false }
        if (hourStart < 0) hourStart = 0
        val upcoming = hours.drop(hourStart).take(8)
        var minuteStart = bundle.minutes.indexOfFirst { m -> at(m.time)?.let { it >= now } ?: false }
        if (minuteStart < 0) minuteStart = 0
        val minutes = bundle.minutes.drop(minuteStart).take(8)
        val samples = minutes.take(4).mapNotNull { it.precipMm }
        val parts = PlaceTime.parts(now, zone)
        return View(
            zone = zone,
            upcoming = upcoming,
            minutes = minutes,
            nextHourPrecip = if (samples.isEmpty()) null else samples.sum(),
            nextHourProb = upcoming.firstOrNull()?.precipProb,
            localMinute = parts.hour * 60 + parts.minute,
            today = parts.dateKey,
        )
    }

    // endregion
    // region Evaluate

    /** Candidate notices for this check (before dedupe and quiet hours). */
    fun evaluate(input: CheckInput, config: NotifyConfig, now: Instant): List<Notice> {
        val notices = mutableListOf<Notice>()
        val bundle = input.bundle
        val view = bundle?.let { view(it, now) }
        if (config.rainSoon && bundle != null && view != null && isRainSoon(view)) {
            notices += rainNotice(bundle, view, input.placeName)
        }
        if (config.warnings && input.alerts != null) {
            notices += warningNotices(input.alerts, config.warningMinLevel, view?.zone ?: "Europe/Zurich", input.placeName, now)
        }
        if (config.dailyBrief && bundle != null && view != null && isBriefTime(view.localMinute, config.briefMinute)) {
            briefNotice(bundle, view, input.placeName, now)?.let { notices += it }
        }
        if (config.pollenAlerts && input.pollen != null) {
            val day = PlaceTime.dateKey(now, view?.zone ?: "Europe/Zurich")
            notices += pollenNotices(input.pollen, day, input.placeName)
        }
        return notices
    }

    /** Splits [candidates] into what to post now, what quiet hours hold back, and what was already sent. */
    fun select(candidates: List<Notice>, log: SentLog, quiet: QuietHours, now: Instant, zone: ZoneId = ZoneId.systemDefault()): Selection {
        val post = mutableListOf<Notice>()
        val held = mutableListOf<Notice>()
        val duplicate = mutableListOf<Notice>()
        val isQuiet = quiet.isQuiet(now, zone)
        for (notice in candidates) {
            when {
                log.wasRecentlySent(notice.kind.category, notice.fingerprint, notice.cooldownHours, now) -> duplicate += notice
                isQuiet && !notice.urgent -> held += notice
                else -> post += notice
            }
        }
        return Selection(post, held, duplicate)
    }

    // endregion
    // region Rain soon

    /** push-api: ≥ 0.3 mm in the next hour (four 15-minute slots) or ≥ 70 % chance in the next hour. */
    fun isRainSoon(view: View): Boolean =
        (view.nextHourPrecip != null && view.nextHourPrecip >= 0.3) || (view.nextHourProb ?: 0.0) >= 70

    fun rainNotice(bundle: WeatherBundle, view: View, placeName: String): Notice {
        val slots = view.minutes
        val onsetIndex = slots.indexOfFirst { (it.precipMm ?: -1.0) >= 0.1 }
        val onset = slots.getOrNull(onsetIndex)
        val snow = view.upcoming.take(2).any { (it.snowfall ?: 0.0) >= 0.1 }
        val thunder = view.upcoming.take(2).any { it.code >= 95 }
        val noun = if (thunder) "Gewitter" else if (snow) "Schnee" else "Regen"
        val emoji = if (thunder) "⛈️" else if (snow) "🌨️" else "🌧️"
        val whenText = if (onsetIndex <= 0) "in Kürze" else "ab ${hhmm(onset!!.time)}"
        val title = "$emoji $noun ${if (onsetIndex < 0) "wahrscheinlich" else whenText}${placeSuffix(placeName)}"

        val amount = view.nextHourPrecip
        val intensity = when {
            amount == null -> ""
            amount < 1 -> "Leichter"
            amount < 4 -> "Mässiger"
            else -> "Kräftiger"
        }
        val lines = mutableListOf<String>()
        val facts = mutableListOf<String>()
        if (amount != null && amount >= 0.1) facts += "$intensity $noun, etwa ${fixed(amount, 1)} mm in der nächsten Stunde"
        view.nextHourProb?.let { facts += "Wahrscheinlichkeit ${Format.jsRound(it).toInt()} %" }
        if (facts.isNotEmpty()) lines += facts.joinToString(" · ") + "."

        var dryAgain: String? = null
        if (onsetIndex >= 0) {
            dryAgain = slots.drop(onsetIndex + 1).firstOrNull { it.precipMm != null && it.precipMm < 0.05 }?.time
                ?: view.upcoming.drop(1).firstOrNull { it.precipMm < 0.1 && (it.precipProb ?: 0.0) < 40 }?.time
        }
        val advice = when {
            thunder -> "⚡ Drinnen bleiben, bis es durch ist"
            snow -> "🧤 Warm anziehen, Strassen können glatt werden"
            else -> "☂️ Schirm mitnehmen"
        }
        lines += if (dryAgain != null) "$advice — trocken ab ca. ${hhmm(dryAgain)}." else "$advice."
        view.upcoming.firstOrNull()?.let { lines += "🌡️ ${degrees(it.temperature)}, Wind ${Format.jsRound(it.wind).toInt()} km/h" }

        val series = slots.take(8).map { it.precipMm }
        val card = NoticeCard(
            kind = NoticeKind.RAIN,
            placeName = placeName,
            isDay = view.upcoming.firstOrNull()?.isDay ?: (bundle.current.isDay == 1),
            noun = noun,
            startsAt = if (onsetIndex > 0) hhmm(onset!!.time) else null,
            dryAt = dryAgain?.let { hhmm(it) },
            totalMm = amount?.let { (it * 10).roundToInt() / 10.0 },
            prob = view.nextHourProb?.let { Format.jsRound(it) },
            series = filled(series),
            t0 = slots.firstOrNull()?.let { hhmm(it.time) },
            t1 = if (slots.isEmpty()) null else hhmm(slots[minOf(slots.size, 8) - 1].time),
        )
        return Notice(
            kind = NoticeKind.RAIN,
            fingerprint = "rain-${view.upcoming.firstOrNull()?.time?.take(13) ?: "now"}",
            cooldownHours = 3,
            title = title,
            body = lines.joinToString("\n"),
            card = card,
            urgent = thunder,
            expiresAt = null,
        )
    }

    // endregion
    // region Warnings

    private data class Badge(val emoji: String, val label: String)

    private fun badge(level: Int) = when (level) {
        2 -> Badge("🟡", "Gefahr mässig")
        3 -> Badge("🟠", "Gefahr erheblich")
        4 -> Badge("🔴", "Gefahr gross")
        else -> Badge("⚠️", "Warnung")
    }

    /**
     * push-api: warnings from "moderate" up (here: from the user's level), at most two per check. Unlike push-api
     * (6 h cooldown) a warning is reported only once while it lasts ("nur neue").
     */
    fun warningNotices(alerts: List<AlertItem>, minLevel: Int, zone: String, placeName: String, now: Instant): List<Notice> {
        val serious = alerts.filter { it.id.isNotEmpty() && it.severity.level >= maxOf(2, minLevel) }
            .filter { a -> a.expires?.let { PlaceTime.parseInstant(it) }?.let { it > now } ?: true }
        return serious.take(2).map { warningNotice(it, zone, placeName, now) }
    }

    fun warningNotice(alert: AlertItem, zone: String, placeName: String, now: Instant): Notice {
        val level = alert.severity.level.takeIf { it > 0 } ?: 2
        val b = badge(level)
        val lines = mutableListOf<String>()
        if (alert.headline.isNotEmpty() && alert.headline != alert.event) lines += alert.headline
        val from = clockOrDay(alert.onset, zone, now)
        val until = clockOrDay(alert.expires, zone, now)
        when {
            from != null && until != null -> lines += "🕐 $from bis $until"
            until != null -> lines += "🕐 bis $until"
            from != null -> lines += "🕐 ab $from"
        }
        lines += "${b.emoji} ${b.label}${alert.area?.takeIf { it.isNotEmpty() }?.let { " · $it" } ?: ""}"
        if (alert.source.isNotEmpty()) lines += "Quelle: ${alert.source}"
        val expires = alert.expires?.let { PlaceTime.parseInstant(it) }
        val card = NoticeCard(
            kind = NoticeKind.WARNING,
            placeName = placeName,
            level = level,
            event = alert.event.ifEmpty { null },
            headline = alert.headline.takeIf { it.isNotEmpty() && it != alert.event },
            area = alert.area?.ifEmpty { null },
            from = from,
            until = until,
        )
        return Notice(
            kind = NoticeKind.WARNING,
            fingerprint = "warn-${alert.id}",
            cooldownHours = WARNING_COOLDOWN_HOURS,
            title = "⚠️ ${alert.event.ifEmpty { "Wetterwarnung" }}${placeSuffix(placeName)}",
            body = lines.joinToString("\n"),
            card = card,
            urgent = level >= 3,
            slot = "warn-${alert.id}",
            expiresAt = expires,
        )
    }

    // endregion
    // region Daily brief

    /** Window of the daily report: from the chosen minute for three hours (push-api sends 06–09 h). */
    fun isBriefTime(localMinute: Int, briefMinute: Int): Boolean {
        val delta = Math.floorMod(localMinute - briefMinute, 24 * 60)
        return delta < 3 * 60
    }

    fun greeting(localMinute: Int): String = when {
        localMinute < 11 * 60 -> "Guten Morgen"
        localMinute < 17 * 60 -> "Guten Tag"
        else -> "Guten Abend"
    }

    fun briefNotice(bundle: WeatherBundle, view: View, placeName: String, now: Instant): Notice? {
        val body = listOfNotNull(Insights.insightLine(bundle, now), Insights.clothingLine(bundle)).joinToString(" · ")
        if (body.isEmpty()) return null
        val today = bundle.days.firstOrNull()
        val range = today?.let { "Heute ${degrees(it.tMin)} bis ${degrees(it.tMax)}" } ?: "Heute"
        val code = today?.code ?: bundle.current.weatherCode
        val sky = wmoLabel(code)
        val rain = today?.precipProb?.let { "Regenrisiko ${Format.jsRound(it).toInt()} %" }
        val lines = mutableListOf(listOfNotNull(range, sky, rain).joinToString(", ") + ".", body)
        val greeting = greeting(view.localMinute) + (if (placeName.isNotEmpty()) ", $placeName" else "")
        return Notice(
            kind = NoticeKind.BRIEF,
            fingerprint = "brief-${view.today}",
            cooldownHours = 20,
            title = "${weatherEmoji(code, true)} $greeting",
            body = lines.joinToString("\n"),
            card = dayCard(NoticeKind.BRIEF, bundle, view, placeName, code, isDay = true),
            expiresAt = now.plus(Duration.ofHours(3)),
        )
    }

    /** «Testmitteilung» (push-api `testNotice`): real current weather, same layout as the brief. */
    fun testNotice(bundle: WeatherBundle, placeName: String, now: Instant): Notice {
        val view = view(bundle, now)
        val today = bundle.days.firstOrNull()
        val current = bundle.current
        val lines = mutableListOf(
            "Jetzt ${degrees(current.temperature)}, ${wmoLabel(current.weatherCode) ?: "aktuelles Wetter"}" +
                (today?.let { " · heute ${degrees(it.tMin)} bis ${degrees(it.tMax)}." } ?: "."),
        )
        Insights.insightLine(bundle, now)?.let { lines += it }
        lines += "✅ So sehen deine Meldungen aus."
        return Notice(
            kind = NoticeKind.TEST,
            fingerprint = "test-${now.epochSecond}",
            cooldownHours = 0,
            title = "${weatherEmoji(current.weatherCode, current.isDay == 1)} Mitteilungen aktiv${placeSuffix(placeName)}",
            body = lines.joinToString("\n"),
            card = dayCard(NoticeKind.TEST, bundle, view, placeName, current.weatherCode, current.isDay == 1),
            expiresAt = now.plus(Duration.ofMinutes(10)),
        )
    }

    private fun dayCard(kind: NoticeKind, bundle: WeatherBundle, view: View, placeName: String, code: Int, isDay: Boolean): NoticeCard {
        val today = bundle.days.firstOrNull()
        val next = view.upcoming
        return NoticeCard(
            kind = kind,
            placeName = placeName,
            isDay = isDay,
            code = code,
            tMin = today?.tMin,
            tMax = today?.tMax,
            rainProb = today?.precipProb?.let { Format.jsRound(it) },
            condition = wmoLabel(code),
            sunrise = today?.sunrise?.let { hhmm(it) },
            sunset = today?.sunset?.let { hhmm(it) },
            series = next.map { it.temperature },
            t0 = next.firstOrNull()?.let { hhmm(it.time) },
            t1 = next.lastOrNull()?.let { hhmm(it.time) },
        )
    }

    // endregion
    // region Pollen (iOS PollenAlerts)

    /** One notice per species at «Stark» or higher, at most once per species and day ([day] = place date). */
    fun pollenNotices(report: PollenReport, day: String, placeName: String): List<Notice> {
        val strong = report.readings.filter { it.currentClass >= PollenClass.STRONG && it.current != null }
        val species = report.active.take(3).map { CardSpecies(it.species.name, it.current ?: 0.0, it.currentClass.ordinal) }
        return strong.map { reading ->
            Notice(
                kind = NoticeKind.POLLEN,
                fingerprint = "pollen-${reading.id}-$day",
                cooldownHours = 24,
                title = "Pollen: ${reading.species.name} ${reading.currentClass.label.lowercase()}",
                body = "${Format.jsRound(reading.current ?: 0.0).toInt()} Pollen/m³ bei der Messstation ${report.station.name}.",
                card = NoticeCard(
                    kind = NoticeKind.POLLEN,
                    placeName = placeName,
                    station = report.station.name,
                    species = listOf(CardSpecies(reading.species.name, reading.current ?: 0.0, reading.currentClass.ordinal)) +
                        species.filter { it.name != reading.species.name }.take(2),
                ),
                slot = "pollen-${reading.id}",
            )
        }
    }

    // endregion
    // region Text helpers (push-api weather.js)

    /** Provider wall clock "2026-09-24T14:45" → "14:45". */
    fun hhmm(iso: String): String = if (iso.length >= 16) iso.substring(11, 16) else ""

    /** "7°", "−3°" (push-api `degrees`). */
    fun degrees(value: Double?): String =
        if (value == null || !value.isFinite()) "–" else "${Format.jsRound(value).toInt()}°".replace("-", "−")

    private fun placeSuffix(name: String) = if (name.isNotEmpty()) " · $name" else ""

    private val WEEKDAYS = listOf("Mo.", "Di.", "Mi.", "Do.", "Fr.", "Sa.", "So.")

    /** "15:00" for today in the place zone, "Fr. 15:00" for another day (push-api `clockOrDay`). */
    fun clockOrDay(iso: String?, zone: String, now: Instant): String? {
        val date = iso?.let { PlaceTime.parseInstant(it) } ?: return null
        val p = PlaceTime.parts(date, zone)
        val n = PlaceTime.parts(now, zone)
        if (p.dateKey == n.dateKey) return p.clock
        val weekday = java.time.LocalDate.of(p.year, p.month, p.day).dayOfWeek.value - 1
        return "${WEEKDAYS[weekday]} ${p.clock}"
    }

    private val WMO_SHORT = mapOf(
        0 to "klar", 1 to "meist klar", 2 to "wolkig", 3 to "bedeckt", 45 to "Nebel", 48 to "Nebel",
        51 to "Niesel", 53 to "Niesel", 55 to "Niesel", 61 to "leichter Regen", 63 to "Regen", 65 to "starker Regen",
        71 to "Schnee", 73 to "Schnee", 75 to "Schnee", 80 to "Schauer", 81 to "Schauer", 82 to "starke Schauer",
        95 to "Gewitter", 96 to "Gewitter mit Hagel", 99 to "schweres Gewitter",
    )

    /** push-api's short sky words ("wolkig"). */
    fun wmoLabel(code: Int): String? = WMO_SHORT[code]

    fun weatherEmoji(code: Int, isDay: Boolean): String = when {
        code >= 95 -> "⛈️"
        code in 71..77 || code == 85 || code == 86 -> "🌨️"
        code >= 51 -> "🌧️"
        code == 45 || code == 48 -> "🌫️"
        code == 3 -> "☁️"
        code == 2 -> if (isDay) "⛅" else "☁️"
        code == 1 -> if (isDay) "🌤️" else "🌙"
        else -> if (isDay) "☀️" else "🌙"
    }

    /** push-api `series`: missing values repeat the previous one (or 0), so the chart has no holes. */
    fun filled(values: List<Double?>): List<Double> {
        var previous = 0.0
        return values.map { v -> if (v == null || !v.isFinite()) previous else v.also { previous = it } }
    }

    // endregion
}
