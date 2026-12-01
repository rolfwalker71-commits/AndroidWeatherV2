package ch.rolfwalker.wetter.ui.screens.jetzt

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Bedtime
import androidx.compose.material.icons.rounded.ChevronRight
import androidx.compose.material3.Icon
import androidx.compose.material3.LocalContentColor
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import ch.rolfwalker.wetter.WetterApp
import ch.rolfwalker.wetter.core.logic.Format
import ch.rolfwalker.wetter.core.logic.MoonCalendarDay
import ch.rolfwalker.wetter.core.logic.MoonDayEvent
import ch.rolfwalker.wetter.core.logic.MoonDayView
import ch.rolfwalker.wetter.core.logic.MoonViewModel
import ch.rolfwalker.wetter.core.logic.Moon
import ch.rolfwalker.wetter.core.logic.SkyScene
import ch.rolfwalker.wetter.ui.components.MoonPhaseView
import ch.rolfwalker.wetter.ui.components.TileGrid
import ch.rolfwalker.wetter.ui.components.WxSheet
import ch.rolfwalker.wetter.ui.components.tileFill
import ch.rolfwalker.wetter.ui.theme.IconTone
import ch.rolfwalker.wetter.ui.theme.WxCardTitle
import ch.rolfwalker.wetter.ui.theme.WxPanel

/** Mond card (`MoonCard.svelte`): phase, illumination, today's rise / set, next full and new moon. Opens the calendar. */
@Composable
fun MoonCard(onOpen: (() -> Unit)? = null) {
    val store = WetterApp.instance.weatherStore
    val bundle = store.bundle ?: return
    val moon = MoonViewModel.make(bundle, store.now)
    val modifier = if (onOpen != null) Modifier.clip(RoundedCornerShape(24.dp)).clickable(onClickLabel = "Mondkalender öffnen", onClick = onOpen) else Modifier
    WxPanel(modifier) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            WxCardTitle("Mond", Icons.Rounded.Bedtime, IconTone.NIGHT)
            Spacer(Modifier.weight(1f))
            if (onOpen != null) Icon(Icons.Rounded.ChevronRight, null, Modifier.size(20.dp).alpha(0.6f))
        }
        Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(16.dp)) {
            MoonPhaseView(moon.info.cycle, Modifier.size(64.dp), moon.southern)
            Column {
                Text(moon.info.label, fontSize = 18.sp, fontWeight = FontWeight.SemiBold)
                Text(
                    "${moon.illuminationLabel} · ${moon.ageLabel}",
                    style = MaterialTheme.typography.bodyMedium,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }
        }
        data class Tile(val title: String, val value: String, val large: Boolean = false)
        val tiles = moon.today.events.map { Tile("Mond${it.label.lowercase()}", it.time, large = true) } +
            listOfNotNull(moon.today.note?.let { Tile(it, "") }) +
            listOf(Tile("Nächster Vollmond", moon.nextFull), Tile("Nächster Neumond", moon.nextNew))
        TileGrid(tiles, columns = 2) { t, mod ->
            Column(mod.clip(RoundedCornerShape(14.dp)).background(tileFill()).padding(12.dp), verticalArrangement = Arrangement.spacedBy(4.dp)) {
                Text(t.title, style = MaterialTheme.typography.bodyMedium, modifier = Modifier.alpha(0.8f))
                if (t.value.isNotEmpty()) {
                    Text(t.value, fontSize = if (t.large) 20.sp else 15.sp, fontWeight = FontWeight.SemiBold)
                }
            }
        }
    }
}

