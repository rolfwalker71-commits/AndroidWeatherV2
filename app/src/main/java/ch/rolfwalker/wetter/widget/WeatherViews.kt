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
import ch.rolfwalker.wetter.core.logic.Format
import ch.rolfwalker.wetter.core.logic.NowcastOutlook
import ch.rolfwalker.wetter.R
import ch.rolfwalker.wetter.core.logic.SkyScene
import ch.rolfwalker.wetter.core.logic.WMO
import ch.rolfwalker.wetter.core.model.DayPoint
import ch.rolfwalker.wetter.core.model.HourPoint
import ch.rolfwalker.wetter.core.store.WidgetPlace
import ch.rolfwalker.wetter.ui.theme.LevelColors
import java.time.Duration
import kotlin.math.max
import kotlin.math.min
import kotlin.math.roundToInt

/*
 * The weather widget (port of WeatherViews.swift / WidgetFocusViews.swift): the mood sky behind thin numbers,
 * a highlight panel with the next two hours of rain (or wind / sun / pollen), the hour row and the day list.
 * One resizable layout: small below 230 dp width, large from 230 × 240 dp, medium in between. Every part is
 * budgeted against the widget size so nothing runs over the edge.
 */

internal class WeatherData(val place: WidgetPlace, val conf: WidgetConf, val model: WeatherModel?)

internal object WeatherDataCache {
    private val memo = LinkedHashMap<String, WeatherData>()

    /** One load per widget and refresh, shared by the responsive sizes. */
    fun load(ctx: Context, appWidgetId: Int, tick: Int): WeatherData = synchronized(memo) {
        val key = "$appWidgetId|$tick"
        memo[key]?.let { return it }
        val conf = WidgetConfStore.load(ctx, appWidgetId)
        val place = WidgetPlaces.resolve(ctx, conf)
        val bundle = WidgetRepo.bundle(place)
        val pollen = if (conf.focusValue == WidgetFocus.POLLEN) WidgetRepo.pollen(place) else null
        val model = bundle?.let { runCatching { WeatherModel.of(it, place, conf, pollen) }.getOrNull() }
        if (bundle == null || WidgetRepo.needsFetch(place) || (conf.focusValue == WidgetFocus.POLLEN && pollen == null)) {
            Widgets.maybeRequestFetch(ctx)
        }
        val data = WeatherData(place, conf, model)
        memo[key] = data
        while (memo.size > 24) memo.remove(memo.keys.first())
        data
    }
}

@Composable
internal fun WeatherRoot(ctx: Context, appWidgetId: Int, w: Float, h: Float, tick: Int) {
    val data = WeatherDataCache.load(ctx, appWidgetId, tick)
    val model = data.model
    val scene = model?.scene ?: SkyScene.CLOUD
    val tonal = tonalColors(ctx)
    val theme = SkyTheme(scene, tonal)
    val small = w < 230f
    val large = !small && h >= 240f
    val sky = if (tonal == null) WidgetArt.sky(ctx, scene, isDark(ctx), w, h, if (small) 0.6f else 1f, bakedCorner) else null
    val pad = if (small) 11f else 13f
    val cw = w - 2 * pad
    val ch = h - 2 * pad
    Frame(ctx, "jetzt", sky = sky, drawable = if (tonal != null) R.drawable.widget_tonal_bg else null) {
        Column(GlanceModifier.fillMaxSize().padding(pad.dp)) {
            when {
                model == null -> Unavailable(ctx, data.place, data.conf.cycles, theme, cw)
                large -> LargeWeather(ctx, model, theme, cw, ch)
                !small -> MediumWeather(ctx, model, theme, cw, ch)
                else -> SmallWeather(ctx, model, theme, cw, ch)
            }
        }
    }
}

// ---- Atoms ----------------------------------------------------------------------------------------------------------

@Composable
private fun Glyph(ctx: Context, code: Int, isDay: Boolean, dp: Float, theme: SkyTheme) =
    Bmp(WidgetArt.glyph(ctx, WMO.glyph(code, isDay), dp, theme.ink, theme.multicolor, theme.rain), dp, dp, WMO.label(code, isDay))

@Composable
private fun Sym(ctx: Context, symbol: WidgetArt.Symbol, dp: Float, color: Int) =
    Bmp(WidgetArt.symbol(ctx, symbol, dp, color), dp, dp)

@Composable
private fun Unavailable(ctx: Context, place: WidgetPlace, cycles: Boolean, theme: SkyTheme, cw: Float) {
    PlaceTitle(ctx, place, cycles, null, null, theme, cw)
    Spacer(GlanceModifier.height(4.dp))
    T("Keine Daten — App öffnen", 12f, theme.text(), maxLines = 2)
}

/**
 * «ZÜRICH ➤»: the place in small capitals with the location marker; with "Orte durchblättern" the name steps to
 * the next place; data older than 75 minutes adds "Stand 14:05", a tap fetches again.
 */
