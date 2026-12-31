package ch.rolfwalker.wetter.widget

import android.content.Context
import androidx.compose.runtime.Composable
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.toArgb
import androidx.compose.ui.unit.dp
import androidx.glance.GlanceModifier
import androidx.glance.ImageProvider
import androidx.glance.action.clickable
import androidx.glance.background
import androidx.glance.layout.Alignment
import androidx.glance.layout.Box
import androidx.glance.layout.Column
import androidx.glance.layout.ColumnScope
import androidx.glance.layout.Row
import androidx.glance.layout.RowScope
import androidx.glance.layout.Spacer
import androidx.glance.layout.fillMaxSize
import androidx.glance.layout.fillMaxWidth
import androidx.glance.layout.height
import androidx.glance.layout.padding
import androidx.glance.layout.width
import androidx.glance.text.TextAlign
import androidx.glance.unit.ColorProvider
import ch.rolfwalker.wetter.R
import ch.rolfwalker.wetter.core.logic.Format
import ch.rolfwalker.wetter.core.logic.MainPhase
import ch.rolfwalker.wetter.core.logic.Moon
import ch.rolfwalker.wetter.core.logic.MoonDay
import ch.rolfwalker.wetter.core.logic.MoonDayEvent
import ch.rolfwalker.wetter.core.logic.MoonInfo
import ch.rolfwalker.wetter.core.logic.PhaseEvent
import ch.rolfwalker.wetter.core.logic.PlaceTime
import ch.rolfwalker.wetter.core.logic.SkyScene
import ch.rolfwalker.wetter.core.store.WidgetPlace
import java.time.Instant
import java.time.ZoneId
import kotlin.math.max
import kotlin.math.min
import kotlin.math.roundToInt

/*
 * The moon widget (port of MoonWidget.swift): phase, illumination, rise and set at the place, the coming days
 * as a strip and the next main phases. Everything is computed on the device; the night sky is the backdrop.
 */

private class MoonModel(
    val date: Instant,
    val place: WidgetPlace,
    val zone: String,
    val info: MoonInfo,
    val today: MoonDay,
    val phases: List<PhaseEvent>,
    val cycles: Boolean,
) {
    val southern: Boolean get() = place.latitude < 0

    fun time(i: Instant) = PlaceTime.parts(i, zone).clock

    /** "↑ 17:19  ↓ 01:07", or a note when the moon stays up or down all day. */
    val riseSet: String
        get() = when {
            today.times.alwaysUp -> "Ganzer Tag sichtbar"
            today.times.alwaysDown -> "Heute nicht sichtbar"
            else -> today.events.joinToString("  ") { "${if (it.kind == MoonDayEvent.Kind.RISE) "↑" else "↓"} ${time(it.date)}" }
        }

    val percent: String get() = "${(info.illumination * 100).roundToInt()} %"

    class StripDay(val dateKey: String, val cycle: Double, val main: MainPhase?, val isToday: Boolean)

    /** The next [count] local days from today with the phase at local noon. */
    fun strip(count: Int): List<StripDay> {
        val start = PlaceTime.dateKey(date, zone)
        val mains = Moon.nextMainPhases(PlaceTime.midnight(start, zone), 4)
        return (0 until count).map { i ->
            val day = PlaceTime.addDays(start, i)
            val noon = PlaceTime.midnight(day, zone).plusSeconds(12 * 3600)
            StripDay(day, Moon.info(noon).cycle, mains.firstOrNull { PlaceTime.dateKey(it.date, zone) == day }?.phase, i == 0)
        }
    }

    companion object {
        fun make(place: WidgetPlace, cycles: Boolean, date: Instant = Instant.now()): MoonModel {
            val zone = placeZone(place) ?: ZoneId.systemDefault().id
            return MoonModel(
                date = date,
                place = place,
                zone = zone,
                info = Moon.info(date),
                today = Moon.dayEvents(PlaceTime.dateKey(date, zone), zone, place.latitude, place.longitude),
                phases = Moon.nextMainPhases(date, 4),
                cycles = cycles,
            )
        }
    }
}

