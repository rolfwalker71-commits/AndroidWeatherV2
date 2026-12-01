package ch.rolfwalker.wetter.ui.screens.woche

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
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.WaterDrop
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.selected
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import ch.rolfwalker.wetter.WetterApp
import ch.rolfwalker.wetter.core.logic.DailyForecastModel
import ch.rolfwalker.wetter.core.logic.Format
import ch.rolfwalker.wetter.core.logic.WMO
import ch.rolfwalker.wetter.ui.LocalUi
import ch.rolfwalker.wetter.ui.components.BarColors
import ch.rolfwalker.wetter.ui.components.TemperatureBar
import ch.rolfwalker.wetter.ui.components.WeatherIcon
import ch.rolfwalker.wetter.ui.theme.LevelColors
import ch.rolfwalker.wetter.ui.theme.WxCardTitle
import ch.rolfwalker.wetter.ui.theme.WxPanel

/**
 * Signature graphic of Woche: every day as a rounded range bar from low to high in the temperature colours, the
 * glyph and high above, the low below, weekday and chance of rain (≥ 20 %) underneath.
 */
@Composable
fun WeekArcCard() {
    val store = WetterApp.instance.weatherStore
    val ui = LocalUi.current
    val bundle = store.bundle ?: return
    val days = bundle.days
    if (days.size < 3) return
    val low = days.minOf { it.tMin }
    val high = days.maxOf { it.tMax }
    val spoken = days.take(3).mapIndexed { i, d ->
        "${if (i == 0) "Heute" else Format.weekdayLong(d.date)} ${Format.temp(d.tMin)} bis ${Format.temp(d.tMax)}"
    }.joinToString(", ")
    WxPanel {
        WxCardTitle("${days.size} Tage im Überblick")
        Row(
            Modifier
                .fillMaxWidth()
                .semantics { contentDescription = "${days.size} Tage im Überblick: $spoken" },
        ) {
            days.forEachIndexed { index, day ->
                Column(
                    Modifier
                        .weight(1f)
                        .clip(RoundedCornerShape(12.dp))
                        .clickable { ui.selectedDay = day }
                        .padding(vertical = 4.dp),
                    horizontalAlignment = Alignment.CenterHorizontally,
                ) {
                    WeatherIcon(WMO.glyph(day.code, true), size = 24.dp)
                    Text(Format.temp(day.tMax), fontSize = 13.sp, fontWeight = FontWeight.SemiBold, modifier = Modifier.padding(top = 2.dp))
                    val track = MaterialTheme.colorScheme.surfaceContainerHighest.copy(alpha = 0.6f)
                    Canvas(Modifier.padding(vertical = 6.dp).width(14.dp).height(150.dp)) {
                        val span = (high - low).coerceAtLeast(1.0)
                        val top = (size.height * (1 - (day.tMax - low) / span)).toFloat()
                        val bottom = (size.height * (1 - (day.tMin - low) / span)).toFloat()
                        val w = size.width
                        drawRoundRect(track, Offset.Zero, size, CornerRadius(w / 2))
                        val h = (bottom - top).coerceAtLeast(w)
                        val y = top.coerceAtMost(size.height - h)
                        drawRoundRect(
                            Brush.verticalGradient(
                                listOf(LevelColors.temperature(day.tMax), LevelColors.temperature(day.tMin)),
                                startY = y, endY = y + h,
                            ),
                            Offset(0f, y), Size(w, h), CornerRadius(w / 2),
                        )
                    }
                    Text(Format.temp(day.tMin), fontSize = 13.sp, color = MaterialTheme.colorScheme.onSurfaceVariant)
                    Text(
                        if (index == 0) "Heute" else Format.weekday(day.date),
                        fontSize = 12.sp,
                        fontWeight = if (index == 0) FontWeight.Bold else FontWeight.Normal,
                        color = if (index == 0) MaterialTheme.colorScheme.onSurface else MaterialTheme.colorScheme.onSurfaceVariant,
                        maxLines = 1,
                        modifier = Modifier.padding(top = 4.dp),
                    )
                    val prob = day.precipProb
                    Box(Modifier.height(28.dp), contentAlignment = Alignment.TopCenter) {
                        if (prob != null && prob >= 20) {
                            Column(horizontalAlignment = Alignment.CenterHorizontally) {
                                Icon(Icons.Rounded.WaterDrop, null, Modifier.size(10.dp), tint = BarColors.rain)
                                Text("${Format.jsRound(prob).toInt()}", fontSize = 11.sp, fontWeight = FontWeight.Medium, color = BarColors.rain)
                            }
                        }
                    }
                }
            }
        }
    }
}

/** "10-Tage-Trend" (`DailyForecast.svelte`): day rows with a temperature range bar; a tap opens the day sheet. */
@Composable
fun DailyForecastCard() {
    val store = WetterApp.instance.weatherStore
    val ui = LocalUi.current
    val model = store.bundle?.let { DailyForecastModel.of(it) }
    val rows = model?.rows.orEmpty()
    WxPanel {
        WxCardTitle(model?.title ?: "Tages-Trend", subtitle = "Tippen für Stundenverlauf, Minima und Niederschlag")
        if (rows.isEmpty()) {
            Text("Keine Tagesdaten verfügbar.", style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
            return@WxPanel
        }
        val scaleMin = rows.minOf { it.day.tMin }
        val scaleMax = rows.maxOf { it.day.tMax }
        Column {
            rows.forEachIndexed { index, row ->
                if (index > 0) HorizontalDivider(thickness = 0.5.dp, color = MaterialTheme.colorScheme.outlineVariant)
                val selected = ui.selectedDay?.date == row.day.date
                Row(
                    Modifier
                        .fillMaxWidth()
                        .heightIn(min = 56.dp)
                        .clip(RoundedCornerShape(12.dp))
                        .background(if (selected) MaterialTheme.colorScheme.secondaryContainer.copy(alpha = 0.6f) else Color.Transparent)
                        .clickable { ui.selectedDay = row.day }
                        .clearAndSetSemantics {
                            contentDescription = row.accessibilityLabel
                            this.selected = selected
                        }
                        .padding(horizontal = 4.dp, vertical = 8.dp),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(10.dp),
                ) {
                    Column(Modifier.width(52.dp)) {
                        Text(row.label, style = MaterialTheme.typography.bodyLarge, fontWeight = FontWeight.SemiBold)
                        Text(row.dayMonth, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                    }
                    Box(Modifier.width(44.dp), contentAlignment = Alignment.Center) {
                        WeatherIcon(row.glyph, size = 30.dp)
                        row.probability?.takeIf { (row.day.precipProb ?: 0.0) >= 10 }?.let {
                            Text(
                                it,
                                fontSize = 10.sp,
                                fontWeight = FontWeight.SemiBold,
                                color = BarColors.rain,
                                modifier = Modifier.offset(y = 20.dp),
                            )
                        }
                    }
                    Text(Format.temp(row.day.tMin), color = MaterialTheme.colorScheme.onSurfaceVariant, textAlign = TextAlign.End, modifier = Modifier.width(36.dp))
                    BoxWithConstraints(Modifier.weight(1f)) {
                        TemperatureBar(row.day.tMin, row.day.tMax, scaleMin, scaleMax)
                    }
                    Text(Format.temp(row.day.tMax), fontWeight = FontWeight.SemiBold, modifier = Modifier.width(36.dp))
                }
            }
        }
    }
}
