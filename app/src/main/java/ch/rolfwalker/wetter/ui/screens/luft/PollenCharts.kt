package ch.rolfwalker.wetter.ui.screens.luft

import androidx.compose.foundation.Canvas
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.material3.MaterialTheme
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.PathEffect
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.StrokeJoin
import androidx.compose.ui.graphics.drawscope.DrawScope
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.drawText
import androidx.compose.ui.text.rememberTextMeasurer
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import ch.rolfwalker.wetter.core.logic.PlaceTime
import ch.rolfwalker.wetter.core.logic.PollenReading
import ch.rolfwalker.wetter.core.logic.ScaleTone
import ch.rolfwalker.wetter.ui.screens.mehr.bar
import java.time.Instant
import kotlin.math.max

private val MONTHS = listOf("Jan", "Feb", "Mär", "Apr", "Mai", "Jun", "Jul", "Aug", "Sep", "Okt", "Nov", "Dez")

private data class Threshold(val value: Double, val label: String, val tone: ScaleTone, val labelAbove: Boolean)

/** Daily means of the year with the "mässig" / "stark" lines and today's marker (iOS Swift Charts year chart). */
@Composable
fun PollenYearChart(reading: PollenReading, year: Int) {
    val species = reading.species
    val start = PlaceTime.instant(PlaceTime.Parts(year, 1, 1, 0, 0), PlaceTime.timeZone(POLLEN_ZONE)).epochSecond.toDouble()
    val end = PlaceTime.instant(PlaceTime.Parts(year, 12, 31, 0, 0), PlaceTime.timeZone(POLLEN_ZONE)).epochSecond.toDouble()
    val top = max(species.strong * 1.15, (reading.peak?.mean ?: 0.0) * 1.1)
    val ticks = (1..12 step 2).map { m ->
        PlaceTime.instant(PlaceTime.Parts(year, m, 1, 0, 0), PlaceTime.timeZone(POLLEN_ZONE)).epochSecond.toDouble() to MONTHS[m - 1]
    }
    AreaChart(
        points = reading.year.map { it.date.epochSecond.toDouble() to it.mean },
        xRange = start to end,
        top = top,
        thresholds = listOf(
            Threshold(species.moderate, "mässig", ScaleTone.WARN, labelAbove = false),
            Threshold(species.strong, "stark", ScaleTone.BAD, labelAbove = true),
        ),
        marker = Instant.now().epochSecond.toDouble(),
        ticks = ticks,
        height = 150.dp,
        description = "Pollenjahr $year ${species.name}",
    )
}

/** Hourly values of the last ~48 h. */
@Composable
fun PollenHourChart(reading: PollenReading) {
    val species = reading.species
    val first = reading.hours.first().date.epochSecond.toDouble()
    val last = reading.hours.last().date.epochSecond.toDouble()
    val top = max(species.moderate * 1.15, (reading.hours.maxOfOrNull { it.value } ?: 0.0) * 1.15)
    // Every 12 h on the full hour of the station zone.
    val ticks = reading.hours.filter {
        val p = PlaceTime.parts(it.date, POLLEN_ZONE)
        p.minute == 0 && p.hour % 12 == 0
    }.map { it.date.epochSecond.toDouble() to "${PlaceTime.twoDigits(PlaceTime.parts(it.date, POLLEN_ZONE).hour)}:00" }
    val thresholds = buildList {
        add(Threshold(species.moderate, "mässig", ScaleTone.WARN, labelAbove = true))
        if (species.strong <= top) add(Threshold(species.strong, "stark", ScaleTone.BAD, labelAbove = true))
    }
    AreaChart(
        points = reading.hours.map { it.date.epochSecond.toDouble() to it.value },
        xRange = first to last,
        top = top,
        thresholds = thresholds,
        marker = null,
        ticks = ticks,
        height = 120.dp,
        description = "Pollen der letzten ${reading.hours.size} Stunden, ${species.name}",
    )
}

@Composable
private fun AreaChart(
    points: List<Pair<Double, Double>>,
    xRange: Pair<Double, Double>,
    top: Double,
    thresholds: List<Threshold>,
    marker: Double?,
    ticks: List<Pair<Double, String>>,
    height: Dp,
    description: String,
) {
    val measurer = rememberTextMeasurer()
    val muted = MaterialTheme.colorScheme.onSurfaceVariant
    val grid = muted.copy(alpha = 0.2f)
    val primary = MaterialTheme.colorScheme.primary
    val line = ScaleTone.FAIR.bar
    val labelStyle = TextStyle(fontSize = 10.sp, color = muted)
    val tickStyle = TextStyle(fontSize = 11.sp, color = muted)
    Canvas(
        Modifier
            .fillMaxWidth()
            .height(height + 18.dp)
            .semantics { contentDescription = description },
    ) {
        val axis = 18.dp.toPx()
        val h = size.height - axis
        val w = size.width
        val span = (xRange.second - xRange.first).takeIf { it > 0 } ?: 1.0
        fun x(v: Double) = ((v - xRange.first) / span * w).toFloat()
        fun y(v: Double) = (h - (v.coerceIn(0.0, top) / top) * h).toFloat()

        // Grid lines and month / hour labels.
        ticks.forEach { (tx, label) ->
            val px = x(tx)
            if (px < -1 || px > w + 1) return@forEach
            drawLine(grid, Offset(px, 0f), Offset(px, h), strokeWidth = 1f)
            val text = measurer.measure(label, tickStyle)
            val left = (px - text.size.width / 2f).coerceIn(0f, w - text.size.width)
            drawText(text, topLeft = Offset(left, h + 3.dp.toPx()))
        }
        drawLine(grid, Offset(0f, h), Offset(w, h), strokeWidth = 1f)

        if (points.size >= 2) {
            val pts = points.map { Offset(x(it.first), y(it.second)) }
            val curve = smoothPath(pts)
            val area = Path().apply {
                addPath(curve)
                lineTo(pts.last().x, h)
                lineTo(pts.first().x, h)
                close()
            }
            drawPath(area, Brush.verticalGradient(listOf(line.copy(alpha = 0.65f), line.copy(alpha = 0.08f)), 0f, h))
            drawPath(curve, line, style = Stroke(width = 1.8.dp.toPx(), cap = StrokeCap.Round, join = StrokeJoin.Round))
        }

        thresholds.forEach { t ->
            val py = y(t.value)
            drawLine(
                t.tone.bar.copy(alpha = 0.7f), Offset(0f, py), Offset(w, py), strokeWidth = 0.8.dp.toPx(),
                pathEffect = PathEffect.dashPathEffect(floatArrayOf(3.dp.toPx(), 3.dp.toPx())),
            )
            val text = measurer.measure(t.label, labelStyle)
            val ty = if (t.labelAbove) py - text.size.height - 1f else py + 1f
            drawText(text, topLeft = Offset(2f, ty.coerceIn(0f, h - text.size.height)))
        }

        marker?.let { m ->
            val px = x(m)
            if (px in 0f..w) drawLine(primary, Offset(px, 0f), Offset(px, h), strokeWidth = 1.5.dp.toPx())
        }
    }
}

/** Monotone-looking curve: cubic segments with horizontal control points (no overshoot below zero). */
private fun DrawScope.smoothPath(pts: List<Offset>): Path = Path().apply {
    moveTo(pts.first().x, pts.first().y)
    for (i in 1 until pts.size) {
        val a = pts[i - 1]
        val b = pts[i]
        val mid = (a.x + b.x) / 2
        cubicTo(mid, a.y, mid, b.y, b.x, b.y)
    }
}
