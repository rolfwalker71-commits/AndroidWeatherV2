package ch.rolfwalker.wetter.notify

import java.time.Instant

/** Channel ids (Android only; iOS has none). Names are set in [NotifyChannels]. */
object ChannelIds {
    const val RAIN = "rainSoon"
    const val WARNINGS = "warnings"
    const val BRIEF = "dailyBrief"
    const val POLLEN = "pollen"
    const val LIVE = "live"
}

/** The kinds of local notifications: push-api category, channel and the app section a tap opens. */
enum class NoticeKind(val category: String, val channel: String, val section: String) {
    RAIN("rainSoon", ChannelIds.RAIN, "radar"),
    WARNING("warnings", ChannelIds.WARNINGS, "jetzt"),
    BRIEF("dailyBrief", ChannelIds.BRIEF, "jetzt"),
    POLLEN("pollen", ChannelIds.POLLEN, "luft"),
    TEST("test", ChannelIds.BRIEF, "jetzt"),
    /** Server categories without a local rule (frost, uv, air, forecastChange): text only, no picture. */
    OTHER("other", ChannelIds.BRIEF, "jetzt"),
}

/** One pollen species on the card (MeteoSwiss class 1 schwach … 4 sehr stark). */
data class CardSpecies(val name: String, val value: Double, val level: Int)

/**
 * Data for the notification picture — the `wx` object of push-api / iOS `RichNotice`. Every field is optional; the
 * renderer draws what it has.
 */
data class NoticeCard(
    val kind: NoticeKind,
    val placeName: String = "",
    val isDay: Boolean = true,
    val code: Int? = null,
    val series: List<Double> = emptyList(),
    val t0: String? = null,
    val t1: String? = null,
    // rain
    val noun: String? = null,
    val startsAt: String? = null,
    val dryAt: String? = null,
    val totalMm: Double? = null,
    val prob: Double? = null,
    // warning
    val level: Int? = null,
    val event: String? = null,
    val headline: String? = null,
    val area: String? = null,
    val from: String? = null,
    val until: String? = null,
    // pollen
    val station: String? = null,
    val species: List<CardSpecies> = emptyList(),
    // brief / test
    val tMin: Double? = null,
    val tMax: Double? = null,
    val rainProb: Double? = null,
    val condition: String? = null,
    val sunrise: String? = null,
    val sunset: String? = null,
)

/**
 * A notification the background check wants to post (push-api `notice`): [fingerprint] + [cooldownHours] are the
 * dedupe key like `wasRecentlySent`; [urgent] notices are delivered during quiet hours (iOS "time-sensitive").
 */
data class Notice(
    val kind: NoticeKind,
    val fingerprint: String,
    val cooldownHours: Int,
    val title: String,
    val body: String,
    val card: NoticeCard,
    val urgent: Boolean = false,
    /** Stable notification id within the kind's tag: a newer notice of the same slot replaces the old one. */
    val slot: String = kind.category,
    /** Auto-dismiss after this instant (push-api `ttl`). */
    val expiresAt: Instant? = null,
    /** App section a tap opens; null = the kind's default (server push: from the payload `url`). */
    val section: String? = null,
)
