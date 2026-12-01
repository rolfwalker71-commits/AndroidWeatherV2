package ch.rolfwalker.wetter.widget

import android.appwidget.AppWidgetManager
import android.content.Context
import android.content.Intent
import android.net.Uri
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.snapshots.Snapshot
import androidx.compose.ui.unit.DpSize
import androidx.compose.ui.unit.dp
import androidx.glance.GlanceId
import androidx.glance.action.Action
import androidx.glance.action.ActionParameters
import androidx.glance.appwidget.GlanceAppWidget
import androidx.glance.appwidget.GlanceAppWidgetManager
import androidx.glance.appwidget.GlanceAppWidgetReceiver
import androidx.glance.appwidget.SizeMode
import androidx.glance.appwidget.action.ActionCallback
import androidx.glance.appwidget.action.actionRunCallback
import androidx.glance.appwidget.action.actionStartActivity
import androidx.glance.appwidget.provideContent
import androidx.glance.appwidget.updateAll
import androidx.work.Constraints
import androidx.work.CoroutineWorker
import androidx.work.ExistingPeriodicWorkPolicy
import androidx.work.ExistingWorkPolicy
import androidx.work.NetworkType
import androidx.work.OneTimeWorkRequestBuilder
import androidx.work.PeriodicWorkRequestBuilder
import androidx.work.WorkManager
import androidx.work.WorkerParameters
import ch.rolfwalker.wetter.core.CoreEnv
import ch.rolfwalker.wetter.core.store.WidgetPlace
import ch.rolfwalker.wetter.ui.MainActivity
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import kotlinx.coroutines.withTimeoutOrNull
import java.util.concurrent.TimeUnit

/*
 * Home and lock screen widgets (port of WeatherWidget.swift, MoonWidget.swift, WidgetActions.swift).
 * iOS: one widget kind per topic with several families. Android: the weather widget is offered in three
 * starting sizes (one resizable layout with SizeMode.Responsive each), the moon widget once (resizable), and the
 * lock screen accessories (rectangular, circular) as own widgets with the "keyguard" category.
 * Data: a periodic worker (30 min) fetches the lite forecast of every configured place into the widget cache;
 * rendering only reads caches, so widgets keep working offline with the last data.
 */

internal enum class WidgetKind { WEATHER, MOON, LOCK_RECT, LOCK_CIRCLE }

/** Responsive buckets: small, wide small, medium, tall medium, large, extra tall. */
private val WeatherSizes = setOf(
    DpSize(110.dp, 110.dp), DpSize(180.dp, 110.dp), DpSize(250.dp, 110.dp), DpSize(250.dp, 180.dp),
    DpSize(250.dp, 260.dp), DpSize(300.dp, 360.dp), DpSize(300.dp, 420.dp),
    DpSize(330.dp, 110.dp), DpSize(330.dp, 180.dp), DpSize(330.dp, 250.dp), DpSize(330.dp, 330.dp),
)
private val MoonSizes = setOf(DpSize(110.dp, 110.dp), DpSize(250.dp, 110.dp), DpSize(250.dp, 260.dp))

open class WeatherWidget : GlanceAppWidget() {
    override val sizeMode: SizeMode = SizeMode.Responsive(WeatherSizes)

    override suspend fun provideGlance(context: Context, id: GlanceId) = provide(context, id, WidgetKind.WEATHER)
}

class WeatherSmallWidget : WeatherWidget()
class WeatherMediumWidget : WeatherWidget()
class WeatherLargeWidget : WeatherWidget()

class MoonWidget : GlanceAppWidget() {
    override val sizeMode: SizeMode = SizeMode.Responsive(MoonSizes)

    override suspend fun provideGlance(context: Context, id: GlanceId) = provide(context, id, WidgetKind.MOON)
}

class LockRectWidget : GlanceAppWidget() {
    override val sizeMode: SizeMode = SizeMode.Exact

    override suspend fun provideGlance(context: Context, id: GlanceId) = provide(context, id, WidgetKind.LOCK_RECT)
}

class LockCircleWidget : GlanceAppWidget() {
    override val sizeMode: SizeMode = SizeMode.Exact

    override suspend fun provideGlance(context: Context, id: GlanceId) = provide(context, id, WidgetKind.LOCK_CIRCLE)
}

