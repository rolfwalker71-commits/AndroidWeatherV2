package ch.rolfwalker.wetter.notify

import ch.rolfwalker.wetter.core.Fixtures
import ch.rolfwalker.wetter.core.MemoryStore
import ch.rolfwalker.wetter.core.logic.PlaceTime
import ch.rolfwalker.wetter.core.logic.PollenReading
import ch.rolfwalker.wetter.core.logic.PollenReport
import ch.rolfwalker.wetter.core.logic.PollenStation
import ch.rolfwalker.wetter.core.logic.SwissPollen
import ch.rolfwalker.wetter.core.model.AlertItem
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.time.Instant
import java.time.ZoneId

class NotifyEngineTest {
    private val zone = ZoneId.of("Europe/Zurich")
    private val now: Instant = PlaceTime.date(Fixtures.START, "Europe/Zurich")!!
    private fun at(clock: String): Instant = PlaceTime.date("2026-07-01T$clock", "Europe/Zurich")!!

    private val rainOnly = NotifyConfig(rainSoon = true)

    // region Rain soon

    @Test fun dryNextHourGivesNoRainNotice() {
        val b = Fixtures.bundle(minutes = Fixtures.minutes(List(8) { 0.0 }))
        assertTrue(NotifyEngine.evaluate(CheckInput("Bern", b, null, null), rainOnly, now).isEmpty())
    }

    @Test fun rainFromTheNowcastAfterHalfAnHour() {
        val b = Fixtures.bundle(minutes = Fixtures.minutes(listOf(0.0, 0.0, 0.2, 0.3, 0.4, 0.1, 0.0, 0.0)))
        val notices = NotifyEngine.evaluate(CheckInput("Bern", b, null, null), rainOnly, now)
        assertEquals(1, notices.size)
        val n = notices[0]
        assertEquals(NoticeKind.RAIN, n.kind)
        assertEquals("🌧️ Regen ab 14:30 · Bern", n.title)
        assertEquals("rain-2026-07-01T14", n.fingerprint)
        assertEquals(3, n.cooldownHours)
        assertTrue(n.body.startsWith("Leichter Regen, etwa 0.5 mm in der nächsten Stunde."))
        assertTrue(n.body.contains("☂️ Schirm mitnehmen — trocken ab ca. 15:30."))
        assertEquals("14:30", n.card.startsAt)
        assertEquals("15:30", n.card.dryAt)
        assertEquals(8, n.card.series.size)
        assertFalse(n.urgent)
    }

    @Test fun thresholdIsPointThreeMillimetres() {
        val below = Fixtures.bundle(minutes = Fixtures.minutes(listOf(0.1, 0.1, 0.05, 0.0, 0.0)))
        assertTrue(NotifyEngine.evaluate(CheckInput("", below, null, null), rainOnly, now).isEmpty())
        val at = Fixtures.bundle(minutes = Fixtures.minutes(listOf(0.1, 0.1, 0.1, 0.0)))
        val n = NotifyEngine.evaluate(CheckInput("", at, null, null), rainOnly, now).single()
        assertEquals("🌧️ Regen in Kürze", n.title)
    }

    @Test fun highChanceWithoutNowcastSaysProbably() {
        val hours = Fixtures.hours(List(24) { 0.0 }, List(24) { 80.0 })
        val b = Fixtures.bundle(hours = hours, minutes = Fixtures.minutes(List(8) { 0.0 }))
        val n = NotifyEngine.evaluate(CheckInput("Bern", b, null, null), rainOnly, now).single()
        assertEquals("🌧️ Regen wahrscheinlich · Bern", n.title)
        assertTrue(n.body.contains("Wahrscheinlichkeit 80 %"))
    }

