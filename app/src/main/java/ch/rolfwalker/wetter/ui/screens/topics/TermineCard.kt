package ch.rolfwalker.wetter.ui.screens.topics

import android.Manifest
import android.content.Intent
import android.net.Uri
import android.provider.Settings
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.CalendarMonth
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.compose.LifecycleEventEffect
import ch.rolfwalker.wetter.WetterApp
import ch.rolfwalker.wetter.core.logic.Format
import ch.rolfwalker.wetter.core.model.Place
import ch.rolfwalker.wetter.core.store.CalendarEvent
import ch.rolfwalker.wetter.core.store.CalendarService
import ch.rolfwalker.wetter.core.store.PlaceStore
import ch.rolfwalker.wetter.core.store.WeatherStore
import ch.rolfwalker.wetter.ui.screens.mehr.tone
import ch.rolfwalker.wetter.ui.screens.mehr.vector
import ch.rolfwalker.wetter.ui.theme.IconTone
import ch.rolfwalker.wetter.ui.theme.WxCardTitle
import ch.rolfwalker.wetter.ui.theme.WxDimens
import ch.rolfwalker.wetter.ui.theme.WxPanel
import kotlinx.coroutines.launch
import java.time.LocalDate
import java.time.ZoneId

/** Events without a location use the user's own place, not whatever place is browsed. */
fun termineDefaultPlace(store: WeatherStore): Place = store.ownPlace ?: PlaceStore.loadHomePlace() ?: store.place

/** "Termine": calendar events of the next days with the weather at their time and place (iOS `TermineCard`). */
@Composable
fun TermineCard() {
    val store = WetterApp.instance.weatherStore
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    val termine = TermineStore
    val launcher = rememberLauncherForActivityResult(ActivityResultContracts.RequestPermission()) {
        scope.launch { termine.permissionAnswered(termineDefaultPlace(store), store.bundle) }
    }
    val defaultKey = PlaceStore.favoriteKey(termineDefaultPlace(store))

    LaunchedEffect(store.bundle?.fetchedAt, defaultKey) { termine.load(termineDefaultPlace(store), store.bundle) }
    // Permission may have changed in the system settings.
    LifecycleEventEffect(Lifecycle.Event.ON_RESUME) {
        val before = termine.access
        termine.refreshAccess()
        if (before != termine.access) scope.launch { termine.load(termineDefaultPlace(store), store.bundle) }
    }

    WxPanel {
        WxCardTitle(
            "Termine", Icons.Rounded.CalendarMonth, IconTone.WEEK,
            subtitle = "Wetter zu deinen Kalender-Terminen der nächsten ${TermineStore.HORIZON_DAYS} Tage",
        )
        when (termine.access) {
            CalendarService.Access.NOT_DETERMINED -> {
                Text(
                    "Titel und Zeiten bleiben auf dem Gerät. Für das Wetter werden nur die Orte der Termine abgefragt.",
                    style = MaterialTheme.typography.bodyMedium,
                )
                PillButton("Kalender verbinden", { launcher.launch(Manifest.permission.READ_CALENDAR) }, kind = PillKind.PRIMARY)
            }
            CalendarService.Access.DENIED -> {
                Text("Kein Zugriff auf den Kalender. Du kannst ihn in den Android-Einstellungen erlauben.", style = MaterialTheme.typography.bodyMedium)
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    PillButton("Erneut fragen", { launcher.launch(Manifest.permission.READ_CALENDAR) }, kind = PillKind.OUTLINE)
                    PillButton("Einstellungen öffnen", {
                        context.startActivity(
                            Intent(Settings.ACTION_APPLICATION_DETAILS_SETTINGS, Uri.parse("package:${context.packageName}"))
                                .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK),
                        )
                    })
                }
            }
            CalendarService.Access.GRANTED -> {
                if (termine.items.isEmpty()) {
                    MutedText(if (termine.loading) "Termine werden geladen …" else "Keine Termine in den nächsten ${TermineStore.HORIZON_DAYS} Tagen.")
                } else {
                    val zone = ZoneId.systemDefault()
                    val groups = termine.items.groupBy { it.event.start.atZone(zone).toLocalDate() }
                    Column(verticalArrangement = Arrangement.spacedBy(16.dp)) {
                        groups.keys.sorted().forEach { day ->
                            Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                                Text(dayLabel(day), style = MaterialTheme.typography.titleSmall)
                                groups[day].orEmpty().forEach { TermineRow(it) }
                            }
                        }
                    }
                }
            }
        }
    }
}

private fun dayLabel(day: LocalDate): String {
    val today = LocalDate.now()
    return when (day) {
        today -> "Heute"
        today.plusDays(1) -> "Morgen"
        else -> Format.weekdayDayMonth(day.year, day.monthValue, day.dayOfMonth)
    }
}

private fun timeRange(event: CalendarEvent): String {
    val a = Format.time(event.start, event.timeZoneId)
    val b = Format.time(event.end, event.timeZoneId)
    return if (a == b) a else "$a–$b"
}

/** One event with its weather. */
@Composable
fun TermineRow(item: TermineItem) {
    val summary = item.summary
    Row(
        Modifier
            .fillMaxWidth()
            .background(MaterialTheme.colorScheme.surfaceContainerHigh, RoundedCornerShape(WxDimens.tileRadius))
            .padding(12.dp)
            .semantics(mergeDescendants = true) {},
        horizontalArrangement = Arrangement.spacedBy(12.dp),
        verticalAlignment = Alignment.Top,
    ) {
        Box(Modifier.size(32.dp), contentAlignment = Alignment.Center) {
            if (summary != null) {
                Icon(summary.glyph.vector, summary.condition, Modifier.size(30.dp), tint = summary.mood.tone.current)
            } else {
                Icon(Icons.Rounded.CalendarMonth, null, Modifier.size(24.dp), tint = MaterialTheme.colorScheme.onSurfaceVariant.copy(alpha = 0.5f))
            }
        }
        Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(2.dp)) {
            Text(item.event.title, style = MaterialTheme.typography.bodyLarge, fontWeight = FontWeight.Medium)
            MutedText(if (item.ownLocation) "${timeRange(item.event)} · ${item.placeName}" else timeRange(item.event))
            if (summary != null) {
                summary.rain?.let { Text(it, style = MaterialTheme.typography.bodyMedium) }
                summary.advice?.let {
                    Text(
                        it,
                        style = MaterialTheme.typography.bodyMedium,
                        fontWeight = if (summary.notable) FontWeight.SemiBold else null,
                        color = if (summary.notable) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                }
            } else {
                MutedText("Prognose noch nicht verfügbar")
            }
        }
        summary?.let { Text(it.temperature, style = MaterialTheme.typography.bodyLarge, fontWeight = FontWeight.Medium) }
    }
}
