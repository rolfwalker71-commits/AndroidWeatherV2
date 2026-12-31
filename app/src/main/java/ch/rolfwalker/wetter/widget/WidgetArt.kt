package ch.rolfwalker.wetter.widget

import android.content.Context
import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.LinearGradient
import android.graphics.Paint
import android.graphics.Path
import android.graphics.RectF
import android.graphics.Shader
import android.graphics.Typeface
import android.util.LruCache
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.AcUnit
import androidx.compose.material.icons.filled.Air
import androidx.compose.material.icons.filled.Cloud
import androidx.compose.material.icons.filled.FilterDrama
import androidx.compose.material.icons.filled.NearMe
import androidx.compose.material.icons.filled.NightlightRound
import androidx.compose.material.icons.filled.NightsStay
import androidx.compose.material.icons.filled.Refresh
import androidx.compose.material.icons.filled.Sync
import androidx.compose.material.icons.filled.Thunderstorm
import androidx.compose.material.icons.filled.Umbrella
import androidx.compose.material.icons.filled.WaterDrop
import androidx.compose.material.icons.filled.WbSunny
import androidx.compose.material.icons.filled.WbTwilight
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.PathFillType
import androidx.compose.ui.graphics.asAndroidPath
import androidx.compose.ui.graphics.drawscope.CanvasDrawScope
import androidx.compose.ui.graphics.toArgb
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.graphics.vector.PathParser
import androidx.compose.ui.graphics.vector.VectorGroup
import androidx.compose.ui.graphics.vector.VectorNode
import androidx.compose.ui.graphics.vector.VectorPath
import androidx.compose.ui.unit.Density
import androidx.compose.ui.unit.LayoutDirection
import ch.rolfwalker.wetter.core.logic.SkyScene
import ch.rolfwalker.wetter.core.logic.WeatherGlyph
import ch.rolfwalker.wetter.ui.theme.LevelColors
import ch.rolfwalker.wetter.ui.theme.drawAtmosphere
import ch.rolfwalker.wetter.ui.theme.stops
import kotlin.math.cos
import kotlin.math.max
import kotlin.math.min
import kotlin.math.sin
import kotlin.math.sqrt
import androidx.compose.ui.graphics.Canvas as ComposeCanvas
import androidx.compose.ui.graphics.Color as CColor

/*
 * Everything RemoteViews cannot draw, rendered into bitmaps: the sky backdrop (gradient + atmosphere of Sky.kt),
 * weather glyphs (Material icons composed like the iOS multicolour symbols), nowcast / wind bars, temperature
 * range bars, the sun's progress, the moon disk and the round temperature gauge. Sizes are in dp; identical
 * requests share one bitmap so RemoteViews sends it once.
 */
internal object WidgetArt {
    private val cache = object : LruCache<String, Bitmap>(12 * 1024 * 1024) {
        override fun sizeOf(key: String, value: Bitmap) = value.allocationByteCount
    }

    fun clear() = cache.evictAll()

    /** Pixels per dp for widget bitmaps (capped: RemoteViews limit the bitmap memory per widget). */
    fun scale(ctx: Context) = ctx.resources.displayMetrics.density.coerceAtMost(2.5f)

    private inline fun cached(key: String, w: Int, h: Int, draw: (Canvas) -> Unit): Bitmap {
        cache.get(key)?.let { return it }
        val bmp = Bitmap.createBitmap(w.coerceIn(2, 1600), h.coerceIn(2, 1600), Bitmap.Config.ARGB_8888)
        draw(Canvas(bmp))
        cache.put(key, bmp)
        return bmp
    }

    private fun px(ctx: Context, dp: Float) = (dp * scale(ctx)).toInt().coerceAtLeast(2)

    private fun fill(color: Int) = Paint(Paint.ANTI_ALIAS_FLAG).apply { this.color = color; style = Paint.Style.FILL }

    // region Sky

