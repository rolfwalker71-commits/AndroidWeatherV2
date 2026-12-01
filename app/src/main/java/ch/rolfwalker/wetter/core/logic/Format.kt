package ch.rolfwalker.wetter.core.logic

import ch.rolfwalker.wetter.core.model.HourPoint
import ch.rolfwalker.wetter.core.model.Place
import ch.rolfwalker.wetter.core.model.StationObservation
import ch.rolfwalker.wetter.core.model.WindUnit
import java.math.BigDecimal
import java.math.MathContext
import java.math.RoundingMode
import java.time.Instant
import kotlin.math.abs
import kotlin.math.floor
import kotlin.math.max

/** C `printf("%.nf")`: exact binary value, ties to even (Swift `String(format:)`). */
fun fixed(value: Double, digits: Int): String =
    if (!value.isFinite()) value.toString()
    else BigDecimal(value).setScale(digits, RoundingMode.HALF_EVEN).toPlainString()

/**
 * de-CH formatting of weather values, times and labels (`format.ts`). Output is byte-identical to the PWA's
 * `Intl.NumberFormat('de-CH')` / `Intl.DateTimeFormat('de-CH')` (apostrophe thousands separator U+2019, `.`
 * decimal point, `-0` quirk included), independent of the device locale.
 */
object Format {
    // region Numbers

    /** `Math.round`: halves round toward +∞, `-0` is preserved. */
    fun jsRound(x: Double): Double {
        if (!x.isFinite()) return x
        val f = floor(x)
        val r = if (x - f >= 0.5) f + 1 else f
        if (r == 0.0 && (x < 0 || 1.0 / x < 0)) return -0.0
        return r
    }

    private fun isNegative(x: Double) = x < 0 || (x == 0.0 && 1.0 / x < 0)

    /** `Intl.NumberFormat('de-CH', { maximumFractionDigits: n })` (half away from zero on the shortest decimal). */
    fun intl(x: Double, maxFractionDigits: Int): String {
        if (x.isNaN()) return "NaN"
        val negative = isNegative(x)
        if (x.isInfinite()) return if (negative) "-∞" else "∞"
        val body = decimalString(abs(x), maxFractionDigits)
        return if (negative) "-$body" else body
    }

    /** `numberDe.format(x)` */
    fun integer(x: Double): String = intl(x, 0)

    fun integer(x: Int): String = intl(x.toDouble(), 0)

    /** `numberOne.format(x)` */
    fun oneDecimal(x: Double): String = intl(x, 1)

    /** `Number.prototype.toFixed` (exact binary value, ties round up in magnitude, sign kept for negatives). */
    fun fixed(x: Double, digits: Int): String {
        if (x.isNaN()) return "NaN"
        if (x.isInfinite()) return if (x < 0) "-Infinity" else "Infinity"
        val text = BigDecimal(abs(x)).setScale(digits, RoundingMode.HALF_UP).toPlainString()
        return if (x < 0) "-$text" else text
    }

    /** JS `String(number)`: `23` not `23.0`, `23.5` as is. */
    fun plain(x: Double): String {
        if (x.isNaN()) return "NaN"
        if (x.isInfinite()) return if (x < 0) "-Infinity" else "Infinity"
        if (x == 0.0) return "0"
        val (digits, point) = shortestDigits(abs(x))
        val sign = if (x < 0) "-" else ""
        val ds = digits.joinToString("")
        val k = digits.size
        return sign + when {
            point in k..21 -> ds + "0".repeat(point - k)
            point in 1..21 -> ds.substring(0, point) + "." + ds.substring(point)
            point in -5..0 -> "0." + "0".repeat(-point) + ds
            else -> {
                val e = point - 1
                val mant = if (k == 1) ds else ds[0] + "." + ds.substring(1)
                mant + "e" + (if (e >= 0) "+" else "-") + abs(e)
            }
        }
    }

