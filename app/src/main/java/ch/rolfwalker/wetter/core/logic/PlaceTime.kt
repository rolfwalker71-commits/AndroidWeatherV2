package ch.rolfwalker.wetter.core.logic

import ch.rolfwalker.wetter.core.model.WeatherBundle
import java.time.Instant
import java.time.ZoneId
import kotlin.math.floor

/** Seconds since the epoch as a Double (Swift's `timeIntervalSince1970`). */
val Instant.epochSecondsD: Double get() = epochSecond + nano / 1e9

/** Instant from Double seconds since the epoch. */
fun instantOfSeconds(seconds: Double): Instant {
    val whole = floor(seconds)
    return Instant.ofEpochSecond(whole.toLong(), ((seconds - whole) * 1e9).toLong())
}

/**
 * Place-local time handling. Open-Meteo (`timezone=auto`) returns wall-clock strings of the place without
 * offset ("2026-10-02T14:00"); those are *never* shifted through the device time zone. Instants with `Z` /
 * offset (station observations, alerts, `fetchedAt`) are converted into the requested zone.
 */
object PlaceTime {
    /** Calendar fields of a wall-clock time. */
    data class Parts(
        val year: Int,
        val month: Int,
        val day: Int,
        val hour: Int,
        val minute: Int,
        val second: Int = 0,
    ) {
        /** "yyyy-MM-dd" */
        val dateKey: String get() = dateKey(year, month, day)

        /** "HH:mm" */
        val clock: String get() = twoDigits(hour) + ":" + twoDigits(minute)

        /** Provider string "yyyy-MM-ddTHH:mm". */
        val providerString: String get() = "${dateKey}T$clock"

        /** 0 = Sunday … 6 = Saturday. */
        val weekday: Int get() = weekday(year, month, day)
        val minutesOfDay: Int get() = hour * 60 + minute
    }

    data class YMD(val year: Int, val month: Int, val day: Int)

    // region Time zones

    /** Zone for an IANA id; unknown / empty ids fall back to the device zone. */
    fun timeZone(id: String?): ZoneId {
        if (!id.isNullOrEmpty()) runCatching { return ZoneId.of(id) }
        return ZoneId.systemDefault()
    }

    /** Zone id of a bundle: `bundle.timezone`, else the place's, else the device zone. */
    fun zoneId(timezone: String?, placeTimezone: String? = null): String = when {
        !timezone.isNullOrEmpty() -> timezone
        !placeTimezone.isNullOrEmpty() -> placeTimezone
        else -> ZoneId.systemDefault().id
    }

    fun zoneId(bundle: WeatherBundle): String = zoneId(bundle.timezone, bundle.place.timezone)

    private fun offsetSeconds(zone: ZoneId, instant: Instant): Int = zone.rules.getOffset(instant).totalSeconds

    // endregion
    // region Parsing

    /** True for provider wall-clock strings: `yyyy-MM-ddTHH:mm` with optional `:ss` / `.fff`, no offset. */
    fun isNaiveLocal(iso: String): Boolean = naiveParts(iso) != null

    /** Fields of a naive provider string (`yyyy-MM-ddTHH:mm[:ss[.fff]]`), null for anything else. */
    fun naiveParts(iso: String): Parts? {
        if (iso.length < 16) return null
        val head = parseDateTimeHead(iso) ?: return null
        var i = 16
        var second = 0
        if (i < iso.length) {
            if (iso[i] != ':' || i + 3 > iso.length) return null
            second = digits(iso, i + 1, 2) ?: return null
            i += 3
            if (i < iso.length) {
                if (iso[i] != '.' || i + 1 >= iso.length) return null
                i += 1
                while (i < iso.length) {
                    if (!iso[i].isAsciiDigit()) return null
                    i += 1
                }
            }
        }
        return head.copy(second = second)
    }

    /** Fields of the date prefix of "yyyy-MM-dd…". */
    fun dateParts(iso: String): YMD? {
        if (iso.length < 10) return null
        val y = digits(iso, 0, 4) ?: return null
        if (iso[4] != '-') return null
        val m = digits(iso, 5, 2) ?: return null
        if (iso[7] != '-') return null
        val d = digits(iso, 8, 2) ?: return null
        return YMD(y, m, d)
    }

    /**
     * Parses any provider string into an instant. Naive strings are read in [zoneId] (device zone when null),
     * strings with `Z`/offset are absolute, a bare date is UTC midnight (as in JS).
     */
    fun date(iso: String, zoneId: String? = null): Instant? {
        naiveParts(iso)?.let { return instant(it, timeZone(zoneId)) }
        return parseInstant(iso)
    }

