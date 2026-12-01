package ch.rolfwalker.wetter.ui.screens.jetzt

import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.ChevronRight
import androidx.compose.material.icons.rounded.Close
import androidx.compose.material.icons.rounded.Event
import androidx.compose.material.icons.rounded.Warning
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import ch.rolfwalker.wetter.WetterApp
import ch.rolfwalker.wetter.core.api.PushApi
import ch.rolfwalker.wetter.core.api.WeatherApi
import ch.rolfwalker.wetter.core.logic.DayArc
import ch.rolfwalker.wetter.core.logic.DaySummary
import ch.rolfwalker.wetter.core.logic.EventSummary
import ch.rolfwalker.wetter.core.logic.EventWeather
import ch.rolfwalker.wetter.core.logic.Format
import ch.rolfwalker.wetter.core.logic.SectionID
import ch.rolfwalker.wetter.core.logic.TopicID
import ch.rolfwalker.wetter.core.logic.WarningsLogic
import ch.rolfwalker.wetter.core.model.AlertItem
import ch.rolfwalker.wetter.core.model.AvalancheBulletin
import ch.rolfwalker.wetter.core.model.Place
import ch.rolfwalker.wetter.core.store.CalendarEvent
import ch.rolfwalker.wetter.core.store.CalendarService
import ch.rolfwalker.wetter.core.store.PlaceStore
import ch.rolfwalker.wetter.ui.LocalUi
import ch.rolfwalker.wetter.ui.components.WeatherIcon
import ch.rolfwalker.wetter.ui.components.color
import ch.rolfwalker.wetter.ui.components.fill
import ch.rolfwalker.wetter.ui.theme.IconTone
import ch.rolfwalker.wetter.ui.theme.WxCardTitle
import ch.rolfwalker.wetter.ui.theme.WxPanel
import ch.rolfwalker.wetter.core.logic.ScaleTone
import kotlinx.coroutines.async
import kotlinx.coroutines.coroutineScope
import java.time.Duration

/** Teaser under the hero: one sentence about the next 24 hours with a small temperature curve. Opens Prognose. */
@Composable
fun DaySummaryCard() {
    val store = WetterApp.instance.weatherStore
    val ui = LocalUi.current
    val bundle = store.bundle ?: return
    val summary = DaySummary.make(bundle) ?: return
    val arc = remember(bundle) { DayArc.of(bundle) }
    WxPanel(Modifier.clip(RoundedCornerShape(24.dp)).clickable(onClickLabel = "Prognose öffnen") { ui.goSection(SectionID.VERLAUF) }, padding = 14.dp) {
        Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(12.dp)) {
            WeatherIcon(summary.glyph, size = 30.dp)
            Text(summary.text, style = MaterialTheme.typography.bodyLarge, fontWeight = FontWeight.Medium, modifier = Modifier.weight(1f))
            if (arc != null) Sparkline(arc)
            Icon(Icons.Rounded.ChevronRight, null, Modifier.size(20.dp).alpha(0.6f))
        }
    }
}

@Composable
private fun Sparkline(arc: DayArc) {
    val color = MaterialTheme.colorScheme.primary
    Canvas(Modifier.size(72.dp, 32.dp)) {
        val span = maxOf(4.0, arc.tMax.temperature - arc.tMin.temperature)
        val floor = arc.tMin.temperature - span * 0.2
        val ceil = arc.tMax.temperature + span * 0.2
        val n = arc.points.size
        fun pt(i: Int) = Offset(
            size.width * i / (n - 1).coerceAtLeast(1),
            (size.height * (1 - (arc.points[i].temperature - floor) / (ceil - floor))).toFloat(),
        )
        val line = smoothPath((0 until n).map(::pt))
        val area = Path().apply {
            addPath(line)
            lineTo(size.width, size.height)
            lineTo(0f, size.height)
            close()
        }
        drawPath(area, color.copy(alpha = 0.15f))
        drawPath(line, color, style = Stroke(2.dp.toPx(), cap = StrokeCap.Round))
    }
}