    /**
     * The sky of [scene] with its atmosphere. Rendered at a reduced resolution (gradients and soft shapes scale
     * well); rounded corners are baked in only where the launcher does not clip (before Android 12).
     */
    fun sky(ctx: Context, scene: SkyScene, dark: Boolean, wDp: Float, hDp: Float, intensity: Float, cornerDp: Float): Bitmap {
        val s = min(scale(ctx), 1.5f)
        val w = (wDp * s).toInt().coerceIn(16, 1000)
        val h = (hDp * s).toInt().coerceIn(16, 1000)
        return cached("sky|$scene|$dark|$w|$h|$intensity|$cornerDp", w, h) { c ->
            if (cornerDp > 0) {
                val r = cornerDp * s
                c.clipPath(Path().apply { addRoundRect(RectF(0f, 0f, w.toFloat(), h.toFloat()), r, r, Path.Direction.CW) })
            }
            val factor = if (dark) (if (scene == SkyScene.CLEAR) 0.9f else 0.72f) else 1f
            val colors = scene.stops.map { CColor(it.red * factor, it.green * factor, it.blue * factor, 1f) }
            val brush = if (scene == SkyScene.CLEAR) {
                Brush.linearGradient(colors, start = androidx.compose.ui.geometry.Offset(0.3f * w, 0f), end = androidx.compose.ui.geometry.Offset(0.7f * w, h.toFloat()))
            } else {
                Brush.verticalGradient(colors, startY = 0f, endY = h.toFloat())
            }
            CanvasDrawScope().draw(Density(s), LayoutDirection.Ltr, ComposeCanvas(c), Size(w.toFloat(), h.toFloat())) {
                drawRect(brush)
                drawAtmosphere(scene, intensity)
            }
        }
    }

    // endregion
    // region Icons

    enum class Symbol(val vector: () -> ImageVector) {
        LOCATION({ Icons.Filled.NearMe }),
        CYCLE({ Icons.Filled.Sync }),
        REFRESH({ Icons.Filled.Refresh }),
        UMBRELLA({ Icons.Filled.Umbrella }),
        SNOWFLAKE({ Icons.Filled.AcUnit }),
        WIND({ Icons.Filled.Air }),
        DROP({ Icons.Filled.WaterDrop }),
        TWILIGHT({ Icons.Filled.WbTwilight }),
    }

    private val paths = HashMap<ImageVector, List<Path>>()

    private fun vectorPaths(v: ImageVector): List<Path> = synchronized(paths) {
        paths.getOrPut(v) {
            val out = mutableListOf<Path>()
            fun walk(node: VectorNode) {
                when (node) {
                    is VectorGroup -> node.forEach { walk(it) }
                    is VectorPath -> out += PathParser().addPathNodes(node.pathData).toPath().asAndroidPath().apply {
                        fillType = if (node.pathFillType == PathFillType.EvenOdd) Path.FillType.EVEN_ODD else Path.FillType.WINDING
                    }
                }
            }
            walk(v.root)
            out
        }
    }

    /** Draws [v] (24-unit viewport) into the square at [x], [y] with side [side]. */
    private fun Canvas.vector(v: ImageVector, x: Float, y: Float, side: Float, color: Int) {
        save()
        translate(x, y)
        val k = side / v.viewportWidth
        scale(k, k)
        val p = fill(color)
        vectorPaths(v).forEach { drawPath(it, p) }
        restore()
    }

    /** A plain symbol in one colour. */
    fun symbol(ctx: Context, symbol: Symbol, dp: Float, color: Int): Bitmap {
        val n = px(ctx, dp)
        return cached("sym|$symbol|$n|$color", n, n) { c -> c.vector(symbol.vector(), 0f, 0f, n.toFloat(), color) }
    }

