package ch.rolfwalker.wetter.widget

import android.content.Context
import androidx.compose.runtime.Composable
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.toArgb
import androidx.compose.ui.unit.dp
import androidx.glance.GlanceModifier
import androidx.glance.ImageProvider
import androidx.glance.background
import androidx.glance.layout.Alignment
import androidx.glance.layout.Box
import androidx.glance.layout.Column
import androidx.glance.layout.Row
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
import ch.rolfwalker.wetter.core.logic.WMO
import kotlin.math.max
import kotlin.math.min
import kotlin.math.roundToInt

/*
 * Lock screen widgets (port of RectangularWeatherView / CircularWeatherView, iOS accessory families). They sit on
 * the wallpaper: white type on a translucent dark plate, like the iOS accessories.
 */

/** Ink of the lock widgets: the system palette's light accent (Material You) or white; the plate stays dark. */
private class LockInk(val color: Color, val tonal: Boolean) {
    val argb: Int get() = color.toArgb()
    val main = ColorProvider(color)
    val secondary = ColorProvider(color.copy(alpha = 0.8f))
    val track: Int get() = color.copy(alpha = 0.3f).toArgb()
}

private fun lockInk(ctx: Context): LockInk =
    if (tonalColors(ctx) != null) LockInk(Color(ctx.getColor(android.R.color.system_accent1_100)), true) else LockInk(Color.White, false)

@Composable
private fun LockGlyph(ctx: Context, code: Int, isDay: Boolean, dp: Float, ink: LockInk) =
    Bmp(WidgetArt.glyph(ctx, WMO.glyph(code, isDay), dp, ink.argb, false, ink.argb), dp, dp, WMO.label(code, isDay))

/** Symbol, «19° Zürich»; then the rain headline with bars, or the rain line with today's range. */
@Composable
internal fun LockRectRoot(ctx: Context, appWidgetId: Int, w: Float, h: Float, tick: Int) {
    val data = WeatherDataCache.load(ctx, appWidgetId, tick)
    val m = data.model
    val ink = lockInk(ctx)
    val cw = w - 20
    val ch = h - 12
    Frame(ctx, "jetzt", drawable = if (ink.tonal) R.drawable.widget_lock_rect_tonal else R.drawable.widget_lock_rect) {
        Column(GlanceModifier.fillMaxSize().padding(horizontal = 10.dp, vertical = 6.dp), verticalAlignment = Alignment.CenterVertically) {
            if (m == null) {
                T(data.place.name, 15f, ink.main, bold = true)
                T("Keine Daten — App öffnen", 12f, ink.secondary)
                return@Column
            }
            val head = "${Format.temp(m.now.temperature)} ${m.place.name}"
            Row(verticalAlignment = Alignment.CenterVertically) {
                LockGlyph(ctx, m.now.code, m.now.isDay, 16f, ink)
                Spacer(GlanceModifier.width(4.dp))
                T(head, TextFit.sp(ctx, head, cw - 20, 15f, 0.75f, bold = true), ink.main, bold = true)
            }
            val rest = ch - lineDp(ctx, 15f)
            val o = m.outlook
            if (o != null && o.isWet) {
                if (rest >= lineDp(ctx, 12f)) T(o.headline, TextFit.sp(ctx, o.headline, cw, 12f, 0.8f), ink.secondary)
                val bar = min(14f, rest - lineDp(ctx, 12f) - 2)
                if (bar >= 6) {
                    Spacer(GlanceModifier.height(2.dp))
                    Bmp(WidgetArt.nowcastBars(ctx, o.values, cw, bar, ink.argb, ink.track), cw, bar, o.headline)
                }
            } else {
                if (rest >= lineDp(ctx, 12f)) T(m.rainSummary, TextFit.sp(ctx, m.rainSummary, cw, 12f, 0.8f), ink.secondary)
                val today = m.today
                if (today != null && today.tMax > today.tMin && rest - lineDp(ctx, 12f) >= lineDp(ctx, 11f)) {
                    val lo = Format.temp(today.tMin)
                    val hi = Format.temp(today.tMax)
                    val numW = max(TextFit.widthDp(ctx, lo, 11f), TextFit.widthDp(ctx, hi, 11f)) + 2
                    val barW = (cw - 2 * numW - 8).coerceAtLeast(12f)
                    Row(GlanceModifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
                        T(lo, 11f, ink.secondary, modifier = GlanceModifier.width(numW.dp))
                        Spacer(GlanceModifier.width(4.dp))
                        Bmp(
                            WidgetArt.temperatureBar(ctx, today.tMin, today.tMax, today.tMin, today.tMax, m.now.temperature, barW, 4f, ink.track, null),
                            barW, 7f,
                        )
                        Spacer(GlanceModifier.width(4.dp))
                        T(hi, 11f, ink.secondary, modifier = GlanceModifier.width(numW.dp), align = TextAlign.End)
                    }
                }
            }
        }
    }
}

/** Temperature gauge from today's low to high, symbol and current temperature inside (`CircularWeatherView`). */
@Composable
internal fun LockCircleRoot(ctx: Context, appWidgetId: Int, w: Float, h: Float, tick: Int) {
    val data = WeatherDataCache.load(ctx, appWidgetId, tick)
    val m = data.model
    val ink = lockInk(ctx)
    val side = min(w, h).coerceAtLeast(40f)
    Frame(ctx, "jetzt", drawable = null) {
        Box(GlanceModifier.fillMaxSize(), contentAlignment = Alignment.Center) {
            Box(GlanceModifier.width(side.dp).height(side.dp).background(ImageProvider(if (ink.tonal) R.drawable.widget_lock_circle_tonal else R.drawable.widget_lock_circle)), contentAlignment = Alignment.Center) {
                if (m == null) {
                    T("–", side * 0.3f, ink.main, bold = true)
                    return@Box
                }
                val today = m.today
                val fraction = if (today != null && today.tMax > today.tMin) {
                    ((m.now.temperature - today.tMin) / (today.tMax - today.tMin)).toFloat().coerceIn(0f, 1f)
                } else {
                    null
                }
                Bmp(WidgetArt.gauge(ctx, fraction, side, ink.argb), side, side)
                Column(GlanceModifier.fillMaxSize(), horizontalAlignment = Alignment.CenterHorizontally, verticalAlignment = Alignment.CenterVertically) {
                    LockGlyph(ctx, m.now.code, m.now.isDay, (side * 0.24f).coerceIn(12f, 22f), ink)
                    val temp = Format.temp(m.now.temperature)
                    T(temp, TextFit.sp(ctx, temp, side * 0.62f, (side * 0.26f).coerceIn(12f, 22f), 0.7f, bold = true), ink.main, bold = true, align = TextAlign.Center)
                }
                if (today != null && fraction != null && side >= 56) {
                    Row(GlanceModifier.fillMaxSize().padding(start = (side * 0.14f).dp, end = (side * 0.14f).dp, bottom = (side * 0.04f).dp), verticalAlignment = Alignment.Bottom) {
                        T("${today.tMin.roundToInt()}", 9f, ink.secondary)
                        Spacer(GlanceModifier.defaultWeight())
                        T("${today.tMax.roundToInt()}", 9f, ink.secondary)
                    }
                }
            }
        }
    }
}
