package ch.rolfwalker.wetter.ui.screens.settings

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.selection.selectable
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Check
import androidx.compose.material.icons.rounded.Home
import androidx.compose.material.icons.rounded.Info
import androidx.compose.material.icons.rounded.PinDrop
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.SegmentedButton
import androidx.compose.material3.SegmentedButtonDefaults
import androidx.compose.material3.SingleChoiceSegmentedButtonRow
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.unit.dp
import ch.rolfwalker.wetter.WetterApp
import ch.rolfwalker.wetter.core.logic.AppIconName
import ch.rolfwalker.wetter.core.logic.SettingsMeta
import ch.rolfwalker.wetter.core.model.Place
import ch.rolfwalker.wetter.core.model.ThemePreference
import ch.rolfwalker.wetter.core.store.PlaceStore
import ch.rolfwalker.wetter.notify.NotificationSettingsSection
import ch.rolfwalker.wetter.ui.screens.mehr.vector
import ch.rolfwalker.wetter.ui.screens.orte.PlaceSearchField
import ch.rolfwalker.wetter.ui.screens.topics.ChipFlow
import ch.rolfwalker.wetter.ui.screens.topics.MutedText
import ch.rolfwalker.wetter.ui.screens.topics.PillButton
import ch.rolfwalker.wetter.ui.screens.topics.PlaceChip
import ch.rolfwalker.wetter.ui.screens.topics.ToggleRow
import ch.rolfwalker.wetter.ui.theme.IconTone
import ch.rolfwalker.wetter.ui.theme.WxCardTitle
import ch.rolfwalker.wetter.ui.theme.WxDimens
import ch.rolfwalker.wetter.ui.theme.WxPanel

/** Einstellungen page (iOS `EinstellungenPage`). [onRestartSetup] opens the setup flow again. */
@Composable
fun EinstellungenScreen(onRestartSetup: () -> Unit) {
    Column(
        Modifier
            .fillMaxSize()
            .verticalScroll(rememberScrollState())
            .padding(horizontal = WxDimens.gutter, vertical = 12.dp),
        verticalArrangement = Arrangement.spacedBy(WxDimens.cardGap),
    ) {
        Text("Einstellungen", style = MaterialTheme.typography.headlineMedium, modifier = Modifier.padding(bottom = 4.dp))
        WxPanel { HomePlaceSection() }
        WxPanel { UnitsSection() }
        WxPanel { CardsSection() }
        NotificationSettingsSection()
        WxPanel { AppearanceSection() }
        WxPanel {
            WxCardTitle("Einrichtung", subtitle = "Ort, Hinweise und Widgets in einem Durchgang.")
            PillButton("Einrichtung wiederholen", onRestartSetup)
        }
        WxPanel { UpdateSection() }
        WxPanel { InfoSection() }
    }
}

// region Home place

@Composable
private fun HomePlaceSection() {
    val store = WetterApp.instance.weatherStore
    var home by remember { mutableStateOf(PlaceStore.loadHomePlace()) }
    fun pin(place: Place) {
        PlaceStore.saveHomePlace(place)
        home = place
    }
    val status = home?.let { h ->
        val admin = h.admin1
        if (!admin.isNullOrEmpty() && admin != h.name) "Gesetzt: ${h.name}, $admin" else "Gesetzt: ${h.name}"
    } ?: "Kein Home-Ort — bei fehlendem GPS bleibt Bern."
    WxCardTitle("Home-Ort", Icons.Rounded.Home, IconTone.RAIN, subtitle = status)
    PillButton("Aktuellen Ort als Home", { pin(store.place) }, icon = Icons.Rounded.PinDrop)
    PlaceSearchField(placeholder = "Home-Ort suchen", onSelect = ::pin, showRecents = true)
    if (store.favorites.isNotEmpty()) {
        ChipFlow {
            store.favorites.forEach { fav ->
                PlaceChip(fav.name, home?.let { PlaceStore.samePlace(it, fav) } ?: false, { pin(fav) })
            }
        }
    }
}

// endregion
// region Units, cards, appearance