    /**
     * Weather glyph like the iOS SF Symbols: monochrome [ink] on the sunshine sky, multicolour (yellow sun,
     * blue drops) elsewhere.
     */
    fun glyph(ctx: Context, glyph: WeatherGlyph, dp: Float, ink: Int, multicolor: Boolean, rain: Int): Bitmap {
        val n = px(ctx, dp)
        return cached("wx|$glyph|$n|$ink|$multicolor|$rain", n, n) { c ->
            val side = n.toFloat()
            val sun = if (multicolor) 0xFFFFC93A.toInt() else ink
            val drop = if (multicolor) rain else ink
            val cloud = Icons.Filled.Cloud
            fun upperCloud() = c.vector(cloud, side * 0.08f, -side * 0.06f, side * 0.84f, ink)
            fun streaks(count: Int, width: Float) {
                val p = Paint(Paint.ANTI_ALIAS_FLAG).apply { color = drop; strokeWidth = side * width; strokeCap = Paint.Cap.ROUND }
                for (i in 0 until count) {
                    val x = side * (0.3f + 0.4f * i / max(count - 1, 1).toFloat())
                    c.drawLine(x, side * 0.7f, x - side * 0.07f, side * 0.9f, p)
                }
            }
            fun dots(count: Int, r: Float, color: Int) {
                val p = fill(color)
                for (i in 0 until count) {
                    val x = side * (0.3f + 0.4f * i / max(count - 1, 1).toFloat())
                    val y = side * if (i % 2 == 0) 0.76f else 0.88f
                    c.drawCircle(x, y, side * r, p)
                }
            }
            when (glyph) {
                WeatherGlyph.SUNNY -> c.vector(Icons.Filled.WbSunny, 0f, 0f, side, sun)
                WeatherGlyph.NIGHTLIGHT -> c.vector(Icons.Filled.NightlightRound, 0f, 0f, side, ink)
                WeatherGlyph.PARTLY_CLOUDY_DAY -> {
                    c.vector(Icons.Filled.WbSunny, side * 0.34f, -side * 0.02f, side * 0.66f, sun)
                    c.vector(cloud, 0f, side * 0.22f, side * 0.82f, ink)
                }
                WeatherGlyph.PARTLY_CLOUDY_NIGHT -> c.vector(Icons.Filled.NightsStay, 0f, 0f, side, ink)
                WeatherGlyph.CLOUD -> c.vector(cloud, 0f, 0f, side, ink)
                WeatherGlyph.FOGGY -> {
                    upperCloud()
                    val p = Paint(Paint.ANTI_ALIAS_FLAG).apply { color = ink; strokeWidth = side * 0.075f; strokeCap = Paint.Cap.ROUND }
                    c.drawLine(side * 0.14f, side * 0.74f, side * 0.86f, side * 0.74f, p)
                    c.drawLine(side * 0.24f, side * 0.9f, side * 0.76f, side * 0.9f, p)
                }
                WeatherGlyph.RAINY_LIGHT -> { upperCloud(); streaks(2, 0.07f) }
                WeatherGlyph.RAINY -> { upperCloud(); streaks(3, 0.075f) }
                WeatherGlyph.RAINY_HEAVY -> { upperCloud(); streaks(4, 0.085f) }
                WeatherGlyph.WEATHER_SNOWY -> { upperCloud(); dots(3, 0.055f, if (multicolor) 0xFFFFFFFF.toInt() else ink) }
                WeatherGlyph.SNOWFLAKE -> c.vector(Icons.Filled.AcUnit, 0f, 0f, side, ink)
                WeatherGlyph.THUNDERSTORM -> c.vector(Icons.Filled.Thunderstorm, 0f, 0f, side, ink)
                WeatherGlyph.WEATHER_HAIL -> { upperCloud(); dots(4, 0.065f, drop) }
            }
        }
    }

    /** Small filled circle (pollen level dot). */
    fun dot(ctx: Context, color: Int, dp: Float): Bitmap {
        val n = px(ctx, dp)
        return cached("dot|$color|$n", n, n) { c -> c.drawCircle(n / 2f, n / 2f, n / 2f, fill(color)) }
    }

