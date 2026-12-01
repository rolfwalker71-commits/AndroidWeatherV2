package ch.rolfwalker.wetter.ui.screens.prognose

import androidx.compose.foundation.Canvas
import androidx.compose.foundation.gestures.detectHorizontalDragGestures
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Air
import androidx.compose.material.icons.rounded.WaterDrop
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.PathEffect
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.drawscope.DrawScope
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.TextMeasurer
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.drawText
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.rememberTextMeasurer
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import ch.rolfwalker.wetter.WetterApp
import ch.rolfwalker.wetter.core.logic.DayArc
import ch.rolfwalker.wetter.core.logic.Format
import ch.rolfwalker.wetter.core.logic.WMO
import ch.rolfwalker.wetter.core.model.WindUnit
import ch.rolfwalker.wetter.ui.components.BarColors
import ch.rolfwalker.wetter.ui.components.WeatherIcon
import ch.rolfwalker.wetter.ui.screens.jetzt.smoothPath
import ch.rolfwalker.wetter.ui.theme.WxCardTitle
import ch.rolfwalker.wetter.ui.theme.WxPanel
import java.time.Instant

private val CurveColors = listOf(Color(0xFFEF6C00), Color(0xFFFFCA28), Color(0xFF42A5F5))
private val SunColor = Color(0xFFFFB300)

/** Horizontal geometry shared by all strips, so every hour sits at the same x. */
private class TimeAxis(val arc: DayArc) {
    private val t0 = arc.points.first().date.toEpochMilli()
    private val t1 = arc.points.last().date.toEpochMilli()
    fun fraction(date: Instant): Float = ((date.toEpochMilli() - t0).toFloat() / (t1 - t0).coerceAtLeast(1)).coerceIn(0f, 1f)
    fun contains(date: Instant) = date.toEpochMilli() in t0..t1

    /** The current time on the axis; a "now" a little before the first point (model time rounded up) sits on it. */
    fun nowMarker(now: Instant): Instant? = when {
        contains(now) -> now
        now.toEpochMilli() in (t0 - 30 * 60_000)..t0 -> arc.points.first().date
        else -> null
    }
    fun dateAt(fraction: Float): Instant = Instant.ofEpochMilli(t0 + ((t1 - t0) * fraction).toLong())
}

private fun DrawScope.x(axis: TimeAxis, date: Instant, pad: Float) = pad + axis.fraction(date) * (size.width - 2 * pad)

/**
 * The 24 hours as one graphic (Prognose): temperature as a glowing curve with sunrise / sunset, the current time,
 * low and high; rain bars and the wind strip below. Drag or tap for the hour's readout.
 */
