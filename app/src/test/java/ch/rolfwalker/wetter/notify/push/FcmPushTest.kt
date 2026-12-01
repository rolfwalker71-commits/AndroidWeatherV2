package ch.rolfwalker.wetter.notify.push

import ch.rolfwalker.wetter.notify.NoticeKind
import ch.rolfwalker.wetter.notify.QuietHours
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.time.Duration
import java.time.Instant
import java.time.ZoneId

class FcmPayloadTest {
    private val now: Instant = Instant.parse("2026-07-01T12:00:00Z")
    private val ms = now.toEpochMilli()
    private val place = """"place":{"name":"Zürich","lat":47.3769,"lon":8.5417,"tz":"Europe/Zurich"}"""

    private fun rain(noun: String = "Regen", ttl: Int = 2700, timestamp: Long = ms) =
        """{"title":"🌧️ $noun ab 14:25 · Zürich","body":"Mässiger $noun.\n☂️ Schirm mitnehmen.","url":"/#radar","tag":"rainSoon",
           "category":"rainSoon","timestamp":$timestamp,"ios":{"interruption":"active","relevance":0.8,$place,
           "wx":{"isDay":false,"noun":"$noun","startsAt":"14:25","dryAt":"15:40","totalMm":2.6,"prob":80,
           "series":[0,0,0.2,0.9,1.1,0.6,0.2,0],"t0":"14:00","t1":"15:45"}},"actions":[],"requireInteraction":false,
           "urgency":"high","ttl":$ttl}"""

    private fun warning(level: Int, interruption: String) =
        """{"title":"⚠️ Gewitterwarnung · Zürich","body":"Hagel\n🕐 15:00 bis 21:00","url":"/#jetzt","tag":"warnings",
           "category":"warnings","timestamp":$ms,"ios":{"interruption":"$interruption","relevance":1,$place,
           "wx":{"isDay":true,"level":$level,"event":"Gewitterwarnung","headline":"Hagel und Sturmböen möglich",
           "area":"Kanton Zürich","from":"15:00","until":"21:00","source":"MeteoSchweiz"}},"urgency":"high","ttl":21600}"""

    @Test fun rainPayloadBecomesRainCard() {
        val p = FcmPayload.parse(rain(), now)!!
        val n = p.notice
        assertEquals(NoticeKind.RAIN, n.kind)
        assertEquals("rainSoon", p.category)
        assertEquals("high", p.urgency)
        assertEquals("🌧️ Regen ab 14:25 · Zürich", n.title)
        assertEquals("Mässiger Regen.\n☂️ Schirm mitnehmen.", n.body)
        assertEquals("radar", n.section)
        assertEquals("Zürich", n.card.placeName)
        assertFalse(n.card.isDay)
        assertEquals("Regen", n.card.noun)
        assertEquals("14:25", n.card.startsAt)
        assertEquals("15:40", n.card.dryAt)
        assertEquals(2.6, n.card.totalMm!!, 1e-9)
        assertEquals(80.0, n.card.prob!!, 1e-9)
        assertEquals(8, n.card.series.size)
        assertEquals(1.1, n.card.series[4], 1e-9)
        assertEquals("14:00", n.card.t0)
        assertEquals("15:45", n.card.t1)
        assertEquals(now.plusSeconds(2700), n.expiresAt)
        assertEquals("rainSoon", n.slot)
        assertFalse("plain rain waits for the end of quiet hours", n.urgent)
    }

    @Test fun thunderstormIsUrgent() {
        assertTrue(FcmPayload.parse(rain("Gewitter"), now)!!.notice.urgent)
    }

    @Test fun warningLevelAndUrgency() {
        val orange = FcmPayload.parse(warning(3, "time-sensitive"), now)!!.notice
        assertEquals(NoticeKind.WARNING, orange.kind)
        assertEquals(3, orange.card.level)
        assertEquals("Gewitterwarnung", orange.card.event)
        assertEquals("Hagel und Sturmböen möglich", orange.card.headline)
        assertEquals("Kanton Zürich", orange.card.area)
        assertEquals("15:00", orange.card.from)
        assertEquals("21:00", orange.card.until)
        assertEquals("jetzt", orange.section)
        assertTrue(orange.urgent)
        assertTrue(orange.slot.startsWith("warn-"))
        assertFalse(FcmPayload.parse(warning(2, "active"), now)!!.notice.urgent)
    }