    private fun decimalString(x: Double, f: Int): String {
        var (digits, point) = shortestDigits(x)
        if (digits.isEmpty()) return "0"
        val keep = point + f
        var kept: MutableList<Int> = when {
            keep < 0 -> mutableListOf()
            keep >= digits.size -> digits.toMutableList()
            else -> {
                val roundUp = digits[keep] >= 5
                val k = digits.take(keep).toMutableList()
                if (roundUp) {
                    var i = k.size - 1
                    var carry = true
                    while (carry && i >= 0) {
                        if (k[i] == 9) { k[i] = 0; i -= 1 } else { k[i] += 1; carry = false }
                    }
                    if (carry) { k.add(0, 1); point += 1 }
                }
                k
            }
        }
        digits = kept
        val intPart = StringBuilder()
        if (point <= 0) intPart.append('0') else for (i in 0 until point) intPart.append(if (i < digits.size) ('0' + digits[i]) else '0')
        var frac = ""
        if (point < digits.size) {
            val sb = StringBuilder()
            if (point < 0) sb.append("0".repeat(-point))
            for (i in max(point, 0) until digits.size) sb.append('0' + digits[i])
            frac = sb.toString().trimEnd('0')
            if (frac.length > f) frac = frac.take(f)
        }
        val grouped = group(intPart.toString())
        return if (frac.isEmpty()) grouped else "$grouped.$frac"
    }

    /**
     * Digits of the shortest round-trip representation and the decimal point position
     * (value = 0.d1d2… × 10^point). Empty for 0.
     */
    private fun shortestDigits(x: Double): Pair<List<Int>, Int> {
        if (x == 0.0) return emptyList<Int>() to 0
        val exact = BigDecimal(x)
        var best: BigDecimal = exact
        for (p in 1..17) {
            val r = exact.round(MathContext(p, RoundingMode.HALF_EVEN))
            if (r.toDouble() == x) { best = r; break }
        }
        val s = best.stripTrailingZeros()
        val unscaled = s.unscaledValue().abs().toString()
        val digits = unscaled.map { it - '0' }
        val point = unscaled.length - s.scale()
        return digits to point
    }

    private fun group(intPart: String): String {
        if (intPart.length <= 3) return intPart
        val out = StringBuilder()
        intPart.forEachIndexed { i, c ->
            if (i > 0 && (intPart.length - i) % 3 == 0) out.append('’')
            out.append(c)
        }
        return out.toString()
    }

    // endregion
    // region Weather values

    fun temp(value: Double): String = "${integer(jsRound(value) + 0.0)}°" // + 0.0 turns -0.0 into 0.0

    fun tempExact(value: Double): String = "${oneDecimal(value)}°"

    fun kmh(value: Double): String = wind(value, WindUnit.KMH)

    /** Numeric wind only (no unit) so compact charts can show km/h or m/s consistently. */
    fun windValue(valueKmh: Double, unit: WindUnit = WindUnit.KMH): String =
        if (unit == WindUnit.MS) oneDecimal(valueKmh / 3.6) else integer(jsRound(valueKmh))

    fun wind(valueKmh: Double, unit: WindUnit = WindUnit.KMH): String {
        val v = windValue(valueKmh, unit)
        return if (unit == WindUnit.MS) "$v m/s" else "$v km/h"
    }

    /** "km/h" or "m/s" */
    fun windUnitLabel(unit: WindUnit): String = if (unit == WindUnit.MS) "m/s" else "km/h"

    fun mm(value: Double): String = "${oneDecimal(value)} mm"

    fun percent(value: Double): String = "${integer(jsRound(value))} %"

    fun hpa(value: Double): String = "${integer(jsRound(value))} hPa"

    // endregion
    // region Dates & times

    private val WEEKDAYS_SHORT = listOf("So", "Mo", "Di", "Mi", "Do", "Fr", "Sa")
    private val WEEKDAYS_LONG = listOf("Sonntag", "Montag", "Dienstag", "Mittwoch", "Donnerstag", "Freitag", "Samstag")
    private val MONTHS_SHORT = listOf("Jan.", "Feb.", "März", "Apr.", "Mai", "Juni", "Juli", "Aug.", "Sept.", "Okt.", "Nov.", "Dez.")

