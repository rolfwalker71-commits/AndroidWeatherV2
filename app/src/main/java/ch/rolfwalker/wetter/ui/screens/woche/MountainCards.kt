package ch.rolfwalker.wetter.ui.screens.woche

import androidx.compose.foundation.Canvas
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.AcUnit
import androidx.compose.material.icons.rounded.Landscape
import androidx.compose.material.icons.rounded.Waves
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import ch.rolfwalker.wetter.WetterApp
import ch.rolfwalker.wetter.core.api.PushApi
import ch.rolfwalker.wetter.core.api.StationApi
import ch.rolfwalker.wetter.core.logic.AlpsCardModel
import ch.rolfwalker.wetter.core.logic.Format
import ch.rolfwalker.wetter.core.logic.LakesCardModel
import ch.rolfwalker.wetter.core.logic.PassesCardModel
import ch.rolfwalker.wetter.core.logic.WarningsLogic
import ch.rolfwalker.wetter.core.model.AvalancheBulletin
import ch.rolfwalker.wetter.core.model.HourPoint
import ch.rolfwalker.wetter.core.model.PassObservation
import ch.rolfwalker.wetter.core.model.WeatherBundle
import ch.rolfwalker.wetter.ui.components.NestedTile
import ch.rolfwalker.wetter.ui.components.TileGrid
import ch.rolfwalker.wetter.ui.components.WideBreakpoint
import ch.rolfwalker.wetter.ui.theme.IconTone
import ch.rolfwalker.wetter.ui.theme.LevelColors
import ch.rolfwalker.wetter.ui.theme.WxCardTitle
import ch.rolfwalker.wetter.ui.theme.WxPanel

// Mountain and lake cards of Woche, also the content of the Berge / Seen topic sheets. Parameterless: they read the
// active place and bundle from the store.