private suspend fun GlanceAppWidget.provide(context: Context, id: GlanceId, kind: WidgetKind) {
    CoreEnv.init(context)
    val appWidgetId = GlanceAppWidgetManager(context).getAppWidgetId(id)
    WidgetSetup.ensureScheduled(context)
    provideContent {
        // Read inside the composition: WidgetSetup.refreshAll bumps the tick, so running sessions recompose.
        val tick = Widgets.tick.intValue
        WidgetRoot(context, kind, appWidgetId, tick)
    }
}

/** Receivers make sure the core is initialised before Glance renders, and clean up removed widgets. */
abstract class WetterWidgetReceiver : GlanceAppWidgetReceiver() {
    override fun onReceive(context: Context, intent: Intent) {
        CoreEnv.init(context)
        super.onReceive(context, intent)
    }

    override fun onUpdate(context: Context, appWidgetManager: AppWidgetManager, appWidgetIds: IntArray) {
        super.onUpdate(context, appWidgetManager, appWidgetIds)
        WidgetSetup.ensureScheduled(context)
        Widgets.requestFetch(context, force = false)
    }

    override fun onDeleted(context: Context, appWidgetIds: IntArray) {
        super.onDeleted(context, appWidgetIds)
        WidgetConfStore.remove(context, appWidgetIds)
    }
}

class WeatherSmallReceiver : WetterWidgetReceiver() { override val glanceAppWidget: GlanceAppWidget = WeatherSmallWidget() }
class WeatherMediumReceiver : WetterWidgetReceiver() { override val glanceAppWidget: GlanceAppWidget = WeatherMediumWidget() }
class WeatherLargeReceiver : WetterWidgetReceiver() { override val glanceAppWidget: GlanceAppWidget = WeatherLargeWidget() }
class MoonReceiver : WetterWidgetReceiver() { override val glanceAppWidget: GlanceAppWidget = MoonWidget() }
class LockRectReceiver : WetterWidgetReceiver() { override val glanceAppWidget: GlanceAppWidget = LockRectWidget() }
class LockCircleReceiver : WetterWidgetReceiver() { override val glanceAppWidget: GlanceAppWidget = LockCircleWidget() }

internal object Widgets {
    /** Bumped on every refresh so running Glance sessions recompose with new data and the current time. */
    val tick = mutableIntStateOf(0)
    val scope = CoroutineScope(SupervisorJob() + Dispatchers.Default)

    private const val PERIODIC = "wetter.widget.periodic"
    private const val ONCE = "wetter.widget.once"

    fun all(): List<GlanceAppWidget> = listOf(
        WeatherSmallWidget(), WeatherMediumWidget(), WeatherLargeWidget(), MoonWidget(), LockRectWidget(), LockCircleWidget(),
    )

    /** Placed widgets with their kind and configuration. */
    suspend fun placed(ctx: Context): List<Triple<WidgetKind, Int, WidgetConf>> {
        val manager = GlanceAppWidgetManager(ctx)
        return all().flatMap { w ->
            val kind = when (w) {
                is MoonWidget -> WidgetKind.MOON
                is LockRectWidget -> WidgetKind.LOCK_RECT
                is LockCircleWidget -> WidgetKind.LOCK_CIRCLE
                else -> WidgetKind.WEATHER
            }
            runCatching { manager.getGlanceIds(w.javaClass) }.getOrDefault(emptyList()).map {
                val id = manager.getAppWidgetId(it)
                Triple(kind, id, WidgetConfStore.load(ctx, id))
            }
        }
    }

    /** Re-renders every widget from the caches. */
    suspend fun render(ctx: Context) {
        WidgetArt.clear()
        Snapshot.withMutableSnapshot { tick.intValue++ }
        all().forEach { runCatching { it.updateAll(ctx) } }
    }

    /** Places that need data: each configured place, all cycle places when a widget cycles. */
    suspend fun places(ctx: Context): Pair<List<WidgetPlace>, List<WidgetPlace>> {
        val placed = placed(ctx).filter { it.first != WidgetKind.MOON }
        val weather = mutableListOf<WidgetPlace>()
        val pollen = mutableListOf<WidgetPlace>()
        for ((_, _, conf) in placed) {
            val list = if (conf.cycles) WidgetPlaces.cycleList() else listOf(WidgetPlaces.resolve(ctx, conf))
            weather += list
            if (conf.focusValue == WidgetFocus.POLLEN) pollen += list
        }
        return weather.distinctBy { it.place.key } to pollen.distinctBy { it.place.key }
    }