@Composable
private fun PlaceTitle(
    ctx: Context, place: WidgetPlace, cycles: Boolean, fetchedAt: java.time.Instant?, zoneId: String?,
    theme: SkyTheme, maxW: Float, size: Float = 12f, caps: Boolean = true,
) {
    val stale = fetchedAt != null && Duration.between(fetchedAt, java.time.Instant.now()) > WidgetRepo.STALE_AFTER
    val stamp = if (stale) "Stand ${Format.time(fetchedAt, zoneId)}" else null
    val icon = size * 0.75f
    var stampW = 0f
    var stampText = stamp
    if (stamp != null) {
        stampW = 6 + icon + 2 + TextFit.widthDp(ctx, stamp, 10f, bold = true)
        if (maxW - stampW < 56) {
            stampText = null
            stampW = 6 + icon + 2
        }
    }
    val name = if (caps) place.name.uppercase() else place.name
    val fixed = (if (place.isCurrentLocation) icon + 3 else 0f) + (if (cycles) icon + 3 else 0f) + stampW
    val nameMax = (maxW - fixed).coerceAtLeast(24f)
    val nameSp = TextFit.sp(ctx, name, nameMax - 8, size, 0.55f, bold = true)
    val nameW = min(TextFit.widthDp(ctx, name, nameSp, bold = true) + 8, nameMax)
    Row(verticalAlignment = Alignment.CenterVertically) {
        var nameRow: GlanceModifier = GlanceModifier
        if (cycles) nameRow = nameRow.clickable(Widgets.cycle())
        Row(nameRow, verticalAlignment = Alignment.CenterVertically) {
            if (place.isCurrentLocation) {
                Sym(ctx, WidgetArt.Symbol.LOCATION, icon, theme.ink(0.95f))
                Spacer(GlanceModifier.width(3.dp))
            }
            T(name, nameSp, theme.text(0.95f), bold = true, modifier = GlanceModifier.width(nameW.dp))
            if (cycles) {
                Spacer(GlanceModifier.width(3.dp))
                Sym(ctx, WidgetArt.Symbol.CYCLE, icon, theme.ink(0.7f))
            }
        }
        if (stamp != null) {
            Spacer(GlanceModifier.width(6.dp))
            Row(GlanceModifier.clickable(Widgets.refresh()), verticalAlignment = Alignment.CenterVertically) {
                Sym(ctx, WidgetArt.Symbol.REFRESH, icon, theme.ink(0.85f))
                if (stampText != null) {
                    Spacer(GlanceModifier.width(2.dp))
                    T(stampText, 10f, theme.text(0.85f), bold = true)
                }
            }
        }
    }
}

@Composable
private fun ModelTitle(ctx: Context, m: WeatherModel, theme: SkyTheme, maxW: Float, size: Float = 12f) =
    PlaceTitle(ctx, m.place, m.cycles, m.fetchedAt, m.zoneId, theme, maxW, size)

@Composable
private fun HeroTemperature(ctx: Context, value: Double, sp: Float, maxW: Float, theme: SkyTheme) {
    val text = deg(value)
    val size = TextFit.sp(ctx, text, maxW, sp, 0.6f, family = "sans-serif-thin")
    T(text, size, theme.text(), light = true)
}

/** Whole degrees without the "-0°" that the app keeps for parity with the web version. */
private fun deg(value: Double): String = Format.temp(value).let { if (it == "-0°" || it == "−0°") "0°" else it }

private fun highLow(day: DayPoint?): String? = day?.let { "H:${deg(it.tMax)}  T:${deg(it.tMin)}" }

// ---- Highlight panel ------------------------------------------------------------------------------------------------

/** What the highlight area shows for this model (`StoryPanel` / small `story`). */
private enum class Story { RAIN, DRY, RANGE, FOCUS }

private fun story(m: WeatherModel, small: Boolean): Story = when (m.focus) {
    WidgetFocus.WIND, WidgetFocus.SUN, WidgetFocus.POLLEN -> Story.FOCUS
    WidgetFocus.RAIN -> if (m.outlook != null) Story.RAIN else if (small) Story.RANGE else Story.DRY
    WidgetFocus.AUTOMATIC -> if (m.outlook?.isWet == true) Story.RAIN else if (small) Story.RANGE else Story.DRY
}

/** Rain headline with umbrella / snowflake and optional amount. */
@Composable
private fun RainHeadline(ctx: Context, o: NowcastOutlook, theme: SkyTheme, w: Float, sp: Float, showsAmount: Boolean) {
    val amount = if (showsAmount && o.totalMm >= 0.5) "${o.totalMm.roundToInt()} mm" else null
    val amountW = amount?.let { TextFit.widthDp(ctx, it, sp, bold = true) + 6 } ?: 0f
    val textMax = (w - sp - 4 - amountW).coerceAtLeast(20f)
    val size = TextFit.sp(ctx, o.headline, textMax, sp, 0.8f, bold = true)
    Row(GlanceModifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
        Sym(ctx, if (o.snow) WidgetArt.Symbol.SNOWFLAKE else WidgetArt.Symbol.UMBRELLA, sp, theme.rain)
        Spacer(GlanceModifier.width(4.dp))
        T(o.headline, size, theme.text(), bold = true, modifier = GlanceModifier.defaultWeight())
        if (amount != null) T(amount, sp, theme.text(0.8f), bold = true)
    }
}

/** Rain of the next two hours: headline, 15-minute bars, optional axis. Returns nothing; height ≈ [rainHeight]. */
@Composable
private fun RainStory(ctx: Context, o: NowcastOutlook, theme: SkyTheme, w: Float, sp: Float, barH: Float, axis: Boolean, amount: Boolean) {
    RainHeadline(ctx, o, theme, w, sp, amount)
    Spacer(GlanceModifier.height(4.dp))
    Bmp(WidgetArt.nowcastBars(ctx, o.values, w, barH, theme.rain, theme.dry), w, barH, o.headline)
    if (axis) {
        Spacer(GlanceModifier.height(3.dp))
        Row(GlanceModifier.fillMaxWidth()) {
            T("Jetzt", 9f, theme.text(0.65f), bold = true)
            T("+1 Std.", 9f, theme.text(0.65f), bold = true, modifier = GlanceModifier.defaultWeight(), align = TextAlign.Center)
            T("+2 Std.", 9f, theme.text(0.65f), bold = true)
        }
    }
}

private fun rainHeight(ctx: Context, sp: Float, barH: Float, axis: Boolean) =
    lineDp(ctx, sp) + 4 + barH + if (axis) 3 + lineDp(ctx, 9f) else 0f

/** Next sun event of the place: sunrise before it, sunset during the day. */
private fun sunLine(m: WeatherModel): String? {
    val today = m.today ?: return null
    m.instant(today.sunrise)?.let { if (it > m.date) return "↑ ${m.clock(today.sunrise)}" }
    m.instant(today.sunset)?.let { if (it > m.date) return "↓ ${m.clock(today.sunset)}" }
    return null
}

