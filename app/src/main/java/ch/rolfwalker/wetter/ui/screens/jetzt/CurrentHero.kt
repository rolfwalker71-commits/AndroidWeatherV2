package ch.rolfwalker.wetter.ui.screens.jetzt

import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.expandVertically
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.shrinkVertically
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Air
import androidx.compose.material.icons.rounded.ExpandMore
import androidx.compose.material.icons.rounded.Star
import androidx.compose.material.icons.rounded.StarOutline
import androidx.compose.material.icons.rounded.Umbrella
import androidx.compose.material.icons.rounded.WbTwilight
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.LocalContentColor
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.rotate
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.semantics.stateDescription
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import ch.rolfwalker.wetter.WetterApp
import ch.rolfwalker.wetter.core.logic.CurrentHeroModel
import ch.rolfwalker.wetter.core.model.Place
import ch.rolfwalker.wetter.core.model.WeatherBundle
import ch.rolfwalker.wetter.core.store.PlaceStore
import ch.rolfwalker.wetter.ui.components.MoonPhaseView
import ch.rolfwalker.wetter.ui.components.WeatherIcon
import ch.rolfwalker.wetter.ui.components.WideBreakpoint
import ch.rolfwalker.wetter.ui.theme.HeroTemperatureStyle
import ch.rolfwalker.wetter.ui.theme.LocalWx
import ch.rolfwalker.wetter.ui.theme.SkyBackdrop
import ch.rolfwalker.wetter.ui.theme.ink
import ch.rolfwalker.wetter.ui.theme.tileFill

/**
 * Weather hero (`CurrentHero.svelte`): the sky of the current weather with place, big temperature, insight lines,
 * the "Details" strip (remembered), today's range and the favourite star.
 *
 * Jetzt: `CurrentHero(onOpen = …)` shows the store's place. Favoriten: pass [bundle], [place], `lean = true`
 * (no now-details, moon line instead). A bundle that does not belong to [place] is never shown under its name.
 *
 * @param onOpen tap on the card (Jetzt: today's day sheet, Favoriten: open Jetzt); the star keeps its own action.
 */
@Composable
fun CurrentHero(
    modifier: Modifier = Modifier,
    bundle: WeatherBundle? = null,
    place: Place? = null,
    stale: Boolean? = null,
    offline: Boolean? = null,
    lean: Boolean = false,
    onOpen: (() -> Unit)? = null,
) {
    val store = WetterApp.instance.weatherStore
    val settings = WetterApp.instance.settings
    val shownPlace = place ?: store.place
    val shown = bundle ?: store.bundle ?: return
    if (!PlaceStore.samePlace(shown.place, shownPlace)) return
    val isStorePlace = PlaceStore.samePlace(store.place, shownPlace)
    val model = CurrentHeroModel.of(
        shown, shownPlace, settings.windUnit,
        stale = stale ?: store.stale, offline = offline ?: store.isOffline, lean = lean,
        proactivity = if (isStorePlace) store.proactivity else null, now = store.now,
    )
    val scene = model.scene
    val dark = LocalWx.current.isDark
    val shape = RoundedCornerShape(28.dp)
    BoxWithConstraints(modifier.fillMaxWidth()) {
        val wide = maxWidth >= WideBreakpoint * 0.75f
        Box(
            Modifier
                .fillMaxWidth()
                .clip(shape)
                .then(if (onOpen != null) Modifier.clickable(onClickLabel = if (lean) "Jetzt-Details für ${model.placeName}" else "Tagesdetail öffnen", onClick = onOpen) else Modifier),
        ) {
            SkyBackdrop(scene, dark, Modifier.matchParentSize())
            CompositionLocalProvider(LocalContentColor provides scene.ink) {
                Column(Modifier.fillMaxWidth().padding(20.dp), verticalArrangement = Arrangement.spacedBy(12.dp)) {
                    Header(model, wide)
                    Now(model, wide)
                    Meta(model, scene.tileFill)
                    model.details?.let { details ->
                        val open = settings.heroDetailsOpen ?: wide
                        Details(details, open, scene.tileFill) { settings.updateHeroDetailsOpen(!open) }
                    }
                    model.moon?.let { MoonLine(it) }
                    Footer(model, shownPlace)
                }
            }
        }
    }
}

@Composable
private fun Header(model: CurrentHeroModel, wide: Boolean) {
    Row(horizontalArrangement = Arrangement.spacedBy(12.dp), verticalAlignment = Alignment.Top) {
        Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(2.dp)) {
            Text(model.refreshStatus, style = MaterialTheme.typography.bodyMedium, modifier = Modifier.alpha(0.78f))
            Text(
                model.placeName,
                fontSize = if (wide) 30.sp else 24.sp,
                fontWeight = FontWeight.SemiBold,
                lineHeight = if (wide) 34.sp else 28.sp,
                modifier = Modifier.semantics { heading() },
            )
            Text(model.placeLabel, style = MaterialTheme.typography.bodyMedium, modifier = Modifier.alpha(0.78f))
        }
        WeatherIcon(model.glyph, size = if (wide) 80.dp else 64.dp, onSky = true, contentDescription = model.conditionLabel)
    }
}

