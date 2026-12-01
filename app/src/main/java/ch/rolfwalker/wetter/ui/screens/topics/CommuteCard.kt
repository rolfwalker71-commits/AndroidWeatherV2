package ch.rolfwalker.wetter.ui.screens.topics

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Train
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import ch.rolfwalker.wetter.WetterApp
import ch.rolfwalker.wetter.core.logic.CommuteSummary
import ch.rolfwalker.wetter.core.model.Place
import ch.rolfwalker.wetter.core.store.PlaceStore
import ch.rolfwalker.wetter.ui.screens.orte.PlaceSearchField
import ch.rolfwalker.wetter.ui.theme.IconTone
import ch.rolfwalker.wetter.ui.theme.WxCardTitle
import ch.rolfwalker.wetter.ui.theme.WxPanel

/** "Pendeln": weather at the start and at a destination (iOS `CommuteCard`). */
@Composable
fun CommuteCard() {
    val store = WetterApp.instance.weatherStore
    val commute = WetterApp.instance.commuteStore
    val destination = commute.destination

    LaunchedEffect(store.place.key, destination?.let { PlaceStore.favoriteKey(it) }) {
        if (commute.destination != null) commute.load(store.place)
    }

    fun choose(place: Place) {
        if (PlaceStore.samePlace(place, store.place)) return
        commute.updateDestination(place)
    }

    WxPanel {
        WxCardTitle("Pendeln", Icons.Rounded.Train, IconTone.WEEK, subtitle = "Wetter am Start und am Ziel — Favoriten oder Suche")
        if (store.favorites.isNotEmpty()) {
            ChipFlow {
                store.favorites.forEach { place ->
                    PlaceChip(place.name, destination?.let { PlaceStore.samePlace(place, it) } ?: false, { choose(place) })
                }
            }
        }
        PlaceSearchField(placeholder = "Zielort suchen", onSelect = { commute.updateDestination(it) })
        val bundle = store.bundle
        if (destination != null && bundle != null) {
            val summary = CommuteSummary.of(bundle, destination, commute.bundle, commute.loading)
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                Endpoint("Start", summary.startName, summary.startTemperature, Modifier.weight(1f))
                Endpoint("Ziel", summary.destinationName, summary.destinationTemperature, Modifier.weight(1f))
            }
            summary.hint?.let { Text(it, style = MaterialTheme.typography.bodyMedium) }
            TextButton(onClick = { commute.clear() }) { Text("Ziel entfernen") }
        }
        commute.error?.let { MutedText(it) }
    }
}

@Composable
private fun Endpoint(label: String, name: String, temperature: String, modifier: Modifier) {
    Column(
        modifier
            .background(MaterialTheme.colorScheme.surfaceContainerHigh, RoundedCornerShape(20.dp))
            .padding(12.dp),
    ) {
        Text(label, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
        Text(name, style = MaterialTheme.typography.bodyLarge, fontWeight = FontWeight.Medium)
        Text(temperature, style = MaterialTheme.typography.bodyLarge)
    }
}

