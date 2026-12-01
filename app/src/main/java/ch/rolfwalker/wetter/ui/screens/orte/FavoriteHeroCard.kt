package ch.rolfwalker.wetter.ui.screens.orte

import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Bedtime
import androidx.compose.material.icons.rounded.Star
import androidx.compose.material.icons.rounded.StarBorder
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.material3.LocalContentColor
import ch.rolfwalker.wetter.WetterApp
import ch.rolfwalker.wetter.core.logic.CurrentHeroModel
import ch.rolfwalker.wetter.core.model.Place
import ch.rolfwalker.wetter.core.model.WeatherBundle
import ch.rolfwalker.wetter.core.store.PlaceStore
import ch.rolfwalker.wetter.ui.screens.mehr.vector
import ch.rolfwalker.wetter.ui.theme.LocalWx
import ch.rolfwalker.wetter.ui.theme.SkyBackdrop
import ch.rolfwalker.wetter.ui.theme.WxDimens
import ch.rolfwalker.wetter.ui.theme.accent
import ch.rolfwalker.wetter.ui.theme.ink

/**
 * Lean hero of the Favoriten page (iOS `FavoriteHeroCard`): sky of the place with name, temperature, insight
 * lines, moon line, today's range and the star that removes the favourite. Tapping the card opens Jetzt.
 */
@Composable
fun FavoriteHeroCard(place: Place, bundle: WeatherBundle, onOpen: () -> Unit) {
    val store = WetterApp.instance.weatherStore
    val settings = WetterApp.instance.settings
    val model = CurrentHeroModel.of(
        bundle, place, settings.windUnit,
        stale = store.stale && PlaceStore.samePlace(store.place, place),
        offline = store.isOffline, lean = true, now = store.now,
    )
    val scene = model.scene
    val ink = scene.ink
    val dark = LocalWx.current.isDark
    Box(
        Modifier
            .fillMaxWidth()
            .clip(RoundedCornerShape(WxDimens.panelRadius))
            .clickable(role = Role.Button, onClickLabel = "Jetzt öffnen", onClick = onOpen)
            .semantics(mergeDescendants = false) { contentDescription = "Jetzt-Details für ${place.name}" },
    ) {
        SkyBackdrop(scene, dark, Modifier.matchParentSize())
        CompositionLocalProvider(LocalContentColor provides ink) {
            Column(Modifier.padding(WxDimens.panelPadding), verticalArrangement = Arrangement.spacedBy(12.dp)) {
                Row(verticalAlignment = Alignment.Top, horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                    Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(2.dp)) {
                        Text(model.refreshStatus, style = MaterialTheme.typography.bodySmall, color = ink.copy(alpha = 0.75f))
                        Text(model.placeName, style = MaterialTheme.typography.headlineSmall, fontWeight = FontWeight.SemiBold, maxLines = 2, overflow = TextOverflow.Ellipsis)
                        Text(model.placeLabel, style = MaterialTheme.typography.bodySmall, color = ink.copy(alpha = 0.75f))
                    }
                    Icon(model.glyph.vector, contentDescription = model.conditionLabel, Modifier.size(48.dp), tint = scene.accent)
                }
                Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                    Text(model.temperature, fontSize = 56.sp, fontWeight = FontWeight.Light, maxLines = 1)
                    Column {
                        Text(model.conditionLabel, style = MaterialTheme.typography.titleMedium)
                        Text(model.feelsLike, style = MaterialTheme.typography.bodySmall, color = ink.copy(alpha = 0.75f))
                    }
                }
                model.stationLine?.let { Text(it, style = MaterialTheme.typography.bodySmall, color = ink.copy(alpha = 0.75f)) }
                if (model.insight != null || model.clothing != null) {
                    Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
                        model.insight?.let { Text(it, style = MaterialTheme.typography.bodyMedium, fontWeight = FontWeight.Medium) }
                        model.clothing?.let { Text(it, style = MaterialTheme.typography.bodyMedium) }
                    }
                }
                model.moon?.let { moon ->
                    Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        Icon(Icons.Rounded.Bedtime, null, Modifier.size(18.dp))
                        Text(
                            "${moon.label} · ${moon.timesLine}",
                            style = MaterialTheme.typography.bodySmall,
                        )
                    }
                }
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Text(model.todayRange ?: "", style = MaterialTheme.typography.bodySmall, color = ink.copy(alpha = 0.75f), modifier = Modifier.weight(1f))
                    val favored = store.isFavorite(place)
                    IconButton(onClick = { store.toggleFavorite(place) }) {
                        Icon(
                            if (favored) Icons.Rounded.Star else Icons.Rounded.StarBorder,
                            contentDescription = if (favored) "Favorit entfernen" else "Als Favorit speichern",
                            tint = ink,
                        )
                    }
                }
            }
        }
    }
}