@Composable
fun DayArcCard(title: String = "24 Stunden") {
    val store = WetterApp.instance.weatherStore
    val settings = WetterApp.instance.settings
    val bundle = store.bundle ?: return
    val arc = remember(bundle) { DayArc.of(bundle) } ?: return
    val axis = remember(arc) { TimeAxis(arc) }
    var selected by remember(arc) { mutableStateOf<DayArc.Point?>(null) }
    val measurer = rememberTextMeasurer()
    val unit = settings.windUnit
    val muted = MaterialTheme.colorScheme.onSurfaceVariant
    val ink = MaterialTheme.colorScheme.onSurface
    val primary = MaterialTheme.colorScheme.primary
    val card = MaterialTheme.colorScheme.surfaceContainerLow
    val rain = BarColors.rain
    val wind = BarColors.wind
    val gust = BarColors.gust
    val now = axis.nowMarker(store.now)
    val pad = with(androidx.compose.ui.platform.LocalDensity.current) { 14.dp.toPx() }

    val select: (Float, Float) -> Unit = { px, width ->
        val f = ((px - pad) / (width - 2 * pad)).coerceIn(0f, 1f)
        selected = arc.nearest(axis.dateAt(f))
    }
    val gestures = Modifier
        .pointerInput(arc) { detectTapGestures { select(it.x, size.width.toFloat()) } }
        .pointerInput(arc) { detectHorizontalDragGestures { change, _ -> select(change.position.x, size.width.toFloat()) } }

    val spoken = "Jetzt ${Format.temp(arc.points[0].temperature)}, Tief ${Format.temp(arc.tMin.temperature)}, " +
        "Hoch ${Format.temp(arc.tMax.temperature)}. " +
        if (arc.maxMm >= 0.1) "Regen bis ${Format.mm(arc.maxMm)} pro Stunde." else "Kein Niederschlag."

    WxPanel(Modifier.semantics { contentDescription = "$title. $spoken" }) {
        WxCardTitle(title)
        Readout(arc, selected ?: arc.points[0], unit)
        val label = TextStyle(fontSize = 12.sp, color = muted)
        Canvas(Modifier.fillMaxWidth().height(210.dp).then(gestures)) {
            temperature(arc, axis, pad, measurer, label, ink, muted, primary, card, now, selected)
        }
        if (arc.maxMm < 0.05) {
            Text("Kein Niederschlag in den nächsten 24 Stunden", style = MaterialTheme.typography.bodyMedium, color = muted)
        } else {
            Text("Regen · mm pro Stunde", style = MaterialTheme.typography.bodyMedium, color = muted)
            Canvas(Modifier.fillMaxWidth().height(56.dp).then(gestures)) {
                guides(arc, axis, pad, muted, primary, now)
                val top = maxOf(1.5, arc.maxMm)
                val w = 7.dp.toPx()
                arc.points.forEach { p ->
                    if (p.mm <= 0) return@forEach
                    val h = (size.height * (maxOf(p.mm, 0.05) / top)).toFloat().coerceAtLeast(2.dp.toPx())
                    val cx = x(axis, p.date, pad)
                    drawRoundRect(
                        Brush.verticalGradient(listOf(rain, rain.copy(alpha = 0.6f)), startY = size.height - h, endY = size.height),
                        Offset(cx - w / 2, size.height - h), Size(w, h),
                        androidx.compose.ui.geometry.CornerRadius(3.dp.toPx()),
                    )
                }
                selected?.let { selectionLine(x(axis, it.date, pad), ink) }
            }
        }
        Text("Wind · ${Format.windUnitLabel(unit)} (Böen heller)", style = MaterialTheme.typography.bodyMedium, color = muted)
        Canvas(Modifier.fillMaxWidth().height(86.dp).then(gestures)) {
            val chartH = size.height - 22.dp.toPx()
            guides(arc, axis, pad, muted, primary, now, chartH)
            val top = maxOf(15.0, arc.gustMax * 1.1)
            fun y(v: Double) = (chartH * (1 - v / top)).toFloat()
            val gustPts = arc.points.map { Offset(x(axis, it.date, pad), y(it.gust)) }
            val gustArea = Path().apply {
                addPath(smoothPath(gustPts))
                lineTo(gustPts.last().x, chartH)
                lineTo(gustPts.first().x, chartH)
                close()
            }
            drawPath(gustArea, gust)
            drawPath(smoothPath(arc.points.map { Offset(x(axis, it.date, pad), y(it.wind)) }), wind, style = Stroke(2.5.dp.toPx(), cap = StrokeCap.Round))
            selected?.let { selectionLine(x(axis, it.date, pad), ink, chartH) }
            hourLabels(arc, axis, pad, measurer, label, chartH + 4.dp.toPx())
        }
    }
}

