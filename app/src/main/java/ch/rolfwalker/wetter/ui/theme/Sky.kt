package ch.rolfwalker.wetter.ui.theme

import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.drawscope.DrawScope
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.drawscope.withTransform
import ch.rolfwalker.wetter.core.logic.SkyScene
import kotlin.math.cos
import kotlin.math.max
import kotlin.math.min
import kotlin.math.sin

// Sky colours of the iOS app (`SkyScene` stops, ink, accent, rain tint) and the atmosphere drawn behind the
// hero card, widgets and notification pictures.

/** Three gradient stops top → bottom (`.hero-wash[data-scene]`). */
val SkyScene.stops: List<Color>
    get() = when (this) {
        SkyScene.CLEAR -> listOf(0xFFFFD84A, 0xFFFFBA2E, 0xFFFF9D24)
        SkyScene.PARTLY -> listOf(0xFF2F7FD6, 0xFF5EA3E8, 0xFF86BCEF)
        SkyScene.NIGHT -> listOf(0xFF070E26, 0xFF15224A, 0xFF25366A)
        SkyScene.CLOUD -> listOf(0xFF5D7289, 0xFF7F93A8, 0xFF95A7B9)
        SkyScene.RAIN -> listOf(0xFF34424F, 0xFF4D5E6F, 0xFF65788B)
        SkyScene.STORM, SkyScene.HAIL -> listOf(0xFF16181F, 0xFF2A2F3D, 0xFF434A5C)
        SkyScene.SNOW -> listOf(0xFF5A7A9C, 0xFF7894B1, 0xFF92AAC2)
        SkyScene.FOG -> listOf(0xFF5B656F, 0xFF75808A, 0xFF88929B)
    }.map { Color(it) }

/** Text colour on this sky: dark brown on sunshine, white elsewhere. */
val SkyScene.ink: Color get() = if (isLight) Color(0xFF3A2300) else Color.White

/** Key numbers and chart highlights on this sky. */
val SkyScene.accent: Color
    get() = Color(
        when (this) {
            SkyScene.CLEAR -> 0xFF0A5EA8
            SkyScene.PARTLY -> 0xFFFFE27A
            SkyScene.NIGHT -> 0xFFB9C4FF
            SkyScene.CLOUD, SkyScene.FOG -> 0xFFCFE6FF
            SkyScene.RAIN, SkyScene.HAIL -> 0xFF9AD8FF
            SkyScene.STORM -> 0xFFFFD84A
            SkyScene.SNOW -> 0xFFE6F4FF
        },
    )

/** Rain chances and nowcast bars. */
val SkyScene.rainTint: Color get() = if (isLight) Color(0xFF0A5EA8) else Color(0xFF9AD8FF)

/** Translucent fill for tiles and chips on the sky. */
val SkyScene.tileFill: Color get() = Color.White.copy(alpha = if (isLight) 0.34f else 0.16f)

/** Gradient of the sky; dark mode dims it like `.hero-wash` (sunshine stays sunnier). */
fun SkyScene.brush(dark: Boolean): Brush {
    val factor = if (dark) (if (this == SkyScene.CLEAR) 0.9f else 0.72f) else 1f
    val colors = stops.map { Color(it.red * factor, it.green * factor, it.blue * factor, it.alpha) }
    return if (this == SkyScene.CLEAR) {
        Brush.linearGradient(colors, start = Offset(0.3f * 1000f, 0f), end = Offset(0.7f * 1000f, 1000f))
    } else {
        Brush.verticalGradient(colors)
    }
}

/** Panel tint of a page under this sky (`SkyTint`): a softened middle stop. */
val SkyScene.panelTint: Color get() = stops[1]

/**
 * The sky with its atmosphere: sun glow and rays, moon glow and stars, clouds, rain streaks, snow, lightning,
 * fog banks. Deterministic per size, so recompositions draw the same picture.
 */
@Composable
fun SkyBackdrop(scene: SkyScene, dark: Boolean, modifier: Modifier = Modifier, intensity: Float = 1f) {
    Box(modifier.background(scene.brush(dark))) {
        Canvas(Modifier.fillMaxSize()) { drawAtmosphere(scene, intensity) }
    }
}

private class Rnd(seed: Long) {
    private var state = seed * 6364136223846793005L + 1442695040888963407L
    fun next(): Float {
        state = state * 6364136223846793005L + 1442695040888963407L
        return ((state ushr 33) and 0xFFFFFF).toFloat() / 0xFFFFFF.toFloat()
    }
    fun next(a: Float, b: Float) = a + next() * (b - a)
}

fun DrawScope.drawAtmosphere(scene: SkyScene, intensity: Float) {
    val w = size.width
    val h = size.height
    val reach = max(w, h)
    val rnd = Rnd((w * 7 + h * 13).toLong() + 11)
    when (scene) {
        SkyScene.CLEAR -> sun(reach, strong = true)
        SkyScene.PARTLY -> { sun(reach, strong = false); clouds(2, 0.07f, rnd) }
        SkyScene.NIGHT -> { moonGlow(reach); stars((34 * intensity).toInt() + 6, rnd) }
        SkyScene.CLOUD -> clouds(3, 0.07f, rnd)
        SkyScene.RAIN -> { clouds(2, 0.04f, rnd); streaks((34 * intensity).toInt() + 6, 0.2f, rnd) }
        SkyScene.STORM -> { clouds(2, 0.03f, rnd); streaks((30 * intensity).toInt() + 6, 0.16f, rnd); lightning() }
        SkyScene.HAIL -> { clouds(2, 0.03f, rnd); flakes((26 * intensity).toInt() + 6, 1.3f, 2.8f, 0.5f, rnd); streaks((12 * intensity).toInt() + 3, 0.14f, rnd) }
        SkyScene.SNOW -> flakes((40 * intensity).toInt() + 8, 0.9f, 2.8f, 0.75f, rnd)
        SkyScene.FOG -> fogBanks(rnd)
    }
}

