package ch.rolfwalker.wetter.ui.components

import androidx.compose.foundation.Canvas
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.drawscope.scale
import androidx.compose.ui.graphics.drawscope.withTransform
import androidx.compose.ui.graphics.vector.PathParser
import ch.rolfwalker.wetter.core.logic.MoonPhaseShape

/**
 * Moon-phase disc (`MoonPhase.svelte`): dark disc with the lit part from [MoonPhaseShape]. Mirrored on the
 * southern hemisphere. Size it with the modifier.
 */
@Composable
fun MoonPhaseView(cycle: Double, modifier: Modifier = Modifier, southern: Boolean = false) {
    val shape = remember(cycle) { MoonPhaseShape.of(cycle) }
    val lit = remember(shape) { if (shape.nearlyNew) null else PathParser().parsePathString(shape.litPath).toPath() }
    Canvas(modifier) {
        val s = size.minDimension / 100f
        val center = Offset(50f * s, 50f * s)
        val radius = (MoonPhaseShape.RADIUS * s).toFloat()
        drawCircle(Color(0xFF2B3047), radius, center)
        drawCircle(Color(0x33FFFFFF), radius, center, style = androidx.compose.ui.graphics.drawscope.Stroke(1.2f * s))
        if (lit != null) {
            withTransform({
                if (southern) scale(-1f, 1f, center)
                scale(s, s, Offset.Zero)
            }) {
                drawPath(
                    lit,
                    Brush.radialGradient(
                        listOf(Color(0xFFFFF8E1), Color(0xFFF3E9C6), Color(0xFFD9CDA4)),
                        center = Offset(45f, 42f),
                        radius = 60f,
                    ),
                )
            }
        }
    }
}
