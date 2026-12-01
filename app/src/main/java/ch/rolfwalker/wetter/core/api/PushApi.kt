package ch.rolfwalker.wetter.core.api

import ch.rolfwalker.wetter.core.model.AlertItem
import ch.rolfwalker.wetter.core.model.AvalancheBulletin
import ch.rolfwalker.wetter.core.model.CoreJson
import ch.rolfwalker.wetter.core.model.Place
import kotlinx.serialization.Serializable
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.decodeFromJsonElement

/**
 * Public, read-only push-api endpoints (Meteoalarm warnings, SLF avalanche bulletin) — the GET half of
 * PushAPI.swift. Android has no server push (see CLAUDE.md), so registration endpoints are not ported.
 */
object PushApi {
    const val DEFAULT_BASE = "https://myweather.rolfwalker.ch/api/push"

    /** Overridable for a local push-api during development. */
    var baseUrl: String = DEFAULT_BASE

    @Serializable
    private data class AlertsReply(val alerts: List<AlertItem>? = null)

    /** Meteoalarm warnings for a place. Like the PWA: an unreachable server means "no warnings", so this never throws. */
    suspend fun fetchAlerts(latitude: Double, longitude: Double, place: Place?): List<AlertItem> =
        runCatchingNonCancel { loadAlerts(latitude, longitude, place) } ?: emptyList()

    /** Same request, but lets the caller tell "no warnings" from "could not ask" (ongoing notification keeps what it shows). */
    suspend fun loadAlerts(latitude: Double, longitude: Double, place: Place?): List<AlertItem> {
        var q = QueryUrl("${baseUrl.trimEnd('/')}/v1/alerts")
            .set("lat", latitude.toString())
            .set("lon", longitude.toString())
        place?.countryCode?.takeIf { it.isNotEmpty() }?.let { q = q.set("country", it) }
        place?.name?.takeIf { it.isNotEmpty() }?.let { q = q.set("name", it) }
        place?.admin1?.takeIf { it.isNotEmpty() }?.let { q = q.set("admin1", it) }
        val root = CoreJson.parseToJsonElement(Http.text(q.toString(), mapOf("Accept" to "application/json"))) as? JsonObject
            ?: return emptyList()
        val list = root["alerts"] ?: return emptyList()
        // Element-wise, so one malformed warning does not drop the others.
        return (list as? kotlinx.serialization.json.JsonArray).orEmpty().mapNotNull {
            runCatching { CoreJson.decodeFromJsonElement<AlertItem>(it) }.getOrNull()
        }
    }

    /** SLF bulletin; an unreachable server yields the PWA's "nicht verfügbar" placeholder, so this never throws. */
    suspend fun fetchAvalanche(latitude: Double, longitude: Double): AvalancheBulletin {
        val url = QueryUrl("${baseUrl.trimEnd('/')}/v1/avalanche")
            .set("lat", latitude.toString())
            .set("lon", longitude.toString())
        return runCatchingNonCancel {
            Http.json(AvalancheBulletin.serializer(), url.toString(), mapOf("Accept" to "application/json"))
        } ?: AvalancheBulletin(
            available = false,
            level = null,
            label = "nicht verfügbar",
            validUntil = null,
            source = "SLF",
            note = "Kein öffentlicher Feed erreichbar — keine Schätzwerte.",
        )
    }
}
