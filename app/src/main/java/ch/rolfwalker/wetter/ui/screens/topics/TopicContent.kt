package ch.rolfwalker.wetter.ui.screens.topics

import androidx.compose.runtime.Composable
import ch.rolfwalker.wetter.core.logic.TopicID

/**
 * Body of a topic sheet (Wind, Berge, Seen, Draussen, Luft, Pendeln, Termine). The sheet chrome (title, close,
 * PlaceBadge) is drawn by the shell; this is only the content. Owned by screens-B.
 */
@Composable
fun TopicContent(topic: TopicID) {}
