package ch.rolfwalker.wetter.ui.screens.orte

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.StarBorder
import androidx.compose.material3.Icon
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import ch.rolfwalker.wetter.WetterApp
import ch.rolfwalker.wetter.core.model.Place
import ch.rolfwalker.wetter.core.store.PlaceStore
import ch.rolfwalker.wetter.ui.screens.topics.MutedText
import ch.rolfwalker.wetter.ui.theme.IconTone
import ch.rolfwalker.wetter.ui.theme.WxDimens
import ch.rolfwalker.wetter.ui.theme.WxPanel

/** Favoriten page (iOS `FavoritenPage`). [onOpenPlace] is called after a favourite was made the active place. */
@Composable
fun FavoritenScreen(onOpenPlace: () -> Unit) {
    val store = WetterApp.instance.weatherStore
    val signature = store.favorites.joinToString("|") { PlaceStore.favoriteKey(it) }

    LaunchedEffect(signature) {
        if (signature.isNotEmpty()) store.loadFavoriteHeroes()
    }

    Column(
        Modifier
            .fillMaxSize()
            .verticalScroll(rememberScrollState())
            .padding(horizontal = WxDimens.gutter, vertical = 12.dp),
        verticalArrangement = Arrangement.spacedBy(WxDimens.cardGap),
    ) {
        Text("Favoriten", style = MaterialTheme.typography.headlineMedium, modifier = Modifier.padding(bottom = 4.dp))
        if (store.favorites.isEmpty()) {
            EmptyState()
        } else {
            store.favorites.forEach { place ->
                val key = PlaceStore.favoriteKey(place)
                val bundle = store.favoriteBundles[key]
                if (bundle != null && PlaceStore.samePlace(bundle.place, place)) {
                    FavoriteHeroCard(place, bundle) {
                        store.select(place, recent = false)
                        onOpenPlace()
                    }
                } else {
                    Placeholder(place, store.favoriteErrors[key])
                }
            }
        }
    }
}

@Composable
private fun EmptyState() {
    WxPanel(padding = 24.dp) {
        Row(horizontalArrangement = Arrangement.spacedBy(16.dp), verticalAlignment = Alignment.Top) {
            Box(
                Modifier.size(48.dp).background(MaterialTheme.colorScheme.surfaceContainerHigh, CircleShape),
                contentAlignment = Alignment.Center,
            ) { Icon(Icons.Rounded.StarBorder, null, tint = IconTone.STAR.current) }
            Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                Text("Keine Favoriten", style = MaterialTheme.typography.titleLarge)
                MutedText("Noch keine Orte gespeichert. Öffne Jetzt und tippe auf den Stern unten rechts in der Hauptkarte.")
            }
        }
    }
}

@Composable
private fun Placeholder(place: Place, error: String?) {
    WxPanel {
        Text(place.name, style = MaterialTheme.typography.headlineSmall)
        MutedText(error ?: "Wetter wird geladen…")
        if (error == null) {
            LinearProgressIndicator(Modifier.fillMaxWidth().height(4.dp).padding(top = 0.dp))
            Box(Modifier.fillMaxWidth().height(72.dp).background(MaterialTheme.colorScheme.surfaceContainerHigh, RoundedCornerShape(WxDimens.tileRadius)))
        }
    }
}