@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun UnitsSection() {
    val settings = WetterApp.instance.settings
    WxCardTitle("Einheiten", subtitle = "Wind. Temperatur bleibt °C, Niederschlag mm.")
    val options = SettingsMeta.windUnitOptions
    SingleChoiceSegmentedButtonRow {
        options.forEachIndexed { index, option ->
            SegmentedButton(
                selected = settings.windUnit == option.id,
                onClick = { settings.updateWindUnit(option.id) },
                shape = SegmentedButtonDefaults.itemShape(index, options.size),
            ) { Text(option.label) }
        }
    }
}

@Composable
private fun CardsSection() {
    val settings = WetterApp.instance.settings
    WxCardTitle("Karten auf Jetzt", subtitle = "Blende aus, was du nicht brauchst.")
    Column {
        ToggleRow("Tagesaussage", settings.showDaySummary, settings::updateShowDaySummary, "Regenfenster der nächsten 24 Stunden")
        HorizontalDivider(color = MaterialTheme.colorScheme.outlineVariant)
        ToggleRow("Termine mit Wetter", settings.showTermineHint, settings::updateShowTermineHint, "Nur mit Kalenderzugriff")
        HorizontalDivider(color = MaterialTheme.colorScheme.outlineVariant)
        ToggleRow("Mond", settings.showMoon, settings::updateShowMoon)
    }
}

@Composable
private fun AppearanceSection() {
    val settings = WetterApp.instance.settings
    WxCardTitle("Darstellung")
    val options = listOf(
        Triple(ThemePreference.SYSTEM, "System", AppIconName.THEME_SYSTEM),
        Triple(ThemePreference.LIGHT, "Hell", AppIconName.THEME_LIGHT),
        Triple(ThemePreference.DARK, "Dunkel", AppIconName.THEME_DARK),
    )
    Column {
        if (android.os.Build.VERSION.SDK_INT >= android.os.Build.VERSION_CODES.S) {
            ToggleRow("Farben vom Hintergrundbild", settings.dynamicColor, settings::updateDynamicColor, "Material You, ab Android 12")
            HorizontalDivider(color = MaterialTheme.colorScheme.outlineVariant)
            ToggleRow("Widgets in Wetterfarbe", settings.widgetSkyColor, settings::updateWidgetSkyColor, "Himmel statt Hintergrundbild-Farben")
            HorizontalDivider(color = MaterialTheme.colorScheme.outlineVariant)
        }
        options.forEachIndexed { index, (value, label, icon) ->
            if (index > 0) HorizontalDivider(color = MaterialTheme.colorScheme.outlineVariant)
            val selected = settings.theme == value
            Row(
                Modifier
                    .fillMaxWidth()
                    .heightIn(min = 52.dp)
                    .selectable(selected, role = Role.RadioButton) { settings.updateTheme(value) }
                    .padding(vertical = 4.dp),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(16.dp),
            ) {
                Icon(icon.vector, null, tint = if (selected) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.onSurfaceVariant)
                Text(label, style = MaterialTheme.typography.bodyLarge, modifier = Modifier.weight(1f))
                if (selected) Icon(Icons.Rounded.Check, contentDescription = "Ausgewählt", tint = MaterialTheme.colorScheme.primary)
            }
        }
    }
}

// endregion
// region Info

private val SOURCES = listOf(
    "Open-Meteo" to "Prognose, Höhenwerte, Luftqualität, Pollenmodell, Ortssuche",
    "MeteoSchweiz" to "Messstationen (SwissMetNet) und Pollenmessnetz",
    "BAFU" to "Wassertemperaturen der Seen",
    "RainViewer" to "Radar- und Infrarotbilder",
    "EUMETSAT" to "Blitze (MTG Lightning Imager)",
    "Meteoalarm / SLF" to "Unwetterwarnungen und Lawinenbulletin",
    "OpenStreetMap" to "Kartengrundlage © OpenStreetMap-Mitwirkende",
)

@Composable
private fun InfoSection() {
    WxCardTitle("Info", Icons.Rounded.Info, IconTone.CLOUD, subtitle = "Wetter CH · ohne Konto und ohne Tracking")
    Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
        Text("Datenquellen", style = MaterialTheme.typography.titleSmall)
        SOURCES.forEach { (name, what) ->
            Column {
                Text(name, style = MaterialTheme.typography.bodyLarge)
                MutedText(what)
            }
        }
    }
}

// endregion