    // endregion
    // region Charts

    /** 15-minute precipitation bars of the next two hours (`SkyNowcastBars`). */
    fun nowcastBars(ctx: Context, values: List<Double>, wDp: Float, hDp: Float, wet: Int, dry: Int): Bitmap {
        val w = px(ctx, wDp)
        val h = px(ctx, hDp)
        return cached("nc|${values.joinToString(",")}|$w|$h|$wet|$dry", w, h) { c ->
            if (values.isEmpty()) return@cached
            val peak = max(values.maxOrNull() ?: 0.0, 0.5)
            val gap = min(w * 0.03f, 5 * scale(ctx))
            val bw = (w - gap * (values.size - 1)) / values.size
            values.forEachIndexed { i, v ->
                val isWet = v >= 0.1
                val bh = if (isWet) max(h * 0.28f, h * min(v / peak, 1.0).toFloat()) else max(h * 0.1f, 2 * scale(ctx))
                val x = i * (bw + gap)
                val r = min(bw / 2, 3 * scale(ctx))
                c.drawRoundRect(RectF(x, h - bh, x + bw, h.toFloat()), r, r, fill(if (isWet) wet else dry))
            }
        }
    }

    /** Wind of the coming hours, the first bar (now) highlighted (`WindBars`). */
    fun windBars(ctx: Context, values: List<Double>, wDp: Float, hDp: Float, tint: Int, track: Int): Bitmap {
        val w = px(ctx, wDp)
        val h = px(ctx, hDp)
        return cached("wb|${values.joinToString(",")}|$w|$h|$tint|$track", w, h) { c ->
            if (values.isEmpty()) return@cached
            val peak = max(values.maxOrNull() ?: 0.0, 10.0)
            val gap = 4 * scale(ctx)
            val bw = (w - gap * (values.size - 1)) / values.size
            values.forEachIndexed { i, v ->
                val bh = max(h * (v / peak).toFloat(), 3 * scale(ctx))
                val x = i * (bw + gap)
                val r = min(bw / 2, 3 * scale(ctx))
                c.drawRoundRect(RectF(x, h - bh, x + bw, h.toFloat()), r, r, fill(if (i == 0) tint else track))
            }
        }
    }

    /**
     * A day's temperature span on the range [lo]..[hi], coloured by the temperature scale (`TemperatureBar`);
     * [current] adds the white "now" dot. [outline] strokes the bar on the light sunshine sky.
     */
    fun temperatureBar(
        ctx: Context, tMin: Double, tMax: Double, lo: Double, hi: Double, current: Double?,
        wDp: Float, barDp: Float, track: Int, outline: Int?,
    ): Bitmap {
        val s = scale(ctx)
        val w = px(ctx, wDp)
        val h = px(ctx, barDp + 3)
        val key = "tb|${tMin.toFloat()}|${tMax.toFloat()}|${lo.toFloat()}|${hi.toFloat()}|${current?.toFloat()}|$w|$h|$track|$outline"
        return cached(key, w, h) { c ->
            val bar = barDp * s
            val top = (h - bar) / 2
            val span = max(hi - lo, 1.0)
            c.drawRoundRect(RectF(0f, top, w.toFloat(), top + bar), bar / 2, bar / 2, fill(track))
            val start = ((tMin - lo) / span).toFloat()
            val end = ((tMax - lo) / span).toFloat()
            val bw = max(w * (end - start), bar * 1.4f)
            val x = min(w * start, w - bw).coerceAtLeast(0f)
            val low = tMin
            val high = max(tMax, tMin + 1)
            val colors = IntArray(5) { LevelColors.temperature(low + (high - low) * it / 4.0).toArgb() }
            val p = Paint(Paint.ANTI_ALIAS_FLAG).apply { shader = LinearGradient(x, 0f, x + bw, 0f, colors, null, Shader.TileMode.CLAMP) }
            val rect = RectF(x, top, x + bw, top + bar)
            c.drawRoundRect(rect, bar / 2, bar / 2, p)
            if (outline != null) {
                c.drawRoundRect(rect, bar / 2, bar / 2, Paint(Paint.ANTI_ALIAS_FLAG).apply { color = outline; style = Paint.Style.STROKE; strokeWidth = 0.75f * s })
            }
            if (current != null) {
                val d = h.toFloat()
                val cx = (w * ((current.coerceIn(lo, hi) - lo) / span).toFloat()).coerceIn(d / 2, w - d / 2)
                c.drawCircle(cx, h / 2f, d / 2 - 0.5f, fill(0xFFFFFFFF.toInt()))
                c.drawCircle(cx, h / 2f, d / 2 - 0.5f, Paint(Paint.ANTI_ALIAS_FLAG).apply { color = 0x4D000000; style = Paint.Style.STROKE; strokeWidth = 0.75f * s })
            }
        }
    }

