package ch.rolfwalker.wetter.ui.screens.topics

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Bedtime
import androidx.compose.material.icons.rounded.Dashboard
import androidx.compose.material.icons.rounded.Park
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import ch.rolfwalker.wetter.WetterApp
import ch.rolfwalker.wetter.core.logic.AppIconName
import ch.rolfwalker.wetter.core.logic.Comfort
import ch.rolfwalker.wetter.core.logic.Insights
import ch.rolfwalker.wetter.core.logic.Lifestyle
import ch.rolfwalker.wetter.core.logic.MetricGridModel
import ch.rolfwalker.wetter.ui.screens.mehr.bar
import ch.rolfwalker.wetter.ui.screens.mehr.fill
import ch.rolfwalker.wetter.ui.screens.mehr.vector
import ch.rolfwalker.wetter.ui.theme.IconTone
import ch.rolfwalker.wetter.ui.theme.WxCardTitle
import ch.rolfwalker.wetter.ui.theme.WxDimens
import ch.rolfwalker.wetter.ui.theme.WxPanel

/** "Draussen": clothing line and perceived-temperature detail (iOS `LifestyleCard`). */
@Composable
fun LifestyleCard() {
    val bundle = WetterApp.instance.weatherStore.bundle ?: return
    val comfort = Comfort.advice(bundle)
    val clothing = Insights.clothingLine(bundle)
    if (clothing == null && comfort == null) return
    WxPanel {
        WxCardTitle("Draussen", Icons.Rounded.Park, IconTone.THERMO)
        clothing?.let { Text(it, style = MaterialTheme.typography.bodyLarge, fontWeight = FontWeight.Medium) }
        comfort?.let { MutedText(it.detail) }
    }
}

/** "Himmel": golden hour, stars and moon line (iOS `SkyCard`). */
@Composable
fun SkyCard() {
    val bundle = WetterApp.instance.weatherStore.bundle ?: return
    val sky = Lifestyle.skyWatch(bundle)
    WxPanel {
        WxCardTitle("Himmel", Icons.Rounded.Bedtime, IconTone.NIGHT)
        sky.goldenLabel?.let { Text(it, style = MaterialTheme.typography.bodyLarge, fontWeight = FontWeight.Medium) }
        Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
            sky.starsLabel?.let { MutedText(it) }
            MutedText(sky.moonLabel)
        }
    }
}

/** "Kennzahlen": UV, air quality, sun, rain and pressure tiles (iOS `MetricGridCard`). */
@Composable
fun MetricGridCard() {
    val tiles = MetricGridModel.of(WetterApp.instance.weatherStore.bundle).tiles
    if (tiles.isEmpty()) return
    WxPanel {
        WxCardTitle("Kennzahlen", Icons.Rounded.Dashboard, IconTone.CLOUD)
        val regular = tiles.filter { it.kind != MetricGridModel.Kind.PRESSURE }
        TileGrid(columns = 2, count = regular.size) { i -> MetricTile(regular[i]) }
        tiles.filter { it.kind == MetricGridModel.Kind.PRESSURE }.forEach { MetricTile(it) }
    }
}

@Composable
private fun MetricTile(tile: MetricGridModel.Tile) {
    val scale = tile.tone
    val iconColor = scale?.bar ?: iconTone(tile.icon).current
    val fill = scale?.fill ?: MaterialTheme.colorScheme.surfaceContainerHigh
    Column(
        Modifier
            .fillMaxWidth()
            .background(fill, RoundedCornerShape(WxDimens.tileRadius))
            .padding(12.dp),
        verticalArrangement = Arrangement.spacedBy(4.dp),
    ) {
        Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(6.dp)) {
            Icon(tile.icon.vector, null, Modifier.size(18.dp), tint = iconColor)
            Text(tile.title, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
        }
        Text(tile.value, style = MaterialTheme.typography.titleLarge)
        tile.subtitle?.let { sub ->
            Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(4.dp)) {
                tile.subtitleIcon?.let { Icon(it.vector, null, Modifier.size(14.dp), tint = iconTone(it).current) }
                Text(sub, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
            }
        }
    }
}

/** Glyph colour of the neutral tiles (`wx-icon-*` of `MetricGrid.svelte`). */
private fun iconTone(icon: AppIconName): IconTone = when (icon) {
    AppIconName.SUNRISE -> IconTone.SUN
    AppIconName.SUNSET -> IconTone.THERMO
    AppIconName.DROP -> IconTone.DROP
    else -> IconTone.CLOUD
}