    @Test fun thunderIsUrgent() {
        val hours = (0 until 24).map { Fixtures.hour(PlaceTime.addingMinutes(Fixtures.START, it * 60)!!, 2.0, 90.0, code = 95) }
        val b = Fixtures.bundle(hours = hours, minutes = Fixtures.minutes(List(8) { 0.5 }))
        val n = NotifyEngine.evaluate(CheckInput("", b, null, null), rainOnly, now).single()
        assertTrue(n.title.startsWith("⛈️ Gewitter"))
        assertTrue(n.urgent)
    }

    @Test fun rainSwitchedOffGivesNothing() {
        val b = Fixtures.bundle(minutes = Fixtures.minutes(List(8) { 1.0 }))
        assertTrue(NotifyEngine.evaluate(CheckInput("", b, null, null), NotifyConfig(), now).isEmpty())
    }

    // endregion
    // region Dedupe

    @Test fun sentLogHonoursCooldown() {
        val log = SentLog(MemoryStore())
        assertFalse(log.wasRecentlySent("rainSoon", "rain-x", 3, now))
        log.record("rainSoon", "rain-x", now)
        assertTrue(log.wasRecentlySent("rainSoon", "rain-x", 3, now.plusSeconds(2 * 3600)))
        assertFalse(log.wasRecentlySent("rainSoon", "rain-x", 3, now.plusSeconds(3 * 3600)))
        assertFalse(log.wasRecentlySent("rainSoon", "rain-y", 3, now))
        assertFalse(log.wasRecentlySent("warnings", "rain-x", 3, now))
    }

    @Test fun selectDropsWhatWasSent() {
        // push-api fingerprint: the next full hour, so the same rain is reported at most once per hour (3 h cooldown).
        val b = Fixtures.bundle(minutes = Fixtures.minutes(List(12) { 0.5 }))
        val log = SentLog(MemoryStore())
        val quietOff = QuietHours(false, 0, 0)
        val first = at("14:05")
        val sel = NotifyEngine.select(NotifyEngine.evaluate(CheckInput("", b, null, null), rainOnly, first), log, quietOff, first, zone)
        assertEquals(listOf("rain-2026-07-01T15"), sel.post.map { it.fingerprint })
        sel.post.forEach { log.record(it.kind.category, it.fingerprint, first) }
        val later = at("14:50")
        val second = NotifyEngine.select(NotifyEngine.evaluate(CheckInput("", b, null, null), rainOnly, later), log, quietOff, later, zone)
        assertTrue(second.post.isEmpty())
        assertEquals(1, second.duplicate.size)
    }

    @Test fun warningsOnlyOnceAndFromTheChosenLevel() {
        fun alert(id: String, severity: AlertItem.Severity, expires: String? = "2026-07-02T06:00:00+02:00") =
            AlertItem(id = id, event = "Gewitter", headline = "Starke Gewitter", severity = severity, expires = expires, source = "MeteoSchweiz")
        val alerts = listOf(
            alert("a", AlertItem.Severity.MINOR),
            alert("b", AlertItem.Severity.MODERATE),
            alert("c", AlertItem.Severity.SEVERE),
            alert("d", AlertItem.Severity.EXTREME, expires = "2026-07-01T10:00:00+02:00"),
        )
        val cfg = NotifyConfig(warnings = true, warningMinLevel = 2)
        val all = NotifyEngine.evaluate(CheckInput("Bern", null, alerts, null), cfg, now)
        assertEquals(listOf("warn-b", "warn-c"), all.map { it.fingerprint })
        assertEquals("⚠️ Gewitter · Bern", all[0].title)
        assertTrue(all[0].body.contains("🟡 Gefahr mässig"))
        assertFalse(all[0].urgent)
        assertTrue(all[1].urgent)

        val orange = NotifyEngine.evaluate(CheckInput("Bern", null, alerts, null), cfg.copy(warningMinLevel = 3), now)
        assertEquals(listOf("warn-c"), orange.map { it.fingerprint })

        // Reported once, not again six hours later like push-api.
        val log = SentLog(MemoryStore())
        orange.forEach { log.record(it.kind.category, it.fingerprint, now) }
        val later = now.plusSeconds(12 * 3600)
        val again = NotifyEngine.select(NotifyEngine.evaluate(CheckInput("Bern", null, alerts, null), cfg.copy(warningMinLevel = 3), later), log, QuietHours(false, 0, 0), later, zone)
        assertTrue(again.post.isEmpty())
    }