    /** The sun's way from sunrise to sunset with a dot for now (`SunProgress`). */
    fun sunProgress(ctx: Context, fraction: Float, wDp: Float, hDp: Float, tint: Int, track: Int): Bitmap {
        val w = px(ctx, wDp)
        val h = px(ctx, hDp + 2)
        val f = (fraction * 100).toInt() / 100f
        return cached("sun|$f|$w|$h|$tint|$track", w, h) { c ->
            val bar = hDp * scale(ctx)
            val top = (h - bar) / 2
            c.drawRoundRect(RectF(0f, top, w.toFloat(), top + bar), bar / 2, bar / 2, fill(track))
            c.drawRoundRect(RectF(0f, top, max(w * f, 4 * scale(ctx)), top + bar), bar / 2, bar / 2, fill(tint))
            val d = h.toFloat()
            val cx = (w * f).coerceIn(d / 2, w - d / 2)
            c.drawCircle(cx, h / 2f, d / 2, fill(0xFFFFFFFF.toInt()))
        }
    }

    /** Sunrise or sunset on the curve: position in hours from now and its label («↓ 16:46»). */
    data class SunMark(val hour: Float, val rises: Boolean, val label: String)

    /** Colours of [dayCurve]: areas and rain by day and night, text on the widget and on both areas. */
    data class CurveColors(
        val line: Int, val dayArea: Int, val nightArea: Int, val dayRain: Int, val nightRain: Int, val dayText: Int, val nightText: Int,
    )

    /** Hours between two labelled points of the curve, and the number of labels. */
    const val CURVE_STEP = 3
    const val CURVE_LABELS = 4