/** Mondkalender (`MoonDetail.svelte`) on the night sky: phase, rise / set today and tomorrow, next phases, 30 days. */
@Composable
fun MoonDetailSheet(onDismiss: () -> Unit) {
    val store = WetterApp.instance.weatherStore
    val bundle = store.bundle ?: return
    val now = store.now
    val moon = MoonViewModel.make(bundle, now)
    val phases = MoonViewModel.upcomingPhases(bundle, now, 4)
    val calendar = MoonViewModel.calendar(bundle, now, 30)
    val tomorrow = calendar.firstOrNull()?.let { MoonViewModel.day(Moon.addDays(it.date, 1), bundle) }
    WxSheet(title = "Mond · ${bundle.place.name}", onDismiss = onDismiss, scene = SkyScene.NIGHT) {
        Column(verticalArrangement = Arrangement.spacedBy(20.dp)) {
            Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(16.dp)) {
                MoonPhaseView(moon.info.cycle, Modifier.size(96.dp), moon.southern)
                Column {
                    Text(moon.info.label, style = MaterialTheme.typography.headlineSmall, fontWeight = FontWeight.SemiBold)
                    Text("${moon.illuminationLabel} · ${moon.waxingLabel}", style = MaterialTheme.typography.bodyMedium)
                }
            }
            Column {
                SectionTitle("Auf- und Untergang")
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    DayTile("Heute", moon.today, Modifier.weight(1f))
                    if (tomorrow != null) DayTile("Morgen", tomorrow, Modifier.weight(1f)) else Spacer(Modifier.weight(1f))
                }
            }
            Column {
                SectionTitle("Nächste Phasen")
                TileGrid(phases, columns = 2) { phase, mod ->
                    Row(
                        mod.clip(RoundedCornerShape(14.dp)).background(tileFill(onSky = true)).padding(12.dp),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(12.dp),
                    ) {
                        MoonPhaseView(phase.phase.offset, Modifier.size(32.dp), moon.southern)
                        Column {
                            Text(phase.label, style = MaterialTheme.typography.bodyMedium, fontWeight = FontWeight.Medium)
                            Text(phase.whenLabel, style = MaterialTheme.typography.bodySmall, modifier = Modifier.alpha(0.8f))
                        }
                    }
                }
            }
            Column {
                SectionTitle("Die nächsten 30 Tage")
                CalendarGrid(calendar, moon.southern)
                Text(
                    "Markiert: Neumond, Halbmond und Vollmond. Zeiten in der Ortszeit von ${bundle.place.name}.",
                    style = MaterialTheme.typography.bodySmall,
                    modifier = Modifier.padding(top = 8.dp).alpha(0.7f),
                )
            }
        }
    }
}

@Composable
private fun SectionTitle(text: String) {
    Text(
        text.uppercase(),
        style = MaterialTheme.typography.labelLarge,
        letterSpacing = 0.7.sp,
        modifier = Modifier.padding(bottom = 8.dp).alpha(0.7f).semantics { heading() },
    )
}

@Composable
private fun DayTile(title: String, day: MoonDayView, modifier: Modifier) {
    Column(modifier.clip(RoundedCornerShape(14.dp)).background(tileFill(onSky = true)).padding(12.dp), verticalArrangement = Arrangement.spacedBy(4.dp)) {
        Text(title, style = MaterialTheme.typography.bodyMedium, modifier = Modifier.alpha(0.8f))
        day.events.forEach {
            Text(
                "${if (it.kind == MoonDayEvent.Kind.RISE) "↑" else "↓"} ${it.label} ${it.time}",
                style = MaterialTheme.typography.bodyLarge,
                fontWeight = FontWeight.Medium,
            )
        }
        day.note?.let { Text(it, style = MaterialTheme.typography.bodyMedium, modifier = Modifier.alpha(0.8f)) }
    }
}

@Composable
private fun CalendarGrid(days: List<MoonCalendarDay>, southern: Boolean) {
    BoxWithConstraints(Modifier.fillMaxWidth()) {
        val columns = (maxWidth / 50.dp).toInt().coerceIn(5, 10)
        val ink = LocalContentColor.current
        Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
            days.chunked(columns).forEach { row ->
                Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                    row.forEach { day ->
                        val label = (day.phase?.label ?: "${Format.jsRound(day.illumination * 100).toInt()} % beleuchtet")
                        Column(
                            Modifier
                                .weight(1f)
                                .clip(RoundedCornerShape(12.dp))
                                .background(if (day.phase != null) Color(0xFFF3E9C6).copy(alpha = 0.16f) else Color.Transparent)
                                .then(if (day.isToday) Modifier.border(1.5.dp, ink, RoundedCornerShape(12.dp)) else Modifier)
                                .padding(vertical = 6.dp)
                                .clearAndSetSemantics { contentDescription = "${day.weekday} ${day.day}., $label" },
                            horizontalAlignment = Alignment.CenterHorizontally,
                            verticalArrangement = Arrangement.spacedBy(5.dp),
                        ) {
                            Text(day.weekday, fontSize = 11.sp, modifier = Modifier.alpha(0.7f))
                            MoonPhaseView(day.cycle, Modifier.size(28.dp), southern)
                            Text("${day.day}", fontSize = 12.sp, fontWeight = FontWeight.Medium)
                        }
                    }
                    repeat(columns - row.size) { Spacer(Modifier.weight(1f)) }
                }
            }
        }
    }
}