/** Ink of the moon widget: white on the night sky, or the system palette's ink in the tonal look. */
internal class MoonInk(val color: Color, val tonal: Boolean, val moonBase: Int? = null) {
    val main = ColorProvider(color)
    fun alpha(a: Float) = ColorProvider(color.copy(alpha = a))
}

private val LocalMoonInk = androidx.compose.runtime.staticCompositionLocalOf { MoonInk(Color.White, false) }

@Composable
private fun inkMain() = LocalMoonInk.current.main

@Composable
private fun white(alpha: Float) = LocalMoonInk.current.alpha(alpha)

@Composable
internal fun MoonRoot(ctx: Context, appWidgetId: Int, w: Float, h: Float, @Suppress("UNUSED_PARAMETER") tick: Int) {
    val conf = WidgetConfStore.load(ctx, appWidgetId)
    val m = MoonModel.make(WidgetPlaces.resolve(ctx, conf), conf.cycles)
    val small = w < 230f
    val large = !small && h >= 200f
    val tonal = tonalColors(ctx)
    val sky = if (tonal == null) WidgetArt.sky(ctx, SkyScene.NIGHT, isDark(ctx), w, h, if (small) 0.7f else 1f, bakedCorner) else null
    val pad = if (small) 11f else 13f
    Frame(ctx, "jetzt", sky = sky, drawable = if (tonal != null) R.drawable.widget_tonal_bg else null) {
        androidx.compose.runtime.CompositionLocalProvider(LocalMoonInk provides MoonInk(tonal?.ink ?: Color.White, tonal != null, if (tonal != null) ctx.getColor(android.R.color.system_accent1_900) else null)) {
            Column(GlanceModifier.fillMaxSize().padding(pad.dp)) {
                when {
                    large -> LargeMoon(ctx, m, w - 2 * pad, h - 2 * pad)
                    !small -> MediumMoon(ctx, m, w - 2 * pad, h - 2 * pad)
                    else -> SmallMoon(ctx, m, w - 2 * pad, h - 2 * pad)
                }
            }
        }
    }
}

/** «ZÜRICH · MOND», the place first so a long name never pushes the word out. */
@Composable
private fun MoonTitle(ctx: Context, m: MoonModel, maxW: Float) {
    val text = "${m.place.name.uppercase()} · MOND"
    val icon = 9f
    val fixed = if (m.place.isCurrentLocation) icon + 3 else 0f
    val sp = TextFit.sp(ctx, text, maxW - fixed, 12f, 0.7f, bold = true)
    var mod: GlanceModifier = GlanceModifier
    if (m.cycles) mod = mod.clickable(Widgets.cycle())
    Row(mod, verticalAlignment = Alignment.CenterVertically) {
        if (m.place.isCurrentLocation) {
            Bmp(WidgetArt.symbol(ctx, WidgetArt.Symbol.LOCATION, icon, LocalMoonInk.current.color.copy(alpha = 0.95f).toArgb()), icon, icon)
            Spacer(GlanceModifier.width(3.dp))
        }
        T(text, sp, white(0.95f), bold = true, modifier = GlanceModifier.width(min(maxW - fixed, TextFit.widthDp(ctx, text, sp, bold = true) + 2).dp))
    }
}

@Composable
private fun Disk(ctx: Context, m: MoonModel, cycle: Double, dp: Float): Unit {
    val ink = LocalMoonInk.current
    Bmp(WidgetArt.moon(ctx, cycle, dp, m.southern, baseColor = ink.moonBase), dp, dp, m.info.label)
}