    /**
     * Temperature of the coming hours as a filled curve, dark while the sun is down, with rain bars at the bottom.
     * The labelled hours (0, 3, 6, 9) sit in the middle of four equal columns, so text rows below line up.
     */
    fun dayCurve(
        ctx: Context, temps: List<Double>, rain: List<Double>, labels: List<String>, startsByDay: Boolean, marks: List<SunMark>,
        wDp: Float, hDp: Float, colors: CurveColors,
    ): Bitmap {
        val w = px(ctx, wDp)
        val h = px(ctx, hDp)
        val fs = ctx.resources.configuration.fontScale
        return cached("curve|$temps|$rain|$labels|$startsByDay|$marks|$w|$h|$fs|$colors", w, h) { c ->
            if (temps.size < 2) return@cached
            val s = scale(ctx)
            val col = w / CURVE_LABELS.toFloat()
            val step = col / CURVE_STEP
            fun x(hour: Float) = col / 2 + hour * step
            val text = Paint(Paint.ANTI_ALIAS_FLAG).apply {
                typeface = Typeface.create("sans-serif-medium", Typeface.NORMAL)
                textSize = 12f * fs * s
                textAlign = Paint.Align.CENTER
            }
            val small = Paint(text).apply { textSize = 11f * fs * s; textAlign = Paint.Align.LEFT }
            val smallH = small.textSize * 0.75f

            // The curve lives between the temperature labels and a floor kept free for sun label and rain.
            val top = text.textSize + 5 * s
            val floor = min(h * 0.45f, smallH + 20 * s)
            val bottom = max(top + 4 * s, h - floor)
            val lo = temps.min()
            val hi = temps.max()
            // Small changes stay small: the full height stands for at least 5 degrees.
            val span = max(hi - lo, 5.0)
            val mid = (hi + lo) / 2
            fun y(t: Double) = (top + bottom) / 2 - ((t - mid) / span).toFloat() * (bottom - top)
            val pts = buildList {
                add(floatArrayOf(-step, y(temps.first())))
                temps.forEachIndexed { i, t -> add(floatArrayOf(x(i.toFloat()), y(t))) }
                add(floatArrayOf(max(w + step, x(temps.size.toFloat())), y(temps.last())))
            }
            val line = Path().apply {
                moveTo(pts[0][0], pts[0][1])
                for (i in 0 until pts.size - 1) {
                    val p0 = pts[max(i - 1, 0)]
                    val p1 = pts[i]
                    val p2 = pts[i + 1]
                    val p3 = pts[min(i + 2, pts.size - 1)]
                    cubicTo(
                        p1[0] + (p2[0] - p0[0]) / 6, p1[1] + (p2[1] - p0[1]) / 6,
                        p2[0] - (p3[0] - p1[0]) / 6, p2[1] - (p3[1] - p1[1]) / 6, p2[0], p2[1],
                    )
                }
            }
            val area = Path(line).apply {
                lineTo(pts.last()[0], h.toFloat())
                lineTo(pts.first()[0], h.toFloat())
                close()
            }
            c.save()
            c.clipPath(Path().apply { addRoundRect(RectF(0f, 0f, w.toFloat(), h.toFloat()), 10 * s, 10 * s, Path.Direction.CW) })

            // Day and night areas, split at the sun marks.
            val sorted = marks.sortedBy { it.hour }
            val nights = mutableListOf<ClosedFloatingPointRange<Float>>()
            var from = 0f
            var day = startsByDay
            for (edge in sorted.map { x(it.hour) } + w.toFloat()) {
                c.save()
                c.clipRect(from, 0f, edge, h.toFloat())
                c.drawPath(area, fill(if (day) colors.dayArea else colors.nightArea))
                c.restore()
                if (!day) nights += from..edge
                from = edge
                day = !day
            }
            fun isNight(px: Float) = nights.any { px in it }

            // Rain: 2 mm an hour (or the peak) fills the bar height; the sun label keeps its line above the bars.
            val barMax = (h - bottom - smallH - 8 * s).coerceIn(6 * s, 26 * s)
            val peak = max(rain.maxOrNull() ?: 0.0, 2.0)
            val bw = step * 0.62f
            fun barH(v: Double) = if (v < 0.1) 0f else max(4 * s, barMax * (v / peak).toFloat())
            rain.forEachIndexed { i, v ->
                val bh = barH(v)
                val cx = x(i.toFloat())
                if (bh > 0) c.drawRoundRect(RectF(cx - bw / 2, h - bh, cx + bw / 2, h + 4 * s), 2 * s, 2 * s, fill(if (isNight(cx)) colors.nightRain else colors.dayRain))
            }
            c.drawPath(line, Paint(Paint.ANTI_ALIAS_FLAG).apply { color = colors.line; style = Paint.Style.STROKE; strokeWidth = 2.25f * s })
            c.restore()

            for (m in sorted) {
                val tw = small.measureText(m.label)
                val mx = x(m.hour)
                val right = mx + 5 * s + tw <= w - 3 * s
                val left = if (right) mx + 5 * s else mx - 5 * s - tw
                if (left < 2 * s) continue
                val under = rain.indices.filter { x(it.toFloat()) + bw / 2 > left && x(it.toFloat()) - bw / 2 < left + tw }.maxOfOrNull { barH(rain[it]) } ?: 0f
                // On the right of a sunset it is night, on the left of it day; the other way round at sunrise.
                small.color = if (right != m.rises) colors.nightText else colors.dayText
                c.drawText(m.label, left, h - max(under + 3 * s, 6 * s), small)
            }

            c.drawCircle(x(0f), pts[1][1], 4 * s, fill(colors.line))
            text.color = colors.line
            labels.forEachIndexed { k, label ->
                val i = k * CURVE_STEP
                if (i >= temps.size) return@forEachIndexed
                val around = listOf(i - 1, i, i + 1).filter { it in temps.indices }.minOf { if (it == i) y(temps[it]) else (y(temps[it]) + y(temps[i])) / 2 }
                c.drawText(label, x(i.toFloat()), max(around - (if (i == 0) 7 else 5) * s, text.textSize * 0.8f), text)
            }
        }
    }

