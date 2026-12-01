package ch.rolfwalker.wetter.ui.theme

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.compositionLocalOf
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.compositeOver
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.unit.dp

/** Mood colour that tints the panels of a page (Jetzt, Prognose, Woche); null keeps the plain surface. */
val LocalPanelTint = compositionLocalOf<Color?> { null }

object WxDimens {
    val gutter = 16.dp
    val cardGap = 12.dp
    val panelRadius = 24.dp
    val tileRadius = 16.dp
    val panelPadding = 20.dp
}

/** Card of the app: Material surface, softly tinted with the page mood when `LocalPanelTint` is set. */
@Composable
fun WxPanel(
    modifier: Modifier = Modifier,
    padding: androidx.compose.ui.unit.Dp = WxDimens.panelPadding,
    content: @Composable ColumnScope.() -> Unit,
) {
    val tint = LocalPanelTint.current
    val base = MaterialTheme.colorScheme.surfaceContainerLow
    val dark = LocalWx.current.isDark
    val container = tint?.copy(alpha = if (dark) 0.16f else 0.10f)?.compositeOver(base) ?: base
    Card(
        modifier = modifier.fillMaxWidth(),
        shape = RoundedCornerShape(WxDimens.panelRadius),
        colors = CardDefaults.cardColors(containerColor = container),
        elevation = CardDefaults.cardElevation(defaultElevation = 0.dp),
    ) {
        Column(Modifier.padding(padding), verticalArrangement = Arrangement.spacedBy(12.dp), content = content)
    }
}

/** Card heading with optional tinted icon and subtitle. */
@Composable
fun WxCardTitle(title: String, icon: ImageVector? = null, tone: IconTone? = null, subtitle: String? = null) {
    Column(verticalArrangement = Arrangement.spacedBy(2.dp)) {
        Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            if (icon != null) {
                Icon(icon, null, Modifier.size(22.dp), tint = tone?.current ?: MaterialTheme.colorScheme.primary)
            }
            Text(title, style = MaterialTheme.typography.titleLarge)
        }
        if (subtitle != null) {
            Text(subtitle, style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
        }
    }
}

/** Section heading outside a card. */
@Composable
fun WxSectionHeader(title: String, modifier: Modifier = Modifier) {
    Text(
        title,
        style = MaterialTheme.typography.titleSmall,
        color = MaterialTheme.colorScheme.onSurfaceVariant,
        modifier = modifier.padding(horizontal = 4.dp, vertical = 8.dp),
    )
}
