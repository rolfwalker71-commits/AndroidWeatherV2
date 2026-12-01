package ch.rolfwalker.wetter.ui.screens.luft

import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Air
import androidx.compose.material.icons.rounded.LocalFlorist
import androidx.compose.material.icons.rounded.WbSunny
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
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import ch.rolfwalker.wetter.WetterApp
import ch.rolfwalker.wetter.core.logic.AQI
import ch.rolfwalker.wetter.core.logic.AirCardModel
import ch.rolfwalker.wetter.core.logic.Format
import ch.rolfwalker.wetter.core.logic.ScaleLevel
import ch.rolfwalker.wetter.core.logic.ScaleTone
import ch.rolfwalker.wetter.ui.screens.mehr.bar
import ch.rolfwalker.wetter.ui.screens.mehr.fill
import ch.rolfwalker.wetter.ui.screens.topics.MutedText
import ch.rolfwalker.wetter.ui.screens.topics.NestedTile
import ch.rolfwalker.wetter.ui.screens.topics.TileGrid
import ch.rolfwalker.wetter.ui.theme.IconTone
import ch.rolfwalker.wetter.ui.theme.WxCardTitle
import ch.rolfwalker.wetter.ui.theme.WxPanel
import kotlin.math.max

/**
 * "Luft & Pollen" (`AirQuality.svelte`, iOS `AirQualityCard`): AQI meter, particulates, UV, PM2.5 trend, model
 * pollen and CAPE. With a Swiss pollen station the pollen section is its own card ([PollenCard]) and this card
 * keeps air only. [page]: Luft page — shows a placeholder without data.
 */
@Composable
fun AirQualityCard(page: Boolean = false) {
    val store = WetterApp.instance.weatherStore
    val swissPollen = WetterApp.instance.pollenStore.report != null
    val bundle = store.bundle
    val model = AirCardModel.of(bundle)
    val uvValue = bundle?.hours?.firstOrNull()?.uv ?: bundle?.air?.uvIndex
    val hasAir = model.aqiValue != null || model.trend.isNotEmpty()
    val showPollen = model.hasPollen && !swissPollen
    val hasContent = hasAir || showPollen || model.capeLine != null || uvValue != null

    if (model.visible && hasContent) {
        WxPanel {
            WxCardTitle(if (swissPollen) "Luft" else "Luft & Pollen", Icons.Rounded.Air, IconTone.WIND)
            model.aqiText?.let { text -> ScaleTile("Luftqualität", Icons.Rounded.Air, text, model.aqi, model.particulateLine) }
            uvValue?.let { v ->
                val uv = AQI.uvLevel(v)
                ScaleTile("UV-Index", Icons.Rounded.WbSunny, "${Format.fixed(v, 1)} · ${uv.label}", uv, uv.hint.ifEmpty { null })
            }
            if (model.trend.isNotEmpty()) {
                Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    Text("Feinstaub-Trend", style = MaterialTheme.typography.titleSmall)
                    TrendBars(model.trend)
                    MutedText("PM2.5 in µg/m³, stündlich")
                }
            }
            if (showPollen) ModelPollen(model)
            model.capeLine?.let { MutedText(it) }
        }
    } else if (page && !swissPollen) {
        WxPanel {
            WxCardTitle("Luft & Pollen", Icons.Rounded.Air, IconTone.WIND)
            MutedText("Keine Luft- oder Pollendaten für diesen Ort.")
        }
    }
}

/** Tile with icon, title, value, scale meter and hint (iOS `wxNestedTile` with `WXScaleMeter`). */
@Composable
private fun ScaleTile(title: String, icon: ImageVector, value: String, level: ScaleLevel, detail: String?) {
    NestedTile(fill = level.tone.fill) {
        Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            Icon(icon, null, Modifier.size(18.dp), tint = level.tone.bar)
            Text(title, style = MaterialTheme.typography.bodyLarge, fontWeight = FontWeight.Medium, modifier = Modifier.weight(1f))
            Text(value, style = MaterialTheme.typography.bodyLarge)
        }
        ScaleMeter(level.ratio, level.tone, Modifier.height(14.dp))
        if (detail != null) {
            Text(detail, style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurface.copy(alpha = 0.8f))
        }
    }
}

/** Horizontal scale bar (`WXScaleMeter`): track with the level fill. */
@Composable
fun ScaleMeter(ratio: Double, tone: ScaleTone, modifier: Modifier = Modifier) {
    val track = MaterialTheme.colorScheme.onSurface.copy(alpha = 0.12f)
    val color = tone.bar
    Box(modifier.fillMaxWidth(), contentAlignment = Alignment.Center) {
        Canvas(Modifier.fillMaxWidth().height(6.dp).clip(RoundedCornerShape(3.dp))) {
            drawRoundRect(track, cornerRadius = CornerRadius(size.height / 2))
            val w = size.width * ratio.coerceIn(0.04, 1.0).toFloat()
            drawRoundRect(color, size = Size(w, size.height), cornerRadius = CornerRadius(size.height / 2))
        }
    }
}

/** PM2.5 bars of the next hours (`WXTrendBars`). */
@Composable
private fun TrendBars(trend: List<AirCardModel.TrendBar>) {
    val color = MaterialTheme.colorScheme.secondary
    val label = trend.joinToString(", ") { it.title }
    Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
        Canvas(
            Modifier
                .fillMaxWidth()
                .height(56.dp)
                .semantics { contentDescription = "PM2.5 Verlauf: $label" },
        ) {
            val n = trend.size
            val gap = 3.dp.toPx()
            val w = max(1f, (size.width - gap * (n - 1)) / n)
            trend.forEachIndexed { i, bar ->
                val h = (bar.heightPercent / 100.0).toFloat() * size.height
                drawRoundRect(
                    color.copy(alpha = 0.35f + 0.65f * (bar.heightPercent / 100.0).toFloat()),
                    topLeft = Offset(i * (w + gap), size.height - h),
                    size = Size(w, h),
                    cornerRadius = CornerRadius(minOf(w / 2, 4.dp.toPx())),
                )
            }
        }
        if (trend.size >= 2) {
            Row(Modifier.fillMaxWidth()) {
                Text(Format.time(trend.first().time), style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                Box(Modifier.weight(1f))
                Text(Format.time(trend.last().time), style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
            }
        }
    }
}

/** Model pollen of Open-Meteo (outside Switzerland). */
@Composable
private fun ModelPollen(model: AirCardModel) {
    Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
        Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            Icon(Icons.Rounded.LocalFlorist, null, Modifier.size(22.dp), tint = IconTone.FLOWER.current)
            Text("Pollen", style = MaterialTheme.typography.titleSmall)
            MutedText("Modell")
        }
        TileGrid(columns = 3, count = model.pollen.size) { i ->
            val row = model.pollen[i]
            NestedTile(fill = row.level.tone.fill) {
                Text(row.name, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurface.copy(alpha = 0.75f))
                Text(row.level.label, style = MaterialTheme.typography.bodyLarge, fontWeight = FontWeight.Medium)
            }
        }
    }
}

/** Small round dot in a level colour. */
@Composable
fun LevelDot(tone: ScaleTone, modifier: Modifier = Modifier) {
    Box(modifier.size(10.dp).background(tone.bar, RoundedCornerShape(5.dp)))
}
