package ch.rolfwalker.wetter.ui.components

import androidx.compose.animation.core.RepeatMode
import androidx.compose.animation.core.animateFloat
import androidx.compose.animation.core.infiniteRepeatable
import androidx.compose.animation.core.rememberInfiniteTransition
import androidx.compose.animation.core.tween
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.IntrinsicSize
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.selected
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import ch.rolfwalker.wetter.ui.theme.LevelColors
import ch.rolfwalker.wetter.ui.theme.WxDimens

/** Below this width a page is one column; wider pages (tablets, landscape) use two. */
val WideBreakpoint = 720.dp

/**
 * Scrolling page body with gutters and a max width; [wide] is true from [WideBreakpoint]. Pages scroll
 * themselves (the shell does not wrap them in a scroll container).
 */
@Composable
fun WxPage(
    modifier: Modifier = Modifier,
    maxWidth: Dp = 1152.dp,
    content: @Composable ColumnScope.(wide: Boolean) -> Unit,
) {
    BoxWithConstraints(modifier.fillMaxSize(), contentAlignment = Alignment.TopCenter) {
        val wide = this.maxWidth >= WideBreakpoint
        Column(
            Modifier
                .widthIn(max = maxWidth)
                .fillMaxWidth()
                .verticalScroll(rememberScrollState())
                .padding(horizontal = WxDimens.gutter)
                .padding(top = 8.dp, bottom = 24.dp),
            verticalArrangement = Arrangement.spacedBy(WxDimens.cardGap),
        ) { content(wide) }
    }
}

/** Two equal columns of cards (tablet layout of Jetzt / Woche). */
@Composable
fun WxTwoColumns(left: @Composable ColumnScope.() -> Unit, right: @Composable ColumnScope.() -> Unit) {
    Row(horizontalArrangement = Arrangement.spacedBy(WxDimens.cardGap), verticalAlignment = Alignment.Top) {
        Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(WxDimens.cardGap), content = left)
        Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(WxDimens.cardGap), content = right)
    }
}

/** Pulsing loading placeholder (`h-64 animate-pulse bg-card`). */
@Composable
fun Skeleton(modifier: Modifier = Modifier, height: Dp = 256.dp, radius: Dp = WxDimens.panelRadius) {
    val transition = rememberInfiniteTransition(label = "skeleton")
    val alpha by transition.animateFloat(0.45f, 0.9f, infiniteRepeatable(tween(900), RepeatMode.Reverse), label = "alpha")
    Box(
        modifier
            .fillMaxWidth()
            .height(height)
            .alpha(alpha)
            .clip(RoundedCornerShape(radius))
            .background(MaterialTheme.colorScheme.surfaceContainerHigh),
    )
}

/** Loading placeholder of a whole page: a hero-sized block and two cards. */
@Composable
fun PageSkeleton() {
    Column(verticalArrangement = Arrangement.spacedBy(WxDimens.cardGap)) {
        Skeleton(height = 256.dp)
        Skeleton(height = 120.dp)
        Skeleton(height = 160.dp)
    }
}

/** Fill of tiles nested in a panel, or on a sky (`tileFill`) when [onSky]. */
@Composable
fun tileFill(onSky: Boolean = false): Color =
    if (onSky) Color.White.copy(alpha = 0.16f) else MaterialTheme.colorScheme.surfaceContainerHigh.copy(alpha = 0.7f)

/** Tile nested in a card (14 dp radius, 12 dp padding, grouped fill). */
@Composable
fun NestedTile(
    modifier: Modifier = Modifier,
    fill: Color = tileFill(),
    content: @Composable ColumnScope.() -> Unit,
) {
    Column(
        modifier
            .clip(RoundedCornerShape(14.dp))
            .background(fill)
            .padding(12.dp),
        content = content,
    )
}

/** Equal-width tile grid; every row is as tall as its tallest tile. */
@Composable
fun <T> TileGrid(
    items: List<T>,
    columns: Int,
    modifier: Modifier = Modifier,
    spacing: Dp = 8.dp,
    tile: @Composable (T, Modifier) -> Unit,
) {
    Column(modifier, verticalArrangement = Arrangement.spacedBy(spacing)) {
        items.chunked(columns.coerceAtLeast(1)).forEach { row ->
            Row(Modifier.fillMaxWidth().height(IntrinsicSize.Min), horizontalArrangement = Arrangement.spacedBy(spacing)) {
                row.forEach { tile(it, Modifier.weight(1f).fillMaxHeight()) }
                repeat(columns - row.size) { Spacer(Modifier.weight(1f)) }
            }
        }
    }
}