/** Wind line that fits: with direction and gusts, then without gusts, then without direction. */
private fun windLine(ctx: Context, m: WeatherModel, w: Float, sp: Float): String {
    val base = Format.wind(m.now.wind, m.windUnit)
    val dir = m.now.windDir?.let { Format.windDirection(it) }
    val gust = m.now.gusts?.takeIf { it >= m.now.wind + 10 }?.let { " · Böen ${Format.windValue(it, m.windUnit)}" }
    val candidates = listOfNotNull(
        if (dir != null && gust != null) "$base $dir$gust" else null,
        dir?.let { "$base $it" },
        base,
    )
    return candidates.firstOrNull { TextFit.fits(ctx, it, w, sp) } ?: base
}

/** Dry outlook: rain line, wind, next sun event — as many lines as fit. */
@Composable
private fun DryStory(ctx: Context, m: WeatherModel, theme: SkyTheme, w: Float, sp: Float, lines: Int) {
    val textW = w - sp - 4
    @Composable
    fun line(symbol: WidgetArt.Symbol, color: Int, text: String, first: Boolean) {
        if (!first) Spacer(GlanceModifier.height(3.dp))
        Row(verticalAlignment = Alignment.CenterVertically) {
            Sym(ctx, symbol, sp, color)
            Spacer(GlanceModifier.width(4.dp))
            T(text, TextFit.sp(ctx, text, textW, sp, 0.8f), theme.text())
        }
    }
    line(WidgetArt.Symbol.UMBRELLA, theme.rain, m.rainSummary, true)
    if (lines >= 2) line(WidgetArt.Symbol.WIND, theme.ink, windLine(ctx, m, textW, sp), false)
    val sun = sunLine(m)
    if (lines >= 3 && sun != null) line(WidgetArt.Symbol.TWILIGHT, theme.ink, sun, false)
}

private fun linesHeight(ctx: Context, sp: Float, lines: Int) = lines * lineDp(ctx, sp) + (lines - 1) * 3

/** Wind, sun or pollen (`FocusDetails`); [lines] of height available, the chart shows from three. */
@Composable
private fun FocusDetails(ctx: Context, m: WeatherModel, theme: SkyTheme, w: Float, lines: Int, sp: Float) {
    when (m.focus) {
        WidgetFocus.WIND -> {
            val head = listOfNotNull(Format.wind(m.now.wind, m.windUnit), m.now.windDir?.let { Format.windDirection(it) }).joinToString(" ")
            Row(verticalAlignment = Alignment.CenterVertically) {
                Sym(ctx, WidgetArt.Symbol.WIND, sp, theme.ink)
                Spacer(GlanceModifier.width(4.dp))
                T(head, TextFit.sp(ctx, head, w - sp - 4, sp, 0.8f, bold = true), theme.text(), bold = true)
            }
            val gust = m.now.gusts?.takeIf { it >= m.now.wind + 5 }
            var used = 1
            if (gust != null && lines >= 2) {
                Spacer(GlanceModifier.height(3.dp))
                T("Böen ${Format.wind(gust, m.windUnit)}", sp, theme.text(0.85f))
                used++
            }
            if (lines >= 3 && used < lines + 1) {
                Spacer(GlanceModifier.height(4.dp))
                Bmp(WidgetArt.windBars(ctx, m.hours.map { it.wind }, w, 16f, theme.accent, theme.dry), w, 16f)
            }
        }
        WidgetFocus.SUN -> {
            val day = m.today
            val rise = day?.let { m.instant(it.sunrise) }
            val set = day?.let { m.instant(it.sunset) }
            if (day == null || rise == null || set == null) {
                T("Keine Sonnenzeiten", sp, theme.text(0.85f))
            } else {
                Row(GlanceModifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
                    Sym(ctx, WidgetArt.Symbol.TWILIGHT, sp, theme.ink)
                    Spacer(GlanceModifier.width(3.dp))
                    T("↑ ${m.clock(day.sunrise)}", sp, theme.text(), bold = true, modifier = GlanceModifier.defaultWeight())
                    Spacer(GlanceModifier.width(4.dp))
                    T("↓ ${m.clock(day.sunset)}", sp, theme.text(), bold = true)
                }
                if (lines >= 3) {
                    val span = max(Duration.between(rise, set).seconds, 1L).toFloat()
                    val f = (Duration.between(rise, m.date).seconds / span).coerceIn(0f, 1f)
                    Spacer(GlanceModifier.height(4.dp))
                    Bmp(WidgetArt.sunProgress(ctx, f, w, 8f, theme.accent, theme.dry), w, 10f)
                }
                if (lines >= 2) {
                    val minutes = Duration.between(rise, set).toMinutes()
                    val text = "Tageslicht ${minutes / 60} Std. ${minutes % 60} Min."
                    Spacer(GlanceModifier.height(4.dp))
                    T(text, TextFit.sp(ctx, text, w, sp, 0.7f), theme.text(0.85f))
                }
            }
        }
        WidgetFocus.POLLEN -> {
            val snap = m.pollen
            if (snap == null) {
                T("Keine Pollendaten", sp, theme.text())
                if (lines >= 2) T("Nur in der Schweiz", sp - 2, theme.text(0.7f))
            } else {
                if (snap.lines.isEmpty()) {
                    T("Kein Pollenflug", sp, theme.text())
                } else {
                    snap.lines.take(max(lines - 1, 1)).forEach { line ->
                        Row(GlanceModifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
                            Bmp(WidgetArt.dot(ctx, LevelColors.level(line.level).toArgb(), 7f), 7f, 7f)
                            Spacer(GlanceModifier.width(5.dp))
                            T(line.name, sp, theme.text(), modifier = GlanceModifier.defaultWeight())
                            T(line.label, sp, theme.text(0.85f))
                        }
                    }
                }
                if (lines >= 2) T("Station ${snap.station}", sp - 2, theme.text(0.7f))
            }
        }
        else -> Unit
    }
}