    /** Absolute ISO-8601 instant (`Z` / `±hh:mm`; seconds optional; bare date = UTC midnight). */
    fun parseInstant(iso: String): Instant? {
        val n = iso.length
        if (n < 10) return null
        val (y, m, d) = dateParts(iso) ?: return null
        if (m !in 1..12 || d !in 1..31) return null
        var hour = 0
        var minute = 0
        var seconds = 0
        var nanos = 0L
        var offset = 0
        if (n > 10) {
            if (!(iso[10] == 'T' || iso[10] == ' ') || n < 16) return null
            hour = digits(iso, 11, 2) ?: return null
            if (iso[13] != ':') return null
            minute = digits(iso, 14, 2) ?: return null
            var i = 16
            if (i < n && iso[i] == ':') {
                if (i + 3 > n) return null
                seconds = digits(iso, i + 1, 2) ?: return null
                i += 3
                if (i < n && iso[i] == '.') {
                    i += 1
                    var scale = 100_000_000L
                    var any = false
                    while (i < n && iso[i].isAsciiDigit()) {
                        nanos += (iso[i] - '0') * scale
                        scale /= 10
                        i += 1
                        any = true
                    }
                    if (!any) return null
                }
            }
            if (i < n) {
                when (iso[i]) {
                    'Z' -> if (i + 1 != n) return null
                    '+', '-' -> {
                        val sign = if (iso[i] == '+') 1 else -1
                        val oh = digits(iso, i + 1, 2) ?: return null
                        var om = 0
                        var j = i + 3
                        if (j < n && iso[j] == ':') j += 1
                        if (j < n) {
                            om = digits(iso, j, 2) ?: return null
                            if (j + 2 != n) return null
                        }
                        offset = sign * (oh * 3600 + om * 60)
                    }
                    else -> return null
                }
            }
        }
        val epoch = daysFromCivil(y, m, d) * 86_400L + hour * 3600 + minute * 60 + seconds - offset
        return Instant.ofEpochSecond(epoch, nanos)
    }

    /**
     * Wall-clock seconds of a naive provider string read as if it were UTC (for differences / ordering of two
     * provider strings of the same place; immune to DST). Falls back to the real instant.
     */
    fun wallSeconds(iso: String): Double? {
        naiveParts(iso)?.let { p ->
            return daysFromCivil(p.year, p.month, p.day) * 86_400.0 + p.hour * 3600 + p.minute * 60 + p.second
        }
        return parseInstant(iso)?.epochSecondsD
    }

    // endregion
    // region Wall clock of an instant

    /** Wall-clock fields of an instant in a zone (device zone when null / unknown). */
    fun parts(date: Instant, zoneId: String?): Parts {
        val zone = timeZone(zoneId)
        val t = date.epochSecondsD + offsetSeconds(zone, date)
        val whole = floor(t)
        val days = floor(whole / 86_400).toInt()
        val sod = (whole - days * 86_400.0).toInt()
        val c = civilFromDays(days)
        return Parts(c.year, c.month, c.day, sod / 3600, (sod % 3600) / 60, sod % 60)
    }

    /** Wall-clock fields of a provider string: naive strings as written, instants converted into the zone. */
    fun parts(iso: String, zoneId: String?): Parts? {
        naiveParts(iso)?.let { return it }
        val date = parseInstant(iso) ?: return null
        return parts(date, zoneId)
    }

    /** Calendar day of a provider string: naive and bare dates as written, instants in the device zone. */
    fun calendarDay(iso: String): YMD? {
        naiveParts(iso)?.let { return YMD(it.year, it.month, it.day) }
        if (isBareDate(iso)) dateParts(iso)?.let { return it }
        val date = parseInstant(iso) ?: return null
        val p = parts(date, null)
        return YMD(p.year, p.month, p.day)
    }

    /** Current wall clock in a zone. */
    fun now(zoneId: String?, at: Instant = Instant.now()): Parts = parts(at, zoneId)

    /** Current time as a provider string ("yyyy-MM-ddTHH:mm") in the place's zone. */
    fun nowString(zoneId: String?, at: Instant = Instant.now()): String = now(zoneId, at).providerString

    /** Provider string of an instant in a zone. */
    fun providerString(date: Instant, zoneId: String?): String = parts(date, zoneId).providerString

    /** The instant a wall-clock time denotes in a zone. */
    fun instant(parts: Parts, zone: ZoneId): Instant {
        val wall = daysFromCivil(parts.year, parts.month, parts.day) * 86_400.0 +
            parts.hour * 3600 + parts.minute * 60 + parts.second
        // Two-step offset resolution, same as moon.ts `zonedMidnight`.
        var t = wall - offsetSeconds(zone, instantOfSeconds(wall))
        t = wall - offsetSeconds(zone, instantOfSeconds(t))
        return instantOfSeconds(t)
    }

    // endregion
    // region Day helpers

    /** "yyyy-MM-dd" of a provider string (first 10 characters, like `iso.slice(0, 10)`). */
    fun dayKey(iso: String): String = iso.take(10)

    fun isSameCalendarDay(a: String, b: String): Boolean = a.take(10) == b.take(10)

    /** Calendar date "yyyy-MM-dd" of an instant in a zone (moon.ts `zonedDate`). */
    fun dateKey(date: Instant, zoneId: String?): String = parts(date, zoneId).dateKey