    /** Lock screen gauge: an open ring from today's low to high with a dot at the current temperature. */
    fun gauge(ctx: Context, fraction: Float?, dp: Float, color: Int): Bitmap {
        val n = px(ctx, dp)
        val f = fraction?.let { (it * 100).toInt() / 100f }
        return cached("gauge|$f|$n|$color", n, n) { c ->
            val s = scale(ctx)
            val stroke = 3.5f * s
            val r = n / 2f - stroke
            val oval = RectF(n / 2f - r, n / 2f - r, n / 2f + r, n / 2f + r)
            val start = 135f
            val sweep = 270f
            val track = Paint(Paint.ANTI_ALIAS_FLAG).apply {
                style = Paint.Style.STROKE; strokeWidth = stroke; strokeCap = Paint.Cap.ROUND
                this.color = (color and 0x00FFFFFF) or 0x55000000
            }
            c.drawArc(oval, start, sweep, false, track)
            if (f != null) {
                val angle = Math.toRadians((start + sweep * f).toDouble())
                val cx = n / 2f + r * cos(angle).toFloat()
                val cy = n / 2f + r * sin(angle).toFloat()
                c.drawCircle(cx, cy, stroke * 0.95f, fill(color))
            }
        }
    }

    // endregion
    // region Moon

    private val maria = listOf(
        floatArrayOf(0.36f, 0.34f, 0.17f), floatArrayOf(0.58f, 0.28f, 0.11f), floatArrayOf(0.63f, 0.45f, 0.13f),
        floatArrayOf(0.25f, 0.52f, 0.19f), floatArrayOf(0.42f, 0.68f, 0.10f), floatArrayOf(0.82f, 0.36f, 0.06f),
        floatArrayOf(0.66f, 0.62f, 0.05f),
    )

    /** Lit part of the disk: the bright limb closed by the elliptical terminator (`MoonLitShape`). */
    private fun litPath(cycle: Double, cx: Float, cy: Float, r: Float): Path {
        val p = ((cycle % 1) + 1) % 1
        val waxing = p < 0.5
        val k = cos(2 * Math.PI * p).toFloat()
        val steps = 48
        val path = Path()
        for (i in 0..steps) {
            val dy = -r + 2 * r * i / steps
            val w = sqrt(max(r * r - dy * dy, 0f))
            val x = if (waxing) cx + w else cx - w
            if (i == 0) path.moveTo(x, cy + dy) else path.lineTo(x, cy + dy)
        }
        for (i in steps downTo 0) {
            val dy = -r + 2 * r * i / steps
            val w = sqrt(max(r * r - dy * dy, 0f))
            path.lineTo(if (waxing) cx + w * k else cx - w * k, cy + dy)
        }
        path.close()
        return path
    }