    /** Fetches what the placed widgets need and re-renders them. */
    suspend fun fetchAndRender(ctx: Context, force: Boolean) {
        val (weather, pollen) = places(ctx)
        withContext(Dispatchers.IO) {
            weather.forEach { WidgetRepo.fetch(it, force) }
            pollen.forEach { WidgetRepo.fetchPollen(it, force) }
        }
        render(ctx)
    }

    @Volatile
    private var lastAutoRequest = 0L

    /** Asks for fresh data from a render, at most every 10 minutes (no loop when the service fails). */
    fun maybeRequestFetch(ctx: Context) {
        val now = System.currentTimeMillis()
        if (now - lastAutoRequest < 10 * 60_000L) return
        lastAutoRequest = now
        requestFetch(ctx, force = false)
    }

    /** One-off fetch by the worker (waits for a network). */
    fun requestFetch(ctx: Context, force: Boolean) {
        val request = OneTimeWorkRequestBuilder<WidgetRefreshWorker>()
            .setConstraints(Constraints.Builder().setRequiredNetworkType(NetworkType.CONNECTED).build())
            .setInputData(androidx.work.Data.Builder().putBoolean("force", force).build())
            .build()
        runCatching { WorkManager.getInstance(ctx).enqueueUniqueWork(ONCE, ExistingWorkPolicy.REPLACE, request) }
    }

    fun schedulePeriodic(ctx: Context) {
        val request = PeriodicWorkRequestBuilder<WidgetRefreshWorker>(30, TimeUnit.MINUTES)
            .setConstraints(Constraints.Builder().setRequiredNetworkType(NetworkType.CONNECTED).build())
            .build()
        runCatching { WorkManager.getInstance(ctx).enqueueUniquePeriodicWork(PERIODIC, ExistingPeriodicWorkPolicy.KEEP, request) }
    }

    fun cancelPeriodic(ctx: Context) {
        runCatching { WorkManager.getInstance(ctx).cancelUniqueWork(PERIODIC) }
    }

    // region Open the app

    /** Opens the app on a section (`DeepLink.url(route:)`): extra `section` for MainActivity. */
    fun open(ctx: Context, section: String): Action {
        // A distinct data URI per section keeps the PendingIntents apart (extras alone do not).
        val intent = Intent(Intent.ACTION_VIEW, Uri.parse("wetter-widget://section/$section"), ctx, MainActivity::class.java)
            .putExtra("section", section)
            .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_CLEAR_TOP)
        return actionStartActivity(intent)
    }

    fun cycle(): Action = actionRunCallback<CyclePlaceAction>()
    fun refresh(): Action = actionRunCallback<RefreshWidgetAction>()

    // endregion
}

/** Periodic and one-off refresh: fetch forecasts (and pollen) for the placed widgets, then re-render. */
class WidgetRefreshWorker(context: Context, params: WorkerParameters) : CoroutineWorker(context, params) {
    override suspend fun doWork(): Result {
        val ctx = applicationContext
        CoreEnv.init(ctx)
        if (Widgets.placed(ctx).isEmpty()) {
            Widgets.cancelPeriodic(ctx)
            return Result.success()
        }
        Widgets.fetchAndRender(ctx, inputData.getBoolean("force", false))
        return Result.success()
    }
}

/** Tap on the place name of a widget set to "Orte durchblättern": the next place (`CyclePlaceIntent`). */
class CyclePlaceAction : ActionCallback {
    override suspend fun onAction(context: Context, glanceId: GlanceId, parameters: ActionParameters) {
        CoreEnv.init(context)
        WidgetPlaces.advanceCycle(context)
        Widgets.render(context)
        val place = WidgetPlaces.resolve(context, WidgetConf(mode = WidgetConf.MODE_CYCLE))
        if (WidgetRepo.needsFetch(place)) {
            val ok = withTimeoutOrNull(8_000) { withContext(Dispatchers.IO) { WidgetRepo.fetch(place, force = false) } }
            if (ok == true) Widgets.render(context) else Widgets.requestFetch(context, force = false)
        }
    }
}

/** Tap on the "Stand" stamp of outdated data: fetch again right away (`RefreshWidgetIntent`). */
class RefreshWidgetAction : ActionCallback {
    override suspend fun onAction(context: Context, glanceId: GlanceId, parameters: ActionParameters) {
        CoreEnv.init(context)
        val done = withTimeoutOrNull(9_000) { Widgets.fetchAndRender(context, force = true); true }
        if (done != true) Widgets.requestFetch(context, force = true)
    }
}
