package ch.rolfwalker.wetter.ui.screens.mehr

import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.ChevronRight
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.unit.dp
import ch.rolfwalker.wetter.core.logic.MehrItem
import ch.rolfwalker.wetter.core.logic.Nav
import ch.rolfwalker.wetter.core.logic.SectionID
import ch.rolfwalker.wetter.core.logic.TopicID
import ch.rolfwalker.wetter.ui.theme.LocalWx
import ch.rolfwalker.wetter.ui.theme.WxDimens
import ch.rolfwalker.wetter.ui.theme.WxSectionHeader

/** "Mehr": grouped navigation list (iOS `MehrPage`, `Nav.mehrGroups`) with tinted icon tiles. */
@Composable
fun MehrScreen(onOpenSection: (SectionID) -> Unit, onOpenTopic: (TopicID) -> Unit) {
    Column(
        Modifier
            .fillMaxSize()
            .verticalScroll(rememberScrollState())
            .padding(horizontal = WxDimens.gutter, vertical = 12.dp),
        horizontalAlignment = Alignment.CenterHorizontally,
    ) {
        Column(Modifier.widthIn(max = 576.dp).fillMaxWidth(), verticalArrangement = Arrangement.spacedBy(16.dp)) {
            Text("Mehr", style = MaterialTheme.typography.headlineMedium)
            Nav.mehrGroups.forEach { group ->
                Column {
                    WxSectionHeader(group.title)
                    Surface(
                        shape = RoundedCornerShape(WxDimens.panelRadius),
                        color = MaterialTheme.colorScheme.surfaceContainerLow,
                        modifier = Modifier.fillMaxWidth(),
                    ) {
                        Column {
                            group.items.forEachIndexed { index, item ->
                                if (index > 0) {
                                    HorizontalDivider(Modifier.padding(start = 68.dp), color = MaterialTheme.colorScheme.outlineVariant)
                                }
                                MehrRow(item) {
                                    val section = item.id.section
                                    val topic = item.id.topic
                                    if (section != null) onOpenSection(section) else if (topic != null) onOpenTopic(topic)
                                }
                            }
                        }
                    }
                }
            }
        }
    }
}

@Composable
private fun MehrRow(item: MehrItem, onClick: () -> Unit) {
    val tone = item.iconTone.iconTone
    val color = tone.color(LocalWx.current.isDark)
    Row(
        Modifier
            .fillMaxWidth()
            .heightIn(min = 56.dp)
            .clickable(role = Role.Button, onClick = onClick)
            .padding(horizontal = 16.dp, vertical = 8.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(16.dp),
    ) {
        Box(
            Modifier.size(36.dp).background(color.copy(alpha = 0.16f), RoundedCornerShape(10.dp)),
            contentAlignment = Alignment.Center,
        ) { Icon(item.icon.vector, null, Modifier.size(22.dp), tint = color) }
        Text(item.label, style = MaterialTheme.typography.bodyLarge, modifier = Modifier.weight(1f))
        Icon(Icons.Rounded.ChevronRight, null, tint = MaterialTheme.colorScheme.onSurfaceVariant)
    }
}
