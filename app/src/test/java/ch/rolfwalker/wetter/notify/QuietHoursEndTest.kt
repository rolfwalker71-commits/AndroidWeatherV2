package ch.rolfwalker.wetter.notify

import org.junit.Assert.assertEquals
import org.junit.Test
import java.time.Instant
import java.time.ZoneId

class QuietHoursEndTest {
    private val zone = ZoneId.of("Europe/Zurich")
    private val quiet = QuietHours(true, 22 * 60, 7 * 60)

    @Test fun endsSameMorning() =
        assertEquals(Instant.parse("2026-12-03T06:00:00Z"), quiet.endAfter(Instant.parse("2026-12-03T05:05:00Z"), zone))

    @Test fun endsNextMorning() =
        assertEquals(Instant.parse("2026-12-04T06:00:00Z"), quiet.endAfter(Instant.parse("2026-12-03T22:30:00Z"), zone))
}
