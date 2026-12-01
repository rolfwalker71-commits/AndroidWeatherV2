package ch.rolfwalker.wetter.ui.components

import androidx.compose.foundation.Canvas
import androidx.compose.foundation.layout.size
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.PathOperation
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.drawscope.DrawScope
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import ch.rolfwalker.wetter.core.logic.WMO
import ch.rolfwalker.wetter.core.logic.WeatherGlyph
import ch.rolfwalker.wetter.ui.theme.IconTone
import ch.rolfwalker.wetter.ui.theme.LocalWx
import kotlin.math.cos
import kotlin.math.sin

/** Colours a weather glyph is painted with. */
private class GlyphPalette(
    val sun: Color,
    val moon: Color,
    val cloud: Color,
    val cloudBack: Color,
    val rain: Color,
    val snow: Color,
    val bolt: Color,
    val fog: Color,
)

/**
 * Weather glyph of a WMO code, drawn as layered shapes (sun, moon, clouds, drops, flakes, bolt) in the app's icon
 * tones. Material Icons lack most weather states, so the glyphs are painted rather than looked up.
 *
 * @param onSky white clouds and light drops for the coloured hero / sheet skies.
 */
@Composable
fun WeatherIcon(
    glyph: WeatherGlyph,
    modifier: Modifier = Modifier,
    size: Dp = 28.dp,
    onSky: Boolean = false,
    contentDescription: String? = null,
) {
    val dark = LocalWx.current.isDark
    val palette = if (onSky) {
        GlyphPalette(
            sun = Color(0xFFFFD54A), moon = Color(0xFFF3E9C6), cloud = Color.White.copy(alpha = 0.95f),
            cloudBack = Color.White.copy(alpha = 0.6f), rain = Color(0xFFBFE6FF), snow = Color.White,
            bolt = Color(0xFFFFD84A), fog = Color.White.copy(alpha = 0.85f),
        )
    } else {
        GlyphPalette(
            sun = IconTone.SUN.color(dark), moon = IconTone.NIGHT.color(dark), cloud = IconTone.CLOUD.color(dark),
            cloudBack = IconTone.CLOUD.color(dark).copy(alpha = 0.55f), rain = IconTone.RAIN.color(dark),
            snow = IconTone.SNOW.color(dark), bolt = Color(0xFFF4B400), fog = IconTone.FOG.color(dark),
        )
    }
    val desc = contentDescription
    Canvas(
        modifier
            .size(size)
            .then(if (desc != null) Modifier.semantics { this.contentDescription = desc } else Modifier),
    ) { drawGlyph(glyph, palette) }
}

/** Glyph of a WMO code (day / night). */
@Composable
fun WeatherIcon(code: Int, isDay: Boolean, modifier: Modifier = Modifier, size: Dp = 28.dp, onSky: Boolean = false) {
    val info = WMO.info(code, isDay)
    WeatherIcon(info.glyph, modifier, size, onSky, info.label)
}

private fun DrawScope.drawGlyph(glyph: WeatherGlyph, p: GlyphPalette) {
    val u = size.minDimension / 24f
    when (glyph) {
        WeatherGlyph.SUNNY -> sun(Offset(12f * u, 12f * u), 5f * u, 10.5f * u, p.sun)
        WeatherGlyph.NIGHTLIGHT -> moon(Offset(12f * u, 12f * u), 8f * u, p.moon)
        WeatherGlyph.PARTLY_CLOUDY_DAY -> {
            sun(Offset(8.5f * u, 8.5f * u), 3.6f * u, 7.4f * u, p.sun)
            cloud(Rect(5f * u, 9.5f * u, 22.5f * u, 20.5f * u), p.cloud)
        }
        WeatherGlyph.PARTLY_CLOUDY_NIGHT -> {
            moon(Offset(8.5f * u, 8f * u), 5.5f * u, p.moon)
            cloud(Rect(5f * u, 9.5f * u, 22.5f * u, 20.5f * u), p.cloud)
        }
        WeatherGlyph.CLOUD -> {
            cloud(Rect(8f * u, 4f * u, 22.5f * u, 13f * u), p.cloudBack)
            cloud(Rect(1.5f * u, 8f * u, 20f * u, 19.5f * u), p.cloud)
        }
        WeatherGlyph.FOGGY -> {
            cloud(Rect(4f * u, 2.5f * u, 20f * u, 12.5f * u), p.cloudBack)
            for ((i, w) in listOf(16f, 12f, 15f).withIndex()) {
                val y = (14.5f + i * 3.2f) * u
                val x0 = (if (i == 1) 6f else 3.5f) * u
                drawLine(p.fog, Offset(x0, y), Offset(x0 + w * u, y), strokeWidth = 1.9f * u, cap = StrokeCap.Round)
            }
        }
        WeatherGlyph.RAINY_LIGHT -> { cloud(cloudTop(u), p.cloud); drops(u, p.rain, 2) }
        WeatherGlyph.RAINY -> { cloud(cloudTop(u), p.cloud); drops(u, p.rain, 3) }
        WeatherGlyph.RAINY_HEAVY -> { cloud(cloudTop(u), p.cloud); drops(u, p.rain, 4, long = true) }
        WeatherGlyph.WEATHER_SNOWY -> { cloud(cloudTop(u), p.cloud); flakes(u, p.snow, small = true) }
        WeatherGlyph.SNOWFLAKE -> snowflake(Offset(12f * u, 12f * u), 9.5f * u, p.snow, u)
        WeatherGlyph.THUNDERSTORM -> { cloud(cloudTop(u), p.cloud); bolt(u, p.bolt); drops(u, p.rain, 2, skipMiddle = true) }
        WeatherGlyph.WEATHER_HAIL -> {
            cloud(cloudTop(u), p.cloud)
            for ((x, y) in listOf(7f to 18f, 12f to 20.5f, 17f to 18f, 9.5f to 22f, 14.5f to 22.5f)) {
                drawCircle(p.snow, 1.3f * u, Offset(x * u, y * u))
                drawCircle(p.rain, 1.3f * u, Offset(x * u, y * u), style = Stroke(0.6f * u))
            }
        }
    }
}

