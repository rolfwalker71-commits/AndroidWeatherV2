package ch.rolfwalker.wetter.core.logic

import java.net.URI
import java.net.URLDecoder

/** Icon names of the PWA's icon set (`icons/chrome.ts`). The design layer maps them to Material icons. */
enum class AppIconName {
    JETZT, VERLAUF, RADAR, WOCHE, LUFT, MEHR, MENU, LOCATE, REFRESH, SEARCH, PIN, BELL, CLOSE,
    CHEVRON_LEFT, CHEVRON_RIGHT, STAR, PLAY, PAUSE,
    THEME_LIGHT, THEME_DARK, THEME_SYSTEM,
    WIND, BERGE, SEEN, DRAUSSEN, PENDELN, TERMINE, DARSTELLUNG, SETTINGS, WARNING,
    DROP, SUN, SUNRISE, SUNSET, THERMO, EYE, GAUGE, FLOWER, SNOW, MOON, NOWCAST, VERGLEICH, HOME,
}

/** Top-level pages (`SectionId`). [hash] is the route hash without `#`. */
enum class SectionID(val hash: String) {
    JETZT("jetzt"), VERLAUF("verlauf"), RADAR("radar"), WOCHE("woche"), LUFT("luft"), MEHR("mehr"),
    FAVORITEN("favoriten"), EINSTELLUNGEN("einstellungen"), VERGLEICH("vergleich"), WIDGET("widget");

    companion object {
        fun from(hash: String): SectionID? = entries.firstOrNull { it.hash == hash }
    }
}

/** Topic sheets (`TopicId`). [hash] is the route hash without `#`. */
enum class TopicID(val hash: String, val title: String) {
    WIND("wind", "Wind"),
    BERGE("berge", "Berge"),
    SEEN("seen", "Seen"),
    DRAUSSEN("draussen", "Draussen"),
    LUFT("luft", "Luft"),
    PENDELN("pendeln", "Pendeln"),
    TERMINE("termine", "Termine"),
    MELDUNGEN("meldungen", "Meldungen"),
    DARSTELLUNG("darstellung", "Darstellung");

    /** Page a topic lives on / deep-links to (`topicSection`). */
    val section: SectionID
        get() = when (this) {
            WIND -> SectionID.JETZT
            BERGE, SEEN -> SectionID.WOCHE
            DRAUSSEN, PENDELN, TERMINE -> SectionID.MEHR
            LUFT -> SectionID.LUFT
            MELDUNGEN, DARSTELLUNG -> SectionID.EINSTELLUNGEN
        }

    /** Topics that are really the Einstellungen page (no sheet). */
    val opensEinstellungen: Boolean get() = this == MELDUNGEN || this == DARSTELLUNG

    companion object {
        fun from(hash: String): TopicID? = entries.firstOrNull { it.hash == hash }
    }
}

/** Entries of the Mehr list (`MehrId`): all topics plus the pages that live in Mehr. */
enum class MehrID(val hash: String) {
    WIND("wind"), BERGE("berge"), SEEN("seen"), DRAUSSEN("draussen"), LUFT("luft"), PENDELN("pendeln"),
    TERMINE("termine"), MELDUNGEN("meldungen"), DARSTELLUNG("darstellung"),
    RADAR("radar"), FAVORITEN("favoriten"), EINSTELLUNGEN("einstellungen"), VERGLEICH("vergleich");

    /** The page this entry opens, or null when it is a topic sheet (`isMehrSection`). */
    val section: SectionID?
        get() = when (this) {
            RADAR -> SectionID.RADAR
            FAVORITEN -> SectionID.FAVORITEN
            EINSTELLUNGEN -> SectionID.EINSTELLUNGEN
            VERGLEICH -> SectionID.VERGLEICH
            else -> null
        }

    /** The topic sheet this entry opens, or null when it is a page. */
    val topic: TopicID? get() = TopicID.from(hash)
    val isSection: Boolean get() = section != null

    companion object {
        fun of(topic: TopicID): MehrID = entries.first { it.hash == topic.hash }
    }
}

