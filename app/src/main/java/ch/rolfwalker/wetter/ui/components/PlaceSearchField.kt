package ch.rolfwalker.wetter.ui.components

import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Close
import androidx.compose.material.icons.rounded.Search
import androidx.compose.material.icons.rounded.Star
import androidx.compose.material.icons.rounded.StarOutline
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.focus.onFocusChanged
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.platform.LocalFocusManager
import androidx.compose.ui.platform.LocalSoftwareKeyboardController
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import ch.rolfwalker.wetter.WetterApp
import ch.rolfwalker.wetter.core.api.Http
import ch.rolfwalker.wetter.core.api.WeatherApi
import ch.rolfwalker.wetter.core.logic.Format
import ch.rolfwalker.wetter.core.logic.SearchLogic
import ch.rolfwalker.wetter.core.model.Place
import ch.rolfwalker.wetter.core.store.PlaceStore
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.withContext

/**
 * Place search (`CitySearch.svelte`): debounced Open-Meteo geocoding from 2 characters, recent places while the
 * field is focused and empty, results in a list under the field. Reusable: the header loads the picked place,
 * Vergleich / Pendeln pass their own [onSelect].
 *
 * @param showFavoriteStar star per result to add / remove it as favourite.
 * @param showRecents list recent places while the query is empty.
 */
@Composable
fun PlaceSearchField(
    onSelect: (Place) -> Unit,
    modifier: Modifier = Modifier,
    placeholder: String = "Stadt weltweit suchen",
    showFavoriteStar: Boolean = false,
    showRecents: Boolean = true,
) {
    val store = WetterApp.instance.weatherStore
    var query by remember { mutableStateOf("") }
    var found by remember { mutableStateOf(emptyList<Place>()) }
    var recent by remember { mutableStateOf(emptyList<Place>()) }
    var loading by remember { mutableStateOf(false) }
    var focused by remember { mutableStateOf(false) }
    val focus = LocalFocusManager.current
    val keyboard = LocalSoftwareKeyboardController.current
    val searching = SearchLogic.shouldSearch(query)
    val shown = if (searching) found else if (showRecents && focused) recent else emptyList()

    LaunchedEffect(query) {
        if (!SearchLogic.shouldSearch(query)) {
            found = emptyList()
            loading = false
            return@LaunchedEffect
        }
        loading = true
        delay(SearchLogic.DEBOUNCE_MILLISECONDS)
        found = try {
            WeatherApi.searchPlaces(query)
        } catch (e: Exception) {
            if (Http.isCancellation(e)) throw e
            emptyList()
        }
        loading = false
    }
    LaunchedEffect(focused) {
        if (focused) recent = withContext(Dispatchers.IO) { PlaceStore.loadRecent() }
    }

    fun choose(place: Place) {
        query = ""
        found = emptyList()
        focus.clearFocus()
        keyboard?.hide()
        onSelect(place)
    }

    Column(modifier.fillMaxWidth(), verticalArrangement = Arrangement.spacedBy(8.dp)) {
        Row(
            Modifier
                .fillMaxWidth()
                .heightIn(min = 48.dp)
                .clip(CircleShape)
                .background(MaterialTheme.colorScheme.surfaceContainerHigh)
                .padding(start = 14.dp, end = 4.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(10.dp),
        ) {
            Icon(Icons.Rounded.Search, null, Modifier.size(20.dp), tint = MaterialTheme.colorScheme.onSurfaceVariant)
            BasicTextField(
                value = query,
                onValueChange = { query = it },
                singleLine = true,
                textStyle = MaterialTheme.typography.bodyLarge.copy(color = MaterialTheme.colorScheme.onSurface),
                cursorBrush = SolidColor(MaterialTheme.colorScheme.primary),
                keyboardOptions = KeyboardOptions(imeAction = ImeAction.Search),
                keyboardActions = KeyboardActions(onSearch = { shown.firstOrNull()?.let { choose(it) } }),
                modifier = Modifier
                    .weight(1f)
                    .onFocusChanged { focused = it.isFocused }
                    .semantics { contentDescription = placeholder },
                decorationBox = { inner ->
                    if (query.isEmpty()) {
                        Text(placeholder, style = MaterialTheme.typography.bodyLarge, color = MaterialTheme.colorScheme.onSurfaceVariant)
                    }
                    inner()
                },
            )
            if (loading) {
                CircularProgressIndicator(Modifier.size(18.dp), strokeWidth = 2.dp)
            }
            if (query.isNotEmpty() || focused) {
                IconButton(onClick = { query = ""; focus.clearFocus(); keyboard?.hide() }) {
                    Icon(Icons.Rounded.Close, "Suche schliessen", Modifier.size(20.dp))
                }
            }
        }
        if (shown.isNotEmpty()) {
            Surface(
                shape = RoundedCornerShape(20.dp),
                color = MaterialTheme.colorScheme.surfaceContainerLow,
                tonalElevation = 2.dp,
                shadowElevation = 6.dp,
            ) {
                Column(
                    Modifier
                        .heightIn(max = 288.dp)
                        .verticalScroll(rememberScrollState())
                        .padding(vertical = 6.dp),
                ) {
                    if (!searching) {
                        Text(
                            "Zuletzt gesucht",
                            style = MaterialTheme.typography.labelMedium,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                            modifier = Modifier.padding(horizontal = 16.dp, vertical = 6.dp),
                        )
                    }
                    shown.forEachIndexed { index, place ->
                        if (index > 0) HorizontalDivider(Modifier.padding(horizontal = 16.dp), color = MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.5f))
                        Row(
                            Modifier
                                .fillMaxWidth()
                                .clickable { choose(place) }
                                .padding(start = 16.dp, end = 4.dp, top = 6.dp, bottom = 6.dp),
                            verticalAlignment = Alignment.CenterVertically,
                        ) {
                            Column(Modifier.weight(1f).padding(vertical = 4.dp)) {
                                Text(place.name, style = MaterialTheme.typography.bodyLarge, fontWeight = FontWeight.Medium)
                                Text(
                                    Format.placeLabel(place),
                                    style = MaterialTheme.typography.bodySmall,
                                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                                    maxLines = 1,
                                    overflow = TextOverflow.Ellipsis,
                                )
                            }
                            if (showFavoriteStar) {
                                val fav = store.isFavorite(place)
                                IconButton(onClick = { store.toggleFavorite(place) }) {
                                    Icon(
                                        if (fav) Icons.Rounded.Star else Icons.Rounded.StarOutline,
                                        if (fav) "Favorit entfernen" else "Als Favorit speichern",
                                        tint = if (fav) ch.rolfwalker.wetter.ui.theme.IconTone.STAR.current else MaterialTheme.colorScheme.onSurfaceVariant,
                                    )
                                }
                            }
                        }
                    }
                }
            }
        }
    }
}