    /** "Fr" */
    fun weekday(iso: String): String {
        val d = PlaceTime.calendarDay(iso) ?: return ""
        return WEEKDAYS_SHORT[PlaceTime.weekday(d.year, d.month, d.day)]
    }

    /** "Freitag" */
    fun weekdayLong(iso: String): String {
        val d = PlaceTime.calendarDay(iso) ?: return ""
        return WEEKDAYS_LONG[PlaceTime.weekday(d.year, d.month, d.day)]
    }

    /** "2. Okt." */
    fun dayMonth(iso: String): String {
        val d = PlaceTime.calendarDay(iso) ?: return ""
        return dayMonth(d.day, d.month)
    }

    fun dayMonth(day: Int, month: Int): String = "$day. ${MONTHS_SHORT[month - 1]}"

    /** "Fr., 2. Okt." (weekday + day + month, as `Intl` renders the combination). */
    fun weekdayDayMonth(year: Int, month: Int, day: Int): String =
        "${WEEKDAYS_SHORT[PlaceTime.weekday(year, month, day)]}., ${dayMonth(day, month)}"

    /** Provider times are place wall clock; only instants with `Z` / offset convert into the zone. */
    fun isNaiveLocalTime(iso: String): Boolean = PlaceTime.isNaiveLocal(iso)

    /**
     * "HH:mm" (`formatTime`). Naive provider strings are shown as written; instants are converted into
     * [timeZone] (device zone when null). Unparseable input yields "".
     */
    fun time(iso: String, timeZone: String? = null): String = PlaceTime.parts(iso, timeZone)?.clock ?: ""

    /** "HH:mm" of an instant in a zone. */
    fun time(date: Instant, timeZone: String?): String = PlaceTime.parts(date, timeZone).clock

    /** de-CH 24 h clock as hh:mm (`formatHour`). */
    fun hour(iso: String): String = time(iso)

    /** Spoken hour label for lists, e.g. "08 Uhr" (`formatHourLabel`). */
    fun hourLabel(iso: String): String {
        val p = PlaceTime.parts(iso, null) ?: return ""
        return "${PlaceTime.twoDigits(p.hour)} Uhr"
    }

    fun sourceLine(station: StationObservation?, timeZone: String? = null): String {
        if (station == null) return "Modell Open-Meteo"
        station.observedAt?.let { observed ->
            val t = time(observed, timeZone)
            if (t.isNotEmpty()) return "Modell Open-Meteo · Station ${station.id} $t"
        }
        return "Modell Open-Meteo · Station ${station.id}"
    }

    fun stationLine(station: StationObservation, timeZone: String? = null): String {
        val parts = mutableListOf("${station.name} ${tempExact(station.temperature)}")
        station.observedAt?.let { parts += "gemessen ${time(it, timeZone)}" }
        return parts.joinToString(" · ")
    }

    /** "vor 5 Min." etc. Empty for unparseable input (`formatUpdatedRelative`). */
    fun updatedRelative(iso: String, now: Instant = Instant.now()): String {
        val then = PlaceTime.parseInstant(iso) ?: return ""
        val minutes = max(0.0, jsRound((now.epochSecondsD * 1000 - then.epochSecondsD * 1000) / 60_000)).toInt()
        if (minutes < 1) return "gerade eben"
        if (minutes == 1) return "vor 1 Min."
        if (minutes < 60) return "vor $minutes Min."
        val hours = minutes / 60
        if (hours == 1) return "vor 1 Std."
        if (hours < 24) return "vor $hours Std."
        val days = hours / 24
        if (days == 1) return "vor 1 Tag"
        return "vor $days Tagen"
    }

    fun updatedAt(iso: String, now: Instant = Instant.now()): String {
        val relative = updatedRelative(iso, now)
        val exact = time(iso)
        return if (relative.isEmpty()) exact else "$relative · $exact"
    }