data class NavItem(
    val id: SectionID,
    val label: String,
    val railLabel: String,
    val icon: AppIconName,
    /** `iconClass` of the PWA (`wx-icon-*`). */
    val iconTone: AccentTone,
    /** `pill` of the PWA (`wx-chip-*`): background of the selected tab. */
    val pillTone: AccentTone,
)

data class TopicItem(val id: TopicID, val label: String, val icon: AppIconName, val iconTone: AccentTone)

data class MehrItem(val id: MehrID, val label: String, val icon: AppIconName, val iconTone: AccentTone)

data class MehrGroup(val title: String, val items: List<MehrItem>)

/** Route parsed from a hash / deep link. */
data class Route(val section: SectionID, val topic: TopicID? = null)

/** Navigation metadata and route parsing (`nav.ts`). */
object Nav {
    enum class Surface { DOCK, RAIL }

    private val JETZT = NavItem(SectionID.JETZT, "Jetzt", "Jetzt", AppIconName.JETZT, AccentTone.CLEAR, AccentTone.CLEAR)
    private val VERLAUF = NavItem(SectionID.VERLAUF, "Prognose", "Prognose", AppIconName.VERLAUF, AccentTone.RAIN, AccentTone.RAIN)
    private val WOCHE = NavItem(SectionID.WOCHE, "Woche", "Woche", AppIconName.WOCHE, AccentTone.WEEK, AccentTone.STORM)
    private val LUFT = NavItem(SectionID.LUFT, "Luft", "Luft", AppIconName.LUFT, AccentTone.FLOWER, AccentTone.CLOUD)
    private val FAVORITEN = NavItem(SectionID.FAVORITEN, "Favoriten", "Favoriten", AppIconName.STAR, AccentTone.STAR, AccentTone.CLEAR)
    private val MEHR = NavItem(SectionID.MEHR, "Mehr", "Mehr", AppIconName.MEHR, AccentTone.CLOUD, AccentTone.CLOUD)

    /** Bottom tab bar (`NAV_ITEMS`): Radar, Favoriten and Einstellungen live in Mehr. */
    val navItems: List<NavItem> = listOf(JETZT, VERLAUF, WOCHE, LUFT, MEHR)

    /** Sidebar / rail (`RAIL_ITEMS`): Favoriten is a first-class entry. */
    val railItems: List<NavItem> = listOf(JETZT, VERLAUF, WOCHE, LUFT, FAVORITEN, MEHR)

    /** Topic chips under the hero (`TOPIC_CHIPS`). */
    val topicChips: List<TopicItem> = listOf(
        TopicItem(TopicID.WIND, "Wind", AppIconName.WIND, AccentTone.WIND),
        TopicItem(TopicID.BERGE, "Berge", AppIconName.BERGE, AccentTone.SNOW),
        TopicItem(TopicID.SEEN, "Seen", AppIconName.SEEN, AccentTone.RAIN),
        TopicItem(TopicID.DRAUSSEN, "Draussen", AppIconName.DRAUSSEN, AccentTone.THERMO),
        TopicItem(TopicID.PENDELN, "Pendeln", AppIconName.PENDELN, AccentTone.WEEK),
    )

    /** Mehr list (`MEHR_GROUPS`). */
    val mehrGroups: List<MehrGroup> = listOf(
        MehrGroup("Orte", listOf(
            MehrItem(MehrID.FAVORITEN, "Favoriten", AppIconName.STAR, AccentTone.STAR),
            MehrItem(MehrID.VERGLEICH, "Vergleich", AppIconName.VERGLEICH, AccentTone.WEEK),
        )),
        MehrGroup("Wetter", listOf(
            MehrItem(MehrID.RADAR, "Wetterradar", AppIconName.RADAR, AccentTone.RAIN),
            MehrItem(MehrID.DRAUSSEN, "Draussen", AppIconName.DRAUSSEN, AccentTone.THERMO),
            MehrItem(MehrID.WIND, "Wind", AppIconName.WIND, AccentTone.WIND),
            MehrItem(MehrID.BERGE, "Berge", AppIconName.BERGE, AccentTone.SNOW),
            MehrItem(MehrID.SEEN, "Seen", AppIconName.SEEN, AccentTone.RAIN),
        )),
        MehrGroup("Unterwegs", listOf(
            MehrItem(MehrID.PENDELN, "Pendeln", AppIconName.PENDELN, AccentTone.WEEK),
            MehrItem(MehrID.TERMINE, "Termine", AppIconName.TERMINE, AccentTone.WEEK),
        )),
        MehrGroup("App", listOf(MehrItem(MehrID.EINSTELLUNGEN, "Einstellungen", AppIconName.SETTINGS, AccentTone.WEEK))),
    )

