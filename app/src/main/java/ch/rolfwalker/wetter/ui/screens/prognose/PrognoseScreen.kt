package ch.rolfwalker.wetter.ui.screens.prognose

import androidx.compose.animation.AnimatedVisibility
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.ExpandLess
import androidx.compose.material.icons.rounded.ExpandMore
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import ch.rolfwalker.wetter.WetterApp
import ch.rolfwalker.wetter.core.logic.HourListModel
import ch.rolfwalker.wetter.ui.components.HourList
import ch.rolfwalker.wetter.ui.components.LinkRow
import ch.rolfwalker.wetter.ui.components.PageSkeleton
import ch.rolfwalker.wetter.ui.components.WxPage
import ch.rolfwalker.wetter.ui.theme.WxCardTitle
import ch.rolfwalker.wetter.ui.theme.WxPanel

/**
 * Prognose (= iOS Verlauf): the 24 hours as one interactive graphic; the hour list is one tap away (open by
 * default when a screen reader is on).
 */
@Composable
fun PrognoseScreen() {
    val store = WetterApp.instance.weatherStore
    val settings = WetterApp.instance.settings
    val touchExploration = isTouchExploration()
    var showList by rememberSaveable { mutableStateOf(touchExploration) }
    WxPage {
        val bundle = store.bundle
        if (bundle == null) {
            if (store.loading || store.locating) PageSkeleton()
            return@WxPage
        }
        DayArcCard()
        LinkRow(
            if (showList) "Stundenliste ausblenden" else "Stundenliste anzeigen",
            onClick = { showList = !showList },
            trailing = if (showList) Icons.Rounded.ExpandLess else Icons.Rounded.ExpandMore,
        )
        AnimatedVisibility(showList) {
            val model = HourListModel(bundle.hours, settings.windUnit, live = true, dayHeaders = true)
            WxPanel {
                WxCardTitle("24 Stunden")
                if (model.isEmpty) {
                    Text("Keine Stundendaten verfügbar.", style = MaterialTheme.typography.bodyMedium)
                } else {
                    HourList(model, settings.windUnit)
                }
            }
        }
    }
}

/** True when TalkBack (touch exploration) is on. */
@Composable
private fun isTouchExploration(): Boolean {
    val context = androidx.compose.ui.platform.LocalContext.current
    val am = context.getSystemService(android.view.accessibility.AccessibilityManager::class.java)
    return am?.isTouchExplorationEnabled == true
}

