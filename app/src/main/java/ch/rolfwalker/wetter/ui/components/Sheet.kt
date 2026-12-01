package ch.rolfwalker.wetter.ui.components

import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Close
import androidx.compose.material3.BottomSheetDefaults
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.FilledTonalIconButton
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButtonDefaults
import androidx.compose.material3.LocalContentColor
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.Text
import androidx.compose.material3.rememberModalBottomSheetState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.dp
import ch.rolfwalker.wetter.core.logic.SkyScene
import ch.rolfwalker.wetter.ui.theme.LocalPanelTint
import ch.rolfwalker.wetter.ui.theme.LocalWx
import ch.rolfwalker.wetter.ui.theme.drawAtmosphere
import ch.rolfwalker.wetter.ui.theme.WxDimens
import ch.rolfwalker.wetter.ui.theme.brush
import ch.rolfwalker.wetter.ui.theme.ink
import ch.rolfwalker.wetter.ui.theme.stops

/**
 * Bottom sheet of the app (`WXSheet`): title, close button and scrolling content. With [scene] the sheet is drawn
 * on that sky (day / moon sheets) with the sky's ink colour.
 */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun WxSheet(
    title: String,
    onDismiss: () -> Unit,
    scene: SkyScene? = null,
    content: @Composable ColumnScope.() -> Unit,
) {
    val dark = LocalWx.current.isDark
    val state = rememberModalBottomSheetState(skipPartiallyExpanded = true)
    val factor = if (dark) 0.72f else 1f
    val top = scene?.stops?.first()?.let { Color(it.red * factor, it.green * factor, it.blue * factor) }
    ModalBottomSheet(
        onDismissRequest = onDismiss,
        sheetState = state,
        containerColor = top ?: MaterialTheme.colorScheme.surface,
        contentColor = scene?.ink ?: MaterialTheme.colorScheme.onSurface,
        shape = RoundedCornerShape(topStart = 28.dp, topEnd = 28.dp),
        dragHandle = { BottomSheetDefaults.DragHandle(color = (scene?.ink ?: MaterialTheme.colorScheme.onSurfaceVariant).copy(alpha = 0.5f)) },
    ) {
        Box {
            if (scene != null) {
                // Sky colour over the whole sheet, its atmosphere (clouds, stars, fog) only behind the top part.
                Box(Modifier.matchParentSize().background(scene.brush(dark)))
                Canvas(Modifier.fillMaxWidth().height(380.dp)) { drawAtmosphere(scene, 0.6f) }
            }
            CompositionLocalProvider(
                LocalContentColor provides (scene?.ink ?: MaterialTheme.colorScheme.onSurface),
                LocalPanelTint provides null,
            ) {
                Column(
                    Modifier
                        .fillMaxWidth()
                        .verticalScroll(rememberScrollState())
                        .padding(horizontal = WxDimens.gutter + 4.dp)
                        .padding(bottom = 24.dp)
                        .navigationBarsPadding(),
                ) {
                    Row(
                        Modifier.fillMaxWidth().padding(bottom = 12.dp),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(12.dp),
                    ) {
                        Text(
                            title,
                            style = MaterialTheme.typography.headlineSmall,
                            modifier = Modifier.weight(1f).semantics { heading() },
                        )
                        FilledTonalIconButton(
                            onClick = onDismiss,
                            colors = if (scene != null) {
                                IconButtonDefaults.filledTonalIconButtonColors(
                                    containerColor = Color.White.copy(alpha = 0.2f),
                                    contentColor = scene.ink,
                                )
                            } else {
                                IconButtonDefaults.filledTonalIconButtonColors(
                                    containerColor = MaterialTheme.colorScheme.surfaceContainerHigh,
                                    contentColor = MaterialTheme.colorScheme.onSurface,
                                )
                            },
                        ) { Icon(Icons.Rounded.Close, "Schliessen") }
                    }
                    content()
                }
            }
        }
    }
}
