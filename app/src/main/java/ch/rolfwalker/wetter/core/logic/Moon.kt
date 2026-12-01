package ch.rolfwalker.wetter.core.logic

import java.time.Instant
import kotlin.math.abs
import kotlin.math.acos
import kotlin.math.asin
import kotlin.math.atan2
import kotlin.math.cos
import kotlin.math.floor
import kotlin.math.max
import kotlin.math.sin
import kotlin.math.sqrt
import kotlin.math.tan

enum class MainPhase(
    val label: String,
    /** Position in the lunation: 0 new, 0.25 first quarter, 0.5 full, 0.75 last quarter. */
    val offset: Double,
) {
    NEW("Neumond", 0.0),
    FIRST("Zunehmender Halbmond", 0.25),
    FULL("Vollmond", 0.5),
    LAST("Abnehmender Halbmond", 0.75);

    /** Widget wording (MoonCore.swift). */
    val shortLabel: String
        get() = when (this) {
            NEW -> "Neumond"
            FIRST -> "Erstes Viertel"
            FULL -> "Vollmond"
            LAST -> "Letztes Viertel"
        }
}

/** Eight-step phase icon for compact widgets (iOS `moonphase.*` SF Symbols). */
enum class MoonPhaseIcon {
    NEW_MOON, WAXING_CRESCENT, FIRST_QUARTER, WAXING_GIBBOUS, FULL_MOON, WANING_GIBBOUS, LAST_QUARTER, WANING_CRESCENT;

    companion object {
        fun of(cycle: Double): MoonPhaseIcon = when {
            cycle < 0.03 || cycle >= 0.97 -> NEW_MOON
            cycle < 0.22 -> WAXING_CRESCENT
            cycle < 0.28 -> FIRST_QUARTER
            cycle < 0.47 -> WAXING_GIBBOUS
            cycle < 0.53 -> FULL_MOON
            cycle < 0.72 -> WANING_GIBBOUS
            cycle < 0.78 -> LAST_QUARTER
            else -> WANING_CRESCENT
        }
    }
}

data class MoonInfo(
    /** Days since the last new moon (0 … ~29.5). */
    val phase: Double,
    /** Position in the cycle: 0 new, 0.25 first quarter, 0.5 full, 0.75 last quarter. */
    val cycle: Double,
    /** Illuminated fraction of the disk, 0 … 1. */
    val illumination: Double,
    val waxing: Boolean,
    val label: String,
) {
    /** Widget phase icon. */
    val icon: MoonPhaseIcon get() = MoonPhaseIcon.of(cycle)
}

data class PhaseEvent(val phase: MainPhase, val date: Instant)

data class MoonTimes(val rise: Instant?, val set: Instant?, val alwaysUp: Boolean, val alwaysDown: Boolean)

data class MoonDayEvent(val kind: Kind, val date: Instant) {
    enum class Kind { RISE, SET }
}

data class MoonDay(val times: MoonTimes, val events: List<MoonDayEvent>)

/**
 * Moon phase, illumination, main phase instants and rise/set times — computed locally (`moon.ts`).
 * Main phases follow Meeus, "Astronomical Algorithms" ch. 49; position, illumination and rise/set follow
 * the low-precision suncalc approach. Instants are carried as integer-truncated milliseconds, like JS `Date`.
 */
object Moon {
    private const val RAD = Math.PI / 180
    private const val DAY_MS = 86_400_000.0
    private const val HOUR_MS = 3_600_000.0
    private const val J1970 = 2_440_588.0
    private const val J2000 = 2_451_545.0
    private const val OBLIQUITY = RAD * 23.4397
    const val SYNODIC = 29.530588853

    private fun trunc(x: Double) = if (x < 0) -floor(-x) else floor(x)

    // region Main phases (Meeus ch. 49)

    /** JDE is Terrestrial Time; ΔT ≈ 69 s in the 2020s. `new Date(x)` truncates to whole ms. */
    private fun jdeToMs(jde: Double) = trunc((jde - J1970 + 0.5) * DAY_MS - 69_000)

