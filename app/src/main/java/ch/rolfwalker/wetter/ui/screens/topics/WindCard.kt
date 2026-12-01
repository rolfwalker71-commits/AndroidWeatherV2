package ch.rolfwalker.wetter.ui.screens.topics

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Air
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import ch.rolfwalker.wetter.WetterApp
import ch.rolfwalker.wetter.core.logic.WindCardModel
import ch.rolfwalker.wetter.core.logic.WindSituation
import ch.rolfwalker.wetter.ui.theme.IconTone
import ch.rolfwalker.wetter.ui.theme.WxCardTitle
import ch.rolfwalker.wetter.ui.theme.WxPanel

/** "Wind jetzt" (iOS `WindCard`): current wind, gusts, CAPE, tiles and the regional wind name. */
@Composable
fun WindCard() {
    val store = WetterApp.instance.weatherStore
    val bundle = store.bundle ?: return
    val model = WindCardModel.of(bundle, WetterApp.instance.settings.windUnit)
    val named = WindSituation.namedWind(store.place, bundle)
    WxPanel {
        WxCardTitle("Wind jetzt", Icons.Rounded.Air, IconTone.WIND)
        Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
            Text(model.speed, fontSize = 30.sp, fontWeight = FontWeight.SemiBold)
            MutedText(model.detail)
            model.capeLine?.let { Text(it, style = MaterialTheme.typography.bodyMedium) }
        }
        if (model.tiles.isNotEmpty()) {
            TileGrid(columns = 2, count = model.tiles.size) { i ->
                val tile = model.tiles[i]
                NestedTile {
                    MutedText(tile.label)
                    Text(tile.value, style = MaterialTheme.typography.bodyLarge, fontWeight = FontWeight.Medium)
                }
            }
        }
        NestedTile {
            MutedText("Regionaler Wind")
            Text(named.name, style = MaterialTheme.typography.bodyLarge, fontWeight = FontWeight.Medium)
            MutedText(named.detail)
            MutedText("Einschätzung: ${named.confidence.label}")
        }
    }
}