@Composable
private fun Readout(arc: DayArc, point: DayArc.Point, unit: WindUnit) {
    val isFirst = point.date == arc.points[0].date
    val info = WMO.info(point.code, point.isDay)
    val rainText = (if (point.mm >= 0.05) Format.mm(point.mm) else "trocken") + (point.probability?.let { " · ${Format.percent(it)}" } ?: "")
    val dir = point.windDirection?.let { " ${Format.windDirection(it)}" } ?: ""
    val windText = "${Format.windValue(point.wind, unit)}$dir · Böen ${Format.windValue(point.gust, unit)} ${Format.windUnitLabel(unit)}"
    Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
        Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(12.dp)) {
            WeatherIcon(info.glyph, size = 40.dp)
            Column {
                Text(
                    "${arc.readoutTitle(point, isFirst)} · ${Format.temp(point.temperature)}",
                    style = MaterialTheme.typography.titleMedium,
                )
                Text(info.label, style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
            }
        }
        Row(horizontalArrangement = Arrangement.spacedBy(16.dp)) {
            Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(4.dp)) {
                Icon(Icons.Rounded.WaterDrop, null, Modifier.size(14.dp), tint = BarColors.rain)
                Text(rainText, style = MaterialTheme.typography.bodyMedium)
            }
            Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(4.dp)) {
                Icon(Icons.Rounded.Air, null, Modifier.size(14.dp), tint = BarColors.wind)
                Text(windText, style = MaterialTheme.typography.bodyMedium)
            }
        }
    }
}

private fun DrawScope.temperature(
    arc: DayArc, axis: TimeAxis, pad: Float, measurer: TextMeasurer, label: TextStyle,
    ink: Color, muted: Color, primary: Color, card: Color, now: Instant?, selected: DayArc.Point?,
) {
    val topInset = 58.dp.toPx()
    val bottomInset = 24.dp.toPx()
    val chartTop = topInset
    val chartBottom = size.height - bottomInset
    val span = maxOf(4.0, arc.tMax.temperature - arc.tMin.temperature)
    val floor = arc.tMin.temperature - span * 0.25
    val ceiling = arc.tMax.temperature + span * 0.25
    fun y(t: Double) = (chartBottom - (chartBottom - chartTop) * ((t - floor) / (ceiling - floor))).toFloat()

    guides(arc, axis, pad, muted, primary, now, size.height - bottomInset + 4.dp.toPx(), labelNow = true, measurer = measurer, label = label)

    // Sunrise / sunset markers.
    arc.suns.forEach { sun ->
        val sx = x(axis, sun.date, pad)
        drawLine(muted.copy(alpha = 0.5f), Offset(sx, 28.dp.toPx()), Offset(sx, chartBottom), 1.dp.toPx(), pathEffect = PathEffect.dashPathEffect(floatArrayOf(4f, 8f)))
        val r = 5.dp.toPx()
        val c = Offset(sx, 32.dp.toPx())
        drawArc(SunColor, 180f, 180f, true, Offset(c.x - r, c.y - r), Size(2 * r, 2 * r))
        drawLine(SunColor, Offset(c.x - r * 1.6f, c.y + 1), Offset(c.x + r * 1.6f, c.y + 1), 1.5.dp.toPx())
        // Small chevron: up for sunrise, down for sunset.
        val cy = c.y - r * 2.1f
        val d = 2.5.dp.toPx() * (if (sun.rise) 1 else -1)
        drawLine(SunColor, Offset(c.x - 3.dp.toPx(), cy + d / 2), Offset(c.x, cy - d / 2), 1.5.dp.toPx(), cap = StrokeCap.Round)
        drawLine(SunColor, Offset(c.x + 3.dp.toPx(), cy + d / 2), Offset(c.x, cy - d / 2), 1.5.dp.toPx(), cap = StrokeCap.Round)
        centeredText(measurer, sun.label, label, Offset(sx, c.y + 4.dp.toPx()), alignTop = true)
    }

    val pts = arc.points.map { Offset(x(axis, it.date, pad), y(it.temperature)) }
    val line = smoothPath(pts)
    val brush = Brush.verticalGradient(CurveColors, startY = chartTop, endY = chartBottom)
    val area = Path().apply {
        addPath(line)
        lineTo(pts.last().x, chartBottom)
        lineTo(pts.first().x, chartBottom)
        close()
    }
    drawPath(area, Brush.verticalGradient(CurveColors.map { it.copy(alpha = 0.26f) } + Color.Transparent, startY = chartTop, endY = chartBottom))
    drawPath(line, brush, style = Stroke(4.dp.toPx(), cap = StrokeCap.Round))

    // Low and high.
    val first = arc.points[0]
    if (arc.tMax.date != first.date) {
        val p = Offset(x(axis, arc.tMax.date, pad), y(arc.tMax.temperature))
        drawCircle(CurveColors[0], 3.5.dp.toPx(), p)
        centeredText(measurer, Format.temp(arc.tMax.temperature), label.copy(color = ink, fontWeight = FontWeight.Medium), Offset(p.x, p.y - 6.dp.toPx()), alignTop = false)
    }
    if (arc.tMin.date != first.date) {
        val p = Offset(x(axis, arc.tMin.date, pad), y(arc.tMin.temperature))
        drawCircle(CurveColors[2], 3.5.dp.toPx(), p)
        centeredText(measurer, Format.temp(arc.tMin.temperature), label.copy(color = ink, fontWeight = FontWeight.Medium), Offset(p.x, p.y + 6.dp.toPx()), alignTop = true)
    }
    // First point (now).
    drawCircle(card, 5.5.dp.toPx(), pts[0])
    drawCircle(ink, 5.5.dp.toPx(), pts[0], style = Stroke(2.dp.toPx()))

    selected?.let { s ->
        val sx = x(axis, s.date, pad)
        selectionLine(sx, ink, chartBottom)
        drawCircle(ink, 6.dp.toPx(), Offset(sx, y(s.temperature)))
    }
    hourLabels(arc, axis, pad, measurer, label, chartBottom + 6.dp.toPx())
}

