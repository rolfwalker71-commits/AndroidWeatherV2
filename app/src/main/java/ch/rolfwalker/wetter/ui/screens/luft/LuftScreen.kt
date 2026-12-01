package ch.rolfwalker.wetter.ui.screens.luft

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import ch.rolfwalker.wetter.WetterApp
import ch.rolfwalker.wetter.ui.theme.WxDimens

/** Luft page (iOS `LuftPage`): the air-quality card in page mode and the MeteoSwiss pollen card. */
@Composable
fun LuftScreen() {
    val store = WetterApp.instance.weatherStore
    if (store.bundle == null && store.loading) {
        Box(Modifier.fillMaxSize(), contentAlignment = Alignment.Center) { CircularProgressIndicator() }
        return
    }
    Column(
        Modifier
            .fillMaxSize()
            .verticalScroll(rememberScrollState())
            .padding(horizontal = WxDimens.gutter, vertical = 12.dp),
        verticalArrangement = Arrangement.spacedBy(WxDimens.cardGap),
    ) {
        AirQualityCard(page = true)
        PollenCard()
        Box(Modifier.fillMaxWidth().padding(bottom = 12.dp))
    }
}
