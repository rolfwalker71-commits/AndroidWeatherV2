package ch.rolfwalker.wetter.notify

import android.content.Context
import android.util.Log
import ch.rolfwalker.wetter.core.api.Http
import ch.rolfwalker.wetter.core.api.PushApi
import ch.rolfwalker.wetter.core.api.WeatherApi
import ch.rolfwalker.wetter.core.logic.PlaceTime
import ch.rolfwalker.wetter.core.logic.PollenReport
import ch.rolfwalker.wetter.core.model.AlertItem
import ch.rolfwalker.wetter.core.model.Place
import ch.rolfwalker.wetter.core.model.WeatherBundle
import ch.rolfwalker.wetter.core.store.PlaceStore
import ch.rolfwalker.wetter.core.store.PollenStore
import ch.rolfwalker.wetter.notify.push.PushRegistrar
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import java.time.Duration
import java.time.Instant

/**
 * One local check for the own place (what push-api's worker cycle does per client): weather, Meteoalarm and pollen
 * → [NotifyEngine] → dedupe / quiet hours → post; then the ongoing notifications. Runs in the worker and after a
 * foreground load of the own place.
 */
object NotifyCheck {
    private const val TAG = "NotifyCheck"
    private val lock = Mutex()

    /** Cached bundles younger than this are used instead of a new download. */
    private val FRESH: Duration = Duration.ofMinutes(10)

    enum class Mode { FULL, LIVE_ONLY }

    /** The own place with as much detail as we have (country code helps Meteoalarm). */
    internal fun ownPlace(): Place {
        val wp = PlaceStore.loadWidgetPlace()
        val rich = listOfNotNull(PlaceStore.loadHomePlace(), PlaceStore.loadLastPlace()).firstOrNull { PlaceStore.samePlace(it, wp.place) }
        return rich?.copy(name = wp.name.ifEmpty { rich.name }) ?: wp.place
    }

    private fun isFresh(bundle: WeatherBundle, now: Instant): Boolean {
        val at = PlaceTime.parseInstant(bundle.fetchedAt) ?: return false
        return Duration.between(at, now) < FRESH
    }

    /**
     * Runs the check. [given] is a bundle just loaded in the foreground (no new download then). Returns a short
     * German result line (diagnostics).
     */
    suspend fun run(context: Context, mode: Mode = Mode.FULL, given: WeatherBundle? = null): String = lock.withLock {
        val ctx = context.applicationContext
        val now = Instant.now()
        val config = NotifySettings.config()
        val liveRain = LiveUpdates.isEnabled(LiveKind.RAIN)
        val liveWarning = LiveUpdates.isEnabled(LiveKind.WARNING)
        // Server push (FCM) carries the notices: the local check only keeps the ongoing notifications.
        val serverPush = config.anyNotice && PushRegistrar.isServerActive()
        val wantNotices = mode == Mode.FULL && config.anyNotice && !serverPush
        if (!wantNotices && !liveRain && !liveWarning) {
            LiveUpdates.endAll(ctx)
            val text = if (serverPush) "Server-Push aktiv, keine lokale Prüfung nötig" else "Nichts eingeschaltet"
            return@withLock text.also { if (mode == Mode.FULL) NotifySettings.recordCheck(now, it) }
        }

        val place = withContext(Dispatchers.IO) { ownPlace() }
        val needWeather = liveRain || (wantNotices && (config.rainSoon || config.dailyBrief))
        var weatherFailed = false
        val bundle: WeatherBundle? = if (!needWeather) null else given?.takeIf { PlaceStore.samePlace(it.place, place) }
            ?: withContext(Dispatchers.IO) { PlaceStore.loadCachedBundle(place) }?.takeIf { isFresh(it, now) }
            ?: try {
                WeatherApi.fetchWeatherLite(place)
            } catch (e: Exception) {
                if (Http.isCancellation(e)) throw e
                weatherFailed = true
                Log.w(TAG, "weather", e)
                null
            }

        // null = could not ask: the warning notification keeps what it shows.
        val alerts: List<AlertItem>? = if ((wantNotices && config.warnings) || liveWarning) {
            try {
                PushApi.loadAlerts(place.latitude, place.longitude, place)
            } catch (e: Exception) {
                if (Http.isCancellation(e)) throw e
                Log.w(TAG, "alerts", e)
                null
            }
        } else null

        val pollen: PollenReport? = if (wantNotices && config.pollenAlerts) {
            try {
                PollenStore.fetchReport(place)
            } catch (e: Exception) {
                if (Http.isCancellation(e)) throw e
                null
            }
        } else null

        var posted = 0
        var held = 0
        if (wantNotices) {
            val input = CheckInput(place.name, bundle, alerts, pollen)
            val candidates = NotifyEngine.evaluate(input, config, now)
            val log = NotifySettings.sentLog
            val selection = NotifyEngine.select(candidates, log, config.quiet, now)
            for (notice in selection.post) {
                if (Notifier.post(ctx, notice, now)) {
                    log.record(notice.kind.category, notice.fingerprint, now)
                    NotifySettings.recordPosted(now)
                    posted++
                }
            }
            held = selection.held.size
        }

        // Ongoing notifications.
        if (bundle != null) {
            LiveUpdates.apply(ctx, LiveKind.RAIN, LiveLogic.rainState(bundle.minutes, PlaceTime.zoneId(bundle), now), place.name, now)
        } else if (!liveRain) {
            LiveUpdates.end(ctx, LiveKind.RAIN, linger = false)
        }
        if (alerts != null) {
            LiveUpdates.apply(ctx, LiveKind.WARNING, LiveLogic.warningState(alerts, now), place.name, now)
        } else if (!liveWarning) {
            LiveUpdates.end(ctx, LiveKind.WARNING, linger = false)
        }
        if (LiveUpdates.isActive(LiveKind.RAIN) || LiveUpdates.isActive(LiveKind.WARNING)) NotifyWork.scheduleLiveTick(ctx)

        val result = buildString {
            append(if (weatherFailed) "Wetter nicht erreichbar" else "OK")
            if (serverPush) append(" · Meldungen per Server-Push")
            if (wantNotices) {
                append(" · ")
                append(if (posted == 1) "1 Meldung" else "$posted Meldungen")
                if (held > 0) append(" · $held in Ruhezeit zurückgehalten")
            }
        }
        if (mode == Mode.FULL) NotifySettings.recordCheck(now, result)
        result
    }
}
