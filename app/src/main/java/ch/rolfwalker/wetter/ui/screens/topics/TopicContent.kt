package ch.rolfwalker.wetter.ui.screens.topics

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import ch.rolfwalker.wetter.core.logic.TopicID
import ch.rolfwalker.wetter.ui.screens.luft.AirQualityCard
import ch.rolfwalker.wetter.ui.screens.luft.PollenCard
import ch.rolfwalker.wetter.ui.screens.woche.AlpsCard
import ch.rolfwalker.wetter.ui.screens.woche.LakesCard
import ch.rolfwalker.wetter.ui.screens.woche.PassesCard
import ch.rolfwalker.wetter.ui.screens.woche.SnowBulletinCard
import ch.rolfwalker.wetter.ui.screens.woche.SnowTrendCard
import ch.rolfwalker.wetter.ui.theme.WxDimens

/**
 * Body of a topic sheet (Wind, Berge, Seen, Draussen, Luft, Pendeln, Termine). The sheet chrome (title, close,
 * PlaceBadge) is drawn by the shell; this is only the content. It does not scroll itself: the sheet provides the
 * vertical scroll.
 */
@Composable
fun TopicContent(topic: TopicID) {
    Column(Modifier.fillMaxWidth(), verticalArrangement = Arrangement.spacedBy(WxDimens.cardGap)) {
        when (topic) {
            TopicID.WIND -> WindCard()
            TopicID.BERGE -> {
                SnowBulletinCard()
                SnowTrendCard()
                PassesCard()
                AlpsCard()
            }
            TopicID.SEEN -> LakesCard()
            TopicID.DRAUSSEN -> {
                LifestyleCard()
                SkyCard()
                MetricGridCard()
            }
            TopicID.LUFT -> {
                AirQualityCard()
                PollenCard()
            }
            TopicID.PENDELN -> CommuteCard()
            TopicID.TERMINE -> TermineCard()
            TopicID.MELDUNGEN, TopicID.DARSTELLUNG -> Unit
        }
    }
}