    private fun phaseMs(k: Double, phase: MainPhase): Double {
        val t = k / 1236.85
        val t2 = t * t
        val t3 = t2 * t
        val t4 = t3 * t
        val jde = 2_451_550.09766 + 29.530588861 * k + 0.00015437 * t2 - 0.00000015 * t3 + 0.00000000073 * t4
        val e = 1 - 0.002516 * t - 0.0000074 * t2
        val m = RAD * (2.5534 + 29.1053567 * k - 0.0000014 * t2 - 0.00000011 * t3)
        val mp = RAD * (201.5643 + 385.81693528 * k + 0.0107582 * t2 + 0.00001238 * t3 - 0.000000058 * t4)
        val f = RAD * (160.7108 + 390.67050284 * k - 0.0016118 * t2 - 0.00000227 * t3 + 0.000000011 * t4)
        val om = RAD * (124.7746 - 1.56375588 * k + 0.0020672 * t2 + 0.00000215 * t3)
        var c: Double
        if (phase == MainPhase.NEW || phase == MainPhase.FULL) {
            val n = phase == MainPhase.NEW
            c = (if (n) -0.4072 else -0.40614) * sin(mp) +
                (if (n) 0.17241 else 0.17302) * e * sin(m) +
                (if (n) 0.01608 else 0.01614) * sin(2 * mp) +
                (if (n) 0.01039 else 0.01043) * sin(2 * f) +
                (if (n) 0.00739 else 0.00734) * e * sin(mp - m) -
                (if (n) 0.00514 else 0.00515) * e * sin(mp + m) +
                (if (n) 0.00208 else 0.00209) * e * e * sin(2 * m) -
                0.00111 * sin(mp - 2 * f) -
                0.00057 * sin(mp + 2 * f) +
                0.00056 * e * sin(2 * mp + m) -
                0.00042 * sin(3 * mp) +
                0.00042 * e * sin(m + 2 * f) +
                0.00038 * e * sin(m - 2 * f) -
                0.00024 * e * sin(2 * mp - m) -
                0.00017 * sin(om)
        } else {
            c = -0.62801 * sin(mp) +
                0.17172 * e * sin(m) -
                0.01183 * e * sin(mp + m) +
                0.00862 * sin(2 * mp) +
                0.00804 * sin(2 * f) +
                0.00454 * e * sin(mp - m) +
                0.00204 * e * e * sin(2 * m) -
                0.0018 * sin(mp - 2 * f) -
                0.0007 * sin(mp + 2 * f) -
                0.0004 * sin(3 * mp) -
                0.00034 * e * sin(2 * mp - m) +
                0.00032 * e * sin(m + 2 * f) +
                0.00032 * e * sin(m - 2 * f) -
                0.00028 * e * e * sin(mp + 2 * m) +
                0.00027 * e * sin(2 * mp + m) -
                0.00017 * sin(om)
            val w = 0.00306 - 0.00038 * e * cos(m) + 0.00026 * cos(mp) - 0.00002 * cos(mp - m) +
                0.00002 * cos(mp + m) + 0.00002 * cos(2 * f)
            c += if (phase == MainPhase.FIRST) w else -w
        }
        return jdeToMs(jde + c)
    }

    /** 2000-01-06T18:14Z in ms. */
    private val EPOCH_NEW_MOON_MS = PlaceTime.daysFromCivil(2000, 1, 6) * DAY_MS + (18 * 60 + 14) * 60_000.0

    /** Lunation index k (new moon of 2000-01-06 = 0) just before [ms]. */
    private fun lunationBefore(ms: Double): Double {
        val k = floor((ms - EPOCH_NEW_MOON_MS) / (SYNODIC * DAY_MS))
        return if (phaseMs(k + 1, MainPhase.NEW) <= ms) k + 1 else k
    }