@Composable
private fun Now(model: CurrentHeroModel, wide: Boolean) {
    Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
        Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(12.dp)) {
            Text(
                model.temperature,
                style = HeroTemperatureStyle.copy(fontSize = if (wide) 104.sp else 84.sp, lineHeight = if (wide) 108.sp else 88.sp),
                maxLines = 1,
            )
            Column {
                Text(model.conditionLabel, fontSize = 19.sp, fontWeight = FontWeight.Medium, lineHeight = 23.sp)
                Text(model.feelsLike, style = MaterialTheme.typography.bodyMedium, modifier = Modifier.alpha(0.78f))
            }
        }
        model.stationLine?.let { Text(it, style = MaterialTheme.typography.bodyMedium, modifier = Modifier.alpha(0.78f)) }
    }
}

@Composable
private fun Meta(model: CurrentHeroModel, fill: androidx.compose.ui.graphics.Color) {
    if (model.proactiveLine == null && model.insight == null && model.clothing == null) return
    Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
        model.proactiveLine?.let {
            Text(
                it,
                style = MaterialTheme.typography.bodyLarge,
                fontWeight = FontWeight.Medium,
                modifier = Modifier
                    .clip(RoundedCornerShape(12.dp))
                    .background(fill)
                    .padding(horizontal = 10.dp, vertical = 6.dp),
            )
        }
        model.insight?.let { Text(it, style = MaterialTheme.typography.bodyLarge, fontWeight = FontWeight.Medium) }
        model.clothing?.let { Text(it, style = MaterialTheme.typography.bodyLarge) }
    }
}

@Composable
private fun Details(details: CurrentHeroModel.Details, open: Boolean, fill: androidx.compose.ui.graphics.Color, onToggle: () -> Unit) {
    Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
        Row(
            Modifier
                .heightIn(min = 36.dp)
                .clip(RoundedCornerShape(10.dp))
                .clickable(role = Role.Button, onClickLabel = "Regen, Wind und weitere Werte", onClick = onToggle)
                .semantics { stateDescription = if (open) "ausgeklappt" else "eingeklappt" }
                .padding(end = 6.dp)
                .alpha(0.85f),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(4.dp),
        ) {
            Text("Details", style = MaterialTheme.typography.labelLarge)
            Icon(Icons.Rounded.ExpandMore, null, Modifier.size(18.dp).rotate(if (open) 180f else 0f))
        }
        AnimatedVisibility(open, enter = fadeIn() + expandVertically(), exit = fadeOut() + shrinkVertically()) {
            Column(
                Modifier
                    .fillMaxWidth()
                    .clip(RoundedCornerShape(18.dp))
                    .background(fill)
                    .padding(14.dp),
                verticalArrangement = Arrangement.spacedBy(10.dp),
            ) {
                Row(horizontalArrangement = Arrangement.spacedBy(16.dp)) {
                    Cell(Icons.Rounded.Umbrella, "Regen", details.precip.headline, details.precip.detail, Modifier.weight(1f))
                    Cell(Icons.Rounded.Air, "Wind", details.wind, details.windDetail, Modifier.weight(1f))
                }
                details.metrics?.let { Text(it, style = MaterialTheme.typography.bodySmall, modifier = Modifier.alpha(0.85f)) }
                details.sunLine?.let {
                    Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(6.dp), modifier = Modifier.alpha(0.85f)) {
                        Icon(Icons.Rounded.WbTwilight, null, Modifier.size(16.dp))
                        Text(it, style = MaterialTheme.typography.bodySmall)
                    }
                }
            }
        }
    }
}

@Composable
private fun Cell(icon: ImageVector, label: String, value: String, detail: String?, modifier: Modifier) {
    Column(modifier) {
        Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(6.dp), modifier = Modifier.alpha(0.8f)) {
            Icon(icon, null, Modifier.size(16.dp))
            Text(label, style = MaterialTheme.typography.labelMedium)
        }
        Text(value, fontSize = 20.sp, fontWeight = FontWeight.SemiBold, modifier = Modifier.padding(top = 4.dp))
        detail?.let { Text(it, style = MaterialTheme.typography.bodySmall, modifier = Modifier.padding(top = 2.dp).alpha(0.8f)) }
    }
}

@Composable
private fun MoonLine(moon: CurrentHeroModel.MoonLine) {
    Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
        MoonPhaseView(moon.cycle, Modifier.size(20.dp), moon.southern)
        Text(moon.label, style = MaterialTheme.typography.bodyMedium)
        Text("· ${moon.timesLine}", style = MaterialTheme.typography.bodyMedium, modifier = Modifier.alpha(0.78f))
    }
}

@Composable
private fun Footer(model: CurrentHeroModel, place: Place) {
    val store = WetterApp.instance.weatherStore
    val favored = store.isFavorite(place)
    Row(verticalAlignment = Alignment.CenterVertically) {
        model.todayRange?.let { Text(it, style = MaterialTheme.typography.bodyMedium, modifier = Modifier.alpha(0.78f)) }
        Spacer(Modifier.weight(1f))
        IconButton(onClick = { store.toggleFavorite(place) }, modifier = Modifier.padding(end = 0.dp)) {
            Icon(
                if (favored) Icons.Rounded.Star else Icons.Rounded.StarOutline,
                if (favored) "Favorit entfernen" else "Als Favorit speichern",
                Modifier.size(26.dp),
            )
        }
    }
}
