package ch.rolfwalker.wetter.ui.screens.orte

import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Close
import androidx.compose.material.icons.rounded.Place
import androidx.compose.material.icons.rounded.Search
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.OutlinedTextFieldDefaults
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
import androidx.compose.ui.focus.onFocusChanged
import androidx.compose.ui.platform.LocalFocusManager
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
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
 * Place search (`CitySearch.svelte` / iOS `PlaceSearchField`): debounced Open-Meteo geocoding from 2 characters,
 * results inline below the field. With [showRecents] the recent places are listed while the field is focused and
 * empty («Zuletzt gesucht»).
 */
@Composable
fun PlaceSearchField(
    placeholder: String,
    onSelect: (Place) -> Unit,
    modifier: Modifier = Modifier,
    showRecents: Boolean = false,
) {
    var query by remember { mutableStateOf("") }
    var found by remember { mutableStateOf<List<Place>>(emptyList()) }
    var recent by remember { mutableStateOf<List<Place>>(emptyList()) }
    var loading by remember { mutableStateOf(false) }
    var focused by remember { mutableStateOf(false) }
    val focus = LocalFocusManager.current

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
        if (focused && showRecents) recent = withContext(Dispatchers.IO) { PlaceStore.loadRecent() }
    }

    fun choose(place: Place) {
        query = ""
        found = emptyList()
        focus.clearFocus()
        onSelect(place)
    }

    Column(modifier.fillMaxWidth(), verticalArrangement = Arrangement.spacedBy(8.dp)) {
        OutlinedTextField(
            value = query,
            onValueChange = { query = it },
            modifier = Modifier.fillMaxWidth().onFocusChanged { focused = it.isFocused },
            placeholder = { Text(placeholder) },
            leadingIcon = { Icon(Icons.Rounded.Search, null) },
            trailingIcon = {
                when {
                    loading -> CircularProgressIndicator(Modifier.size(20.dp), strokeWidth = 2.dp)
                    query.isNotEmpty() -> IconButton(onClick = { query = "" }) {
                        Icon(Icons.Rounded.Close, contentDescription = "Suche leeren")
                    }
                }
            },
            singleLine = true,
            shape = RoundedCornerShape(28.dp),
            colors = OutlinedTextFieldDefaults.colors(
                unfocusedContainerColor = MaterialTheme.colorScheme.surfaceContainerHigh,
                focusedContainerColor = MaterialTheme.colorScheme.surfaceContainerHigh,
                unfocusedBorderColor = MaterialTheme.colorScheme.surfaceContainerHigh,
            ),
            keyboardOptions = KeyboardOptions(imeAction = ImeAction.Search),
            keyboardActions = KeyboardActions(onSearch = { shown.firstOrNull()?.let { choose(it) } }),
        )
        if (shown.isNotEmpty()) {
            Surface(
                shape = RoundedCornerShape(20.dp),
                color = MaterialTheme.colorScheme.surfaceContainerHighest,
                modifier = Modifier.fillMaxWidth(),
            ) {
                Column(Modifier.padding(vertical = 6.dp)) {
                    if (!searching) {
                        Text(
                            "Zuletzt gesucht",
                            style = MaterialTheme.typography.labelMedium,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                            modifier = Modifier.padding(horizontal = 16.dp, vertical = 6.dp),
                        )
                    }
                    shown.take(8).forEachIndexed { index, place ->
                        if (index > 0) HorizontalDivider(Modifier.padding(start = 52.dp), color = MaterialTheme.colorScheme.outlineVariant)
                        Row(
                            Modifier
                                .fillMaxWidth()
                                .heightIn(min = 52.dp)
                                .clickable { choose(place) }
                                .padding(horizontal = 16.dp, vertical = 8.dp),
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(12.dp),
                        ) {
                            Icon(Icons.Rounded.Place, null, tint = MaterialTheme.colorScheme.primary)
                            Column {
                                Text(place.name, style = MaterialTheme.typography.bodyLarge, maxLines = 1, overflow = TextOverflow.Ellipsis)
                                Text(
                                    Format.placeLabel(place),
                                    style = MaterialTheme.typography.bodySmall,
                                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                                    maxLines = 1,
                                    overflow = TextOverflow.Ellipsis,
                                )
                            }
                        }
                    }
                }
            }
        }
    }
}
