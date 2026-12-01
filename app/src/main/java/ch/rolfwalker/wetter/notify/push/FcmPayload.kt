package ch.rolfwalker.wetter.notify.push

import ch.rolfwalker.wetter.core.logic.Nav
import ch.rolfwalker.wetter.core.model.CoreJson
import ch.rolfwalker.wetter.notify.CardSpecies
import ch.rolfwalker.wetter.notify.Notice
import ch.rolfwalker.wetter.notify.NoticeCard
import ch.rolfwalker.wetter.notify.NoticeKind
import ch.rolfwalker.wetter.notify.QuietHours
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.booleanOrNull
import kotlinx.serialization.json.doubleOrNull
import kotlinx.serialization.json.longOrNull
import java.time.Instant
import java.time.ZoneId

/** A server notice (push-api `noticePayload`) translated into the local [Notice] the [ch.rolfwalker.wetter.notify.Notifier] posts. */
data class ServerNotice(
    val notice: Notice,
    val category: String,
    /** push-api `urgency`: "high" (rain soon, warnings), "normal", "low". */
    val urgency: String,
    /** iOS interruption level of the payload: "time-sensitive", "active", "passive". */
    val interruption: String?,
    val sentAt: Instant?,
)

/**
 * Parses the FCM data field `payload` (JSON string of push-api `send.js` `noticePayload`) and maps `ios.wx` — the
 * graphic data of iOS `RichNotice` — to a [NoticeCard], so a server notice looks like a local one. Pure: JVM tests.
 */
object FcmPayload {
    fun kindOf(category: String?): NoticeKind = when (category) {
        "rainSoon" -> NoticeKind.RAIN
        "warnings" -> NoticeKind.WARNING
        "dailyBrief" -> NoticeKind.BRIEF
        "pollen" -> NoticeKind.POLLEN
        "test" -> NoticeKind.TEST
        else -> NoticeKind.OTHER
    }

    /** App section of a payload url ("/#radar" → "radar"); the kind's default when there is none. */
    fun sectionOf(url: String?, kind: NoticeKind): String =
        url?.takeIf { it.isNotBlank() }?.let { Nav.parseRoute(it).section.hash } ?: kind.section

    /**
     * Delivered during quiet hours — the same rule as the local engine: thunderstorms and warnings from «erheblich»
     * (iOS interruption level "time-sensitive").
     */
    fun isUrgent(kind: NoticeKind, interruption: String?, level: Int?, noun: String?): Boolean = when (kind) {
        NoticeKind.WARNING -> interruption == "time-sensitive" || (level ?: 0) >= 3
        NoticeKind.RAIN -> noun == "Gewitter"
        NoticeKind.TEST -> true
        else -> interruption == "time-sensitive"
    }

    /** null when [raw] is not a push-api notice (missing title, malformed JSON). */
    fun parse(raw: String?, now: Instant = Instant.now()): ServerNotice? {
        if (raw.isNullOrBlank()) return null
        val root = runCatching { CoreJson.parseToJsonElement(raw) as? JsonObject }.getOrNull() ?: return null
        val title = root.str("title") ?: return null
        val body = root.str("body") ?: ""
        val category = root.str("category") ?: root.str("tag") ?: "other"
        val kind = kindOf(category)
        val ios = root["ios"] as? JsonObject
        val wx = ios?.get("wx") as? JsonObject ?: JsonObject(emptyMap())
        val place = ios?.get("place") as? JsonObject
        val interruption = ios?.str("interruption")
        val sentAt = root.num("timestamp")?.toLong()?.let { Instant.ofEpochMilli(it) }
        val ttl = root.num("ttl")?.toLong()
        val card = card(kind, wx, place?.str("name") ?: "")
        val urgent = isUrgent(kind, interruption, card.level, card.noun)
        val expiresAt = ttl?.takeIf { it > 0 }?.let { (sentAt ?: now).plusSeconds(it) }
        val slot = when (kind) {
            // Two warnings of one cycle must not replace each other.
            NoticeKind.WARNING -> "warn-" + (listOfNotNull(card.event, card.from, card.area).joinToString("|").ifEmpty { title }).hashCode()
            NoticeKind.OTHER -> category
            else -> kind.category
        }
        val notice = Notice(
            kind = kind,
            fingerprint = "fcm-$category-${sentAt?.toEpochMilli() ?: now.toEpochMilli()}",
            cooldownHours = 0,
            title = title,
            body = body,
            card = card,
            urgent = urgent,
            slot = slot,
            expiresAt = expiresAt,
            section = sectionOf(root.str("url"), kind),
        )
        return ServerNotice(notice, category, root.str("urgency") ?: "normal", interruption, sentAt)
    }

