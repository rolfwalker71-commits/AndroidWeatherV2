package ch.rolfwalker.wetter.widget

import android.content.Context
import ch.rolfwalker.wetter.core.CoreEnv
import ch.rolfwalker.wetter.core.api.WeatherApi
import ch.rolfwalker.wetter.core.logic.NowcastOutlook
import ch.rolfwalker.wetter.core.logic.NowcastStep
import ch.rolfwalker.wetter.core.logic.PlaceTime
import ch.rolfwalker.wetter.core.logic.RainOutlook
import ch.rolfwalker.wetter.core.logic.SkyScene
import ch.rolfwalker.wetter.core.model.CoreJson
import ch.rolfwalker.wetter.core.model.DayPoint
import ch.rolfwalker.wetter.core.model.HourPoint
import ch.rolfwalker.wetter.core.model.WeatherBundle
import ch.rolfwalker.wetter.core.model.WindUnit
import ch.rolfwalker.wetter.core.store.PlaceStore
import ch.rolfwalker.wetter.core.store.PollenStore
import ch.rolfwalker.wetter.core.store.Preferences
import ch.rolfwalker.wetter.core.store.WidgetPlace
import kotlinx.serialization.Serializable
import kotlinx.serialization.builtins.ListSerializer
import java.io.File
import java.time.Duration
import java.time.Instant

// ---- Configuration (SelectPlaceIntent of PlaceChoice.swift) ---------------------------------------------------------

/** What the highlight panel shows (`WidgetFocus`). */
enum class WidgetFocus(val title: String, val subtitle: String) {
    AUTOMATIC("Automatisch", "Regen, sonst Wind und Sonne"),
    RAIN("Regen", "Die nächsten zwei Stunden"),
    WIND("Wind", "Stärke, Böen und Verlauf"),
    SUN("Sonne", "Auf- und Untergang"),
    POLLEN("Pollen", "Nächste MeteoSchweiz-Station"),
}

/** Per-widget settings: place (own / cycle through / one favourite) and focus. */
@Serializable
data class WidgetConf(
    val mode: String = MODE_OWN,
    val favName: String? = null,
    val favLat: Double? = null,
    val favLon: Double? = null,
    val focus: String = WidgetFocus.AUTOMATIC.name,
) {
    val focusValue: WidgetFocus get() = WidgetFocus.entries.firstOrNull { it.name == focus } ?: WidgetFocus.AUTOMATIC
    val cycles: Boolean get() = mode == MODE_CYCLE

    companion object {
        const val MODE_OWN = "own"
        const val MODE_CYCLE = "cycle"
        const val MODE_FAV = "fav"
    }
}

internal object WidgetConfStore {
    private fun prefs(ctx: Context) = ctx.applicationContext.getSharedPreferences("widgets", Context.MODE_PRIVATE)
    private fun key(id: Int) = "widget-$id"
    private const val CYCLE_KEY = "widget.cycleIndex"

    /** Debug snapshots only: configuration used for every widget while set. */
    @Volatile
    var debugOverride: WidgetConf? = null

    fun load(ctx: Context, appWidgetId: Int): WidgetConf = debugOverride ?: prefs(ctx).getString(key(appWidgetId), null)
            ?.let { runCatching { CoreJson.decodeFromString(WidgetConf.serializer(), it) }.getOrNull() } ?: WidgetConf()

    fun save(ctx: Context, appWidgetId: Int, conf: WidgetConf) {
        prefs(ctx).edit().putString(key(appWidgetId), CoreJson.encodeToString(WidgetConf.serializer(), conf)).apply()
    }

    fun remove(ctx: Context, appWidgetIds: IntArray) {
        val e = prefs(ctx).edit()
        appWidgetIds.forEach { e.remove(key(it)) }
        e.apply()
    }

    fun rawCycleIndex(ctx: Context): Int = prefs(ctx).getInt(CYCLE_KEY, 0)

    fun setCycleIndex(ctx: Context, value: Int) = prefs(ctx).edit().putInt(CYCLE_KEY, value).apply()
}

/** The place a widget shows, resolved from its configuration (`WeatherProvider.place(for:)`). */
internal object WidgetPlaces {
    /** "Orte durchblättern": the own place, then the favourites (`SharedPlaces.cycleList`). */
    fun cycleList(): List<WidgetPlace> =
        listOf(PlaceStore.loadWidgetPlace()) + PlaceStore.loadFavorites().map { WidgetPlace(it.name, it.latitude, it.longitude) }

    fun cycleIndex(ctx: Context): Int {
        val count = cycleList().size.coerceAtLeast(1)
        return ((WidgetConfStore.rawCycleIndex(ctx) % count) + count) % count
    }

