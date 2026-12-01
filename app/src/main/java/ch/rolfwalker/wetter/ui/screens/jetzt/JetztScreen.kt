package ch.rolfwalker.wetter.ui.screens.jetzt

import androidx.compose.runtime.Composable
import ch.rolfwalker.wetter.WetterApp
import ch.rolfwalker.wetter.ui.LocalUi
import ch.rolfwalker.wetter.ui.components.PageSkeleton
import ch.rolfwalker.wetter.ui.components.WxPage
import ch.rolfwalker.wetter.ui.components.WxTwoColumns
import ch.rolfwalker.wetter.ui.screens.woche.DailyForecastCard

/**
 * Jetzt page: hero, day summary, warnings, Termine hint, moon. Wide screens put the 10-day trend on the right.
 * Cards the user switched off in Einstellungen → Karten are left out.
 */
@Composable
fun JetztScreen() {
    val store = WetterApp.instance.weatherStore
    val settings = WetterApp.instance.settings
    val ui = LocalUi.current
    WxPage { wide ->
        val bundle = store.bundle
        if (bundle == null) {
            if (store.loading || store.locating) PageSkeleton()
            return@WxPage
        }
        val today = bundle.days.firstOrNull()
        val cards: @Composable () -> Unit = {
            CurrentHero(onOpen = today?.let { { ui.selectedDay = it } })
            if (settings.showDaySummary) DaySummaryCard()
            WarningsCard()
            if (settings.showTermineHint) TermineHintCard()
            if (settings.showMoon) MoonCard { ui.moonOpen = true }
        }
        if (wide) {
            WxTwoColumns(left = { cards() }, right = { DailyForecastCard() })
        } else {
            cards()
        }
    }
}