    @Test fun briefAndPollenCards() {
        val brief = FcmPayload.parse(
            """{"title":"⛅ Guten Morgen, Zürich","body":"Heute 8° bis 19°.","url":"/#jetzt","category":"dailyBrief",
               "timestamp":$ms,"ios":{"interruption":"passive",$place,"wx":{"isDay":true,"code":2,"tMin":8,"tMax":19,
               "rainProb":30,"condition":"wolkig","sunrise":"07:22","sunset":"19:04","series":[9,10,12],"t0":"07:00","t1":"09:00"}},
               "urgency":"low","ttl":10800}""",
            now,
        )!!.notice
        assertEquals(NoticeKind.BRIEF, brief.kind)
        assertEquals(2, brief.card.code)
        assertEquals(8.0, brief.card.tMin!!, 1e-9)
        assertEquals(19.0, brief.card.tMax!!, 1e-9)
        assertEquals(30.0, brief.card.rainProb!!, 1e-9)
        assertEquals("wolkig", brief.card.condition)
        assertEquals("07:22", brief.card.sunrise)
        assertEquals(listOf(9.0, 10.0, 12.0), brief.card.series)

        val pollen = FcmPayload.parse(
            """{"title":"🌿 Pollenflug: Gräser stark · Zürich","body":"Gräser 57 /m³ (stark).","url":"/#luft","category":"pollen",
               "timestamp":$ms,"ios":{"interruption":"passive",$place,"wx":{"station":"Zürich",
               "species":[{"name":"Gräser","value":57,"level":3},{"name":"Birke","value":16,"level":2},{"value":3}]}},"ttl":21600}""",
            now,
        )!!.notice
        assertEquals(NoticeKind.POLLEN, pollen.kind)
        assertEquals("luft", pollen.section)
        assertEquals("Zürich", pollen.card.station)
        assertEquals(2, pollen.card.species.size)
        assertEquals("Gräser", pollen.card.species[0].name)
        assertEquals(57.0, pollen.card.species[0].value, 1e-9)
        assertEquals(3, pollen.card.species[0].level)
        assertTrue("missing isDay means day", pollen.card.isDay)
    }

    @Test fun unknownCategoryAndUrlSection() {
        val frost = FcmPayload.parse(
            """{"title":"🥶 Frost · Zürich","body":"Jetzt 1°.","url":"/#verlauf","category":"frost","timestamp":$ms,
               "ios":{"interruption":"active",$place,"wx":{"isDay":false,"now":1}},"ttl":10800}""",
            now,
        )!!
        assertEquals(NoticeKind.OTHER, frost.notice.kind)
        assertEquals("verlauf", frost.notice.section)
        assertEquals("frost", frost.notice.slot)
        assertEquals("jetzt", FcmPayload.sectionOf(null, NoticeKind.WARNING))
        assertEquals("radar", FcmPayload.sectionOf("https://myweather.rolfwalker.ch/#radar", NoticeKind.BRIEF))
    }

    @Test fun minimalAndMalformedPayloads() {
        assertNull(FcmPayload.parse(null, now))
        assertNull(FcmPayload.parse("", now))
        assertNull(FcmPayload.parse("not json", now))
        assertNull(FcmPayload.parse("""{"body":"no title"}""", now))
        assertNull(FcmPayload.parse("""[1,2]""", now))
        val bare = FcmPayload.parse("""{"title":"Hallo","category":"test"}""", now)!!
        assertEquals(NoticeKind.TEST, bare.notice.kind)
        assertEquals("", bare.notice.body)
        assertNull(bare.notice.expiresAt)
        assertNull(bare.sentAt)
        assertEquals("normal", bare.urgency)
        // Wrong types are ignored field by field.
        val odd = FcmPayload.parse("""{"title":"X","category":"rainSoon","ios":{"wx":{"series":["a",1],"prob":"80","noun":3}}}""", now)!!
        assertEquals(listOf(1.0), odd.notice.card.series)
        assertEquals("numeric strings are tolerated", 80.0, odd.notice.card.prob!!, 1e-9)
        assertNull(odd.notice.card.noun)
    }
}