private fun focusHeight(ctx: Context, m: WeatherModel, sp: Float, lines: Int): Float = when (m.focus) {
    WidgetFocus.WIND -> lineDp(ctx, sp) + (if (lines >= 2 && (m.now.gusts ?: 0.0) >= m.now.wind + 5) 3 + lineDp(ctx, sp) else 0f) + if (lines >= 3) 20f else 0f
    WidgetFocus.SUN -> lineDp(ctx, sp) + (if (lines >= 3) 14f else 0f) + if (lines >= 2) 4 + lineDp(ctx, sp) else 0f
    WidgetFocus.POLLEN -> {
        val rows = m.pollen?.lines?.size?.coerceIn(1, max(lines - 1, 1)) ?: 1
        rows * lineDp(ctx, sp) + if (lines >= 2) lineDp(ctx, sp - 2) else 0f
    }
    else -> 0f
}

/**
 * The glass panel of medium and large (`StoryPanel`), fitted into [maxH]: rain bars shrink, lines drop.
 * [axis]/[amount] are wishes that apply when there is room.
 */
@Composable
private fun StoryPanel(ctx: Context, m: WeatherModel, theme: SkyTheme, w: Float, maxH: Float, barMax: Float, axis: Boolean, amount: Boolean, lines: Int) {
    val inner = w - 20
    val innerH = maxH - 14
    val sp = 12f
    Column(
        GlanceModifier.width(w.dp).background(ImageProvider(theme.glass)).padding(horizontal = 10.dp, vertical = 7.dp)
            .clickable(Widgets.open(ctx, "radar")),
    ) {
        when (story(m, small = false)) {
            Story.RAIN -> {
                val o = m.outlook!!
                val withAxis = axis && innerH - rainHeight(ctx, sp, 14f, true) >= 0
                val bar = (innerH - rainHeight(ctx, sp, 0f, withAxis)).coerceIn(8f, barMax)
                RainStory(ctx, o, theme, inner, sp, bar, withAxis, amount)
            }
            Story.FOCUS -> {
                var n = lines
                while (n > 1 && focusHeight(ctx, m, sp, n) > innerH) n--
                FocusDetails(ctx, m, theme, inner, n, sp)
            }
            else -> {
                var n = min(lines, 3)
                while (n > 1 && linesHeight(ctx, sp, n) > innerH) n--
                DryStory(ctx, m, theme, inner, sp, n)
            }
        }
    }
}

/** Natural height of the panel for [lines] (rain with [bar] and optional axis). */
private fun panelHeight(ctx: Context, m: WeatherModel, bar: Float, axis: Boolean, lines: Int): Float = 14 + when (story(m, false)) {
    Story.RAIN -> rainHeight(ctx, 12f, bar, axis)
    Story.FOCUS -> focusHeight(ctx, m, 12f, lines)
    else -> linesHeight(ctx, 12f, if (sunLine(m) != null) min(lines, 3) else min(lines, 2))
}

// ---- Rows -----------------------------------------------------------------------------------------------------------

private fun hourRowHeight(ctx: Context, m: WeatherModel, wind: Boolean): Float {
    val anyRain = m.hours.any { (it.precipProb ?: 0.0) >= 20 }
    return 6 + 2 + lineDp(ctx, 10f) + 19 + (if (anyRain) lineDp(ctx, 9f) else 0f) + 2 + lineDp(ctx, 15f) + if (wind) 2 + lineDp(ctx, 10f) else 0f
}

/** Hour row for low widgets (launcher grids with many rows): tighter gaps, smaller temperature, [rain] optional. */
private fun compactHourRowHeight(ctx: Context, rain: Boolean): Float =
    4 + lineDp(ctx, 10f) + 16 + (if (rain) lineDp(ctx, 9f) else 0f) + lineDp(ctx, 13f)

@Composable
private fun HourRow(ctx: Context, m: WeatherModel, theme: SkyTheme, w: Float, wind: Boolean, compact: Boolean = false, rain: Boolean = true) {
    val hours = m.hours.take(6)
    val anyRain = rain && hours.any { (it.precipProb ?: 0.0) >= 20 }
    val colW = w / max(hours.size, 1)
    Row(GlanceModifier.fillMaxWidth().clickable(Widgets.open(ctx, "verlauf"))) {
        hours.forEachIndexed { i, hour -> HourColumn(ctx, m, hour, i == 0, theme, colW, wind, anyRain, compact) }
    }
}

@Composable
private fun RowScope.HourColumn(ctx: Context, m: WeatherModel, hour: HourPoint, first: Boolean, theme: SkyTheme, colW: Float, wind: Boolean, anyRain: Boolean, compact: Boolean) {
    var mod = GlanceModifier.defaultWeight().padding(vertical = if (compact) 2.dp else 3.dp)
    if (first) mod = mod.background(ImageProvider(theme.glassSmall))
    Column(mod, horizontalAlignment = Alignment.CenterHorizontally) {
        val label = if (first) "Jetzt" else Format.time(hour.time)
        T(label, TextFit.sp(ctx, label, colW - 2, 10f, 0.8f, bold = true), theme.text(0.85f), bold = true)
        if (!compact) Spacer(GlanceModifier.height(2.dp))
        Box(GlanceModifier.height(if (compact) 16.dp else 19.dp), contentAlignment = Alignment.Center) {
            Glyph(ctx, hour.code, hour.isDay, if (compact) 15f else 16f, theme)
        }
        if (anyRain) {
            val p = hour.precipProb ?: 0.0
            T(Format.percent(p), 9f, if (p >= 20) ColorProvider(Color(theme.rain)) else ColorProvider(Color.Transparent), bold = true)
        }
        if (!compact) Spacer(GlanceModifier.height(2.dp))
        val temp = deg(hour.temperature)
        T(temp, TextFit.sp(ctx, temp, colW - 2, if (compact) 13f else 15f, 0.75f), theme.text())
        if (wind) {
            Spacer(GlanceModifier.height(2.dp))
            val v = Format.windValue(hour.wind, m.windUnit)
            Row(verticalAlignment = Alignment.CenterVertically) {
                Sym(ctx, WidgetArt.Symbol.WIND, 8f, theme.ink(0.8f))
                Spacer(GlanceModifier.width(1.dp))
                T(v, TextFit.sp(ctx, v, colW - 11, 10f, 0.8f), theme.text(0.8f))
            }
        }
    }
}