    private fun ms(date: Instant): Double = date.toEpochMilli().toDouble()

    private fun date(ms: Double): Instant = Instant.ofEpochMilli(ms.toLong())

    /** The next [count] main phases strictly after [from], in order. */
    fun nextMainPhases(from: Instant = Instant.now(), count: Int = 4): List<PhaseEvent> {
        val fromMs = ms(from)
        val events = ArrayList<PhaseEvent>()
        var k = lunationBefore(fromMs) - 1
        while (events.size < count) {
            for (phase in MainPhase.entries) {
                val at = phaseMs(k + phase.offset, phase)
                if (at > fromMs) events += PhaseEvent(phase, date(at))
                if (events.size >= count) break
            }
            k += 1
        }
        return events
    }

    fun nextPhase(phase: MainPhase, from: Instant = Instant.now()): Instant {
        val fromMs = ms(from)
        var k = lunationBefore(fromMs) - 1
        while (true) {
            val at = phaseMs(k + phase.offset, phase)
            if (at > fromMs) return date(at)
            k += 1
        }
    }

    // endregion
    // region Position & illumination (suncalc)

    private fun toDays(ms: Double) = ms / DAY_MS - 0.5 + J1970 - J2000

    private fun rightAscension(l: Double, b: Double) = atan2(sin(l) * cos(OBLIQUITY) - tan(b) * sin(OBLIQUITY), cos(l))

    private fun declination(l: Double, b: Double) = asin(sin(b) * cos(OBLIQUITY) + cos(b) * sin(OBLIQUITY) * sin(l))

    private fun sunCoords(d: Double): Pair<Double, Double> {
        val m = RAD * (357.5291 + 0.98560028 * d)
        val c = RAD * (1.9148 * sin(m) + 0.02 * sin(2 * m) + 0.0003 * sin(3 * m))
        val l = m + c + RAD * 102.9372 + Math.PI
        return declination(l, 0.0) to rightAscension(l, 0.0)
    }

    private data class MoonCoords(val ra: Double, val dec: Double, val dist: Double)

    private fun moonCoords(d: Double): MoonCoords {
        val l0 = RAD * (218.316 + 13.176396 * d)
        val m = RAD * (134.963 + 13.064993 * d)
        val f = RAD * (93.272 + 13.22935 * d)
        val l = l0 + RAD * 6.289 * sin(m)
        val b = RAD * 5.128 * sin(f)
        return MoonCoords(rightAscension(l, b), declination(l, b), 385_001 - 20_905 * cos(m))
    }

    private fun moonAltitude(ms: Double, lat: Double, lon: Double): Double {
        val d = toDays(ms)
        val c = moonCoords(d)
        val phi = RAD * lat
        val h0 = RAD * (280.16 + 360.9856235 * d) + RAD * lon - c.ra
        val h = asin(sin(phi) * sin(c.dec) + cos(phi) * cos(c.dec) * cos(h0))
        val hr = max(h, 0.0)
        return h + 0.0002967 / tan(hr + 0.00312536 / (hr + 0.08901179))
    }

    private fun illuminatedFraction(ms: Double): Double {
        val d = toDays(ms)
        val (sunDec, sunRa) = sunCoords(d)
        val moon = moonCoords(d)
        val sunDist = 149_598_000.0
        val phi = acos(sin(sunDec) * sin(moon.dec) + cos(sunDec) * cos(moon.dec) * cos(sunRa - moon.ra))
        val inc = atan2(sunDist * sin(phi), moon.dist - sunDist * cos(phi))
        return (1 + cos(inc)) / 2
    }

    // endregion
    // region Public API

    /** Within this many days of a main phase instant, the day carries that phase's name. */
    private const val MAIN_PHASE_WINDOW = 1.0