/** Dashed hour lines every three hours and the line at the current time. */
private fun DrawScope.guides(
    arc: DayArc, axis: TimeAxis, pad: Float, muted: Color, primary: Color, now: Instant?,
    bottom: Float = size.height, labelNow: Boolean = false, measurer: TextMeasurer? = null, label: TextStyle? = null,
) {
    arc.ticks.forEach { tick ->
        val tx = x(axis, tick, pad)
        drawLine(muted.copy(alpha = 0.3f), Offset(tx, 0f), Offset(tx, bottom), 0.6.dp.toPx(), pathEffect = PathEffect.dashPathEffect(floatArrayOf(4f, 6f)))
    }
    if (now != null) {
        val nx = x(axis, now, pad)
        val top = if (labelNow) 4.dp.toPx() + 14.sp.toPx() else 0f
        drawLine(primary, Offset(nx, top), Offset(nx, bottom), 1.5.dp.toPx())
        if (labelNow && measurer != null && label != null) {
            centeredText(measurer, "Jetzt", label.copy(color = primary, fontWeight = FontWeight.SemiBold), Offset(nx, 0f), alignTop = true)
        }
    }
}

private fun DrawScope.hourLabels(arc: DayArc, axis: TimeAxis, pad: Float, measurer: TextMeasurer, style: TextStyle, top: Float) {
    arc.ticks.forEach { tick -> centeredText(measurer, arc.hourLabel(tick), style, Offset(x(axis, tick, pad), top), alignTop = true) }
}

private fun DrawScope.selectionLine(x: Float, ink: Color, bottom: Float = size.height) {
    drawLine(ink.copy(alpha = 0.35f), Offset(x, 0f), Offset(x, bottom), 1.5.dp.toPx())
}

/** Text centred on [anchor].x; above the anchor or (alignTop) below it, kept inside the canvas. */
private fun DrawScope.centeredText(measurer: TextMeasurer, text: String, style: TextStyle, anchor: Offset, alignTop: Boolean) {
    val layout = measurer.measure(text, style)
    val w = layout.size.width.toFloat()
    val h = layout.size.height.toFloat()
    val left = (anchor.x - w / 2).coerceIn(0f, (size.width - w).coerceAtLeast(0f))
    val top = if (alignTop) anchor.y else anchor.y - h
    drawText(layout, topLeft = Offset(left, top.coerceIn(0f, (size.height - h).coerceAtLeast(0f))))
}

