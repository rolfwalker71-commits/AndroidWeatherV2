package ch.rolfwalker.wetter.ui.screens.radar

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Add
import androidx.compose.material.icons.rounded.Pause
import androidx.compose.material.icons.rounded.PlayArrow
import androidx.compose.material.icons.rounded.Radar
import androidx.compose.material.icons.rounded.Remove
import androidx.compose.material3.FilledTonalButton
import androidx.compose.material3.FilledTonalIconButton
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Slider
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalConfiguration
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.semantics.stateDescription
import androidx.compose.ui.unit.dp
import ch.rolfwalker.wetter.WetterApp
import ch.rolfwalker.wetter.core.api.RadarApi
import ch.rolfwalker.wetter.core.logic.Format
import ch.rolfwalker.wetter.core.logic.WMO
import ch.rolfwalker.wetter.core.model.ForecastCurrent
import ch.rolfwalker.wetter.core.model.WindUnit
import ch.rolfwalker.wetter.ui.screens.mehr.vector
import ch.rolfwalker.wetter.ui.screens.topics.ChipFlow
import ch.rolfwalker.wetter.ui.screens.topics.MutedText
import ch.rolfwalker.wetter.ui.screens.topics.PlaceChip
import ch.rolfwalker.wetter.ui.theme.IconTone
import ch.rolfwalker.wetter.ui.theme.LocalWx
import ch.rolfwalker.wetter.ui.theme.WxCardTitle
import ch.rolfwalker.wetter.ui.theme.WxDimens
import ch.rolfwalker.wetter.ui.theme.WxPanel
import kotlin.math.roundToInt

private val LEGEND = listOf(51 to "leicht", 63 to "mässig", 65 to "stark", 73 to "Schnee")
private val LEGEND_COLORS = listOf(Color(0xFF81D4FA), Color(0xFF43A047), Color(0xFFE53935), Color(0xFFF8FAFC))

/** Wetterradar (iOS `RadarPage`): layer chips, the map, time scrubber with play/pause, legend and notes. */
@Composable
fun RadarScreen() {
    val store = WetterApp.instance.weatherStore
    val settings = WetterApp.instance.settings
    val dark = LocalWx.current.isDark
    val wide = LocalConfiguration.current.screenWidthDp >= 840
    val model = remember { RadarModel() }
    val controller = remember { RadarMapController() }
    val scope = rememberCoroutineScope()

    LaunchedEffect(Unit) { model.keepCatalogFresh() }
    LaunchedEffect(Unit) { model.runPlayback() }
    DisposableEffect(Unit) { onDispose { model.stop() } }

    Column(
        Modifier
            .fillMaxSize()
            .verticalScroll(rememberScrollState())
            .padding(horizontal = WxDimens.gutter, vertical = 12.dp),
    ) {
        WxPanel {
            WxCardTitle(
                "Wetterradar", Icons.Rounded.Radar, IconTone.RAIN,
                subtitle = if (model.lightningStatus == RadarModel.LightningStatus.DOWN) "Regen und Wind"
                else "Regen und Wind, Blitz von EUMETSAT MTG Lightning Imager",
            )
            LayerChips(model)
            model.mapError?.let { MutedText(it) }

            val state = RadarMapState(
                place = store.place,
                dark = dark,
                host = model.host,
                rainFrame = if (model.showRain) model.activeFrame else null,
                nextRainFrame = if (model.showRain && model.playing) model.nextFrame else null,
                infraredFrame = if (model.showInfrared) model.infraredFrame else null,
                showLightning = model.lightningVisible,
                showWind = model.showWind,
                showCape = model.showCape,
                windPoints = model.windPoints,
            )
            Box(
                Modifier
                    .fillMaxWidth()
                    .height(if (wide) 512.dp else 352.dp)
                    .clip(RoundedCornerShape(WxDimens.tileRadius))
                    .background(MaterialTheme.colorScheme.surfaceContainerHigh)
                    .semantics { contentDescription = "Wetterradar-Karte" },
            ) {
                RadarMap(
                    state = state,
                    controller = controller,
                    onBounds = { model.scheduleWind(scope, it) },
                    onLightningTile = { model.lightningTile(it) },
                    modifier = Modifier.fillMaxSize(),
                )
                ZoomControl(controller, Modifier.align(Alignment.TopStart).padding(12.dp))
                Attribution(Modifier.align(Alignment.BottomEnd))
            }
            Scrubber(model)
            Controls(model, wide)
            Legend()
            Notes(model, store.bundle?.current, store.bundle?.hours?.firstOrNull()?.cape, settings.windUnit)
        }
    }
}

@Composable
private fun LayerChips(model: RadarModel) {
    ChipFlow(Modifier.semantics { contentDescription = "Kartenlayer" }) {
        PlaceChip("Regen", model.showRain, { model.showRain = !model.showRain })
        PlaceChip("Wind", model.showWind, { model.showWind = !model.showWind })
        PlaceChip("Infrarot", model.showInfrared, { model.showInfrared = !model.showInfrared })
        PlaceChip("CAPE", model.showCape, { model.showCape = !model.showCape })
        if (model.lightningStatus != RadarModel.LightningStatus.DOWN) {
            PlaceChip("Blitz", model.showLightning, { model.showLightning = !model.showLightning })
        }
    }
}