    /**
     * The moon at [cycle] (`MoonDisk`): earthshine, lit part with its seas, a soft halo. [monochrome] draws the
     * lock-screen variant in [mono] only. [southern] turns it upside down.
     */
    fun moon(ctx: Context, cycle: Double, dp: Float, southern: Boolean, monochrome: Boolean = false, mono: Int = 0xFFFFFFFF.toInt(), baseColor: Int? = null): Bitmap {
        val n = px(ctx, dp)
        val cyc = (cycle * 200).toInt() / 200.0
        return cached("moon|$cyc|$n|$southern|$monochrome|$mono|$baseColor", n, n) { c ->
            val s = scale(ctx)
            val pad = if (monochrome) 0.5f * s else 2.5f * s
            val r = n / 2f - pad
            val cx = n / 2f
            if (southern) c.rotate(180f, cx, cx)
            val lit = litPath(cyc, cx, cx, r)
            if (monochrome) {
                c.drawCircle(cx, cx, r, fill((mono and 0x00FFFFFF) or 0x40000000))
                c.drawPath(lit, fill(mono))
                return@cached
            }
            c.drawCircle(cx, cx, r, fill(baseColor ?: 0x803A4A7C.toInt()))
            // Halo of moonlight around the lit part.
            c.drawPath(lit, Paint(Paint.ANTI_ALIAS_FLAG).apply {
                color = 0x80F3E9C6.toInt()
                setShadowLayer(3f * s, 0f, 0f, 0x80F3E9C6.toInt())
            })
            c.drawPath(lit, Paint(Paint.ANTI_ALIAS_FLAG).apply {
                shader = LinearGradient(0f, cx - r, 0f, cx + r, 0xFFF3E9C6.toInt(), 0xFFE2D4A4.toInt(), Shader.TileMode.CLAMP)
            })
            c.save()
            c.clipPath(lit)
            val sea = fill(0x80B5A57A.toInt()).apply {
                maskFilter = android.graphics.BlurMaskFilter(max(n * 0.03f, 0.6f), android.graphics.BlurMaskFilter.Blur.NORMAL)
            }
            val d = 2 * r
            val ox = cx - r
            for (m in maria) {
                val mr = m[2] * d
                c.drawOval(RectF(ox + m[0] * d - mr, ox + m[1] * d - mr * 0.9f, ox + m[0] * d + mr, ox + m[1] * d + mr * 0.9f), sea)
            }
            c.restore()
            c.drawCircle(cx, cx, r, Paint(Paint.ANTI_ALIAS_FLAG).apply { color = 0x38FFFFFF; style = Paint.Style.STROKE; strokeWidth = 0.75f * s })
        }
    }

    // endregion
}

/** Text measuring for the "minimumScaleFactor" of iOS: Glance cannot shrink text to fit. */
internal object TextFit {
    private val faces = HashMap<String, Typeface>()

    private fun face(family: String?, bold: Boolean): Typeface = synchronized(faces) {
        faces.getOrPut("$family|$bold") { Typeface.create(family ?: "sans-serif", if (bold) Typeface.BOLD else Typeface.NORMAL) }
    }

    /** Width of [text] in dp at [sp] (font scale applied). */
    fun widthDp(ctx: Context, text: String, sp: Float, bold: Boolean = false, family: String? = null): Float {
        val p = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            typeface = face(family, bold)
            textSize = sp * ctx.resources.configuration.fontScale
        }
        return p.measureText(text)
    }

    /** The largest size ≤ [sp] (but ≥ [sp] × [minScale]) at which [text] fits into [maxDp]. */
    fun sp(ctx: Context, text: String, maxDp: Float, sp: Float, minScale: Float = 0.7f, bold: Boolean = false, family: String? = null): Float {
        val w = widthDp(ctx, text, sp, bold, family)
        if (w <= maxDp || w <= 0f) return sp
        return max(sp * minScale, sp * maxDp / w * 0.98f)
    }

    fun fits(ctx: Context, text: String, maxDp: Float, sp: Float, bold: Boolean = false, family: String? = null) =
        widthDp(ctx, text, sp, bold, family) <= maxDp
}
