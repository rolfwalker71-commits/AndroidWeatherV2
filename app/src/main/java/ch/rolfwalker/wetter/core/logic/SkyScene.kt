package ch.rolfwalker.wetter.core.logic

/** Weather "mood" of the sky (`heroAtmosphere` in the PWA, `SkyScene` on iOS). Colours live in `ui.theme.Sky`. */
enum class SkyScene {
    CLEAR, PARTLY, NIGHT, CLOUD, RAIN, STORM, HAIL, SNOW, FOG;

    /** Sunshine is light: dark type on yellow, white type on every other sky. */
    val isLight: Boolean get() = this == CLEAR

    companion object {
        fun of(code: Int, isDay: Boolean): SkyScene = when {
            code == 96 || code == 99 -> HAIL
            isDay && code == 2 -> PARTLY
            !isDay && code <= 2 -> NIGHT
            code <= 1 -> CLEAR
            code <= 3 -> CLOUD
            code >= 95 -> STORM
            code in 71..77 || code == 85 || code == 86 -> SNOW
            code in 10..19 || code in 40..49 -> FOG
            code >= 51 -> RAIN
            else -> CLOUD
        }
    }
}