@Composable
private fun ZoomControl(controller: RadarMapController, modifier: Modifier) {
    Surface(modifier.width(44.dp), shape = RoundedCornerShape(14.dp), color = MaterialTheme.colorScheme.surface.copy(alpha = 0.88f), shadowElevation = 2.dp) {
        Column {
            IconButton(onClick = { controller.zoom(1) }) { Icon(Icons.Rounded.Add, contentDescription = "Vergrössern") }
            HorizontalDivider(color = MaterialTheme.colorScheme.outlineVariant)
            IconButton(onClick = { controller.zoom(-1) }) { Icon(Icons.Rounded.Remove, contentDescription = "Verkleinern") }
        }
    }
}

@Composable
private fun Attribution(modifier: Modifier) {
    Text(
        "© OpenStreetMap-Mitwirkende · Radar RainViewer · Blitz EUMETSAT MTG LI",
        style = MaterialTheme.typography.labelSmall,
        color = MaterialTheme.colorScheme.onSurfaceVariant,
        modifier = modifier
            .background(MaterialTheme.colorScheme.surface.copy(alpha = 0.75f), RoundedCornerShape(topStart = 8.dp))
            .padding(horizontal = 8.dp, vertical = 3.dp),
    )
}

@Composable
private fun Scrubber(model: RadarModel) {
    val count = model.frames.size
    Column(verticalArrangement = Arrangement.spacedBy(2.dp)) {
        Slider(
            value = model.frameIndex.toFloat(),
            onValueChange = { model.scrub(it.roundToInt()) },
            valueRange = 0f..maxOf(1, count - 1).toFloat(),
            steps = maxOf(0, count - 2),
            enabled = count >= 2,
            modifier = Modifier.semantics {
                contentDescription = "Radarzeit, halten und ziehen"
                stateDescription = model.frameLabel
            },
        )
        val ticks = model.ticks
        if (ticks.size > 1) {
            Row(Modifier.fillMaxWidth().padding(horizontal = 2.dp), horizontalArrangement = Arrangement.SpaceBetween) {
                ticks.forEach {
                    Text(RadarApi.formatTime(it.time), style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                }
            }
        }
    }
}

@Composable
private fun Controls(model: RadarModel, wide: Boolean) {
    val actions: @Composable () -> Unit = {
        Row(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalAlignment = Alignment.CenterVertically) {
            FilledTonalIconButton(onClick = { model.playing = !model.playing }, enabled = model.frames.size >= 2) {
                Icon(
                    if (model.playing) Icons.Rounded.Pause else Icons.Rounded.PlayArrow,
                    contentDescription = if (model.playing) "Animation anhalten" else "Animation abspielen",
                )
            }
            FilledTonalButton(onClick = { model.jumpToNow() }, enabled = model.frames.isNotEmpty()) { Text("Jetzt") }
        }
    }
    val info: @Composable () -> Unit = {
        Column(Modifier.horizontalScroll(rememberScrollState())) {
            Text(model.frameLabel, style = MaterialTheme.typography.bodyMedium, maxLines = 1)
            if (model.rangeLabel.isNotEmpty()) {
                Text(model.rangeLabel, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant, maxLines = 1)
            }
        }
    }
    if (wide) {
        Row(horizontalArrangement = Arrangement.spacedBy(16.dp), verticalAlignment = Alignment.CenterVertically) { actions(); info() }
    } else {
        Column(verticalArrangement = Arrangement.spacedBy(8.dp)) { actions(); info() }
    }
}

@Composable
private fun Legend() {
    ChipFlow(Modifier.semantics(mergeDescendants = true) { contentDescription = "Radar-Legende: leicht, mässig, stark, Schnee" }) {
        LEGEND.forEachIndexed { index, (code, label) ->
            Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(3.dp)) {
                val glyph = WMO.glyph(code, true)
                Icon(glyph.vector, null, Modifier.size(14.dp), tint = if (code == 73) IconTone.SNOW.current else IconTone.RAIN.current)
                Box(
                    Modifier
                        .size(8.dp)
                        .background(LEGEND_COLORS[index], CircleShape)
                        .then(if (index == 3) Modifier.border(1.dp, Color(0xFF90CAF9), CircleShape) else Modifier),
                )
                Text(label, style = MaterialTheme.typography.labelMedium)
            }
        }
    }
}

@Composable
private fun Notes(model: RadarModel, current: ForecastCurrent?, cape: Double?, unit: WindUnit) {
    Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
        if (model.lightningStatus == RadarModel.LightningStatus.DOWN) {
            MutedText("Blitzschicht ausgeblendet — EUMETSAT-Feed nicht erreichbar.")
        } else if (model.showLightning) {
            MutedText("Blitz: EUMETSAT MTG Lightning Imager (akkumulierte Flash-Fläche).")
        }
        if (current != null) {
            var line = "Wind vor Ort ${Format.wind(current.windSpeed, unit)} aus ${Format.windDirection(current.windDirection)}"
            line += " · Böen ${Format.wind(current.windGusts, unit)}"
            if (model.windPoints.isNotEmpty()) line += " · ${model.windPoints.size} Windpfeile im Ausschnitt"
            MutedText(line)
        }
        if (cape != null) MutedText("CAPE ${Format.plain(Format.jsRound(cape))} J/kg · Modell")
    }
}