private fun dayRowHeight(ctx: Context) = max(lineDp(ctx, 14f), 15f + lineDp(ctx, 9f))

@Composable
private fun ColumnScope.DayList(ctx: Context, m: WeatherModel, theme: SkyTheme, w: Float, count: Int) {
    val days = m.days.take(count)
    val lo = days.minOfOrNull { it.tMin } ?: 0.0
    val hi = max(days.maxOfOrNull { it.tMax } ?: 1.0, lo + 1)
    val dayW = 40f
    val glyphW = 28f
    val numW = TextFit.widthDp(ctx, "-88°", 14f) + 2
    val barW = (w - dayW - glyphW - 2 * numW - 4 * 6).coerceAtLeast(16f)
    // Day rows share the available height evenly instead of leaving a gap.
    Column(GlanceModifier.fillMaxWidth().defaultWeight().clickable(Widgets.open(ctx, "woche"))) {
        days.forEachIndexed { i, day ->
            Row(GlanceModifier.fillMaxWidth().defaultWeight(), verticalAlignment = Alignment.CenterVertically) {
                val label = if (i == 0) "Heute" else Format.weekday(day.date)
                T(label, TextFit.sp(ctx, label, dayW, 14f, 0.75f), theme.text(), modifier = GlanceModifier.width(dayW.dp))
                Spacer(GlanceModifier.width(6.dp))
                Column(GlanceModifier.width(glyphW.dp), horizontalAlignment = Alignment.CenterHorizontally) {
                    Glyph(ctx, day.code, true, 15f, theme)
                    val p = day.precipProb
                    if (p != null && p >= 20) T(Format.percent(p), 9f, ColorProvider(Color(theme.rain)), bold = true)
                }
                Spacer(GlanceModifier.width(6.dp))
                T(deg(day.tMin), 14f, theme.text(0.7f), modifier = GlanceModifier.width(numW.dp), align = TextAlign.End)
                Spacer(GlanceModifier.width(6.dp))
                Bmp(
                    WidgetArt.temperatureBar(ctx, day.tMin, day.tMax, lo, hi, if (i == 0) m.now.temperature else null, barW, 5f, theme.track,
                        if (theme.light) theme.ink(0.4f) else null),
                    barW, 8f,
                )
                Spacer(GlanceModifier.width(6.dp))
                T(deg(day.tMax), 14f, theme.text(), modifier = GlanceModifier.width(numW.dp), align = TextAlign.End)
            }
        }
    }
}

// ---- Families -------------------------------------------------------------------------------------------------------

/** Place and symbol, big temperature, condition; at the bottom rain bars, the day's range or the focus. */
@Composable
private fun ColumnScope.SmallWeather(ctx: Context, m: WeatherModel, theme: SkyTheme, cw: Float, ch: Float) {
    val glyph = 20f
    val head = max(lineDp(ctx, 12f), glyph)
    val label = lineDp(ctx, 13f)
    val kind = story(m, small = true)
    val storySp = 11f
    // Heights of the bottom part, largest first; the first that leaves a readable temperature wins.
    val options: List<Pair<Float, Float>> = when (kind) {
        Story.RAIN -> listOf(22f, 14f).map { it to lineDp(ctx, storySp) + 3 + it }
        Story.RANGE -> listOf(0f to 11f + lineDp(ctx, storySp))
        Story.FOCUS -> listOf(2f, 1f).map { it to focusHeight(ctx, m, storySp, it.toInt()) }
        Story.DRY -> listOf(0f to lineDp(ctx, storySp))
    }
    val minTemp = 26f * LINE_FACTOR * ctx.resources.configuration.fontScale
    val choice = options.firstOrNull { ch - head - label - it.second - 4 >= minTemp }
    val storyH = choice?.second ?: 0f
    val showLabel = ch - head - storyH - 4 - minTemp >= label
    val tempSp = ((ch - head - (if (showLabel) label else 0f) - storyH - 4) / (LINE_FACTOR * ctx.resources.configuration.fontScale)).coerceIn(22f, 56f)

    Row(GlanceModifier.fillMaxWidth(), verticalAlignment = Alignment.Top) {
        Box(GlanceModifier.defaultWeight()) { ModelTitle(ctx, m, theme, cw - glyph - 2) }
        Glyph(ctx, m.now.code, m.now.isDay, glyph, theme)
    }
    HeroTemperature(ctx, m.now.temperature, tempSp, cw, theme)
    if (showLabel) {
        val text = WMO.label(m.now.code, m.now.isDay)
        T(text, TextFit.sp(ctx, text, cw, 13f, 0.75f), theme.text())
    }
    Spacer(GlanceModifier.defaultWeight())
    if (choice == null) return
    when (kind) {
        Story.RAIN -> {
            val o = m.outlook!!
            RainHeadline(ctx, o, theme, cw, storySp, showsAmount = false)
            Spacer(GlanceModifier.height(3.dp))
            Bmp(WidgetArt.nowcastBars(ctx, o.values, cw, choice.first, theme.rain, theme.dry), cw, choice.first, o.headline)
        }
        Story.FOCUS -> FocusDetails(ctx, m, theme, cw, choice.first.toInt(), storySp)
        else -> {
            val today = m.today
            if (today != null) {
                Bmp(
                    WidgetArt.temperatureBar(ctx, today.tMin, today.tMax, today.tMin, max(today.tMax, today.tMin + 1), m.now.temperature, cw, 5f,
                        theme.track, if (theme.light) theme.ink(0.4f) else null),
                    cw, 8f,
                )
                Spacer(GlanceModifier.height(2.dp))
                Row(GlanceModifier.fillMaxWidth()) {
                    T("T:${deg(today.tMin)}", storySp, theme.text(), modifier = GlanceModifier.defaultWeight())
                    T("H:${deg(today.tMax)}", storySp, theme.text())
                }
            } else {
                T(m.rainSummary, TextFit.sp(ctx, m.rainSummary, cw, storySp, 0.8f), theme.text())
            }
        }
    }
}