/** Catmull-Rom style smooth path through [points]. */
fun smoothPath(points: List<Offset>): Path = Path().apply {
    if (points.isEmpty()) return@apply
    moveTo(points[0].x, points[0].y)
    for (i in 0 until points.size - 1) {
        val p0 = points[maxOf(0, i - 1)]
        val p1 = points[i]
        val p2 = points[i + 1]
        val p3 = points[minOf(points.size - 1, i + 2)]
        val c1 = Offset(p1.x + (p2.x - p0.x) / 6f, p1.y + (p2.y - p0.y) / 6f)
        val c2 = Offset(p2.x - (p3.x - p1.x) / 6f, p2.y - (p3.y - p1.y) / 6f)
        cubicTo(c1.x, c1.y, c2.x, c2.y, p2.x, p2.y)
    }
}

/**
 * Warnungen (`WarningsCard.svelte`): Meteoalarm alerts of the place plus an available SLF avalanche level.
 * Hidden while there is nothing to warn about. Reloads with every place and every refresh.
 */
@Composable
fun WarningsCard() {
    val store = WetterApp.instance.weatherStore
    val place = store.place
    var alerts by remember { mutableStateOf(emptyList<AlertItem>()) }
    var avalanche by remember { mutableStateOf<AvalancheBulletin?>(null) }
    var loadedKey by remember { mutableStateOf<String?>(null) }
    LaunchedEffect(place.key, store.bundle?.fetchedAt) {
        if (loadedKey != null && loadedKey != place.key) {
            alerts = emptyList()
            avalanche = null
        }
        val (a, b) = coroutineScope {
            val a = async { PushApi.fetchAlerts(place.latitude, place.longitude, place) }
            val b = async { PushApi.fetchAvalanche(place.latitude, place.longitude) }
            a.await() to b.await()
        }
        alerts = a
        avalanche = WarningsLogic.shownAvalanche(b)
        loadedKey = place.key
    }
    if (!WarningsLogic.isVisible(alerts, avalanche)) return
    WxPanel {
        WxCardTitle("Warnungen", Icons.Rounded.Warning, IconTone.THERMO)
        avalanche?.let { av ->
            ToneTile(ScaleTone.WARN) {
                Text(av.source, style = MaterialTheme.typography.bodyMedium, modifier = Modifier.alpha(0.8f))
                Text(av.label, style = MaterialTheme.typography.bodyLarge, fontWeight = FontWeight.Medium)
                if (av.note.isNotEmpty()) Text(av.note, style = MaterialTheme.typography.bodyMedium, modifier = Modifier.padding(top = 4.dp).alpha(0.8f))
            }
        }
        alerts.forEach { alert ->
            ToneTile(WarningsLogic.tone(alert.severity)) {
                Text(alert.event, style = MaterialTheme.typography.bodyLarge, fontWeight = FontWeight.Medium)
                WarningsLogic.validity(alert, store.bundle, place)?.let {
                    Text(it, style = MaterialTheme.typography.bodyMedium, modifier = Modifier.padding(top = 4.dp).alpha(0.8f))
                }
                WarningsLogic.shownHeadline(alert)?.let {
                    Text(it, style = MaterialTheme.typography.bodyMedium, modifier = Modifier.padding(top = 4.dp).alpha(0.8f))
                }
                alert.area?.takeIf { it.isNotEmpty() }?.let {
                    Text("$it · ${alert.source}", style = MaterialTheme.typography.bodyMedium, modifier = Modifier.padding(top = 4.dp).alpha(0.75f))
                }
            }
        }
    }
}

@Composable
private fun ToneTile(tone: ScaleTone, content: @Composable () -> Unit) {
    Row(
        Modifier
            .fillMaxWidth()
            .clip(RoundedCornerShape(14.dp))
            .background(tone.fill),
    ) {
        Box(Modifier.padding(vertical = 10.dp).padding(start = 8.dp).size(4.dp, 40.dp).clip(RoundedCornerShape(2.dp)).background(tone.color))
        Column(Modifier.padding(12.dp)) { content() }
    }
}