/** Title + value tile of the detail sheets, with an optional icon. */
@Composable
fun DetailTile(title: String, value: String, modifier: Modifier = Modifier, icon: ImageVector? = null, onSky: Boolean = false) {
    NestedTile(modifier, fill = tileFill(onSky)) {
        Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(6.dp)) {
            if (icon != null) Icon(icon, null, Modifier.size(16.dp))
            Text(title, style = MaterialTheme.typography.bodyMedium, modifier = Modifier.alpha(0.8f))
        }
        Text(value, style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.Medium)
    }
}

/** Selectable capsule chip (day picker, topics). */
@Composable
fun WxChip(
    label: String,
    selected: Boolean,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
    icon: ImageVector? = null,
    iconTint: Color? = null,
    onSky: Boolean = false,
) {
    val fill = when {
        selected && onSky -> Color.White.copy(alpha = 0.9f)
        selected -> MaterialTheme.colorScheme.secondaryContainer
        onSky -> Color.White.copy(alpha = 0.16f)
        else -> MaterialTheme.colorScheme.surfaceContainerHigh
    }
    val ink = when {
        selected && onSky -> Color(0xFF1B1B1F)
        selected -> MaterialTheme.colorScheme.onSecondaryContainer
        else -> Color.Unspecified
    }
    Row(
        modifier
            .heightIn(min = 40.dp)
            .clip(CircleShape)
            .background(fill)
            .clickable(role = Role.Tab, onClick = onClick)
            .semantics { this.selected = selected }
            .padding(horizontal = 14.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(6.dp),
    ) {
        if (icon != null) Icon(icon, null, Modifier.size(18.dp), tint = iconTint ?: (if (ink == Color.Unspecified) MaterialTheme.colorScheme.onSurface else ink))
        Text(
            label,
            style = MaterialTheme.typography.labelLarge,
            fontWeight = if (selected) FontWeight.SemiBold else FontWeight.Normal,
            color = ink,
        )
    }
}

/** Horizontally scrolling row of [WxChip]s. */
@Composable
fun ChipRow(modifier: Modifier = Modifier, content: @Composable () -> Unit) {
    Row(
        modifier
            .fillMaxWidth()
            .horizontalScroll(rememberScrollState())
            .padding(vertical = 4.dp),
        horizontalArrangement = Arrangement.spacedBy(8.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) { content() }
}

/**
 * Temperature range bar: track over the whole [scaleMin]…[scaleMax], filled from [min] to [max] with the
 * temperature colours (`LevelColors.temperature`).
 */
@Composable
fun TemperatureBar(
    min: Double,
    max: Double,
    scaleMin: Double,
    scaleMax: Double,
    modifier: Modifier = Modifier,
    height: Dp = 6.dp,
    track: Color = MaterialTheme.colorScheme.surfaceContainerHighest,
) {
    val span = (scaleMax - scaleMin).coerceAtLeast(1.0)
    val start = ((min - scaleMin) / span).toFloat().coerceIn(0f, 1f)
    val end = ((max - scaleMin) / span).toFloat().coerceIn(start, 1f)
    BoxWithConstraints(
        modifier
            .fillMaxWidth()
            .height(height)
            .clip(CircleShape)
            .background(track),
    ) {
        val width = this.maxWidth
        val barWidth = (width * (end - start)).coerceAtLeast(height)
        val left = (width * start).coerceAtMost(width - barWidth)
        Box(
            Modifier
                .padding(start = left)
                .size(barWidth, height)
                .clip(CircleShape)
                .background(Brush.horizontalGradient(listOf(LevelColors.temperature(min), LevelColors.temperature(max)))),
        )
    }
}

/** "Mehr anzeigen"-style text button row with the primary colour. */
@Composable
fun LinkRow(text: String, onClick: () -> Unit, modifier: Modifier = Modifier, trailing: ImageVector? = null) {
    Row(
        modifier
            .fillMaxWidth()
            .heightIn(min = 44.dp)
            .clip(RoundedCornerShape(12.dp))
            .clickable(onClick = onClick),
        horizontalArrangement = Arrangement.Center,
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Text(text, style = MaterialTheme.typography.labelLarge, color = MaterialTheme.colorScheme.primary)
        if (trailing != null) {
            Icon(trailing, null, Modifier.padding(start = 4.dp).size(18.dp), tint = MaterialTheme.colorScheme.primary)
        }
    }
}