    fun advanceCycle(ctx: Context) = WidgetConfStore.setCycleIndex(ctx, cycleIndex(ctx) + 1)

    fun resolve(ctx: Context, conf: WidgetConf): WidgetPlace = when (conf.mode) {
        WidgetConf.MODE_CYCLE -> cycleList().let { it[cycleIndex(ctx).coerceIn(0, it.lastIndex)] }
        WidgetConf.MODE_FAV -> if (conf.favLat != null && conf.favLon != null) {
            WidgetPlace(conf.favName ?: "Favorit", conf.favLat, conf.favLon)
        } else {
            PlaceStore.loadWidgetPlace()
        }
        else -> PlaceStore.loadWidgetPlace()
    }
}

// ---- Cache and refresh ----------------------------------------------------------------------------------------------

/** Pollen of the nearest MeteoSchweiz station (`PollenSnapshot`): species flying now, strongest first. */
@Serializable
data class PollenSnapshot(val station: String, val lines: List<Line>, val fetchedAt: String) {
    @Serializable
    data class Line(val name: String, val label: String, val level: Int)
}

/**
 * Widget data: lite forecasts per place in their own cache (so the app's full bundles are never replaced by
 * lite ones), the app's bundle cache as second source (whichever is newer wins), pollen snapshots.
 */
internal object WidgetRepo {
    /** Data older than this reads as outdated: "Stand 14:05", tap refreshes (`WeatherEntry.staleAfter`). */
    val STALE_AFTER: Duration = Duration.ofMinutes(75)

    /** Older than this, a render asks the worker for fresh data. */
    val REFETCH_AFTER: Duration = Duration.ofMinutes(30)

    private val lock = Any()
    private val dir: File get() = File(CoreEnv.context.noBackupFilesDir, "WidgetCache")
    private val bundlesFile get() = File(dir, "bundles.json")
    private val pollenFile get() = File(dir, "pollen.json")

    private fun <T> readList(file: File, ser: kotlinx.serialization.KSerializer<T>): List<T> =
        runCatching { CoreJson.decodeFromString(ListSerializer(ser), file.readText()) }.getOrNull() ?: emptyList()

    private fun <T> writeList(file: File, ser: kotlinx.serialization.KSerializer<T>, list: List<T>) = runCatching {
        dir.mkdirs()
        val tmp = File(dir, file.name + ".tmp")
        tmp.writeText(CoreJson.encodeToString(ListSerializer(ser), list))
        if (!tmp.renameTo(file)) { file.delete(); tmp.renameTo(file) }
    }

    fun fetchedAt(bundle: WeatherBundle): Instant? = PlaceTime.parseInstant(bundle.fetchedAt)

    /** Newest bundle for [place] from the widget cache or the app cache. */
    fun bundle(place: WidgetPlace): WeatherBundle? {
        val p = place.place
        val own = synchronized(lock) { readList(bundlesFile, WeatherBundle.serializer()) }.firstOrNull { PlaceStore.samePlace(it.place, p) }
        val app = runCatching { PlaceStore.loadCachedBundle(p) }.getOrNull()
        return listOfNotNull(own, app).maxByOrNull { fetchedAt(it) ?: Instant.EPOCH }
    }

    private fun save(bundle: WeatherBundle) = synchronized(lock) {
        val rest = readList(bundlesFile, WeatherBundle.serializer()).filterNot { PlaceStore.samePlace(it.place, bundle.place) }
        writeList(bundlesFile, WeatherBundle.serializer(), (listOf(bundle) + rest).take(12))
    }

    fun pollen(place: WidgetPlace): PollenSnapshot? = synchronized(lock) {
        readList(pollenFile, PollenEntry.serializer()).firstOrNull { it.key == place.place.key }?.snapshot
    }

    @Serializable
    private data class PollenEntry(val key: String, val snapshot: PollenSnapshot)

    private fun savePollen(place: WidgetPlace, snapshot: PollenSnapshot) = synchronized(lock) {
        val rest = readList(pollenFile, PollenEntry.serializer()).filterNot { it.key == place.place.key }
        writeList(pollenFile, PollenEntry.serializer(), (listOf(PollenEntry(place.place.key, snapshot)) + rest).take(12))
    }

    fun needsFetch(place: WidgetPlace, now: Instant = Instant.now()): Boolean {
        val at = bundle(place)?.let { fetchedAt(it) } ?: return true
        return Duration.between(at, now) > REFETCH_AFTER
    }

    /** Fetches the forecast of [place] unless a fresh one is cached; true when data is there afterwards. */
    suspend fun fetch(place: WidgetPlace, force: Boolean): Boolean {
        if (!force && !needsFetch(place)) return true
        val fresh = runCatching { WeatherApi.fetchWeatherLite(place.place) }.getOrNull()
        if (fresh != null) {
            // Keep the widget's name for the place (the provider bundle carries the coordinates' place).
            save(fresh.copy(place = fresh.place.copy(name = place.name)))
            return true
        }
        return bundle(place) != null
    }

