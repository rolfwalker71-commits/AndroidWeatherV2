package ch.rolfwalker.wetter.core.api

import ch.rolfwalker.wetter.core.model.Place
import java.time.Instant
import java.time.LocalDateTime
import java.time.ZoneId
import java.time.ZoneOffset
import java.time.format.DateTimeFormatter
import java.time.temporal.ChronoUnit
import kotlin.math.atan2
import kotlin.math.cos
import kotlin.math.pow
import kotlin.math.sin
import kotlin.math.sqrt

/**
 * Time parsing the services need: ISO instants (`fetchedAt`, observation times) and provider strings
 * ("2026-10-02T14:00") in a given zone.
 */
object ServiceTime {
    /** Clock used by all services; replaceable so tests can freeze time. */
    var now: () -> Instant = { Instant.now() }

    /** `new Date(iso)` for full ISO-8601 instants (with zone designator). */
    fun parseInstant(iso: String): Instant? =
        runCatching { Instant.parse(iso) }.getOrNull()
            ?: runCatching { java.time.OffsetDateTime.parse(iso).toInstant() }.getOrNull()

    /** `date.toISOString()`: UTC with milliseconds. */
    fun isoString(instant: Instant): String =
        DateTimeFormatter.ofPattern("yyyy-MM-dd'T'HH:mm:ss.SSS'Z'")
            .format(instant.truncatedTo(ChronoUnit.MILLIS).atOffset(ZoneOffset.UTC))

    /** Milliseconds since epoch for a provider time string in [zone]; null when malformed. `yyyy-MM-ddTHH:mm[:ss]`. */
    fun providerMillis(value: String, zone: ZoneId): Double? {
        if (value.length < 16 || value[4] != '-' || value[7] != '-' || value[10] != 'T' || value[13] != ':') return null
        fun number(from: Int, to: Int): Int? {
            var result = 0
            for (i in from until to) {
                val d = value[i] - '0'
                if (d !in 0..9) return null
                result = result * 10 + d
            }
            return result
        }
        val year = number(0, 4) ?: return null
        val month = number(5, 7) ?: return null
        val day = number(8, 10) ?: return null
        val hour = number(11, 13) ?: return null
        val minute = number(14, 16) ?: return null
        var second = 0
        if (value.length >= 19 && value[16] == ':') second = number(17, 19) ?: return null
        return runCatching {
            LocalDateTime.of(year, month, day, hour, minute, second).atZone(zone).toInstant().toEpochMilli().toDouble()
        }.getOrNull()
    }

    fun zone(id: String?): ZoneId = id?.let { runCatching { ZoneId.of(it) }.getOrNull() } ?: ZoneOffset.UTC
}

/** Distance helpers the networking services need (`haversineKm` / `isSwitzerland` of geo.ts). */
object GeoDistance {
    fun haversineKm(lat1: Double, lon1: Double, lat2: Double, lon2: Double): Double {
        fun rad(v: Double) = v * Math.PI / 180
        val dLat = rad(lat2 - lat1)
        val dLon = rad(lon2 - lon1)
        val a = sin(dLat / 2).pow(2) + cos(rad(lat1)) * cos(rad(lat2)) * sin(dLon / 2).pow(2)
        return 6371 * 2 * atan2(sqrt(a), sqrt(1 - a))
    }

    fun isSwitzerland(place: Place): Boolean {
        if (place.countryCode?.uppercase() == "CH") return true
        return place.latitude in 45.8..47.85 && place.longitude in 5.9..10.55
    }
}