    // endregion
    // region Quiet hours

    @Test fun quietHoursOverMidnight() {
        val q = QuietHours(true, 22 * 60, 7 * 60)
        assertTrue(q.isQuiet(22 * 60))
        assertTrue(q.isQuiet(23 * 60 + 30))
        assertTrue(q.isQuiet(0))
        assertTrue(q.isQuiet(6 * 60 + 59))
        assertFalse(q.isQuiet(7 * 60))
        assertFalse(q.isQuiet(12 * 60))
        assertFalse(q.isQuiet(21 * 60 + 59))
        assertFalse(q.copy(enabled = false).isQuiet(23 * 60))
    }

    @Test fun quietHoursWithinTheDay() {
        val q = QuietHours(true, 13 * 60, 14 * 60)
        assertTrue(q.isQuiet(13 * 60 + 30))
        assertFalse(q.isQuiet(14 * 60))
        assertFalse(q.isQuiet(12 * 60))
        assertFalse(QuietHours(true, 8 * 60, 8 * 60).isQuiet(8 * 60))
    }

    @Test fun quietHoursHoldNormalNoticesButNotUrgentOnes() {
        val night = at("23:30")
        val quiet = QuietHours(true, 22 * 60, 7 * 60)
        val normal = Notice(NoticeKind.RAIN, "rain-1", 3, "t", "b", NoticeCard(NoticeKind.RAIN))
        val urgent = Notice(NoticeKind.WARNING, "warn-1", 168, "t", "b", NoticeCard(NoticeKind.WARNING), urgent = true)
        val s = NotifyEngine.select(listOf(normal, urgent), SentLog(MemoryStore()), quiet, night, zone)
        assertEquals(listOf(urgent), s.post)
        assertEquals(listOf(normal), s.held)
        // Held notices are not recorded, so they can follow after the quiet hours.
        val morning = at("07:05").plusSeconds(24 * 3600)
        assertEquals(2, NotifyEngine.select(listOf(normal, urgent), SentLog(MemoryStore()), quiet, morning, zone).post.size)
    }

    // endregion
    // region Pollen

    private fun pollenReport(vararg values: Pair<String, Double>) = PollenReport(
        station = PollenStation("pbe", "Bern", 46.95, 7.42),
        distanceKm = 1.0,
        updated = now,
        readings = SwissPollen.SPECIES.map { s -> PollenReading(s, values.firstOrNull { it.first == s.id }?.second, emptyList()) },
    )

    @Test fun pollenOnlyFromStrongAndOncePerSpeciesAndDay() {
        val report = pollenReport("birch" to 120.0, "grass" to 30.0, "ash" to 400.0)
        val cfg = NotifyConfig(pollenAlerts = true)
        val notices = NotifyEngine.evaluate(CheckInput("Bern", null, null, report), cfg, now)
        assertEquals(listOf("pollen-ash-2026-07-01", "pollen-birch-2026-07-01"), notices.map { it.fingerprint })
        assertEquals("Pollen: Birke stark", notices[1].title)
        assertEquals("120 Pollen/m³ bei der Messstation Bern.", notices[1].body)
        assertEquals("Pollen: Esche sehr stark", notices[0].title)

        val log = SentLog(MemoryStore())
        val off = QuietHours(false, 0, 0)
        notices.forEach { log.record(it.kind.category, it.fingerprint, now) }
        val evening = at("20:00")
        val same = NotifyEngine.select(NotifyEngine.evaluate(CheckInput("Bern", null, null, report), cfg, evening), log, off, evening, zone)
        assertTrue(same.post.isEmpty())
        val nextDay = now.plusSeconds(24 * 3600)
        val next = NotifyEngine.select(NotifyEngine.evaluate(CheckInput("Bern", null, null, report), cfg, nextDay), log, off, nextDay, zone)
        assertEquals(2, next.post.size)
    }

