package ch.rolfwalker.wetter.ui.screens.radar

import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import ch.rolfwalker.wetter.core.api.Http
import ch.rolfwalker.wetter.core.api.MapBounds
import ch.rolfwalker.wetter.core.api.RadarApi
import ch.rolfwalker.wetter.core.api.RadarFrame
import ch.rolfwalker.wetter.core.api.RadarTick
import ch.rolfwalker.wetter.core.api.SatelliteFrame
import ch.rolfwalker.wetter.core.api.WindPoint
import ch.rolfwalker.wetter.core.logic.RadarLogic
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch
import kotlin.coroutines.coroutineContext

/**
 * State and data loading of the radar page (iOS `RadarModel`, `WeatherRadar.svelte`): catalog, frames, wind grid,
 * layer toggles, playback and the health of the lightning feed. Compose state, main thread.
 */
class RadarModel {
    enum class LightningStatus { UNKNOWN, OK, DOWN }

    var showRain by mutableStateOf(true)
    var showWind by mutableStateOf(true)
    var showInfrared by mutableStateOf(false)
    var showCape by mutableStateOf(false)
    var showLightning by mutableStateOf(true)
    var lightningStatus by mutableStateOf(LightningStatus.UNKNOWN)
        private set

    var frames by mutableStateOf<List<RadarFrame>>(emptyList())
        private set
    var infrared by mutableStateOf<List<SatelliteFrame>>(emptyList())
        private set
    var host by mutableStateOf("https://tilecache.rainviewer.com")
        private set
    var frameIndex by mutableIntStateOf(0)
        private set
    var playing by mutableStateOf(false)
    var mapError by mutableStateOf<String?>(null)
        private set
    var windPoints by mutableStateOf<List<WindPoint>>(emptyList())
        private set

    private var windJob: Job? = null
    private var lightningErrors = 0

    val activeFrame: RadarFrame? get() = frames.getOrNull(frameIndex)

    /** Frame after the active one (preloaded while playing). */
    val nextFrame: RadarFrame? get() = if (frames.size >= 2) frames[(frameIndex + 1) % frames.size] else null

    val infraredFrame: SatelliteFrame? get() = infrared.lastOrNull()

    val frameLabel: String
        get() = activeFrame?.let { RadarLogic.frameLabel(it.time.toDouble(), it.kind == RadarFrame.Kind.NOWCAST) } ?: "—"

    val rangeLabel: String
        get() = RadarLogic.rangeLabel(frames.map { it.time.toDouble() }, frames.map { it.kind == RadarFrame.Kind.NOWCAST })

    val ticks: List<RadarTick> get() = RadarApi.ticks(frames)

    /** The lightning layer is shown while the feed is not known to be down. */
    val lightningVisible: Boolean get() = showLightning && lightningStatus != LightningStatus.DOWN

    // region Catalog

    suspend fun loadCatalog() {
        try {
            val catalog = RadarApi.fetchCatalog()
            val previous = activeFrame?.time
            host = catalog.host.ifEmpty { host }
            frames = catalog.frames
            infrared = catalog.infrared
            val kept = previous?.let { t -> catalog.frames.indexOfFirst { it.time == t } }?.takeIf { it >= 0 }
            frameIndex = kept ?: RadarApi.lastObservedIndex(catalog.frames)
            mapError = if (catalog.frames.isEmpty()) "Keine Radarframes verfügbar." else null
        } catch (e: Exception) {
            if (Http.isCancellation(e)) throw e
            mapError = "Radar derzeit nicht erreichbar."
        }
    }

    /** Reloads the catalog every 5 minutes while the page is shown. */
    suspend fun keepCatalogFresh() {
        loadCatalog()
        while (coroutineContext.isActive) {
            delay(CATALOG_INTERVAL_MS)
            loadCatalog()
        }
    }

    // endregion
    // region Playback

    suspend fun runPlayback() {
        while (coroutineContext.isActive) {
            delay(PLAY_INTERVAL_MS)
            if (!playing || !showRain || frames.size < 2) continue
            frameIndex = (frameIndex + 1) % frames.size
        }
    }

    fun jumpToNow() {
        playing = false
        if (frames.isEmpty()) return
        frameIndex = RadarApi.lastObservedIndex(frames)
    }

    fun scrub(index: Int) {
        playing = false
        frameIndex = index.coerceIn(0, maxOf(0, frames.size - 1))
    }

    // endregion
    // region Wind grid

    /** Debounced: fetches the wind grid for the visible map section. */
    fun scheduleWind(scope: CoroutineScope, bounds: MapBounds) {
        windJob?.cancel()
        windJob = scope.launch {
            delay(WIND_DEBOUNCE_MS)
            windPoints = try {
                RadarApi.fetchWindGrid(bounds)
            } catch (e: Exception) {
                if (Http.isCancellation(e)) throw e
                emptyList()
            }
        }
    }

    fun stop() {
        windJob?.cancel()
        playing = false
    }

    // endregion

    /** One WMS tile finished: four failures hide the layer, a success marks it healthy. */
    fun lightningTile(succeeded: Boolean) {
        if (succeeded) {
            if (lightningStatus != LightningStatus.DOWN) lightningStatus = LightningStatus.OK
        } else {
            lightningErrors += 1
            if (lightningErrors >= 4) lightningStatus = LightningStatus.DOWN
        }
    }

    companion object {
        const val CATALOG_INTERVAL_MS = 5 * 60 * 1000L
        const val PLAY_INTERVAL_MS = 520L
        const val WIND_DEBOUNCE_MS = 380L
    }
}