    /** `ios.wx` → [NoticeCard]; every field optional like in `RichNotice`. */
    fun card(kind: NoticeKind, wx: JsonObject, placeName: String): NoticeCard = NoticeCard(
        kind = kind,
        placeName = placeName,
        isDay = wx.bool("isDay") ?: true,
        code = wx.num("code")?.toInt(),
        series = (wx["series"] as? JsonArray)?.mapNotNull { (it as? JsonPrimitive)?.doubleOrNull } ?: emptyList(),
        t0 = wx.str("t0"),
        t1 = wx.str("t1"),
        noun = wx.str("noun"),
        startsAt = wx.str("startsAt"),
        dryAt = wx.str("dryAt"),
        totalMm = wx.num("totalMm"),
        prob = wx.num("prob"),
        level = wx.num("level")?.toInt(),
        event = wx.str("event"),
        headline = wx.str("headline"),
        area = wx.str("area"),
        from = wx.str("from"),
        until = wx.str("until"),
        station = wx.str("station"),
        species = (wx["species"] as? JsonArray)?.mapNotNull { e ->
            val o = e as? JsonObject ?: return@mapNotNull null
            val name = o.str("name") ?: return@mapNotNull null
            CardSpecies(name, o.num("value") ?: 0.0, o.num("level")?.toInt() ?: 0)
        } ?: emptyList(),
        tMin = wx.num("tMin"),
        tMax = wx.num("tMax"),
        rainProb = wx.num("rainProb"),
        condition = wx.str("condition"),
        sunrise = wx.str("sunrise"),
        sunset = wx.str("sunset"),
    )

    private fun JsonObject.prim(key: String): JsonPrimitive? = this[key] as? JsonPrimitive
    private fun JsonObject.str(key: String): String? = prim(key)?.takeIf { it.isString }?.content?.takeIf { it.isNotEmpty() }
    private fun JsonObject.num(key: String): Double? = prim(key)?.let { it.doubleOrNull ?: it.longOrNull?.toDouble() }?.takeIf { it.isFinite() }
    private fun JsonObject.bool(key: String): Boolean? = prim(key)?.booleanOrNull
}

/** What the device lets through of a server notice (the server knows neither quiet hours nor the warning level). */
object ServerNoticeFilter {
    enum class Verdict(val reason: String) {
        SHOW("angezeigt"),
        EXPIRED("abgelaufen"),
        QUIET("Ruhezeit"),
        BELOW_LEVEL("unter der gewählten Warnstufe"),
        TOPIC_OFF("Thema ausgeschaltet"),
    }

    /** The topics switched on on this device (the server may still have older preferences). */
    data class Topics(val rainSoon: Boolean, val warnings: Boolean, val dailyBrief: Boolean, val pollen: Boolean)

    fun verdict(
        push: ServerNotice,
        topics: Topics,
        warningMinLevel: Int,
        quiet: QuietHours,
        now: Instant,
        zone: ZoneId = ZoneId.systemDefault(),
    ): Verdict {
        val n = push.notice
        if (n.expiresAt != null && !n.expiresAt.isAfter(now)) return Verdict.EXPIRED
        val on = when (n.kind) {
            NoticeKind.RAIN -> topics.rainSoon
            NoticeKind.WARNING -> topics.warnings
            NoticeKind.BRIEF -> topics.dailyBrief
            NoticeKind.POLLEN -> topics.pollen
            NoticeKind.TEST, NoticeKind.OTHER -> true
        }
        if (!on) return Verdict.TOPIC_OFF
        if (n.kind == NoticeKind.WARNING && (n.card.level ?: 2) < warningMinLevel) return Verdict.BELOW_LEVEL
        if (!n.urgent && quiet.isQuiet(now, zone)) return Verdict.QUIET
        return Verdict.SHOW
    }
}
