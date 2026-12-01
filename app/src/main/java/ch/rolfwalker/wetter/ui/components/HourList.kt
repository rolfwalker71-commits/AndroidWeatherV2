package ch.rolfwalker.wetter.ui.components

import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.expandVertically
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.shrinkVertically
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.LocalContentColor
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.rotate
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.selected
import androidx.compose.ui.semantics.stateDescription
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import ch.rolfwalker.wetter.core.logic.Format
import ch.rolfwalker.wetter.core.logic.HourListModel
import ch.rolfwalker.wetter.core.logic.HourRow
import ch.rolfwalker.wetter.core.model.WindUnit
import ch.rolfwalker.wetter.ui.theme.IconTone

/** Bar colours shared by charts and lists (iOS `wxBarRain` / `wxBarWind` / `wxBarGust`). */
object BarColors {
    val rain: Color @Composable get() = IconTone.RAIN.current
    val wind: Color @Composable get() = IconTone.WIND.current
    val gust: Color @Composable get() = IconTone.WIND.current.copy(alpha = 0.35f)
}

/** Arrow pointing where the wind blows to ([degrees] = direction it comes from). */
@Composable
fun WindArrow(degrees: Double, color: Color, modifier: Modifier = Modifier, size: Dp = 14.dp) {
    Canvas(modifier.size(size).rotate((degrees + 180).toFloat())) {
        val w = this.size.width
        val h = this.size.height
        val path = Path().apply {
            moveTo(w / 2, 0f)
            lineTo(w * 0.92f, h * 0.62f)
            lineTo(w / 2, h * 0.46f)
            lineTo(w * 0.08f, h * 0.62f)
            close()
        }
        drawPath(path, color)
        drawLine(color, Offset(w / 2, h * 0.46f), Offset(w / 2, h), strokeWidth = w * 0.14f)
    }
}

/**
 * Vertical hour list: one row per hour with weather, temperature, rain and wind, grouped by day. Tapping a row
 * unfolds its details. Narrow containers show time, glyph, temperature, rain and wind; from 520 dp the row adds
 * condition, feels-like and humidity.
 *
 * @param onSky drawn on a coloured sky (day sheet): translucent white fills.
 */
@Composable
fun HourList(model: HourListModel, windUnit: WindUnit, modifier: Modifier = Modifier, onSky: Boolean = false) {
    var expanded by remember { mutableStateOf<String?>(null) }
    BoxWithConstraints(modifier.fillMaxWidth()) {
        val extended = maxWidth >= 520.dp
        val layout = Layout(extended, model.hasRain)
        Column(Modifier.fillMaxWidth()) {
            Columns(layout, Modifier.padding(horizontal = 8.dp).padding(bottom = 4.dp).clearAndSetSemantics { }, header = true) { slot ->
                val text = when (slot) {
                    Slot.CONDITION -> "Wetter"
                    Slot.TEMP -> "Temp."
                    Slot.FEELS -> "Gefühlt"
                    Slot.RAIN -> "Regen"
                    Slot.WIND -> "Wind · ${Format.windUnitLabel(windUnit)}"
                    Slot.HUMIDITY -> "Feuchte"
                    else -> ""
                }
                Text(text, fontSize = 11.sp, fontWeight = FontWeight.Medium, modifier = Modifier.alpha(0.65f), maxLines = 1)
            }
            model.sections.forEachIndexed { sIndex, section ->
                section.title?.let { title ->
                    Row(
                        Modifier.padding(horizontal = 8.dp).padding(top = if (sIndex == 0) 4.dp else 16.dp, bottom = 4.dp),
                        verticalAlignment = Alignment.Bottom,
                        horizontalArrangement = Arrangement.spacedBy(8.dp),
                    ) {
                        Text(title, style = MaterialTheme.typography.titleSmall)
                        section.subtitle?.let { Text(it, style = MaterialTheme.typography.bodySmall, modifier = Modifier.alpha(0.65f)) }
                    }
                }
                section.rows.forEachIndexed { index, row ->
                    if (index > 0) {
                        HorizontalDivider(
                            Modifier.padding(horizontal = 8.dp),
                            thickness = 0.5.dp,
                            color = if (onSky) Color.White.copy(alpha = 0.2f) else MaterialTheme.colorScheme.outlineVariant,
                        )
                    }
                    RowView(row, layout, expanded == row.id, onSky, extended) {
                        expanded = if (expanded == row.id) null else row.id
                    }
                }
            }
            if (!model.hasRain) {
                Text(
                    "Kein Niederschlag erwartet",
                    style = MaterialTheme.typography.bodySmall,
                    modifier = Modifier.padding(horizontal = 8.dp).padding(top = 10.dp).alpha(0.65f),
                )
            }
        }
    }
}

private enum class Slot { TIME, SYMBOL, CONDITION, TEMP, FEELS, RAIN, WIND, HUMIDITY }

private class Layout(val extended: Boolean, val showsRain: Boolean) {
    val windBar: Boolean get() = extended || !showsRain
}

@Composable
private fun Columns(layout: Layout, modifier: Modifier, header: Boolean = false, cell: @Composable (Slot) -> Unit) {
    Row(modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp), verticalAlignment = Alignment.CenterVertically) {
        Box(Modifier.width(46.dp)) { cell(Slot.TIME) }
        Box(Modifier.width(28.dp), contentAlignment = Alignment.Center) { cell(Slot.SYMBOL) }
        if (layout.extended) Box(Modifier.width(120.dp)) { cell(Slot.CONDITION) }
        Box(Modifier.width(38.dp), contentAlignment = Alignment.CenterEnd) { cell(Slot.TEMP) }
        if (layout.extended) Box(Modifier.width(52.dp), contentAlignment = Alignment.CenterEnd) { cell(Slot.FEELS) }
        if (layout.showsRain) Box(Modifier.weight(1f).padding(start = 4.dp)) { cell(Slot.RAIN) }
        if (layout.windBar) {
            Box(Modifier.weight(1f).padding(start = 4.dp)) { cell(Slot.WIND) }
        } else {
            Box(Modifier.width(84.dp)) { cell(Slot.WIND) }
        }
        if (layout.extended) Box(Modifier.width(52.dp), contentAlignment = Alignment.CenterEnd) { cell(Slot.HUMIDITY) }
    }
}