class ServerNoticeFilterTest {
    private val zone = ZoneId.of("Europe/Zurich")
    private val noon: Instant = Instant.parse("2026-07-01T10:00:00Z") // 12:00 Zurich
    private val night: Instant = Instant.parse("2026-07-01T21:30:00Z") // 23:30 Zurich
    private val quiet = QuietHours(true, 22 * 60, 7 * 60)
    private val all = ServerNoticeFilter.Topics(rainSoon = true, warnings = true, dailyBrief = true, pollen = true)

    private fun push(category: String, at: Instant, level: Int? = null, noun: String? = null, interruption: String = "active", ttl: Int = 3600): ServerNotice {
        val wx = listOfNotNull(level?.let { "\"level\":$it" }, noun?.let { "\"noun\":\"$it\"" }).joinToString(",")
        return FcmPayload.parse(
            """{"title":"T","category":"$category","timestamp":${at.toEpochMilli()},"ttl":$ttl,"ios":{"interruption":"$interruption","wx":{$wx}}}""",
            at,
        )!!
    }

    private fun verdict(p: ServerNotice, now: Instant, topics: ServerNoticeFilter.Topics = all, minLevel: Int = 2) =
        ServerNoticeFilter.verdict(p, topics, minLevel, quiet, now, zone)

    @Test fun showsByDay() {
        assertEquals(ServerNoticeFilter.Verdict.SHOW, verdict(push("rainSoon", noon, noun = "Regen"), noon))
    }

    @Test fun quietHoursHoldBackNonUrgent() {
        assertEquals(ServerNoticeFilter.Verdict.QUIET, verdict(push("rainSoon", night, noun = "Regen"), night))
        assertEquals(ServerNoticeFilter.Verdict.QUIET, verdict(push("warnings", night, level = 2), night))
        assertEquals(ServerNoticeFilter.Verdict.SHOW, verdict(push("rainSoon", night, noun = "Gewitter"), night))
        assertEquals(ServerNoticeFilter.Verdict.SHOW, verdict(push("warnings", night, level = 3, interruption = "time-sensitive"), night))
        assertEquals(
            ServerNoticeFilter.Verdict.SHOW,
            ServerNoticeFilter.verdict(push("rainSoon", night, noun = "Regen"), all, 2, quiet.copy(enabled = false), night, zone),
        )
    }

    @Test fun warningBelowChosenLevel() {
        assertEquals(ServerNoticeFilter.Verdict.BELOW_LEVEL, verdict(push("warnings", noon, level = 2), noon, minLevel = 3))
        assertEquals(ServerNoticeFilter.Verdict.SHOW, verdict(push("warnings", noon, level = 3), noon, minLevel = 3))
    }

    @Test fun topicSwitchedOffOnTheDevice() {
        val noRain = all.copy(rainSoon = false)
        assertEquals(ServerNoticeFilter.Verdict.TOPIC_OFF, verdict(push("rainSoon", noon, noun = "Regen"), noon, noRain))
        assertEquals(ServerNoticeFilter.Verdict.TOPIC_OFF, verdict(push("pollen", noon), noon, all.copy(pollen = false)))
        assertEquals(ServerNoticeFilter.Verdict.SHOW, verdict(push("test", noon), noon, all.copy(false, false, false, false)))
    }

    @Test fun expiredOnArrival() {
        val sent = noon.minus(Duration.ofHours(2))
        assertEquals(ServerNoticeFilter.Verdict.EXPIRED, verdict(push("rainSoon", sent, noun = "Regen", ttl = 2700), noon))
    }
}

class PushRouteTest {
    private val now: Instant = Instant.parse("2026-07-01T10:00:00Z")
    private val registered = PushState(
        token = "tok", registeredToken = "tok", registeredKey = "k1", registeredAt = now.minus(Duration.ofHours(1)), hasFcm = true,
    )

    @Test fun serverWhenRegisteredAndServerCanSend() {
        assertEquals(PushRoute.Delivery.SERVER, PushRoute.delivery(registered, anyTopic = true))
    }