private fun cloudTop(u: Float) = Rect(2f * u, 3f * u, 22f * u, 15f * u)

private fun DrawScope.sun(c: Offset, r: Float, rays: Float, color: Color) {
    drawCircle(color, r, c)
    for (i in 0 until 8) {
        val a = i * Math.PI / 4
        val start = Offset((c.x + cos(a) * (r + rays * 0.22f)).toFloat(), (c.y + sin(a) * (r + rays * 0.22f)).toFloat())
        val end = Offset((c.x + cos(a) * rays).toFloat(), (c.y + sin(a) * rays).toFloat())
        drawLine(color, start, end, strokeWidth = r * 0.36f, cap = StrokeCap.Round)
    }
}

private fun DrawScope.moon(c: Offset, r: Float, color: Color) {
    val disc = Path().apply { addOval(Rect(c, r)) }
    val bite = Path().apply { addOval(Rect(Offset(c.x + r * 0.55f, c.y - r * 0.35f), r * 0.88f)) }
    val crescent = Path().apply { op(disc, bite, PathOperation.Difference) }
    drawPath(crescent, color)
}

/** Cloud filling [r]: three puffs on a flat rounded base. */
private fun DrawScope.cloud(r: Rect, color: Color) {
    val w = r.width
    val h = r.height
    val base = h * 0.42f
    val path = Path().apply {
        addRoundRect(
            androidx.compose.ui.geometry.RoundRect(
                Rect(r.left, r.bottom - base, r.right, r.bottom),
                androidx.compose.ui.geometry.CornerRadius(base / 2),
            ),
        )
        addOval(Rect(Offset(r.left + w * 0.27f, r.bottom - base * 0.95f), h * 0.36f))
        addOval(Rect(Offset(r.left + w * 0.56f, r.top + h * 0.45f), h * 0.45f))
        addOval(Rect(Offset(r.left + w * 0.8f, r.bottom - base * 0.85f), h * 0.3f))
    }
    drawPath(path, color)
}

private fun DrawScope.drops(u: Float, color: Color, count: Int, long: Boolean = false, skipMiddle: Boolean = false) {
    val xs = when (count) {
        2 -> listOf(8.5f, 15f)
        3 -> listOf(6.5f, 11.5f, 16.5f)
        else -> listOf(5f, 9.5f, 14f, 18.5f)
    }
    val len = if (long) 5.5f else 4f
    xs.forEachIndexed { i, x ->
        if (skipMiddle && i == 1) return@forEachIndexed
        val y = 17f + (i % 2) * 1.5f
        drawLine(color, Offset(x * u, y * u), Offset((x - 1.4f) * u, (y + len) * u), strokeWidth = 1.9f * u, cap = StrokeCap.Round)
    }
}

private fun DrawScope.flakes(u: Float, color: Color, small: Boolean) {
    for ((x, y) in listOf(7f to 18.5f, 12f to 21f, 17f to 18.5f)) {
        snowflake(Offset(x * u, y * u), (if (small) 2.2f else 3f) * u, color, u)
    }
}

private fun DrawScope.snowflake(c: Offset, r: Float, color: Color, u: Float) {
    val stroke = (r / 6f).coerceAtLeast(0.9f * u)
    for (i in 0 until 3) {
        val a = i * Math.PI / 3 + Math.PI / 2
        val dx = (cos(a) * r).toFloat()
        val dy = (sin(a) * r).toFloat()
        drawLine(color, Offset(c.x - dx, c.y - dy), Offset(c.x + dx, c.y + dy), strokeWidth = stroke, cap = StrokeCap.Round)
    }
    if (r > 4 * u) drawCircle(color, r * 0.16f, c)
}

private fun DrawScope.bolt(u: Float, color: Color) {
    val path = Path().apply {
        moveTo(13f * u, 13f * u)
        lineTo(9.5f * u, 18.5f * u)
        lineTo(12f * u, 18.5f * u)
        lineTo(10.5f * u, 23f * u)
        lineTo(15.5f * u, 16.5f * u)
        lineTo(12.8f * u, 16.5f * u)
        lineTo(14.5f * u, 13f * u)
        close()
    }
    drawPath(path, color)
}
