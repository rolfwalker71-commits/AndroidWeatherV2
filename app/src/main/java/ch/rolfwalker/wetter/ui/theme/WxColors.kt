package ch.rolfwalker.wetter.ui.theme

import androidx.compose.runtime.Composable
import androidx.compose.runtime.ReadOnlyComposable
import androidx.compose.ui.graphics.Color

/** Glyph tints of the iOS app (`WXIconTone`, PWA `wx-icon-*`), light / dark. */
enum class IconTone(private val light: Long, private val dark: Long) {
    CLEAR(0xFFE6A100, 0xFFFFCC33), SUN(0xFFE6A100, 0xFFFFCC33), NIGHT(0xFF7C5CDB, 0xFFC5B3FF),
    RAIN(0xFF1A73E8, 0xFF7AB8FF), DROP(0xFF1A73E8, 0xFF7AB8FF), SNOW(0xFF4C8DFF, 0xFF9FD0FF),
    STORM(0xFF9B3DE8, 0xFFD7A6FF), CLOUD(0xFF5F7D95, 0xFFB0BEC5), FOG(0xFF7A8894, 0xFFCFD8DC),
    WIND(0xFF00897B, 0xFF4DB6AC), FLOWER(0xFFEC407A, 0xFFF48FB1), THERMO(0xFFE65100, 0xFFFFAB40),
    STAR(0xFFF4B400, 0xFFF4B400), CLOCK(0xFF1A73E8, 0xFF1A73E8), WEEK(0xFF006874, 0xFF4DD8E8);

    fun color(dark: Boolean): Color = Color(if (dark) this.dark else light)

    val current: Color @Composable @ReadOnlyComposable get() = color(LocalWx.current.isDark)
}

/** Level colours (good → extreme) for AQI, UV, pollen, warnings — `SkyTone`/`ScaleTone` of iOS. */
object LevelColors {
    val good = Color(0xFF34C759)
    val fair = Color(0xFFFFD60A)
    val warn = Color(0xFFFF9F0A)
    val bad = Color(0xFFFF453A)
    val extreme = Color(0xFFBF5AF2)

    /** 0 good … 4 extreme. */
    fun level(index: Int): Color = when {
        index <= 0 -> good
        index == 1 -> fair
        index == 2 -> warn
        index == 3 -> bad
        else -> extreme
    }

    /** Meteoalarm level 1–2 yellow, 3 orange, 4 red. */
    fun warning(level: Int): Color = when {
        level >= 4 -> bad
        level == 3 -> warn
        else -> fair
    }

    /** Temperature scale of the range bars (°C): icy blue → green → yellow → orange → red (iOS `SkyTone.temperature`). */
    fun temperature(celsius: Double): Color {
        val stops = listOf(
            -10.0 to 0x7FA8FF, 0.0 to 0x5AC8FA, 8.0 to 0x6FD3A0, 15.0 to 0xFFD60A, 22.0 to 0xFF9F0A, 30.0 to 0xFF453A,
        )
        if (celsius <= stops.first().first) return rgb(stops.first().second)
        for (i in 1 until stops.size) {
            if (celsius <= stops[i].first) {
                val (t0, c0) = stops[i - 1]
                val (t1, c1) = stops[i]
                val f = (celsius - t0) / (t1 - t0)
                fun ch(shift: Int): Float {
                    val a = (c0 shr shift) and 0xFF
                    val b = (c1 shr shift) and 0xFF
                    return ((a + (b - a) * f) / 255).toFloat()
                }
                return Color(ch(16), ch(8), ch(0))
            }
        }
        return rgb(stops.last().second)
    }

    private fun rgb(hex: Int) = Color(0xFF000000 or hex.toLong())
}