@Composable
private fun ColumnScope.SmallMoon(ctx: Context, m: MoonModel, cw: Float, ch: Float) {
    val title = lineDp(ctx, 12f)
    val pct = lineDp(ctx, 11f)
    val lines = lineDp(ctx, 12f) + lineDp(ctx, 11f) + 2
    // The percentage line goes first when the disk would get too small.
    val showPercent = ch - title - lines - pct - 8 >= 24f
    val disk = (ch - title - lines - (if (showPercent) pct else 0f) - 8).coerceIn(16f, 56f)
    MoonTitle(ctx, m, cw)
    Spacer(GlanceModifier.defaultWeight())
    Disk(ctx, m, m.info.cycle, disk)
    Spacer(GlanceModifier.defaultWeight())
    T(m.info.label, TextFit.sp(ctx, m.info.label, cw, 12f, 0.75f), inkMain())
    if (showPercent) T("${m.percent} beleuchtet", 11f, white(0.8f))
    Spacer(GlanceModifier.height(2.dp))
    T(m.riseSet, TextFit.sp(ctx, m.riseSet, cw, 11f, 0.75f), inkMain())
}

@Composable
private fun MoonHeader(ctx: Context, m: MoonModel, cw: Float, disk: Float) {
    val events: List<String> = if (m.today.times.alwaysUp || m.today.times.alwaysDown) {
        listOf(m.riseSet)
    } else {
        m.today.events.map { "${if (it.kind == MoonDayEvent.Kind.RISE) "↑" else "↓"} ${m.time(it.date)}" }
    }
    val rightW = (events.maxOfOrNull { TextFit.widthDp(ctx, it, 12f) } ?: 0f) + 2
    val midW = cw - disk - 10 - rightW - 6
    val sub = "${m.percent} beleuchtet · ${if (m.info.waxing) "zunehmend" else "abnehmend"}"
    Row(GlanceModifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
        Disk(ctx, m, m.info.cycle, disk)
        Spacer(GlanceModifier.width(10.dp))
        Column(GlanceModifier.width(midW.dp)) {
            MoonTitle(ctx, m, midW)
            T(m.info.label, TextFit.sp(ctx, m.info.label, midW, 17f, 0.75f), inkMain())
            T(sub, TextFit.sp(ctx, sub, midW, 11f, 0.75f), white(0.8f))
        }
        Spacer(GlanceModifier.defaultWeight())
        Column(horizontalAlignment = Alignment.End) {
            events.forEach { T(it, 12f, inkMain(), align = TextAlign.End) }
        }
    }
}

private fun stripHeight(ctx: Context, disk: Float) = 8 + lineDp(ctx, 9f) + 3 + disk + 3 + lineDp(ctx, 11f)

@Composable
private fun MoonStrip(ctx: Context, m: MoonModel, days: List<MoonModel.StripDay>, disk: Float, cw: Float) {
    val colW = cw / max(days.size, 1)
    Row(GlanceModifier.fillMaxWidth()) {
        days.forEach { day -> StripColumn(ctx, m, day, disk, colW) }
    }
}

@Composable
private fun RowScope.StripColumn(ctx: Context, m: MoonModel, day: MoonModel.StripDay, disk: Float, colW: Float) {
    var mod = GlanceModifier.defaultWeight().padding(vertical = 4.dp)
    val tonal = LocalMoonInk.current.tonal
    if (day.main != null) {
        mod = mod.background(ImageProvider(if (tonal) R.drawable.widget_tonal_panel_small else R.drawable.widget_moon_main))
    } else if (day.isToday) {
        mod = mod.background(ImageProvider(if (tonal) R.drawable.widget_moon_today_tonal else R.drawable.widget_moon_today))
    }
    Column(mod, horizontalAlignment = Alignment.CenterHorizontally) {
        val label = if (day.isToday) "Heute" else Format.weekday(day.dateKey)
        T(label, TextFit.sp(ctx, label, colW - 4, 9f, 0.7f), white(0.85f), bold = true)
        Spacer(GlanceModifier.height(3.dp))
        Disk(ctx, m, day.cycle, disk)
        Spacer(GlanceModifier.height(3.dp))
        T(day.dateKey.takeLast(2).trimStart('0'), 11f, inkMain(), bold = true)
    }
}

