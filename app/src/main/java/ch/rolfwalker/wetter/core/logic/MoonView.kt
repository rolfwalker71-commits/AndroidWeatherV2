package ch.rolfwalker.wetter.core.logic

import ch.rolfwalker.wetter.core.model.WeatherBundle
import java.time.Instant
import kotlin.math.abs
import kotlin.math.cos
import kotlin.math.floor
import kotlin.math.min

data class MoonEventView(
    val kind: MoonDayEvent.Kind,
    /** "Aufgang" / "Untergang" */
    val label: String,
    /** "HH:mm" in the place's time zone. */
    val time: String,
)

data class MoonDayView(
    val events: List<MoonEventView>,
    /** Shown when the moon neither rises nor sets that day (or only one of the two). */
    val note: String?,
)

data class UpcomingPhase(
    val phase: MainPhase,
    val label: String,
    /** "Sa., 26. Sept. · 14:05" in the place's time zone. */
    val whenLabel: String,
)

data class MoonCalendarDay(
    val date: String,
    val day: Int,
    val weekday: String,
    val cycle: Double,
    val illumination: Double,
    val phase: MainPhase?,
    val isToday: Boolean,
)

/** Everything the Mond card / detail sheet shows (`moon-view.ts`). */
data class MoonViewModel(
    val info: MoonInfo,
    val southern: Boolean,
    val timeZone: String,
    val today: MoonDayView,
    val nextFull: String,
    val nextNew: String,
) {
    /** "12 Tage alt" (MoonCard). */
    val ageLabel: String
        get() {
            val days = floor(info.phase).toInt()
            return "$days ${if (days == 1) "Tag" else "Tage"} alt"
        }

    /** "63 % beleuchtet" */
    val illuminationLabel: String get() = "${Format.jsRound(info.illumination * 100).toInt()} % beleuchtet"

    /** "zunehmend" / "abnehmend" (MoonDetail). */
    val waxingLabel: String get() = if (info.waxing) "zunehmend" else "abnehmend"

    companion object {
        /** e.g. "Sa., 26. Sept." in the place's zone. */
        fun formatDate(date: Instant, timeZone: String): String {
            val p = PlaceTime.parts(date, timeZone)
            return Format.weekdayDayMonth(p.year, p.month, p.day)
        }

        fun formatDateTime(date: Instant, timeZone: String): String =
            "${formatDate(date, timeZone)} · ${Format.time(date, timeZone)}"

        fun day(isoDate: String, bundle: WeatherBundle): MoonDayView {
            val tz = PlaceTime.zoneId(bundle)
            val (times, events) = Moon.dayEvents(isoDate, tz, bundle.place.latitude, bundle.place.longitude)
            val view = events.map {
                MoonEventView(it.kind, if (it.kind == MoonDayEvent.Kind.RISE) "Aufgang" else "Untergang", Format.time(it.date, tz))
            }
            val note = when {
                times.alwaysUp -> "Den ganzen Tag über dem Horizont"
                times.alwaysDown -> "Den ganzen Tag unter dem Horizont"
                times.rise == null -> "Kein Mondaufgang an diesem Tag"
                times.set == null -> "Kein Monduntergang an diesem Tag"
                else -> null
            }
            return MoonDayView(view, note)
        }

        fun make(bundle: WeatherBundle, now: Instant = Instant.now()): MoonViewModel {
            val tz = PlaceTime.zoneId(bundle)
            return MoonViewModel(
                info = Moon.info(now),
                southern = bundle.place.latitude < 0,
                timeZone = tz,
                today = day(Moon.zonedDate(now, tz), bundle),
                nextFull = formatDate(Moon.nextPhase(MainPhase.FULL, now), tz),
                nextNew = formatDate(Moon.nextPhase(MainPhase.NEW, now), tz),
            )
        }

        /** Compact line for favourite cards, e.g. "Mond ↓ 01:00 · ↑ 17:16". */
        fun timesLine(day: MoonDayView): String {
            if (day.events.isEmpty()) return day.note ?: ""
            return "Mond " + day.events.joinToString(" · ") { "${if (it.kind == MoonDayEvent.Kind.RISE) "↑" else "↓"} ${it.time}" }
        }

        fun upcomingPhases(bundle: WeatherBundle, now: Instant = Instant.now(), count: Int = 4): List<UpcomingPhase> {
            val tz = PlaceTime.zoneId(bundle)
            return Moon.nextMainPhases(now, count).map { UpcomingPhase(it.phase, it.phase.label, formatDateTime(it.date, tz)) }
        }

        /** One entry per local day, starting today, with the phase at local noon. */
        fun calendar(bundle: WeatherBundle, now: Instant = Instant.now(), days: Int = 30): List<MoonCalendarDay> {
            val tz = PlaceTime.zoneId(bundle)
            val today = Moon.zonedDate(now, tz)
            val end = Moon.zonedMidnight(Moon.addDays(today, days), tz)
            val phaseByDate = HashMap<String, MainPhase>()
            for (event in Moon.nextMainPhases(Moon.zonedMidnight(today, tz), 6)) {
                if (event.date < end) phaseByDate[Moon.zonedDate(event.date, tz)] = event.phase
            }
            return (0 until days).map { i ->
                val date = Moon.addDays(today, i)
                val noon = Moon.zonedMidnight(date, tz).plusSeconds(12 * 3600)
                val info = Moon.info(noon)
                MoonCalendarDay(
                    date = date,
                    day = date.drop(8).take(2).toIntOrNull() ?: 0,
                    weekday = Format.weekday(date),
                    cycle = info.cycle,
                    illumination = info.illumination,
                    phase = phaseByDate[date],
                    isToday = i == 0,
                )
            }
        }
    }
}

/**
 * Geometry of the moon-phase disc (`MoonPhase.svelte`): the lit area is the bright limb semicircle closed by the
 * elliptical terminator, drawn in a 100 × 100 box (centre 50, radius 48).
 */
data class MoonPhaseShape(
    /** Horizontal radius of the terminator ellipse (vertical radius is [RADIUS]). */
    val terminatorRx: Double,
    /** SVG arc sweep flag of the limb semicircle (1 = clockwise, waxing). */
    val limbSweep: Int,
    /** SVG arc sweep flag of the terminator ellipse. */
    val terminatorSweep: Int,
    /** New moon: draw no lit area. */
    val nearlyNew: Boolean,
) {
    /** SVG path of the lit area (same string as the PWA builds; `PathParser` can read it). */
    val litPath: String
        get() {
            val r = RADIUS
            val c = CENTER
            val rx = Format.fixed(terminatorRx, 3)
            fun p(x: Double) = Format.plain(x)
            return "M ${p(c)} ${p(c - r)} A ${p(r)} ${p(r)} 0 0 $limbSweep ${p(c)} ${p(c + r)} " +
                "A $rx ${p(r)} 0 0 $terminatorSweep ${p(c)} ${p(c - r)} Z"
        }

    companion object {
        const val RADIUS = 48.0
        const val CENTER = 50.0

        fun of(cycle: Double): MoonPhaseShape {
            val p = ((cycle % 1) + 1) % 1
            val waxing = p < 0.5
            val c = cycle % 1
            return MoonPhaseShape(
                terminatorRx = abs(cos(2 * Math.PI * p)) * RADIUS,
                limbSweep = if (waxing) 1 else 0,
                terminatorSweep = if (waxing) (if (p < 0.25) 0 else 1) else (if (p > 0.75) 1 else 0),
                nearlyNew = min(c, 1 - c) < 0.012,
            )
        }
    }
}
