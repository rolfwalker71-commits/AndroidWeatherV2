package ch.rolfwalker.wetter.ui.screens.luft

import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.LocalFlorist
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import ch.rolfwalker.wetter.WetterApp
import ch.rolfwalker.wetter.core.logic.Format
import ch.rolfwalker.wetter.core.logic.PlaceTime
import ch.rolfwalker.wetter.core.logic.PollenReading
import ch.rolfwalker.wetter.core.logic.PollenReport
import ch.rolfwalker.wetter.ui.screens.mehr.fill
import ch.rolfwalker.wetter.ui.screens.topics.ChipFlow
import ch.rolfwalker.wetter.ui.screens.topics.MutedText
import ch.rolfwalker.wetter.ui.screens.topics.PlaceChip
import ch.rolfwalker.wetter.ui.theme.IconTone
import ch.rolfwalker.wetter.ui.theme.WxCardTitle
import ch.rolfwalker.wetter.ui.theme.WxDimens
import ch.rolfwalker.wetter.ui.theme.WxPanel
import java.time.Instant
import kotlin.math.roundToInt

/** Zone of the MeteoSwiss pollen stations (timestamps are UTC). */
internal const val POLLEN_ZONE = "Europe/Zurich"

/**
 * Pollen from the nearest MeteoSwiss station (iOS `PollenCard`): what flies now by official load class, the pollen
 * year and the last 48 hours of the chosen species. Only shown within Switzerland.
 */
@Composable
fun PollenCard() {
    val store = WetterApp.instance.weatherStore
    val pollen = WetterApp.instance.pollenStore
    var selected by rememberSaveable { mutableStateOf<String?>(null) }

    LaunchedEffect(store.place.key) { pollen.load(store.place) }

    val report = pollen.report ?: return
    val reading = current(report, selected)
    WxPanel {
        WxCardTitle("Pollen", Icons.Rounded.LocalFlorist, IconTone.FLOWER, subtitle = subtitle(report))
        Status(report)
        ActiveRows(report) { selected = it }
        YearSection(report, reading) { selected = it }
        HourlySection(reading)
        MutedText("Quelle: MeteoSchweiz · Stufen nach mittlerer Tageskonzentration")
    }
}

private fun subtitle(report: PollenReport): String {
    var line = "Messstation ${report.station.name} · ${report.distanceKm.roundToInt()} km"
    report.updated?.let { line += " · Stand ${Format.time(it, POLLEN_ZONE)}" }
    return line
}

internal fun shortDate(date: Instant): String {
    val p = PlaceTime.parts(date, POLLEN_ZONE)
    return Format.dayMonth(p.day, p.month)
}

private fun current(report: PollenReport, selected: String?): PollenReading {
    val id = selected ?: report.active.firstOrNull()?.id ?: report.lastSeen?.first?.id ?: "grass"
    return report.readings.firstOrNull { it.id == id } ?: report.readings.last()
}

@Composable
private fun Status(report: PollenReport) {
    val active = report.active
    val top = active.firstOrNull()
    if (top != null) {
        val parts = listOf("${top.species.name}: ${top.currentClass.label.lowercase()}") +
            active.drop(1).take(2).map { "${it.species.name} ${it.currentClass.label.lowercase()}" }
        Text(parts.joinToString(" · "), style = MaterialTheme.typography.bodyLarge, fontWeight = FontWeight.Medium)
    } else {
        Column(verticalArrangement = Arrangement.spacedBy(2.dp)) {
            Text("Zurzeit kein Pollenflug", style = MaterialTheme.typography.bodyLarge, fontWeight = FontWeight.Medium)
            report.lastSeen?.let { (reading, day) ->
                MutedText("Zuletzt gemessen: ${reading.species.name} am ${shortDate(day.date)}")
            }
        }
    }
}

@Composable
private fun ActiveRows(report: PollenReport, onSelect: (String) -> Unit) {
    val active = report.active
    if (active.isEmpty()) return
    Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
        active.forEach { reading ->
            val tone = reading.currentClass.tone
            Row(
                Modifier
                    .fillMaxWidth()
                    .background(tone.fill, RoundedCornerShape(WxDimens.tileRadius))
                    .clickable(role = Role.Button, onClickLabel = "Pollenjahr anzeigen") { onSelect(reading.id) }
                    .padding(12.dp),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(10.dp),
            ) {
                LevelDot(tone)
                Text(reading.species.name, style = MaterialTheme.typography.bodyLarge, fontWeight = FontWeight.Medium, modifier = Modifier.weight(1f))
                Text(reading.currentClass.label, style = MaterialTheme.typography.bodyLarge, fontWeight = FontWeight.Medium)
                MutedText("${(reading.current ?: 0.0).roundToInt()} /m³")
            }
        }
        val quiet = report.readings.filter { !it.isActive }.map { it.species.name }
        if (quiet.isNotEmpty()) MutedText("Kein Pollenflug: ${quiet.joinToString(", ")}")
    }
}

@Composable
private fun YearSection(report: PollenReport, reading: PollenReading, onSelect: (String) -> Unit) {
    val first = reading.year.firstOrNull() ?: return
    val species = reading.species
    val year = PlaceTime.parts(first.date, POLLEN_ZONE).year
    Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
        ChipFlow {
            report.readings.forEach { r -> PlaceChip(r.species.name, r.id == reading.id, { onSelect(r.id) }) }
        }
        Text("Pollenjahr $year · ${species.name}", style = MaterialTheme.typography.titleSmall)
        PollenYearChart(reading, year)
        val peak = reading.peak
        if (peak != null && peak.mean >= 1) {
            MutedText(
                "Höhepunkt: ${shortDate(peak.date)} mit ${peak.mean.roundToInt()} /m³ " +
                    "(${species.classify(peak.mean).label.lowercase()})",
            )
        }
    }
}

@Composable
private fun HourlySection(reading: PollenReading) {
    if (reading.hours.size < 3) return
    val species = reading.species
    Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
        Text("Heute im Verlauf · ${species.name}", style = MaterialTheme.typography.titleSmall)
        PollenHourChart(reading)
        reading.hours.maxByOrNull { it.value }?.takeIf { it.value >= 1 }?.let { peak ->
            MutedText(
                "Spitze: ${peak.value.roundToInt()} /m³ (${species.classify(peak.value).label.lowercase()}) · " +
                    "stündliche Werte der letzten ${reading.hours.size} h",
            )
        }
    }
}
