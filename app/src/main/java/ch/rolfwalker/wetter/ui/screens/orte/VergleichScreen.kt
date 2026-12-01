package ch.rolfwalker.wetter.ui.screens.orte

import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.platform.LocalConfiguration
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import ch.rolfwalker.wetter.WetterApp
import ch.rolfwalker.wetter.core.api.Http
import ch.rolfwalker.wetter.core.api.WeatherApi
import ch.rolfwalker.wetter.core.logic.PlaceSummary
import ch.rolfwalker.wetter.core.logic.WMO
import ch.rolfwalker.wetter.core.model.Place
import ch.rolfwalker.wetter.core.model.WeatherBundle
import ch.rolfwalker.wetter.core.store.PlaceStore
import ch.rolfwalker.wetter.ui.screens.mehr.tone
import ch.rolfwalker.wetter.ui.screens.mehr.vector
import ch.rolfwalker.wetter.ui.screens.topics.ChipFlow
import ch.rolfwalker.wetter.ui.screens.topics.MutedText
import ch.rolfwalker.wetter.ui.screens.topics.PlaceChip
import ch.rolfwalker.wetter.ui.theme.WxDimens
import ch.rolfwalker.wetter.ui.theme.WxPanel
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Job
import kotlinx.coroutines.launch

/** One side of the comparison. */
data class VergleichSlot(
    val place: Place? = null,
    val bundle: WeatherBundle? = null,
    val error: String? = null,
    val loading: Boolean = false,
)

/** Two places side by side: Ort A defaults to the current place, Ort B to the first other favourite. */
class VergleichModel {
    var left by mutableStateOf(VergleichSlot())
        private set
    var right by mutableStateOf(VergleichSlot())
        private set
    private val jobs = HashMap<Boolean, Job>()

    fun fillDefaults(scope: CoroutineScope, current: Place, favorites: List<Place>) {
        if (left.place == null) select(scope, current, isLeft = true)
        if (right.place == null) {
            favorites.firstOrNull { !PlaceStore.samePlace(it, current) }?.let { select(scope, it, isLeft = false) }
        }
    }

    fun select(scope: CoroutineScope, place: Place, isLeft: Boolean) {
        jobs[isLeft]?.cancel()
        set(VergleichSlot(place = place, loading = true), isLeft)
        jobs[isLeft] = scope.launch {
            try {
                val bundle = WeatherApi.fetchWeatherHero(place)
                set(VergleichSlot(place = place, bundle = bundle), isLeft)
            } catch (e: Exception) {
                if (Http.isCancellation(e)) throw e
                set(VergleichSlot(place = place, error = "Wetterdaten konnten nicht geladen werden."), isLeft)
            }
        }
    }

    private fun set(slot: VergleichSlot, isLeft: Boolean) {
        if (isLeft) left = slot else right = slot
    }
}

/** Vergleich page (iOS `VergleichPage`). */
@Composable
fun VergleichScreen() {
    val store = WetterApp.instance.weatherStore
    val scope = rememberCoroutineScope()
    val model = remember { VergleichModel() }
    val wide = LocalConfiguration.current.screenWidthDp >= 840

    LaunchedEffect(store.place.key, store.favorites) { model.fillDefaults(scope, store.place, store.favorites) }

    Column(
        Modifier
            .fillMaxSize()
            .verticalScroll(rememberScrollState())
            .padding(horizontal = WxDimens.gutter, vertical = 12.dp),
        verticalArrangement = Arrangement.spacedBy(WxDimens.cardGap),
    ) {
        Text("Vergleich", style = MaterialTheme.typography.headlineMedium, modifier = Modifier.padding(bottom = 4.dp))
        if (wide) {
            Row(horizontalArrangement = Arrangement.spacedBy(WxDimens.cardGap), verticalAlignment = Alignment.Top) {
                Column(Modifier.weight(1f)) { SlotColumn("Ort A", model.left, store.favorites) { model.select(scope, it, true) } }
                Column(Modifier.weight(1f)) { SlotColumn("Ort B", model.right, store.favorites) { model.select(scope, it, false) } }
            }
        } else {
            SlotColumn("Ort A", model.left, store.favorites) { model.select(scope, it, true) }
            SlotColumn("Ort B", model.right, store.favorites) { model.select(scope, it, false) }
        }
    }
}

@Composable
private fun SlotColumn(title: String, slot: VergleichSlot, favorites: List<Place>, onSelect: (Place) -> Unit) {
    WxPanel {
        Text(title, style = MaterialTheme.typography.titleMedium)
        PlaceSearchField(placeholder = "Ort suchen", onSelect = onSelect)
        if (favorites.isNotEmpty()) {
            ChipFlow {
                favorites.forEach { fav ->
                    PlaceChip(fav.name, slot.place?.let { PlaceStore.samePlace(it, fav) } ?: false, { onSelect(fav) })
                }
            }
        }
        val place = slot.place
        val bundle = slot.bundle
        when {
            place != null && bundle != null -> Summary(PlaceSummary.of(bundle, place.name), place)
            slot.loading -> MutedText("Wetter wird geladen…")
            slot.error != null -> MutedText(slot.error)
            else -> MutedText("Ort wählen — Favorit oder Suche.")
        }
    }
}

@Composable
private fun Summary(summary: PlaceSummary, place: Place) {
    val store = WetterApp.instance.weatherStore
    val active = PlaceStore.samePlace(store.place, place)
    Column(
        Modifier
            .fillMaxWidth()
            .clip(RoundedCornerShape(WxDimens.tileRadius))
            .clickable(enabled = !active, role = Role.Button) { store.select(place, recent = false) }
            .padding(vertical = 8.dp),
        verticalArrangement = Arrangement.spacedBy(4.dp),
    ) {
        Text(summary.name, style = MaterialTheme.typography.titleLarge)
        Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(12.dp)) {
            Text(summary.temperature, fontSize = 36.sp, fontWeight = FontWeight.Light)
            val mood = WMO.mood(summary.code, summary.isDay)
            Icon(summary.glyph.vector, summary.conditionLabel, Modifier.size(48.dp), tint = mood.tone.current)
        }
        Text(summary.conditionLabel, style = MaterialTheme.typography.bodyLarge)
        summary.stationLine?.let { MutedText(it) }
        summary.rainLine?.let { Text(it, style = MaterialTheme.typography.bodyMedium) }
        MutedText(summary.sourceLine)
        Text(
            if (active) "Wird auf Jetzt angezeigt" else "Auf Jetzt anzeigen",
            style = MaterialTheme.typography.bodyMedium,
            color = MaterialTheme.colorScheme.primary,
            modifier = Modifier.padding(top = 8.dp),
        )
    }
}