    fun info(date: Instant = Instant.now()): MoonInfo {
        val t = ms(date)
        val k = lunationBefore(t)
        val lastNew = phaseMs(k, MainPhase.NEW)
        val nextNew = phaseMs(k + 1, MainPhase.NEW)
        val cycle = (t - lastNew) / (nextNew - lastNew)
        val phase = cycle * SYNODIC
        val illumination = illuminatedFraction(t)
        val probes = listOf(k to MainPhase.NEW, k to MainPhase.FIRST, k to MainPhase.FULL, k to MainPhase.LAST, (k + 1) to MainPhase.NEW)
        var label = ""
        for ((kk, p) in probes) {
            val at = phaseMs(kk + p.offset, p)
            if (abs(t - at) < MAIN_PHASE_WINDOW * DAY_MS) {
                label = p.label
                break
            }
        }
        if (label.isEmpty()) {
            label = when {
                cycle < 0.25 -> "Zunehmende Sichel"
                cycle < 0.5 -> "Zunehmender Mond"
                cycle < 0.75 -> "Abnehmender Mond"
                else -> "Abnehmende Sichel"
            }
        }
        return MoonInfo(phase, cycle, illumination, cycle < 0.5, label)
    }

    /** Rise and set of the moon within [start, start + 24 h) at the given location. */
    fun times(start: Instant, lat: Double, lon: Double): MoonTimes {
        val t0 = ms(start)
        val hc = 0.133 * RAD
        fun alt(hours: Double) = moonAltitude(t0 + hours * HOUR_MS, lat, lon) - hc
        var h0 = alt(0.0)
        var rise: Double? = null
        var set: Double? = null
        var ye = 0.0
        var i = 1.0
        while (i <= 24) {
            val h1 = alt(i)
            val h2 = alt(i + 1)
            val a = (h0 + h2) / 2 - h1
            val b = (h2 - h0) / 2
            val xe = -b / (2 * a)
            ye = (a * xe + b) * xe + h1
            val d = b * b - 4 * a * h1
            var roots = 0
            var x1 = 0.0
            var x2 = 0.0
            if (d >= 0) {
                val dx = sqrt(d) / (abs(a) * 2)
                x1 = xe - dx
                x2 = xe + dx
                if (abs(x1) <= 1) roots += 1
                if (abs(x2) <= 1) roots += 1
                if (x1 < -1) x1 = x2
            }
            if (roots == 1) {
                if (h0 < 0) rise = i + x1 else set = i + x1
            } else if (roots == 2) {
                rise = i + (if (ye < 0) x2 else x1)
                set = i + (if (ye < 0) x1 else x2)
            }
            if (rise != null && set != null) break
            h0 = h2
            i += 2
        }
        val none = rise == null && set == null
        return MoonTimes(
            rise = rise?.let { date(trunc(t0 + it * HOUR_MS)) },
            set = set?.let { date(trunc(t0 + it * HOUR_MS)) },
            alwaysUp = none && ye > 0,
            alwaysDown = none && ye <= 0,
        )
    }

    /** Midnight of the calendar day `yyyy-MM-dd` in [timeZone], as an instant. */
    fun zonedMidnight(isoDate: String, timeZone: String?): Instant = PlaceTime.midnight(isoDate, timeZone)

    /** Calendar date `yyyy-MM-dd` of an instant in [timeZone]. */
    fun zonedDate(date: Instant, timeZone: String?): String = PlaceTime.dateKey(date, timeZone)

    fun addDays(isoDate: String, days: Int): String = PlaceTime.addDays(isoDate, days)

    /** Rise/set during the place's local calendar day, sorted chronologically. */
    fun dayEvents(isoDate: String, timeZone: String?, lat: Double, lon: Double): MoonDay {
        val times = times(zonedMidnight(isoDate, timeZone), lat, lon)
        val events = listOfNotNull(
            times.rise?.let { MoonDayEvent(MoonDayEvent.Kind.RISE, it) },
            times.set?.let { MoonDayEvent(MoonDayEvent.Kind.SET, it) },
        ).sortedBy { it.date }
        return MoonDay(times, events)
    }

    // endregion
}