/**
 * The temperature curve ([CurveMedium]); for the focus on wind, sun or pollen (or little width) the older layout: place and
 * temperature on the left, the story in a glass panel on the right, hours below.
 */
@Composable
private fun ColumnScope.MediumWeather(ctx: Context, m: WeatherModel, theme: SkyTheme, cw: Float, ch: Float) {
    if ((m.focus == WidgetFocus.AUTOMATIC || m.focus == WidgetFocus.RAIN) && cw >= 270 && ch >= curveMinHeight(ctx) && m.curveHours.size > 9) {
        CurveMedium(ctx, m, theme, cw, ch)
        return
    }
    val fs = ctx.resources.configuration.fontScale
    val hoursH = hourRowHeight(ctx, m, wind = false)
    val showHours = ch - hoursH - 6 >= 64
    if (!showHours) {
        // Too low for the full row: shrink header and hours before giving up on the hours.
        val minTop = lineDp(ctx, 12f) + 24f * LINE_FACTOR * fs
        val anyRain = m.hours.take(6).any { (it.precipProb ?: 0.0) >= 20 }
        val rain = listOf(true, false).filter { !it || anyRain }.firstOrNull { ch - compactHourRowHeight(ctx, it) - 4 >= minTop }
        if (rain != null) {
            CompactMedium(ctx, m, theme, cw, ch - compactHourRowHeight(ctx, rain) - 4, rain)
            return
        }
    }
    val topH = ch - if (showHours) hoursH + 6 else 0f
    // Left block just wide enough for place, temperature and condition; the panel takes the rest, flush right.
    val leftW = (cw * 0.38f).coerceIn(112f, 150f)
    val panelW = cw - leftW - 10
    val title = lineDp(ctx, 12f)
    val line = lineDp(ctx, 12f)
    val minTemp = 24f * LINE_FACTOR * fs
    val showHighLow = topH - title - 2 * line >= minTemp
    val showLabel = topH - title - line >= minTemp
    val tempSp = ((topH - title - (if (showLabel) line else 0f) - (if (showHighLow) line else 0f)) / (LINE_FACTOR * fs)).coerceIn(20f, 44f)
    val glyph = (tempSp * 0.5f).coerceIn(16f, 22f)

    Row(GlanceModifier.fillMaxWidth(), verticalAlignment = Alignment.Top) {
        Column(GlanceModifier.width(leftW.dp)) {
            ModelTitle(ctx, m, theme, leftW)
            Row(verticalAlignment = Alignment.CenterVertically) {
                HeroTemperature(ctx, m.now.temperature, tempSp, leftW - glyph - 6, theme)
                Spacer(GlanceModifier.width(6.dp))
                Glyph(ctx, m.now.code, m.now.isDay, glyph, theme)
            }
            if (showLabel) {
                val text = WMO.label(m.now.code, m.now.isDay)
                T(text, TextFit.sp(ctx, text, leftW, 12f, 0.75f), theme.text())
            }
            if (showHighLow) highLow(m.today)?.let { T(it, TextFit.sp(ctx, it, leftW, 12f, 0.8f), theme.text(0.85f)) }
        }
        Spacer(GlanceModifier.width(10.dp))
        StoryPanel(ctx, m, theme, panelW, topH, barMax = 22f, axis = false, amount = false, lines = 3)
    }
    if (showHours) {
        Spacer(GlanceModifier.defaultWeight())
        HourRow(ctx, m, theme, cw, wind = false)
    }
}

private const val CURVE_MIN = 40f

private fun curveMinHeight(ctx: Context) = lineDp(ctx, 12f) + CURVE_MIN + lineDp(ctx, 11f)

/** Sunrises and sunsets within the curve, in hours from now (the first interval is a part of an hour). */
private fun sunMarks(m: WeatherModel): List<WidgetArt.SunMark> {
    val times = m.curveHours.mapIndexed { i, h -> if (i == 0) m.date else m.instant(h.time) ?: return emptyList() }
    return m.days.take(2).flatMap { listOf(it.sunrise to true, it.sunset to false) }.mapNotNull { (iso, rises) ->
        val at = m.instant(iso) ?: return@mapNotNull null
        val i = times.indexOfLast { it <= at }
        if (i < 0 || i >= times.lastIndex) return@mapNotNull null
        val part = Duration.between(times[i], at).toMillis().toFloat() / max(Duration.between(times[i], times[i + 1]).toMillis(), 1L)
        WidgetArt.SunMark(i + part, rises, (if (rises) "↑ " else "↓ ") + m.clock(iso))
    }
}

/** Next sun event for the headline when it lies beyond the visible part of the curve. */
private fun nextSun(m: WeatherModel): String? = m.days.take(2).flatMap { listOf(it.sunrise to "↑", it.sunset to "↓") }
    .firstOrNull { (iso, _) -> m.instant(iso)?.let { it > m.date } == true }?.let { (iso, arrow) -> "$arrow ${m.clock(iso)}" }

private fun curveColors(theme: SkyTheme): WidgetArt.CurveColors = if (theme.light) {
    WidgetArt.CurveColors(theme.ink, theme.ink(0.2f), theme.ink(0.78f), theme.rain, 0xFFA9D2FF.toInt(), theme.ink, 0xFFFFFFFF.toInt())
} else {
    WidgetArt.CurveColors(theme.ink, theme.ink(0.34f), 0x66000000, theme.rain, theme.rain, theme.ink, theme.ink)
}

/**
 * Medium: place, temperature and condition on the left; on the right the next hours as a temperature curve with
 * night, sunrise / sunset and rain in it, times and wind below. Low widgets drop the wind, then the condition.
 */