/** "Schneebericht" (`SnowBulletinCard.svelte`): SLF avalanche bulletin, hidden unless a level is available. */
@Composable
fun SnowBulletinCard() {
    val store = WetterApp.instance.weatherStore
    val place = store.place
    var bulletin by remember { mutableStateOf<AvalancheBulletin?>(null) }
    LaunchedEffect(place.key) {
        bulletin = null
        bulletin = PushApi.fetchAvalanche(place.latitude, place.longitude)
    }
    val shown = WarningsLogic.shownAvalanche(bulletin) ?: return
    WxPanel {
        WxCardTitle("Schneebericht", Icons.Rounded.AcUnit, IconTone.SNOW)
        Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
            Text(shown.source, style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
            Text(shown.label, style = MaterialTheme.typography.bodyLarge, fontWeight = FontWeight.Medium)
            if (shown.note.isNotEmpty()) {
                Text(shown.note, style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
            }
        }
    }
}

/** Derived snow figures of a bundle (`SnowTrendModel`); null when snow is not relevant. */
private class SnowTrend(val next24: Double, val next72: Double, val depthCm: Double?, val days: List<Pair<String, Double>>) {
    companion object {
        fun of(bundle: WeatherBundle): SnowTrend? {
            val all = bundle.allHours ?: bundle.hours
            val nowKey = bundle.current.time
            val upcoming = all.filter { it.time >= nowKey }
            fun sum(hours: List<HourPoint>) = hours.sumOf { it.snowfall ?: 0.0 }
            val depth = (upcoming.firstOrNull() ?: all.firstOrNull())?.snowDepth?.let { it * 100 }
            val days = bundle.days.take(7).map { d -> d.date to sum(all.filter { it.time.startsWith(d.date) }) }
            val onGround = (depth ?: 0.0) >= 1
            val expected = days.any { it.second >= 0.1 }
            if (!onGround && !expected) return null
            return SnowTrend(sum(upcoming.take(24)), sum(upcoming.take(72)), depth, days)
        }

        fun number(value: Double) = Format.intl(value, 1)
        fun cm(value: Double) = "${number(value)} cm"
    }
}

/**
 * Snow at a glance: new snow 24 h / 72 h, snow depth now and a 7-day bar chart of daily new snow. Only shown when
 * there is snow on the ground or snow is coming.
 */
@Composable
fun SnowTrendCard() {
    val store = WetterApp.instance.weatherStore
    val bundle = store.bundle ?: return
    val model = remember(bundle) { SnowTrend.of(bundle) } ?: return
    WxPanel {
        WxCardTitle("Schnee", Icons.Rounded.AcUnit, IconTone.SNOW, subtitle = "Neuschnee und Schneehöhe")
        val tiles = listOf(
            "Neuschnee 24 h" to SnowTrend.cm(model.next24),
            "Neuschnee 72 h" to SnowTrend.cm(model.next72),
            "Schneehöhe" to (model.depthCm?.let { SnowTrend.cm(it) } ?: "–"),
        )
        TileGrid(tiles, columns = 3) { (title, value), mod ->
            NestedTile(mod) {
                Text(title, style = MaterialTheme.typography.bodySmall, modifier = Modifier.alpha(0.75f))
                Text(value, style = MaterialTheme.typography.bodyLarge, fontWeight = FontWeight.SemiBold)
            }
        }
        Text("Neuschnee pro Tag", style = MaterialTheme.typography.bodyLarge, fontWeight = FontWeight.Medium)
        val top = maxOf(2.0, (model.days.maxOfOrNull { it.second } ?: 0.0) * 1.3)
        val bar = LevelColors.fair
        val spoken = model.days.joinToString(", ") { (d, cm) -> "${Format.weekday(d)} ${SnowTrend.cm(cm)}" }
        Row(Modifier.fillMaxWidth().semantics { contentDescription = "Neuschnee pro Tag: $spoken" }) {
            model.days.forEachIndexed { i, (date, cm) ->
                Column(Modifier.weight(1f), horizontalAlignment = Alignment.CenterHorizontally) {
                    Box(Modifier.height(16.dp)) {
                        if (cm >= 0.1) Text(SnowTrend.number(cm), fontSize = 10.sp, fontWeight = FontWeight.Medium, color = MaterialTheme.colorScheme.onSurfaceVariant)
                    }
                    Canvas(Modifier.fillMaxWidth(0.6f).height(96.dp)) {
                        val h = (size.height * (cm / top)).toFloat()
                        if (h > 0f) drawRoundRect(bar, Offset(0f, size.height - h), Size(size.width, h), CornerRadius(4.dp.toPx()))
                    }
                    Text(
                        if (i == 0) "Heute" else Format.weekday(date),
                        fontSize = 12.sp,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                        modifier = Modifier.padding(top = 4.dp),
                        maxLines = 1,
                    )
                }
            }
        }
        Text(
            "Open-Meteo, Neuschnee ab jetzt. Modellwerte für den Ort, nicht Stationsmessung.",
            style = MaterialTheme.typography.bodySmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
        )
    }
}

/** "Pässe" (`PassesCard.svelte`): SwissMetNet pass stations within 80 km, loaded per place. */
@Composable
fun PassesCard() {
    val store = WetterApp.instance.weatherStore
    val settings = WetterApp.instance.settings
    val place = store.place
    var passes by remember { mutableStateOf<List<PassObservation>?>(null) }
    LaunchedEffect(place.key) {
        passes = null
        passes = runCatching { StationApi.fetchPassObservations(place.latitude, place.longitude) }.getOrDefault(emptyList())
    }
    val list = passes ?: return
    if (list.isEmpty()) return
    val model = PassesCardModel.of(list, settings.windUnit)
    WxPanel {
        WxCardTitle("Pässe", Icons.Rounded.Landscape, IconTone.SNOW, subtitle = PassesCardModel.SUBTITLE)
        BoxWithConstraints {
            TileGrid(model.rows, columns = if (maxWidth >= WideBreakpoint / 2) 2 else 1) { row, mod ->
                NestedTile(mod) {
                    Text(row.name, style = MaterialTheme.typography.bodyLarge, fontWeight = FontWeight.Medium)
                    Text(row.distanceLine, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                    row.temperature?.let {
                        Text(it, style = MaterialTheme.typography.bodyLarge, fontWeight = FontWeight.SemiBold, modifier = Modifier.padding(top = 4.dp))
                    }
                    row.wind?.let { Text(it, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant) }
                    row.observedAt?.let {
                        Text(it, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant, modifier = Modifier.padding(top = 4.dp))
                    }
                }
            }
        }
    }
}

/** "Höhen" (`AlpsCard.svelte`): zero-degree level and Open-Meteo values at 800 / 1500 / 2500 m. */
@Composable
fun AlpsCard() {
    val store = WetterApp.instance.weatherStore
    val settings = WetterApp.instance.settings
    val bundle = store.bundle ?: return
    val model = AlpsCardModel.of(bundle, settings.windUnit)
    if (!model.visible) return
    WxPanel {
        WxCardTitle("Höhen", Icons.Rounded.AcUnit, IconTone.SNOW)
        model.snowLabel?.let { Text(it, style = MaterialTheme.typography.bodyMedium) }
        if (model.bands.isNotEmpty()) {
            TileGrid(model.bands, columns = 3) { band, mod ->
                NestedTile(mod) {
                    Text(band.title, style = MaterialTheme.typography.bodySmall, modifier = Modifier.alpha(0.75f))
                    band.temperature?.let { Text(it, style = MaterialTheme.typography.bodyLarge, fontWeight = FontWeight.SemiBold) }
                    band.wind?.let { Text(it, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant) }
                }
            }
            Text(
                "Open-Meteo für diese Höhen, nicht Stationsmessung.",
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
        }
    }
}

/** "Seen" (`LakesCard.svelte`): water temperature and wave height of the nearest lakes. */
@Composable
fun LakesCard() {
    val store = WetterApp.instance.weatherStore
    val bundle = store.bundle ?: return
    val model = LakesCardModel.of(bundle)
    if (!model.visible) return
    WxPanel {
        WxCardTitle("Seen", Icons.Rounded.Waves, IconTone.RAIN)
        BoxWithConstraints {
            TileGrid(model.lakes, columns = if (maxWidth >= WideBreakpoint / 2) 2 else 1) { lake, mod ->
                NestedTile(mod) {
                    Text(lake.name, style = MaterialTheme.typography.bodyLarge, fontWeight = FontWeight.Medium)
                    Text(lake.distance, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                    lake.waterTemp?.let {
                        Text(it, style = MaterialTheme.typography.bodyMedium, modifier = Modifier.padding(top = 8.dp))
                        lake.tempSource?.let { src -> Text(src, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant) }
                    }
                    lake.waves?.let { Text(it, style = MaterialTheme.typography.bodyMedium, modifier = Modifier.padding(top = 8.dp)) }
                }
            }
        }
    }
}