    @Test fun localFallbacks() {
        assertEquals(PushRoute.Delivery.LOCAL, PushRoute.delivery(registered, anyTopic = false))
        assertEquals("no Play services", PushRoute.Delivery.LOCAL, PushRoute.delivery(PushState(), true))
        assertEquals("server without FCM key", PushRoute.Delivery.LOCAL, PushRoute.delivery(registered.copy(hasFcm = false), true))
        assertEquals("endpoint not deployed", PushRoute.Delivery.LOCAL, PushRoute.delivery(registered.copy(serverMissing = true), true))
        assertEquals("token rotated, not yet sent", PushRoute.Delivery.LOCAL, PushRoute.delivery(registered.copy(token = "new"), true))
        assertEquals("never registered (offline)", PushRoute.Delivery.LOCAL, PushRoute.delivery(PushState(token = "tok"), true))
    }

    @Test fun pendingPreferenceUpdateStaysOnServer() {
        // Changed prefs not yet sent must not switch to the local check (that would post twice).
        assertEquals(PushRoute.Delivery.SERVER, PushRoute.delivery(registered.copy(registeredKey = "old"), true))
    }

    @Test fun registerWhenSomethingChanged() {
        assertEquals(PushRoute.Action.NONE, PushRoute.action(registered, "k1", true, now))
        assertEquals(PushRoute.Action.REGISTER, PushRoute.action(registered, "k2", true, now))
        assertEquals(PushRoute.Action.REGISTER, PushRoute.action(registered, "k1", true, now, force = true))
        assertEquals(PushRoute.Action.REGISTER, PushRoute.action(registered.copy(token = "new"), "k1", true, now))
        assertEquals("weekly refresh", PushRoute.Action.REGISTER, PushRoute.action(registered, "k1", true, now.plus(Duration.ofDays(8))))
        assertEquals(PushRoute.Action.REGISTER, PushRoute.action(PushState(token = "tok"), "k1", true, now))
    }

    @Test fun unregisterWhenEverythingIsOff() {
        assertEquals(PushRoute.Action.UNREGISTER, PushRoute.action(registered, "k1", false, now))
        assertEquals(PushRoute.Action.NONE, PushRoute.action(PushState(token = "tok"), "k1", false, now))
    }

    @Test fun failedAttemptIsThrottled() {
        val missing = PushState(token = "tok", serverMissing = true, attemptKey = "k1", attemptAt = now, lastErrorAt = now)
        assertEquals(PushRoute.Action.NONE, PushRoute.action(missing, "k1", true, now.plus(Duration.ofHours(1))))
        assertEquals(PushRoute.Action.REGISTER, PushRoute.action(missing, "k1", true, now.plus(Duration.ofHours(7))))
        assertEquals("changed data retries at once", PushRoute.Action.REGISTER, PushRoute.action(missing, "k2", true, now))
        assertEquals(PushRoute.Action.REGISTER, PushRoute.action(missing, "k1", true, now, force = true))
        val failed = PushState(token = "tok", attemptKey = "k1", attemptAt = now, lastError = "Push-API 502", lastErrorAt = now)
        assertEquals(PushRoute.Action.NONE, PushRoute.action(failed, "k1", true, now.plus(Duration.ofMinutes(30))))
    }

    @Test fun deliveryLabels() {
        assertEquals("Server-Push über Firebase (FCM)", PushRoute.deliveryLabel(registered, true, true).first)
        assertEquals("Lokale Prüfung (Server noch ohne FCM)", PushRoute.deliveryLabel(PushState(token = "t", serverMissing = true), true, true).first)
        assertEquals("Lokale Prüfung (App ohne Firebase gebaut)", PushRoute.deliveryLabel(PushState(), true, false).first)
        assertTrue(PushRoute.deliveryLabel(PushState(lastError = "Google-Play-Dienste nicht verfügbar"), true, true).first.contains("Play-Dienste"))
        assertEquals("Nichts eingeschaltet", PushRoute.deliveryLabel(registered, false, true).first)
    }

    @Test fun apiErrorText() {
        assertEquals("Bitte kurz warten. Höchstens eine Testmitteilung pro 30 Sekunden.",
            FcmApi.errorMessage("""{"error":"Bitte kurz warten","hint":"Höchstens eine Testmitteilung pro 30 Sekunden."}""", 429))
        assertEquals("Push-API 404", FcmApi.errorMessage("<html>Cannot POST /v1/fcm-devices</html>", 404))
        assertTrue(PushApiException(404, "Push-API 404").endpointMissing)
        assertFalse(PushApiException(404, "Dieses Gerät ist nicht angemeldet", hasErrorBody = true).endpointMissing)
        assertNotNull(PushApiException(502, "x").message)
    }
}