@Composable
private fun CurveMedium(ctx: Context, m: WeatherModel, theme: SkyTheme, cw: Float, ch: Float) {
    val fs = ctx.resources.configuration.fontScale
    val leftW = (cw * 0.34f).coerceIn(104f, 150f)
    val rightW = cw - leftW - 12
    val titleSp = 16f
    val line = lineDp(ctx, 12f)
    val room = ch - lineDp(ctx, titleSp)
    val minTemp = 32f * LINE_FACTOR * fs
    val showHighLow = room - line >= minTemp
    val showLabel = room - 2 * line >= minTemp
    val tempH = room - (if (showHighLow) line else 0f) - (if (showLabel) line else 0f)
    val glyph = (tempH * 0.42f).coerceIn(20f, 32f)
    val temp = deg(m.now.temperature)
    val tempSp = TextFit.sp(ctx, temp, leftW - glyph - 8, (tempH / (LINE_FACTOR * fs)).coerceIn(20f, 48f), 0.5f, bold = true)

    Row(GlanceModifier.fillMaxSize()) {
        Column(GlanceModifier.width(leftW.dp).height(ch.dp)) {
            PlaceTitle(ctx, m.place, m.cycles, m.fetchedAt, m.zoneId, theme, leftW, titleSp, caps = false)
            Row(GlanceModifier.defaultWeight(), verticalAlignment = Alignment.CenterVertically) {
                T(temp, tempSp, theme.text())
                Spacer(GlanceModifier.width(7.dp))
                Glyph(ctx, m.now.code, m.now.isDay, glyph, theme)
            }
            if (showLabel) {
                val text = WMO.label(m.now.code, m.now.isDay)
                T(text, TextFit.sp(ctx, text, leftW, 12f, 0.65f, bold = true), theme.text())
            }
            if (showHighLow) highLow(m.today)?.let { T(it, TextFit.sp(ctx, it, leftW, 12f, 0.8f), theme.text(0.85f)) }
        }
        Spacer(GlanceModifier.width(12.dp))
        Column(GlanceModifier.width(rightW.dp).height(ch.dp)) { CurvePanel(ctx, m, theme, rightW, ch) }
    }
}

@Composable
private fun CurvePanel(ctx: Context, m: WeatherModel, theme: SkyTheme, w: Float, ch: Float) {
    val headH = lineDp(ctx, 12f)
    val rowH = lineDp(ctx, 11f)
    val showWind = ch - headH - 2 * rowH >= 50
    val chartH = ch - headH - rowH - (if (showWind) rowH else 0f) - 2
    val columns = List(WidgetArt.CURVE_LABELS) { m.curveHours[it * WidgetArt.CURVE_STEP] }
    val colW = w / columns.size
    // Marks right of the last column would be cut off: only those with room for their area count.
    val marks = sunMarks(m).filter { it.hour <= 10.4f }

    val rain = m.outlook?.takeIf { it.isWet }?.headline ?: m.rainSummary
    val sun = if (marks.isEmpty()) nextSun(m) else null
    val full = if (sun != null) "$rain · $sun" else rain
    val textW = w - 16
    val head = if (TextFit.fits(ctx, full, textW, 12f, bold = true)) full else rain
    Row(GlanceModifier.fillMaxWidth().height(headH.dp).clickable(Widgets.open(ctx, "radar")), horizontalAlignment = Alignment.End, verticalAlignment = Alignment.CenterVertically) {
        Sym(ctx, if (m.outlook?.isWet == true && m.outlook.snow) WidgetArt.Symbol.SNOWFLAKE else WidgetArt.Symbol.UMBRELLA, 12f, theme.rain)
        Spacer(GlanceModifier.width(4.dp))
        T(head, TextFit.sp(ctx, head, textW, 12f, 0.75f, bold = true), theme.text())
    }
    Column(GlanceModifier.fillMaxWidth().clickable(Widgets.open(ctx, "verlauf"))) {
        Bmp(
            WidgetArt.dayCurve(
                ctx, m.curveHours.map { it.temperature }, m.curveHours.map { it.precipMm }, columns.map { deg(it.temperature) },
                m.now.isDay, marks, w, chartH, curveColors(theme),
            ),
            w, chartH, "Temperaturverlauf der nächsten Stunden",
        )
        Spacer(GlanceModifier.height(2.dp))
        Row(GlanceModifier.fillMaxWidth()) {
            columns.forEachIndexed { i, hour ->
                val label = if (i == 0) "Jetzt" else Format.time(hour.time)
                T(label, TextFit.sp(ctx, label, colW - 2, 11f, 0.75f), theme.text(0.85f), modifier = GlanceModifier.defaultWeight(), align = TextAlign.Center)
            }
        }
        if (showWind) {
            Row(GlanceModifier.fillMaxWidth()) {
                columns.forEachIndexed { i, hour ->
                    val icon = if (i == 0) 13f else 0f
                    val value = Format.windValue(hour.wind, m.windUnit)
                    val gusts = hour.gusts?.takeIf { it >= hour.wind + 15 }?.let { "$value (${Format.windValue(it, m.windUnit)})" }
                    val text = gusts?.takeIf { TextFit.fits(ctx, it, colW - icon - 3, 11f, bold = true) } ?: value
                    Row(GlanceModifier.defaultWeight(), horizontalAlignment = Alignment.CenterHorizontally, verticalAlignment = Alignment.CenterVertically) {
                        if (i == 0) {
                            Sym(ctx, WidgetArt.Symbol.WIND, 11f, theme.ink)
                            Spacer(GlanceModifier.width(2.dp))
                        }
                        T(text, 11f, theme.text())
                    }
                }
            }
        }
    }
}