    private val SECTION_ALIASES: Map<String, SectionID> = mapOf(
        "" to SectionID.JETZT, "jetzt" to SectionID.JETZT, "aktuell" to SectionID.JETZT, "heute" to SectionID.JETZT,
        "verlauf" to SectionID.VERLAUF, "prognose" to SectionID.VERLAUF, "langzeit" to SectionID.VERLAUF,
        "stunden" to SectionID.VERLAUF, "24h" to SectionID.VERLAUF,
        "radar" to SectionID.RADAR, "wetterradar" to SectionID.RADAR,
        "woche" to SectionID.WOCHE, "luft" to SectionID.LUFT, "mehr" to SectionID.MEHR,
        "favoriten" to SectionID.FAVORITEN, "einstellungen" to SectionID.EINSTELLUNGEN, "settings" to SectionID.EINSTELLUNGEN,
        "vergleich" to SectionID.VERGLEICH, "vergleichen" to SectionID.VERGLEICH, "widget" to SectionID.WIDGET,
    )

    private val TOPIC_ALIASES: Map<String, TopicID> = mapOf(
        "wind" to TopicID.WIND, "berge" to TopicID.BERGE, "seen" to TopicID.SEEN,
        "draussen" to TopicID.DRAUSSEN, "drau\u00DFen" to TopicID.DRAUSSEN, "luft" to TopicID.LUFT,
        "pendeln" to TopicID.PENDELN, "termine" to TopicID.TERMINE, "meldungen" to TopicID.MELDUNGEN,
        "darstellung" to TopicID.DARSTELLUNG,
    )

    /** Whether [item] is highlighted while [section] is shown (`navItemCurrent`). */
    fun isCurrent(item: SectionID, section: SectionID, surface: Surface): Boolean {
        if (item == section) return true
        if (item != SectionID.MEHR) return false
        if (section == SectionID.EINSTELLUNGEN || section == SectionID.VERGLEICH || section == SectionID.RADAR) return true
        return section == SectionID.FAVORITEN && surface == Surface.DOCK
    }

    /**
     * Parse "#jetzt", "jetzt", "#Draussen" … Topic hashes map to the topic's page and never open the sheet
     * from a hash, so `topic` is always null (`parseRouteHash`).
     */
    fun parseRouteHash(hash: String): Route {
        val raw = hash.removePrefix("#")
        val decoded = runCatching { URLDecoder.decode(raw.replace("+", "%2B"), "UTF-8") }.getOrDefault(raw)
        val key = decoded.trim().lowercase()
        TOPIC_ALIASES[key]?.let { return Route(it.section) }
        SECTION_ALIASES[key]?.let { return Route(it) }
        return Route(SectionID.JETZT)
    }

    /**
     * Route of a notification / widget deep link ("/#jetzt", "https://host/#luft", "wetter://luft",
     * "wetter://open#luft"). Anything after the last `#` wins; otherwise the host (custom schemes) or the
     * last path component is used.
     */
    fun parseRoute(url: String): Route {
        val hashIndex = url.lastIndexOf('#')
        if (hashIndex >= 0) return parseRouteHash(url.substring(hashIndex + 1))
        val uri = runCatching { URI(url) }.getOrNull() ?: return parseRouteHash("")
        val scheme = uri.scheme?.lowercase()
        val host = uri.host
        if (scheme != null && scheme != "http" && scheme != "https" && !host.isNullOrEmpty()) return parseRouteHash(host)
        val last = (uri.path ?: "").split('/').lastOrNull { it.isNotEmpty() } ?: ""
        return parseRouteHash(last)
    }
}
