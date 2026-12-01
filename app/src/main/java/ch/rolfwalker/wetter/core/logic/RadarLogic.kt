package ch.rolfwalker.wetter.core.logic

/** Radar page labels computed inside `WeatherRadar.svelte`; plain values so they work with any frame type. */
object RadarLogic {
    /** "HH:mm" of a unix timestamp in seconds, device time zone. */
    fun clock(unix: Double): String = Format.time(instantOfSeconds(unix), null)

    /** Label of the active frame, e.g. "14:10 · Prognose". */
    fun frameLabel(unix: Double, isNowcast: Boolean): String = clock(unix) + if (isNowcast) " · Prognose" else ""

    /** "13:00 – 15:00 · 25 Bilder · 13 Vergangenheit · 12 Prognose" (with non-breaking spaces as in the PWA). */
    fun rangeLabel(times: List<Double>, isNowcast: List<Boolean>): String {
        if (times.size < 2) return times.firstOrNull()?.let { clock(it) } ?: ""
        val nowcast = isNowcast.count { it }
        val past = isNowcast.size - nowcast
        val nbsp = " "
        val bits = mutableListOf(
            "${clock(times.first())}$nbsp–$nbsp${clock(times.last())}",
            "${times.size}${nbsp}Bilder",
        )
        if (past > 0) bits += "$past${nbsp}Vergangenheit"
        if (nowcast > 0) bits += "$nowcast${nbsp}Prognose"
        return bits.joinToString(" · ")
    }
}