/** Medium for low widgets: temperature, symbol and high/low side by side ([topH] high), compact hours below. */
@Composable
private fun ColumnScope.CompactMedium(ctx: Context, m: WeatherModel, theme: SkyTheme, cw: Float, topH: Float, rain: Boolean) {
    val fs = ctx.resources.configuration.fontScale
    val leftW = (cw * 0.38f).coerceIn(112f, 150f)
    val tempSp = ((topH - lineDp(ctx, 12f)) / (LINE_FACTOR * fs)).coerceIn(20f, 40f)
    val glyph = 18f
    val range = m.today?.let { listOf("H:${deg(it.tMax)}", "T:${deg(it.tMin)}") }.orEmpty()
    val rangeW = range.maxOfOrNull { TextFit.widthDp(ctx, it, 10f) }?.plus(2) ?: 0f
    val showRange = range.isNotEmpty() && topH - lineDp(ctx, 12f) >= 2 * lineDp(ctx, 10f)
    val tempMax = leftW - glyph - 5 - if (showRange) rangeW + 6 else 0f
    Row(GlanceModifier.fillMaxWidth(), verticalAlignment = Alignment.Top) {
        Column(GlanceModifier.width(leftW.dp)) {
            ModelTitle(ctx, m, theme, leftW)
            Row(verticalAlignment = Alignment.CenterVertically) {
                HeroTemperature(ctx, m.now.temperature, tempSp, tempMax, theme)
                Spacer(GlanceModifier.width(5.dp))
                Glyph(ctx, m.now.code, m.now.isDay, glyph, theme)
                if (showRange) {
                    Spacer(GlanceModifier.width(6.dp))
                    Column { range.forEach { T(it, 10f, theme.text(0.85f)) } }
                }
            }
        }
        Spacer(GlanceModifier.width(10.dp))
        StoryPanel(ctx, m, theme, cw - leftW - 10, topH, barMax = 22f, axis = false, amount = false, lines = 3)
    }
    Spacer(GlanceModifier.defaultWeight())
    HourRow(ctx, m, theme, cw, wind = false, compact = true, rain = rain)
}

/** Header, story panel, hours with wind and the day list — reduced step by step until it fits. */
@Composable
private fun ColumnScope.LargeWeather(ctx: Context, m: WeatherModel, theme: SkyTheme, cw: Float, ch: Float) {
    val fs = ctx.resources.configuration.fontScale
    val compact = ch < 300
    val tempSp = if (ch >= 320) 54f else if (compact) 36f else 44f
    val headerH = if (compact) {
        max(lineDp(ctx, 12f) + tempSp * LINE_FACTOR * fs, 26 + 2 * lineDp(ctx, 12f))
    } else {
        max(lineDp(ctx, 12f) + tempSp * LINE_FACTOR * fs + lineDp(ctx, 12f), 34 + 2 * lineDp(ctx, 12f))
    }
    val dayH = dayRowHeight(ctx)
    data class Plan(val bar: Float, val axis: Boolean, val wind: Boolean, val hours: Boolean)
    val plans = listOf(
        Plan(28f, true, true, true), Plan(20f, true, false, true), Plan(18f, false, false, true), Plan(16f, false, false, false),
    )
    fun used(p: Plan) = headerH + 6 + panelHeight(ctx, m, p.bar, p.axis, 4) + if (p.hours) 6 + hourRowHeight(ctx, m, p.wind) else 0f
    // The first plan that leaves room for three days; otherwise the first that fits at all (no days).
    val plan = plans.firstOrNull { ch - used(it) - 13 >= 3 * dayH } ?: plans.firstOrNull { used(it) <= ch } ?: plans.last()
    val rest = ch - used(plan) - 13
    val days = if (rest >= 2 * dayH) min(5, (rest / dayH).toInt()).coerceAtMost(m.days.size) else 0

    LargeHeader(ctx, m, theme, cw, tempSp, compact)
    Spacer(GlanceModifier.height(6.dp))
    StoryPanel(ctx, m, theme, cw, ch - headerH - 6, barMax = plan.bar, axis = plan.axis, amount = true, lines = 4)
    if (plan.hours) {
        Spacer(GlanceModifier.height(6.dp))
        HourRow(ctx, m, theme, cw, wind = plan.wind)
    }
    if (days >= 2) {
        Spacer(GlanceModifier.height(6.dp))
        Box(GlanceModifier.fillMaxWidth().height(1.dp).background(ColorProvider(theme.inkColor.copy(alpha = 0.3f)))) {}
        Spacer(GlanceModifier.height(6.dp))
        DayList(ctx, m, theme, cw, days)
    }
}

@Composable
private fun LargeHeader(ctx: Context, m: WeatherModel, theme: SkyTheme, cw: Float, tempSp: Float, compact: Boolean) {
    val label = WMO.label(m.now.code, m.now.isDay)
    val hl = highLow(m.today)
    val rightW = min(cw * 0.48f, max(TextFit.widthDp(ctx, label, 12f), hl?.let { TextFit.widthDp(ctx, it, 12f) } ?: 0f) + 4)
    val leftW = cw - rightW - 8
    Row(GlanceModifier.fillMaxWidth(), verticalAlignment = Alignment.Top) {
        Column(GlanceModifier.width(leftW.dp)) {
            ModelTitle(ctx, m, theme, leftW)
            HeroTemperature(ctx, m.now.temperature, tempSp, leftW, theme)
            val feels = m.now.feelsLike
            val text = if (kotlin.math.abs(feels - m.now.temperature) >= 1) "Gefühlt ${deg(feels)}" else " "
            if (!compact) T(text, 12f, theme.text(0.85f))
        }
        Spacer(GlanceModifier.defaultWeight())
        Column(horizontalAlignment = Alignment.End) {
            Glyph(ctx, m.now.code, m.now.isDay, if (compact) 26f else 34f, theme)
            Spacer(GlanceModifier.height(2.dp))
            T(label, TextFit.sp(ctx, label, rightW, 12f, 0.75f), theme.text(), align = TextAlign.End)
            if (hl != null) T(hl, TextFit.sp(ctx, hl, rightW, 12f, 0.8f), theme.text(0.85f), align = TextAlign.End)
        }
    }
}