private fun DrawScope.sun(reach: Float, strong: Boolean) {
    val center = Offset(size.width * 0.84f, size.height * 0.14f)
    if (strong) {
        for (i in 0 until 14) {
            val angle = i / 14.0 * 2 * Math.PI
            val path = Path().apply {
                moveTo(center.x, center.y)
                for (o in listOf(-0.045, 0.045)) {
                    lineTo((center.x + cos(angle + o) * reach * 1.1).toFloat(), (center.y + sin(angle + o) * reach * 1.1).toFloat())
                }
                close()
            }
            drawPath(path, Color.White.copy(alpha = 0.07f))
        }
    }
    val radius = reach * if (strong) 0.62f else 0.5f
    val colors = if (strong) {
        listOf(0f to Color(0xF2FFFBE8), 0.14f to Color(0x8CFFE888), 0.5f to Color(0x00FFD640))
    } else {
        listOf(0f to Color(0xBFFFECA0), 0.18f to Color(0x40FFD65A), 0.42f to Color(0x00FFD65A))
    }
    drawCircle(Brush.radialGradient(*colors.toTypedArray(), center = center, radius = radius), radius, center)
}

private fun DrawScope.moonGlow(reach: Float) {
    val center = Offset(size.width * 0.84f, size.height * 0.14f)
    val radius = reach * 0.5f
    drawCircle(Brush.radialGradient(listOf(Color(0x4DCFD6FF), Color(0x008E9BFF)), center, radius), radius, center)
}

private fun DrawScope.stars(count: Int, rnd: Rnd) {
    repeat(count) {
        val r = rnd.next(0.5f, 1.5f) * density
        drawCircle(Color.White.copy(alpha = rnd.next(0.25f, 0.9f)), r, Offset(rnd.next() * size.width, rnd.next() * size.height * 0.85f))
    }
}

private fun DrawScope.clouds(count: Int, alpha: Float, rnd: Rnd) {
    for (i in 0 until count) {
        val width = size.width * rnd.next(0.55f, 0.95f)
        val height = width * rnd.next(0.22f, 0.34f)
        val x = rnd.next(-0.1f, 0.7f) * size.width
        val y = (i + rnd.next(0.1f, 0.7f)) / count * size.height * 0.9f
        // A circular gradient squashed to an ellipse, so the patch fades out on every side (no hard edge).
        withTransform({
            translate(x + width / 2, y + height / 2)
            scale(1f, height / width, pivot = Offset.Zero)
        }) {
            drawCircle(
                Brush.radialGradient(0f to Color.White.copy(alpha = alpha), 1f to Color.White.copy(alpha = 0f), center = Offset.Zero, radius = width / 2),
                width / 2, Offset.Zero,
            )
        }
    }
}

private fun DrawScope.streaks(count: Int, alpha: Float, rnd: Rnd) {
    repeat(count) {
        val x = rnd.next(-0.1f, 1.1f) * size.width
        val y = rnd.next() * size.height
        val length = rnd.next(0.05f, 0.13f) * max(size.height, size.width * 0.6f)
        drawLine(Color.White.copy(alpha = rnd.next(alpha * 0.5f, alpha)), Offset(x, y), Offset(x - length * 0.22f, y + length), strokeWidth = density, cap = StrokeCap.Round)
    }
}

private fun DrawScope.flakes(count: Int, rMin: Float, rMax: Float, alpha: Float, rnd: Rnd) {
    repeat(count) {
        val r = rnd.next(rMin, rMax) * density
        drawCircle(Color.White.copy(alpha = rnd.next(alpha * 0.4f, alpha)), r, Offset(rnd.next() * size.width, rnd.next() * size.height))
    }
}

private fun DrawScope.lightning() {
    val x = size.width * 0.72f
    val y = size.height * 0.04f
    val u = min(size.width, size.height) * 0.5f
    val bolt = Path().apply {
        moveTo(x, y)
        lineTo(x - u * 0.16f, y + u * 0.5f)
        lineTo(x + u * 0.02f, y + u * 0.5f)
        lineTo(x - u * 0.2f, y + u * 1.1f)
        lineTo(x + u * 0.12f, y + u * 0.42f)
        lineTo(x - u * 0.06f, y + u * 0.42f)
        close()
    }
    drawPath(bolt, Color(0x80FFE27A), style = Stroke(width = u * 0.08f))
    drawPath(bolt, Color(0x47FFF2B0))
}

/** Fog as a soft haze: a gentle lightening towards the bottom and a few very faint, wide patches (no hard edges). */
private fun DrawScope.fogBanks(rnd: Rnd) {
    drawRect(Brush.verticalGradient(listOf(Color.White.copy(alpha = 0f), Color.White.copy(alpha = 0.05f)), startY = size.height * 0.2f, endY = size.height))
    clouds(2, 0.03f, rnd)
}
