package ch.rolfwalker.wetter.ui.screens.woche

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.padding
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Air
import androidx.compose.material.icons.rounded.WaterDrop
import androidx.compose.material.icons.rounded.WbSunny
import androidx.compose.material.icons.rounded.WbTwilight
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import ch.rolfwalker.wetter.WetterApp
import ch.rolfwalker.wetter.core.logic.DayDetailModel
import ch.rolfwalker.wetter.core.model.DayPoint
import ch.rolfwalker.wetter.ui.components.ChipRow
import ch.rolfwalker.wetter.ui.components.DetailTile
import ch.rolfwalker.wetter.ui.components.HourList
import ch.rolfwalker.wetter.ui.components.PlaceBadge
import ch.rolfwalker.wetter.ui.components.TileGrid
import ch.rolfwalker.wetter.ui.components.WeatherIcon
import ch.rolfwalker.wetter.ui.components.WxChip
import ch.rolfwalker.wetter.ui.components.WxSheet

/**
 * Day detail (`DayDetail.svelte`) on the sky of that day: day picker, figures and the hourly course.
 * [onSelect] switches to another day (chips), [onDismiss] closes the sheet.
 */
@Composable
fun DayDetailSheet(day: DayPoint, onSelect: (DayPoint) -> Unit, onDismiss: () -> Unit) {
    val store = WetterApp.instance.weatherStore
    val settings = WetterApp.instance.settings
    val bundle = store.bundle ?: return
    val model = DayDetailModel.of(day, bundle, settings.windUnit)
    WxSheet(title = model.title, onDismiss = onDismiss, scene = model.scene) {
        PlaceBadge(showsReturn = false, onSky = true, modifier = Modifier.padding(bottom = 10.dp))
        Text(model.dateLabel, style = MaterialTheme.typography.bodyMedium, modifier = Modifier.alpha(0.78f).padding(bottom = 6.dp))
        ChipRow(Modifier.padding(bottom = 16.dp).semantics { contentDescription = "Tag wählen" }) {
            model.dayChips.forEach { chip ->
                WxChip(chip.label, chip.date == day.date, onClick = {
                    bundle.days.firstOrNull { it.date == chip.date }?.let(onSelect)
                }, onSky = true)
            }
        }
        Row(
            Modifier.padding(bottom = 16.dp).clearAndSetSemantics { contentDescription = "${model.wmoLabel}, ${model.range}" },
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(12.dp),
        ) {
            WeatherIcon(model.glyph, size = 56.dp, onSky = true)
            Text(model.range, fontSize = 36.sp, fontWeight = FontWeight.Light)
        }
        val tiles = buildList {
            add(Triple("Niederschlag", model.precipitation, Icons.Rounded.WaterDrop))
            add(Triple("Wind max", model.windMax, Icons.Rounded.Air))
            model.uv?.let { add(Triple("UV-Index", it.value, Icons.Rounded.WbSunny)) }
            add(Triple("Sonne", model.sun, Icons.Rounded.WbTwilight))
        }
        TileGrid(tiles, columns = 2, modifier = Modifier.padding(bottom = 20.dp)) { (title, value, icon), mod ->
            DetailTile(title, value, mod, icon = icon, onSky = true)
        }
        Text(
            "Stundenverlauf",
            style = MaterialTheme.typography.titleSmall,
            modifier = Modifier.padding(bottom = 8.dp).semantics { heading() },
        )
        if (model.hourList.isEmpty) {
            Text("Stundenverlauf nach der nächsten Aktualisierung verfügbar.", style = MaterialTheme.typography.bodyMedium, modifier = Modifier.alpha(0.78f))
        } else {
            HourList(model.hourList, settings.windUnit, onSky = true)
        }
        Spacer(Modifier.padding(4.dp))
    }
}