@Composable
private fun RowView(row: HourRow, layout: Layout, open: Boolean, onSky: Boolean, extended: Boolean, onToggle: () -> Unit) {
    val highlight = if (onSky) Color.White.copy(alpha = 0.14f) else MaterialTheme.colorScheme.primary.copy(alpha = 0.08f)
    Column(
        Modifier
            .fillMaxWidth()
            .clip(RoundedCornerShape(14.dp))
            .background(if (row.isNow) highlight else Color.Transparent)
            .alpha(if (row.isPast) 0.55f else 1f),
    ) {
        Columns(
            layout,
            Modifier
                .clickable(onClick = onToggle)
                .clearAndSetSemantics {
                    contentDescription = row.accessibilityLabel
                    stateDescription = if (open) "Details eingeblendet" else "Details ausgeblendet"
                    selected = open
                }
                .heightIn(min = 52.dp)
                .padding(horizontal = 8.dp, vertical = 9.dp),
        ) { slot ->
            when (slot) {
                Slot.TIME -> Text(row.time, fontSize = 15.sp, fontWeight = if (row.isNow) FontWeight.Bold else FontWeight.Normal, maxLines = 1)
                Slot.SYMBOL -> WeatherIcon(row.glyph, size = 28.dp, onSky = onSky)
                Slot.CONDITION -> Text(row.condition, fontSize = 14.sp, maxLines = 2, modifier = Modifier.alpha(0.8f))
                Slot.TEMP -> Text(row.temperature, fontSize = 16.sp, fontWeight = FontWeight.Bold, textAlign = TextAlign.End)
                Slot.FEELS -> Text(row.feelsLike, fontSize = 14.sp, modifier = Modifier.alpha(0.65f))
                Slot.RAIN -> RainCell(row, onSky)
                Slot.WIND -> WindCell(row, layout, onSky)
                Slot.HUMIDITY -> Text(row.humidity, fontSize = 14.sp, modifier = Modifier.alpha(0.65f))
            }
        }
        AnimatedVisibility(open, enter = fadeIn() + expandVertically(), exit = fadeOut() + shrinkVertically()) {
            Column(Modifier.padding(horizontal = 4.dp).padding(bottom = 10.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                Text(row.condition, style = MaterialTheme.typography.labelLarge, modifier = Modifier.padding(horizontal = 4.dp))
                TileGrid(row.details, columns = if (extended) 4 else 2) { detail, mod ->
                    Column(
                        mod
                            .clip(RoundedCornerShape(14.dp))
                            .background(tileFill(onSky))
                            .padding(10.dp),
                    ) {
                        Text(detail.title, style = MaterialTheme.typography.bodySmall, modifier = Modifier.alpha(0.7f))
                        Text(detail.value, style = MaterialTheme.typography.bodyLarge, fontWeight = FontWeight.Medium)
                    }
                }
            }
        }
    }
}

@Composable
private fun trackColor(onSky: Boolean) =
    if (onSky) Color.White.copy(alpha = 0.22f) else MaterialTheme.colorScheme.surfaceContainerHighest

@Composable
private fun RainCell(row: HourRow, onSky: Boolean) {
    val label = row.rainLabel
    if (label == null) {
        Text("–", fontSize = 14.sp, modifier = Modifier.alpha(0.3f))
        return
    }
    val rain = if (onSky) Color(0xFFBFE6FF) else BarColors.rain
    Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
        FractionBar(row.rainFraction.toFloat(), rain, trackColor(onSky))
        Text(label, fontSize = 11.sp, maxLines = 1, modifier = Modifier.alpha(0.8f))
    }
}

@Composable
private fun WindCell(row: HourRow, layout: Layout, onSky: Boolean) {
    val ink = LocalContentColor.current
    val tint = when {
        row.windStrength >= 0.75 -> Color(0xFFFF453A)
        row.windStrength >= 0.5 -> Color(0xFFFF9F0A)
        onSky -> ink
        else -> BarColors.wind
    }
    Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(6.dp)) {
        row.windDirection?.let { WindArrow(it, tint) }
        Column(if (layout.windBar) Modifier.width(64.dp) else Modifier) {
            Text(row.windSpeed, fontSize = 15.sp, fontWeight = FontWeight.SemiBold)
            val secondary = listOfNotNull(row.gustLabel?.let { "Böen $it" }, if (layout.extended) row.compass else null).joinToString(" · ")
            if (secondary.isNotEmpty()) Text(secondary, fontSize = 11.sp, maxLines = 1, modifier = Modifier.alpha(0.65f))
        }
        if (layout.windBar) {
            Box(Modifier.weight(1f)) {
                FractionBar(maxOf(row.windFraction, row.gustFraction).toFloat(), tint.copy(alpha = 0.35f), trackColor(onSky))
                FractionBar(row.windFraction.toFloat(), tint, Color.Transparent)
            }
        }
    }
}

@Composable
private fun FractionBar(fraction: Float, color: Color, track: Color) {
    BoxWithConstraints(Modifier.fillMaxWidth().height(6.dp).clip(CircleShape).background(track)) {
        Box(Modifier.width(maxWidth * fraction.coerceIn(0f, 1f)).height(6.dp).clip(CircleShape).background(color))
    }
}