    fun refreshStatus(iso: String, stale: Boolean, now: Instant = Instant.now(), offline: Boolean = false): String {
        val w = updatedAt(iso, now)
        return when {
            offline -> "Offline · Stand $w"
            stale -> "Zwischengespeichert · $w"
            else -> "Aktualisiert $w"
        }
    }

    /** Settings "Gerätestatus" timestamps: time only for today (device clock), else "Fr., 2. Okt., 14:05". */
    fun deviceTimestamp(iso: String?, now: Instant = Instant.now()): String {
        val date = iso?.let { PlaceTime.parseInstant(it) } ?: return ""
        val p = PlaceTime.parts(date, null)
        val n = PlaceTime.parts(now, null)
        if (p.dateKey == n.dateKey) return p.clock
        return weekdayDayMonth(p.year, p.month, p.day) + ", " + p.clock
    }

    // endregion
    // region Places & directions

    fun placeLabel(place: Place): String {
        val parts = mutableListOf(place.name)
        place.admin1?.takeIf { it.isNotEmpty() && it != place.name }?.let { parts += it }
        place.country?.takeIf { it.isNotEmpty() }?.let { parts += it }
        return parts.joinToString(", ")
    }

    fun placeShort(place: Place): String {
        val cc = place.countryCode
        val admin1 = place.admin1
        if (!cc.isNullOrEmpty() && !admin1.isNullOrEmpty() && admin1 != place.name) return "${place.name}, $admin1"
        if (!cc.isNullOrEmpty()) return "${place.name}, $cc"
        return place.name
    }

    private val COMPASS = listOf("N", "NNO", "NO", "ONO", "O", "OSO", "SO", "SSO", "S", "SSW", "SW", "WSW", "W", "WNW", "NW", "NNW")

    /** Compass point in German ("NNO", "O", …) of a bearing in degrees (`windDirection`). */
    fun windDirection(degrees: Double): String {
        val r = jsRound(degrees / 22.5)
        if (!r.isFinite()) return "N"
        val index = (r.toLong() % 16).toInt() // JS `%` keeps the dividend's sign
        return if (index in 0..15) COMPASS[index] else "N"
    }

    fun isSameCalendarDay(a: String, b: String): Boolean = PlaceTime.isSameCalendarDay(a, b)

    fun hoursOnDay(hours: List<HourPoint>, date: String): List<HourPoint> = hours.filter { isSameCalendarDay(it.time, date) }

    // endregion
    // region Alerts

    private fun alertWhen(iso: String, timeZone: String?): String {
        val p = PlaceTime.parts(iso, timeZone) ?: return ""
        return "${dayMonth(p.day, p.month)} ${p.clock}"
    }

    /** "gültig 2. Okt. 14:00 – 3. Okt. 06:00", "gültig bis …", "gültig ab …" or null (`formatAlertValidity`). */
    fun alertValidity(onset: String?, expires: String?, timeZone: String? = null): String? {
        val start = onset?.takeIf { PlaceTime.parts(it, timeZone) != null }?.let { alertWhen(it, timeZone) } ?: ""
        val end = expires?.takeIf { PlaceTime.parts(it, timeZone) != null }?.let { alertWhen(it, timeZone) } ?: ""
        return when {
            start.isNotEmpty() && end.isNotEmpty() -> "gültig $start – $end"
            end.isNotEmpty() -> "gültig bis $end"
            start.isNotEmpty() -> "gültig ab $start"
            else -> null
        }
    }

    // endregion
}

/** Pure geography helpers (`geo.ts`). */
object Geo {
    fun haversineKm(lat1: Double, lon1: Double, lat2: Double, lon2: Double): Double =
        ch.rolfwalker.wetter.core.api.GeoDistance.haversineKm(lat1, lon1, lat2, lon2)

    fun isSwitzerland(place: Place): Boolean = ch.rolfwalker.wetter.core.api.GeoDistance.isSwitzerland(place)

    fun inMittelland(lat: Double, lon: Double): Boolean = lat in 46.7..47.65 && lon in 6.4..9.7

    fun southOfAlps(lat: Double): Boolean = lat < 46.35
}
