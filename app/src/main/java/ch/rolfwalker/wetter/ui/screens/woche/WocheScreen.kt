package ch.rolfwalker.wetter.ui.screens.woche

import androidx.compose.runtime.Composable
import ch.rolfwalker.wetter.WetterApp
import ch.rolfwalker.wetter.ui.components.PageSkeleton
import ch.rolfwalker.wetter.ui.components.WxPage
import ch.rolfwalker.wetter.ui.components.WxTwoColumns

/** Woche page: week graphic, 10-day trend, then snow, passes, altitudes and lakes. Two columns on wide screens. */
@Composable
fun WocheScreen() {
    val store = WetterApp.instance.weatherStore
    WxPage { wide ->
        if (store.bundle == null) {
            if (store.loading || store.locating) PageSkeleton()
            return@WxPage
        }
        val mountains: @Composable () -> Unit = {
            SnowBulletinCard()
            SnowTrendCard()
            PassesCard()
            AlpsCard()
            LakesCard()
        }
        if (wide) {
            WxTwoColumns(left = { WeekArcCard(); DailyForecastCard() }, right = { mountains() })
        } else {
            WeekArcCard()
            DailyForecastCard()
            mountains()
        }
    }
}