/** A calendar event with the weather during it. */
private data class TermineHint(val event: CalendarEvent, val summary: EventSummary)

/**
 * Jetzt hint: upcoming events (next 36 h) whose weather deserves a look. Hidden without calendar access or
 * without such events; the cross hides it for good (Einstellungen → Karten brings it back).
 */
@Composable
fun TermineHintCard() {
    val store = WetterApp.instance.weatherStore
    val settings = WetterApp.instance.settings
    val ui = LocalUi.current
    var items by remember { mutableStateOf(emptyList<TermineHint>()) }
    val defaultPlace: Place = store.ownPlace ?: store.place
    LaunchedEffect(store.bundle?.fetchedAt, defaultPlace.key) {
        val calendar = CalendarService()
        if (calendar.access != CalendarService.Access.GRANTED) {
            items = emptyList()
            return@LaunchedEffect
        }
        val now = java.time.Instant.now()
        val horizon = now.plus(Duration.ofHours(36))
        val events = calendar.upcoming(2, now).filter { it.start < horizon }
        if (events.isEmpty()) {
            items = emptyList()
            return@LaunchedEffect
        }
        val current = store.bundle
        val bundle = if (current != null && PlaceStore.samePlace(current.place, defaultPlace)) current
        else runCatching { WeatherApi.fetchWeatherLite(defaultPlace) }.getOrNull()
        items = if (bundle == null) emptyList() else events.mapNotNull { e ->
            EventWeather.summary(e.start, e.end, bundle)?.takeIf { it.notable }?.let { TermineHint(e, it) }
        }
    }
    if (items.isEmpty()) return
    Box {
        WxPanel(Modifier.clip(RoundedCornerShape(24.dp)).clickable(role = Role.Button, onClickLabel = "Alle Termine öffnen") { ui.openTopic(TopicID.TERMINE) }) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                WxCardTitle("Termine mit Wetter", Icons.Rounded.Event, IconTone.WEEK)
                Spacer(Modifier.weight(1f))
                Spacer(Modifier.size(40.dp))
            }
            items.take(2).forEach { TermineRow(it) }
        }
        IconButton(onClick = { settings.updateShowTermineHint(false) }, modifier = Modifier.align(Alignment.TopEnd).padding(6.dp)) {
            Icon(Icons.Rounded.Close, "Hinweis ausblenden", Modifier.size(18.dp), tint = MaterialTheme.colorScheme.onSurfaceVariant)
        }
    }
}

@Composable
private fun TermineRow(item: TermineHint) {
    val zone = item.event.timeZoneId
    val a = Format.time(item.event.start, zone)
    val b = Format.time(item.event.end, zone)
    Row(
        Modifier
            .fillMaxWidth()
            .clip(RoundedCornerShape(14.dp))
            .background(ch.rolfwalker.wetter.ui.components.tileFill())
            .padding(12.dp),
        horizontalArrangement = Arrangement.spacedBy(12.dp),
    ) {
        WeatherIcon(item.summary.glyph, size = 32.dp)
        Column(Modifier.weight(1f)) {
            Text(item.event.title, style = MaterialTheme.typography.bodyLarge, fontWeight = FontWeight.Medium)
            Text(if (a == b) a else "$a–$b", style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
            item.summary.rain?.let { Text(it, style = MaterialTheme.typography.bodyMedium) }
            item.summary.advice?.let {
                Text(it, style = MaterialTheme.typography.bodyMedium, fontWeight = FontWeight.SemiBold, color = MaterialTheme.colorScheme.primary)
            }
        }
        Text(item.summary.temperature, style = MaterialTheme.typography.bodyLarge, fontWeight = FontWeight.Medium)
    }
}