    @Test fun moderatePollenIsQuiet() {
        val report = pollenReport("grass" to 49.0)
        assertTrue(NotifyEngine.evaluate(CheckInput("", null, null, report), NotifyConfig(pollenAlerts = true), now).isEmpty())
    }

    // endregion
    // region Daily brief

    @Test fun briefWindowStartsAtTheChosenTime() {
        assertFalse(NotifyEngine.isBriefTime(6 * 60 + 59, 7 * 60))
        assertTrue(NotifyEngine.isBriefTime(7 * 60, 7 * 60))
        assertTrue(NotifyEngine.isBriefTime(9 * 60 + 59, 7 * 60))
        assertFalse(NotifyEngine.isBriefTime(10 * 60, 7 * 60))
        assertTrue(NotifyEngine.isBriefTime(30, 23 * 60))
    }

    @Test fun briefOncePerDay() {
        val b = Fixtures.bundle()
        val cfg = NotifyConfig(dailyBrief = true, briefMinute = 14 * 60)
        val n = NotifyEngine.evaluate(CheckInput("Bern", b, null, null), cfg, now).single()
        assertEquals("brief-2026-07-01", n.fingerprint)
        assertEquals("🌤️ Guten Tag, Bern", n.title)
        assertTrue(n.body.startsWith("Heute 14° bis 24°, meist klar, Regenrisiko 10 %."))
        assertTrue(NotifyEngine.evaluate(CheckInput("Bern", b, null, null), cfg.copy(briefMinute = 7 * 60), now).isEmpty())
    }

    // endregion
    // region Live

    @Test fun liveRainStartsAnHourAhead() {
        val minutes = Fixtures.minutes(listOf(0.0, 0.0, 0.3, 0.5, 0.2, 0.0, 0.0, 0.0))
        val s = LiveLogic.rainState(minutes, "Europe/Zurich", now)!!
        assertEquals("Regen ab 14:30", s.headline)
        assertEquals("mässig · etwa 1 mm, trocken ab 15:15", s.detail)
        assertEquals(at("14:30"), s.startsAt)
        assertEquals(at("15:15"), s.endsAt)
        assertEquals(8, s.steps.size)
        val far = Fixtures.minutes(listOf(0.0, 0.0, 0.0, 0.0, 0.0, 0.0, 0.4, 0.4))
        assertNull(LiveLogic.rainState(far, "Europe/Zurich", now))
        val raining = LiveLogic.rainState(Fixtures.minutes(List(8) { 0.3 }), "Europe/Zurich", now.plusSeconds(60))!!
        assertEquals("Regen jetzt", raining.headline)
        assertNull(raining.startsAt)
    }

    @Test fun liveWarningOnlyOrangeAndRedInForce() {
        val alerts = listOf(
            AlertItem("y", "Wind", "Böen", AlertItem.Severity.MODERATE, source = "MeteoSchweiz"),
            AlertItem("o", "Gewitter", "Hagel möglich", AlertItem.Severity.SEVERE, onset = "2026-07-01T14:30:00+02:00",
                expires = "2026-07-01T18:00:00+02:00", source = "MeteoSchweiz"),
            AlertItem("later", "Sturm", "", AlertItem.Severity.EXTREME, onset = "2026-07-01T20:00:00+02:00", source = "MeteoSchweiz"),
        )
        val s = LiveLogic.warningState(alerts, now)!!
        assertEquals("Gewitter", s.headline)
        assertEquals("Stufe 3 · Hagel möglich", s.detail)
        assertEquals(3, s.level)
        assertNull(LiveLogic.warningState(alerts.take(1), now))
    }

    // endregion
}