@Composable
private fun ColumnScope.MediumMoon(ctx: Context, m: MoonModel, cw: Float, ch: Float) {
    val roomy = ch >= 46 + 6 + stripHeight(ctx, 18f)
    val headerDisk = if (roomy) 46f else 38f
    MoonHeader(ctx, m, cw, headerDisk)
    Spacer(GlanceModifier.defaultWeight())
    if (ch - max(headerDisk, 3 * lineDp(ctx, 12f)) - 4 >= stripHeight(ctx, 12f)) {
        MoonStrip(ctx, m, m.strip(7), if (roomy) 18f else 12f, cw)
    }
}

@Composable
private fun PhaseRow(ctx: Context, m: MoonModel, phase: PhaseEvent, w: Float) {
    val date = PlaceTime.dateKey(phase.date, m.zone)
    val (_, month, day) = date.split("-").map { it.toInt() }
    val text = "${Format.weekday(date)}. $day.$month. · ${m.time(phase.date)}"
    Row(GlanceModifier.width(w.dp), verticalAlignment = Alignment.CenterVertically) {
        Disk(ctx, m, phase.phase.offset, 24f)
        Spacer(GlanceModifier.width(8.dp))
        Column {
            T(phase.phase.shortLabel, TextFit.sp(ctx, phase.phase.shortLabel, w - 32, 12f, 0.75f), inkMain())
            T(text, TextFit.sp(ctx, text, w - 32, 11f, 0.75f), white(0.8f))
        }
    }
}

@Composable
private fun SectionLabel(ctx: Context, text: String) = T(text.uppercase(), 11f, white(0.7f), bold = true)

@Composable
private fun ColumnScope.LargeMoon(ctx: Context, m: MoonModel, cw: Float, ch: Float) {
    val header = max(46f, lineDp(ctx, 12f) + lineDp(ctx, 17f) + lineDp(ctx, 11f))
    val phaseRow = max(24f, lineDp(ctx, 12f) + lineDp(ctx, 11f))
    val phases = lineDp(ctx, 11f) + 6 + 2 * phaseRow + 10
    val strip = stripHeight(ctx, 18f)
    val section = lineDp(ctx, 11f) + 4
    val base = header + 21 + phases
    val twoStrips = ch - base - 10 - section - (2 * strip + 4) >= 0
    val oneStrip = !twoStrips && ch - base - 6 - section - strip >= 0
    // RemoteViews containers hold at most 10 children: each section is its own column.
    MoonHeader(ctx, m, cw, 46f)
    Column(GlanceModifier.fillMaxWidth().padding(vertical = 10.dp)) {
        Box(GlanceModifier.fillMaxWidth().height(1.dp).background(white(0.35f))) {}
    }
    Column(GlanceModifier.fillMaxWidth()) {
        SectionLabel(ctx, "Nächste Phasen")
        Spacer(GlanceModifier.height(6.dp))
        val colW = (cw - 12) / 2
        for (row in 0 until 2) {
            Row(GlanceModifier.fillMaxWidth()) {
                for (col in 0 until 2) {
                    val i = row * 2 + col
                    if (i < m.phases.size) PhaseRow(ctx, m, m.phases[i], colW)
                    if (col == 0) Spacer(GlanceModifier.width(12.dp))
                }
            }
            if (row == 0) Spacer(GlanceModifier.height(10.dp))
        }
    }
    Spacer(GlanceModifier.defaultWeight())
    if (twoStrips || oneStrip) {
        Column(GlanceModifier.fillMaxWidth()) {
            SectionLabel(ctx, if (twoStrips) "Die nächsten 14 Tage" else "Die nächsten 7 Tage")
            Spacer(GlanceModifier.height(4.dp))
            val days = m.strip(if (twoStrips) 14 else 7)
            MoonStrip(ctx, m, days.take(7), 18f, cw)
            if (twoStrips) {
                Spacer(GlanceModifier.height(4.dp))
                MoonStrip(ctx, m, days.drop(7), 18f, cw)
            }
        }
    }
}
