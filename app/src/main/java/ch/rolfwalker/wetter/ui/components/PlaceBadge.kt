package ch.rolfwalker.wetter.ui.components

import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Home
import androidx.compose.material.icons.rounded.MyLocation
import androidx.compose.material.icons.rounded.Place
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import ch.rolfwalker.wetter.WetterApp
import ch.rolfwalker.wetter.core.logic.Format
import ch.rolfwalker.wetter.core.logic.SectionID
import ch.rolfwalker.wetter.core.logic.TopicID
import ch.rolfwalker.wetter.core.store.WeatherStore
import kotlinx.coroutines.launch

/** Pages whose data depends on the active place (they show the [PlaceBadge]). */
val SectionID.isPlaceBound: Boolean
    get() = when (this) {
        SectionID.JETZT, SectionID.VERLAUF, SectionID.RADAR, SectionID.WOCHE, SectionID.LUFT -> true
        else -> false
    }

/** Topic sheets whose data depends on the active place. */
val TopicID.isPlaceBound: Boolean
    get() = when (this) {
        TopicID.WIND, TopicID.BERGE, TopicID.SEEN, TopicID.DRAUSSEN, TopicID.LUFT -> true
        else -> false
    }

/** "Mein Standort" / "Home-Ort" / "Anderer Ort"; empty before the own place is known. */
fun WeatherStore.PlaceRole.label(): String = when (this) {
    WeatherStore.PlaceRole.GPS -> "Mein Standort"
    WeatherStore.PlaceRole.HOME -> "Home-Ort"
    WeatherStore.PlaceRole.LAST -> "Letzter Ort"
    WeatherStore.PlaceRole.OTHER -> "Anderer Ort"
    WeatherStore.PlaceRole.UNKNOWN -> ""
}

/**
 * Names the place the data on screen belongs to: «Zürich · Mein Standort». When it is not the user's own place,
 * «Mein Ort» leads back to it.
 *
 * @param showsReturn offer the way back (header); sheets only label.
 * @param onSky white type on a coloured sky (sheets with a sky backdrop).
 */
@Composable
fun PlaceBadge(modifier: Modifier = Modifier, showsReturn: Boolean = true, onSky: Boolean = false) {
    val store = WetterApp.instance.weatherStore
    val scope = rememberCoroutineScope()
    val role = store.placeRole
    val place = store.bundle?.place ?: store.place
    val accent = if (onSky) Color.White else MaterialTheme.colorScheme.primary
    val secondary = if (onSky) Color.White.copy(alpha = 0.75f) else MaterialTheme.colorScheme.onSurfaceVariant
    val name = Format.placeShort(place)
    val roleLabel = role.label()
    val withReturn = showsReturn && role == WeatherStore.PlaceRole.OTHER
    Row(
        modifier
            .fillMaxWidth()
            .heightIn(min = 36.dp)
            .clip(CircleShape)
            .background(if (onSky) Color.White.copy(alpha = 0.16f) else MaterialTheme.colorScheme.surfaceContainerHigh)
            .padding(start = 12.dp, end = if (withReturn) 4.dp else 12.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(8.dp),
    ) {
        Row(
            Modifier
                .weight(1f)
                .clearAndSetSemantics {
                    contentDescription = if (roleLabel.isEmpty()) "Ort: $name" else "Ort: $name, $roleLabel"
                },
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(8.dp),
        ) {
            Icon(
                when (role) {
                    WeatherStore.PlaceRole.GPS -> Icons.Rounded.MyLocation
                    WeatherStore.PlaceRole.HOME -> Icons.Rounded.Home
                    else -> Icons.Rounded.Place
                },
                null,
                Modifier.size(16.dp),
                tint = if (role == WeatherStore.PlaceRole.GPS || role == WeatherStore.PlaceRole.HOME || role == WeatherStore.PlaceRole.LAST) accent else secondary,
            )
            Text(
                name,
                style = MaterialTheme.typography.labelLarge,
                fontWeight = FontWeight.SemiBold,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
                modifier = Modifier.weight(1f, fill = false),
            )
            if (roleLabel.isNotEmpty()) {
                Text(roleLabel, style = MaterialTheme.typography.bodySmall, color = secondary, maxLines = 1)
            }
        }
        if (withReturn) {
            Text(
                "Mein Ort",
                style = MaterialTheme.typography.labelMedium,
                fontWeight = FontWeight.SemiBold,
                color = accent,
                modifier = Modifier
                    .clip(CircleShape)
                    .background(accent.copy(alpha = 0.14f))
                    .clickable { scope.launch { store.showOwnPlace() } }
                    .semantics { contentDescription = "Zurück zu meinem Ort" }
                    .padding(horizontal = 12.dp, vertical = 6.dp),
            )
        }
    }
}
