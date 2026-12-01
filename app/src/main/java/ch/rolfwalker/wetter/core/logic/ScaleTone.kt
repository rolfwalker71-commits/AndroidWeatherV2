package ch.rolfwalker.wetter.core.logic

/** Tone of a scale level (AQI, UV, pollen, alert severity); [raw] matches the PWA's `wx-scale-*` suffixes. */
enum class ScaleTone(val raw: String) {
    NEUTRAL("neutral"), GOOD("good"), FAIR("fair"), WARN("warn"), BAD("bad"), EXTREME("extreme")
}

/**
 * Accent colour families of the PWA's `wx-icon-*` / `wx-chip-*` classes (nav tiles, cards).
 * [raw] is the CSS suffix, so the design layer can map them 1:1 to colour tokens.
 */
enum class AccentTone(val raw: String) {
    CLEAR("clear"), CLOUD("cloud"), RAIN("rain"), SNOW("snow"), STORM("storm"), NIGHT("night"), FOG("fog"),
    WEEK("week"), FLOWER("flower"), STAR("star"), WIND("wind"), THERMO("thermo"), SUN("sun"), DROP("drop"),
}