    suspend fun fetchPollen(place: WidgetPlace, force: Boolean) {
        val cached = pollen(place)
        val at = cached?.fetchedAt?.let { PlaceTime.parseInstant(it) }
        if (!force && at != null && Duration.between(at, Instant.now()) < Duration.ofMinutes(55)) return
        val report = runCatching { PollenStore.fetchReport(place.place) }.getOrNull() ?: return
        val lines = report.active.map { PollenSnapshot.Line(it.species.name, it.currentClass.label, it.currentClass.ordinal) }
        savePollen(place, PollenSnapshot(report.station.name, lines, PlaceTime.isoString(Instant.now())))
    }
}

// ---- Model (WeatherEntry) -------------------------------------------------------------------------------------------

/** What one render of the weather widget shows, seen from [date] (`WeatherEntry`). */
internal class WeatherModel(
    val date: Instant,
    val place: WidgetPlace,
    val zoneId: String,
    val now: HourPoint,
    /** Now plus the next five hours. */
    val hours: List<HourPoint>,
    /** Now plus the next eleven hours, for the temperature curve. */
    val curveHours: List<HourPoint>,
    /** Today and the following days. */
    val days: List<DayPoint>,
    val rainSummary: String,
    val outlook: NowcastOutlook?,
    val windUnit: WindUnit,
    val focus: WidgetFocus,
    val cycles: Boolean,
    val fetchedAt: Instant?,
    val pollen: PollenSnapshot?,
) {
    val today: DayPoint? get() = days.firstOrNull()
    val scene: SkyScene get() = SkyScene.of(now.code, now.isDay)
    val isStale: Boolean get() = fetchedAt != null && Duration.between(fetchedAt, date) > WidgetRepo.STALE_AFTER

    fun instant(iso: String): Instant? = PlaceTime.date(iso, zoneId)

    fun clock(iso: String): String = PlaceTime.date(iso, zoneId)?.let { PlaceTime.parts(it, zoneId).clock } ?: ""

    companion object {
        fun of(bundle: WeatherBundle, place: WidgetPlace, conf: WidgetConf, pollen: PollenSnapshot?, date: Instant = Instant.now()): WeatherModel {
            val zone = PlaceTime.zoneId(bundle)
            val all = bundle.allHours ?: bundle.hours
            val hourKey = PlaceTime.nowString(zone, date).take(13)
            val index = all.indexOfFirst { it.time.take(13) == hourKey }.let { if (it < 0) all.indexOfFirst { h -> h.time.take(13) > hourKey } else it }
            val fetched = WidgetRepo.fetchedAt(bundle)
            val c = bundle.current
            val fromCurrent = fetched == null || Duration.between(fetched, date) < Duration.ofMinutes(60)
            val hourNow = if (index >= 0) all[index] else all.lastOrNull()
            val nowPoint = if (fromCurrent || hourNow == null) {
                HourPoint(
                    time = c.time, temperature = c.temperature, feelsLike = c.apparentTemperature, code = c.weatherCode,
                    precipProb = hourNow?.precipProb, precipMm = c.precipitation, wind = c.windSpeed, humidity = c.humidity,
                    isDay = c.isDay == 1, windDir = c.windDirection, gusts = c.windGusts,
                )
            } else {
                hourNow
            }
            val later = if (index >= 0) all.drop(index + 1) else emptyList()
            val today = PlaceTime.dateKey(date, zone)
            val code = nowPoint.code
            val snow = code in 71..77 || code == 85 || code == 86
            return WeatherModel(
                date = date,
                place = place,
                zoneId = zone,
                now = nowPoint,
                hours = listOf(nowPoint) + later.take(5),
                curveHours = listOf(nowPoint.copy(precipMm = maxOf(nowPoint.precipMm, hourNow?.precipMm ?: 0.0))) + later.take(11),
                days = bundle.days.filter { it.date.take(10) >= today },
                rainSummary = RainOutlook.summary(hourNow ?: nowPoint, later),
                outlook = NowcastOutlook.of(NowcastStep.of(bundle), date, zone, snow),
                windUnit = Preferences.windUnit,
                focus = conf.focusValue,
                cycles = conf.cycles,
                fetchedAt = fetched,
                pollen = pollen,
            )
        }
    }
}

/** Zone of a place for the moon widget: from a cached forecast, else the device zone. */
internal fun placeZone(place: WidgetPlace): String? = WidgetRepo.bundle(place)?.let { PlaceTime.zoneId(it) }