    /** Midnight of the calendar day "yyyy-MM-dd" in a zone, as an instant (moon.ts `zonedMidnight`). */
    fun midnight(isoDate: String, zoneId: String?): Instant {
        val d = dateParts(isoDate) ?: YMD(1970, 1, 1)
        return instant(Parts(d.year, d.month, d.day, 0, 0), timeZone(zoneId))
    }

    /** "yyyy-MM-dd" plus [days] (moon.ts `addDays`). */
    fun addDays(isoDate: String, days: Int): String {
        val d = dateParts(isoDate) ?: YMD(1970, 1, 1)
        val c = civilFromDays(daysFromCivil(d.year, d.month, d.day) + days)
        return dateKey(c.year, c.month, c.day)
    }

    /** Provider string shifted by [minutes] of wall-clock time ("yyyy-MM-ddTHH:mm"); null if unparseable. */
    fun addingMinutes(iso: String, minutes: Int): String? {
        val p = naiveParts(iso) ?: return null
        val total = daysFromCivil(p.year, p.month, p.day) * 1440 + p.minutesOfDay + minutes
        val days = Math.floorDiv(total, 1440)
        val minute = total - days * 1440
        val c = civilFromDays(days)
        return dateKey(c.year, c.month, c.day) + "T" + twoDigits(minute / 60) + ":" + twoDigits(minute % 60)
    }

    /** Hour of day (0–23) of a provider string, null if unparseable. */
    fun hour(iso: String, zoneId: String? = null): Int? = parts(iso, zoneId)?.hour

    /** 0 = Sunday … 6 = Saturday of a calendar date. */
    fun weekday(year: Int, month: Int, day: Int): Int {
        val days = daysFromCivil(year, month, day)
        return ((days % 7) + 11) % 7 // 1970-01-01 was a Thursday (4)
    }

    // endregion
    // region ISO instants (UTC)

    /** `new Date().toISOString()` equivalent: "2026-10-02T12:58:01.123Z". */
    fun isoString(date: Instant): String {
        val ms = date.toEpochMilli()
        val days = Math.floorDiv(ms, 86_400_000L).toInt()
        val msOfDay = (ms - days * 86_400_000L).toInt()
        val c = civilFromDays(days)
        val h = msOfDay / 3_600_000
        val mi = (msOfDay % 3_600_000) / 60_000
        val s = (msOfDay % 60_000) / 1000
        val f = msOfDay % 1000
        return dateKey(c.year, c.month, c.day) + "T" + twoDigits(h) + ":" + twoDigits(mi) + ":" + twoDigits(s) +
            "." + f.toString().padStart(3, '0') + "Z"
    }

    // endregion
    // region Internals

    fun twoDigits(v: Int): String = if (v in 0..9) "0$v" else "$v"

    fun dateKey(year: Int, month: Int, day: Int): String =
        year.toString().padStart(4, '0') + "-" + month.toString().padStart(2, '0') + "-" + day.toString().padStart(2, '0')

    private fun isBareDate(iso: String) = iso.length == 10 && dateParts(iso) != null

    private fun Char.isAsciiDigit() = this in '0'..'9'

    private fun digits(s: String, start: Int, count: Int): Int? {
        if (start + count > s.length) return null
        var v = 0
        for (i in start until start + count) {
            if (!s[i].isAsciiDigit()) return null
            v = v * 10 + (s[i] - '0')
        }
        return v
    }

    /** "yyyy-MM-ddTHH:mm" head without range validation (the PWA regex does none). */
    private fun parseDateTimeHead(s: String): Parts? {
        val y = digits(s, 0, 4) ?: return null
        if (s[4] != '-') return null
        val m = digits(s, 5, 2) ?: return null
        if (s[7] != '-') return null
        val d = digits(s, 8, 2) ?: return null
        if (s[10] != 'T') return null
        val h = digits(s, 11, 2) ?: return null
        if (s[13] != ':') return null
        val mi = digits(s, 14, 2) ?: return null
        return Parts(y, m, d, h, mi)
    }

    /** Days since 1970-01-01 of a proleptic Gregorian date (Howard Hinnant's algorithm). */
    fun daysFromCivil(year: Int, month: Int, day: Int): Int {
        val y = if (month <= 2) year - 1 else year
        val era = (if (y >= 0) y else y - 399) / 400
        val yoe = y - era * 400
        val mp = (month + 9) % 12
        val doy = (153 * mp + 2) / 5 + day - 1
        val doe = yoe * 365 + yoe / 4 - yoe / 100 + doy
        return era * 146_097 + doe - 719_468
    }

    fun civilFromDays(days: Int): YMD {
        val z = days + 719_468
        val era = (if (z >= 0) z else z - 146_096) / 146_097
        val doe = z - era * 146_097
        val yoe = (doe - doe / 1460 + doe / 36_524 - doe / 146_096) / 365
        val y = yoe + era * 400
        val doy = doe - (365 * yoe + yoe / 4 - yoe / 100)
        val mp = (5 * doy + 2) / 153
        val d = doy - (153 * mp + 2) / 5 + 1
        val m = if (mp < 10) mp + 3 else mp - 9
        return YMD(if (m <= 2) y + 1 else y, m, d)
    }

    // endregion
}
