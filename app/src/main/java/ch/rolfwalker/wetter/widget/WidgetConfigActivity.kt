package ch.rolfwalker.wetter.widget

import android.appwidget.AppWidgetManager
import android.content.Intent
import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.compose.foundation.clickable
import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyListScope
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Air
import androidx.compose.material.icons.filled.AutoAwesome
import androidx.compose.material.icons.filled.Check
import androidx.compose.material.icons.filled.FilterVintage
import androidx.compose.material.icons.filled.NearMe
import androidx.compose.material.icons.filled.Star
import androidx.compose.material.icons.filled.Sync
import androidx.compose.material.icons.filled.Umbrella
import androidx.compose.material.icons.filled.WbTwilight
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.TopAppBar
import androidx.compose.material3.darkColorScheme
import androidx.compose.material3.lightColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import ch.rolfwalker.wetter.core.CoreEnv
import ch.rolfwalker.wetter.core.store.PlaceStore

/**
 * Widget settings, shown when a widget is placed and on reconfigure (port of `SelectPlaceIntent`): the place
 * (Mein Ort, Orte durchblättern, a favourite) and, for the weather widget, the focus of the highlight panel.
 */
class WidgetConfigActivity : ComponentActivity() {
    private var appWidgetId = AppWidgetManager.INVALID_APPWIDGET_ID

    @OptIn(ExperimentalMaterial3Api::class)
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        CoreEnv.init(this)
        enableEdgeToEdge()
        appWidgetId = intent?.extras?.getInt(AppWidgetManager.EXTRA_APPWIDGET_ID, AppWidgetManager.INVALID_APPWIDGET_ID)
            ?: AppWidgetManager.INVALID_APPWIDGET_ID
        if (appWidgetId == AppWidgetManager.INVALID_APPWIDGET_ID) {
            setResult(RESULT_CANCELED)
            finish()
            return
        }
        // The defaults are valid, so leaving with "back" keeps the widget too.
        setResult(RESULT_OK, Intent().putExtra(AppWidgetManager.EXTRA_APPWIDGET_ID, appWidgetId))
        val provider = AppWidgetManager.getInstance(this).getAppWidgetInfo(appWidgetId)?.provider?.className.orEmpty()
        val isWeather = provider.contains(".Weather")
        val title = when {
            provider.endsWith("MoonReceiver") -> "Mond-Widget"
            provider.contains("Lock") -> "Sperrbildschirm-Widget"
            else -> "Wetter-Widget"
        }
        val initial = WidgetConfStore.load(this, appWidgetId)
        val favorites = PlaceStore.loadFavorites()
        val own = PlaceStore.loadWidgetPlace()

        setContent {
            val dark = isSystemInDarkTheme()
            MaterialTheme(colorScheme = if (dark) darkColorScheme() else lightColorScheme()) {
                var conf by remember { mutableStateOf(initial) }
                fun change(new: WidgetConf) {
                    conf = new
                    WidgetConfStore.save(this, appWidgetId, new)
                }
                Scaffold(
                    topBar = {
                        TopAppBar(
                            title = { Text(title) },
                            actions = { TextButton(onClick = { finish() }) { Text("Fertig", fontWeight = FontWeight.Bold) } },
                        )
                    },
                ) { padding ->
                    LazyColumn(Modifier.fillMaxSize(), contentPadding = PaddingValues(top = padding.calculateTopPadding(), bottom = padding.calculateBottomPadding() + 24.dp)) {
                        header("Ort")
                        item {
                            Choice(Icons.Filled.NearMe, "Mein Ort", own.name, conf.mode == WidgetConf.MODE_OWN) {
                                change(conf.copy(mode = WidgetConf.MODE_OWN))
                            }
                        }
                        if (favorites.isNotEmpty()) {
                            item {
                                Choice(Icons.Filled.Sync, "Orte durchblättern", "Tipp auf den Ortsnamen zeigt den nächsten Ort", conf.mode == WidgetConf.MODE_CYCLE) {
                                    change(conf.copy(mode = WidgetConf.MODE_CYCLE))
                                }
                            }
                        }
                        favorites.forEach { place ->
                            item {
                                val selected = conf.mode == WidgetConf.MODE_FAV && conf.favLat != null && conf.favLon != null &&
                                    PlaceStore.samePlace(place, place.copy(latitude = conf.favLat!!, longitude = conf.favLon!!))
                                Choice(Icons.Filled.Star, place.name, null, selected) {
                                    change(conf.copy(mode = WidgetConf.MODE_FAV, favName = place.name, favLat = place.latitude, favLon = place.longitude))
                                }
                            }
                        }
                        if (favorites.isEmpty()) {
                            item { Hint("Favoriten, die du in der App sicherst, erscheinen hier und lassen sich durchblättern.") }
                        }
                        if (isWeather) {
                            header("Schwerpunkt")
                            WidgetFocus.entries.forEach { focus ->
                                item {
                                    Choice(focus.icon, focus.title, focus.subtitle, conf.focusValue == focus) { change(conf.copy(focus = focus.name)) }
                                }
                            }
                            item { Hint("Was im Hervorhebungsfeld steht.") }
                        }
                    }
                }
            }
        }
    }

    override fun onStop() {
        super.onStop()
        // Show the new settings right away (also when leaving with "back"); fetch a new place if needed.
        if (appWidgetId != AppWidgetManager.INVALID_APPWIDGET_ID) WidgetSetup.refreshAll(this)
    }
}

private val WidgetFocus.icon: ImageVector
    get() = when (this) {
        WidgetFocus.AUTOMATIC -> Icons.Filled.AutoAwesome
        WidgetFocus.RAIN -> Icons.Filled.Umbrella
        WidgetFocus.WIND -> Icons.Filled.Air
        WidgetFocus.SUN -> Icons.Filled.WbTwilight
        WidgetFocus.POLLEN -> Icons.Filled.FilterVintage
    }

private fun LazyListScope.header(text: String) = item {
    Text(
        text,
        style = MaterialTheme.typography.titleSmall,
        color = MaterialTheme.colorScheme.primary,
        modifier = Modifier.padding(start = 20.dp, end = 20.dp, top = 20.dp, bottom = 6.dp),
    )
}

@Composable
private fun Hint(text: String) = Text(
    text,
    style = MaterialTheme.typography.bodySmall,
    color = MaterialTheme.colorScheme.onSurfaceVariant,
    modifier = Modifier.padding(horizontal = 20.dp, vertical = 6.dp),
)

@Composable
private fun Choice(icon: ImageVector, title: String, subtitle: String?, checked: Boolean, onClick: () -> Unit) {
    Column {
        Row(
            Modifier.fillMaxWidth().clickable(onClick = onClick).padding(horizontal = 20.dp, vertical = 12.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Icon(icon, null, tint = MaterialTheme.colorScheme.onSurfaceVariant, modifier = Modifier.size(22.dp))
            Spacer(Modifier.width(16.dp))
            Column(Modifier.weight(1f)) {
                Text(title, style = MaterialTheme.typography.bodyLarge)
                if (subtitle != null) Text(subtitle, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
            }
            if (checked) Icon(Icons.Filled.Check, "Ausgewählt", tint = MaterialTheme.colorScheme.primary)
        }
        HorizontalDivider(Modifier.padding(start = 58.dp))
    }
}
