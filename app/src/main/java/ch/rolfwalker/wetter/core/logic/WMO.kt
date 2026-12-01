package ch.rolfwalker.wetter.core.logic

/** Mood of a weather situation; [raw] matches the PWA's `wx-*-<mood>` class suffixes. */
enum class WeatherMood(val raw: String) {
    CLEAR("clear"), CLOUD("cloud"), RAIN("rain"), SNOW("snow"), STORM("storm"), NIGHT("night"), FOG("fog")
}

/** Hero-only atmosphere: hail is WMO 96 / 99, `partly` a partly cloudy day (WMO 2); the rest follows [WeatherMood]. */
enum class HeroAtmosphere(val raw: String) {
    CLEAR("clear"), CLOUD("cloud"), RAIN("rain"), SNOW("snow"), STORM("storm"), NIGHT("night"), FOG("fog"),
    HAIL("hail"), PARTLY("partly");

    companion object {
        fun of(mood: WeatherMood): HeroAtmosphere = entries.first { it.raw == mood.raw }
    }
}

/**
 * Weather icon of a WMO code. [materialSymbol] is the Material Symbols name the PWA uses (`icons/weather.ts`),
 * so the UI can map it to `Icons.*` or drawables 1:1.
 */
enum class WeatherGlyph(val materialSymbol: String) {
    SUNNY("sunny"),
    NIGHTLIGHT("nightlight"),
    PARTLY_CLOUDY_DAY("partly_cloudy_day"),
    PARTLY_CLOUDY_NIGHT("partly_cloudy_night"),
    CLOUD("cloud"),
    FOGGY("foggy"),
    RAINY_LIGHT("rainy_light"),
    RAINY("rainy"),
    RAINY_HEAVY("rainy_heavy"),
    WEATHER_SNOWY("weather_snowy"),
    SNOWFLAKE("snowflake"),
    THUNDERSTORM("thunderstorm"),
    WEATHER_HAIL("weather_hail"),
}

data class WmoInfo(val label: String, val glyph: WeatherGlyph)

/** WMO weather-code lookup (`wmo.ts`). */
object WMO {
    private class Entry(val label: String, val day: WeatherGlyph, night: WeatherGlyph? = null) {
        val night: WeatherGlyph = night ?: day
    }

    private val TABLE: Map<Int, Entry> = mapOf(
        0 to Entry("Klarer Himmel", WeatherGlyph.SUNNY, WeatherGlyph.NIGHTLIGHT),
        1 to Entry("Überwiegend klar", WeatherGlyph.SUNNY, WeatherGlyph.NIGHTLIGHT),
        2 to Entry("Teilweise bewölkt", WeatherGlyph.PARTLY_CLOUDY_DAY, WeatherGlyph.PARTLY_CLOUDY_NIGHT),
        3 to Entry("Bedeckt", WeatherGlyph.CLOUD),
        45 to Entry("Nebel", WeatherGlyph.FOGGY),
        48 to Entry("Reifnebel", WeatherGlyph.FOGGY),
        51 to Entry("Leichter Nieselregen", WeatherGlyph.RAINY_LIGHT),
        53 to Entry("Nieselregen", WeatherGlyph.RAINY_LIGHT),
        55 to Entry("Starker Nieselregen", WeatherGlyph.RAINY),
        56 to Entry("Leichter Eisniesel", WeatherGlyph.RAINY_LIGHT),
        57 to Entry("Gefrierender Nieselregen", WeatherGlyph.RAINY),
        61 to Entry("Leichter Regen", WeatherGlyph.RAINY),
        63 to Entry("Regen", WeatherGlyph.RAINY),
        65 to Entry("Starker Regen", WeatherGlyph.RAINY_HEAVY),
        66 to Entry("Leichter Eisregen", WeatherGlyph.RAINY),
        67 to Entry("Eisregen", WeatherGlyph.RAINY_HEAVY),
        71 to Entry("Leichter Schneefall", WeatherGlyph.WEATHER_SNOWY),
        73 to Entry("Schneefall", WeatherGlyph.WEATHER_SNOWY),
        75 to Entry("Starker Schneefall", WeatherGlyph.SNOWFLAKE),
        77 to Entry("Schneegriesel", WeatherGlyph.WEATHER_SNOWY),
        80 to Entry("Leichte Regenschauer", WeatherGlyph.RAINY),
        81 to Entry("Regenschauer", WeatherGlyph.RAINY),
        82 to Entry("Heftige Regenschauer", WeatherGlyph.RAINY_HEAVY),
        85 to Entry("Leichte Schneeschauer", WeatherGlyph.WEATHER_SNOWY),
        86 to Entry("Schneeschauer", WeatherGlyph.SNOWFLAKE),
        95 to Entry("Gewitter", WeatherGlyph.THUNDERSTORM),
        96 to Entry("Gewitter mit Hagel", WeatherGlyph.WEATHER_HAIL),
        99 to Entry("Schweres Gewitter mit Hagel", WeatherGlyph.WEATHER_HAIL),
    )

    private fun infer(code: Int): Entry = when {
        code <= 3 -> TABLE[code] ?: TABLE.getValue(2)
        code <= 19 -> Entry("Dunst oder Nebel", WeatherGlyph.FOGGY)
        code <= 29 -> Entry("Niederschlag in der Nähe", WeatherGlyph.RAINY)
        code <= 39 -> Entry("Schneeverwehung", WeatherGlyph.WEATHER_SNOWY)
        code <= 49 -> Entry("Nebel", WeatherGlyph.FOGGY)
        code <= 59 -> Entry("Nieselregen", WeatherGlyph.RAINY_LIGHT)
        code <= 69 -> Entry("Regen", WeatherGlyph.RAINY)
        code <= 79 -> Entry("Schnee", WeatherGlyph.WEATHER_SNOWY)
        code <= 84 -> Entry("Regenschauer", WeatherGlyph.RAINY)
        code <= 94 -> Entry("Schneeschauer", WeatherGlyph.WEATHER_SNOWY)
        else -> Entry("Gewitter", WeatherGlyph.THUNDERSTORM)
    }

    /** German label and icon glyph of a WMO code (`getWmo`). */
    fun info(code: Int, isDay: Boolean = true): WmoInfo {
        val e = TABLE[code] ?: infer(code)
        return WmoInfo(e.label, if (isDay) e.day else e.night)
    }

    fun label(code: Int, isDay: Boolean = true): String = info(code, isDay).label

    fun glyph(code: Int, isDay: Boolean = true): WeatherGlyph = info(code, isDay).glyph

    /** `weatherMood` */
    fun mood(code: Int, isDay: Boolean): WeatherMood = when {
        !isDay && code <= 2 -> WeatherMood.NIGHT
        code <= 1 -> WeatherMood.CLEAR
        code <= 3 -> WeatherMood.CLOUD
        code >= 95 -> WeatherMood.STORM
        code in 71..77 || code == 85 || code == 86 -> WeatherMood.SNOW
        code in 10..19 || code in 40..49 -> WeatherMood.FOG
        code >= 51 -> WeatherMood.RAIN
        else -> WeatherMood.CLOUD
    }

    /** `heroAtmosphere` */
    fun heroAtmosphere(code: Int, isDay: Boolean): HeroAtmosphere = when {
        code == 96 || code == 99 -> HeroAtmosphere.HAIL
        isDay && code == 2 -> HeroAtmosphere.PARTLY
        else -> HeroAtmosphere.of(mood(code, isDay))
    }

    /** Sky scene of the hero / widgets (colours in `ui.theme`). */
    fun skyScene(code: Int, isDay: Boolean): SkyScene = SkyScene.of(code, isDay)
}
