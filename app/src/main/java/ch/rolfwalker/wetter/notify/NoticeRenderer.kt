package ch.rolfwalker.wetter.notify

import android.graphics.Bitmap
import android.graphics.Paint
import android.graphics.Path
import android.graphics.RectF
import android.graphics.Typeface
import android.text.TextPaint
import android.text.TextUtils
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.asAndroidBitmap
import androidx.compose.ui.graphics.drawscope.CanvasDrawScope
import androidx.compose.ui.graphics.nativeCanvas
import androidx.compose.ui.graphics.toArgb
import androidx.compose.ui.unit.Density
import androidx.compose.ui.unit.LayoutDirection
import ch.rolfwalker.wetter.core.logic.SkyScene
import ch.rolfwalker.wetter.ui.theme.LevelColors
import ch.rolfwalker.wetter.ui.theme.accent
import ch.rolfwalker.wetter.ui.theme.brush
import ch.rolfwalker.wetter.ui.theme.drawAtmosphere
import ch.rolfwalker.wetter.ui.theme.ink
import ch.rolfwalker.wetter.ui.theme.rainTint
import android.graphics.Canvas as ACanvas

/**
 * The notification pictures of iOS `RichNoticeCard`: the sky of the notice kind with its atmosphere (from
 * `ui.theme.Sky`) and the key numbers, nowcast bars, warning level or temperature curve on top. Drawn into a bitmap
 * with `CanvasDrawScope` + `android.graphics.Canvas`, so it runs on any thread (worker, receiver).
 */
object NoticeRenderer {
    /** Width : height of the expanded picture (BigPictureStyle crops to about 2:1). */
    private const val WIDTH = 1080
    private const val HEIGHT = 540
    /** iOS points across the picture. */
    private const val POINTS = 400f

    fun scene(card: NoticeCard): SkyScene = when (card.kind) {
        NoticeKind.RAIN -> when (card.noun) {
            "Schnee" -> SkyScene.SNOW
            "Gewitter" -> SkyScene.STORM
            else -> SkyScene.RAIN
        }
        NoticeKind.WARNING -> SkyScene.STORM
        NoticeKind.POLLEN -> SkyScene.PARTLY
        NoticeKind.BRIEF, NoticeKind.TEST, NoticeKind.OTHER ->
            card.code?.let { SkyScene.of(it, card.isDay) } ?: if (card.isDay) SkyScene.PARTLY else SkyScene.NIGHT
    }

    fun kindTitle(card: NoticeCard): String = when (card.kind) {
        NoticeKind.RAIN -> card.noun ?: "Regen"
        NoticeKind.WARNING -> "Warnung"
        NoticeKind.POLLEN -> "Pollenflug"
        NoticeKind.BRIEF -> "Heute"
        NoticeKind.TEST -> "Mitteilungen aktiv"
        NoticeKind.OTHER -> "Wetter"
    }

    private fun emoji(card: NoticeCard): String = when (card.kind) {
        NoticeKind.RAIN -> when (card.noun) {
            "Schnee" -> "🌨️"
            "Gewitter" -> "⛈️"
            else -> "🌧️"
        }
        NoticeKind.WARNING -> "⚠️"
        NoticeKind.POLLEN -> "🌿"
        else -> NotifyEngine.weatherEmoji(card.code ?: 2, card.isDay)
    }

    private fun backdrop(scene: SkyScene, dark: Boolean, w: Int, h: Int, intensity: Float): Bitmap {
        val image = ImageBitmap(w, h)
        val canvas = androidx.compose.ui.graphics.Canvas(image)
        CanvasDrawScope().draw(Density(w / POINTS), LayoutDirection.Ltr, canvas, Size(w.toFloat(), h.toFloat())) {
            drawRect(scene.brush(dark))
            drawAtmosphere(scene, intensity)
        }
        return image.asAndroidBitmap()
    }

    // region Drawing helpers

    private class Pen(val canvas: ACanvas, val u: Float, val ink: Int) {
        fun paint(size: Float, bold: Int = 600, color: Int = ink, alpha: Float = 1f): TextPaint =
            TextPaint(Paint.ANTI_ALIAS_FLAG).apply {
                textSize = size * u
                typeface = Typeface.create(Typeface.SANS_SERIF, bold, false)
                this.color = color
                this.alpha = (alpha * 255).toInt().coerceIn(0, 255)
            }

        /** Draws [s] with its baseline at [y]; returns the width. Right-aligned when [right]. */
        fun text(
            s: String, x: Float, y: Float, size: Float, bold: Int = 600, color: Int = ink, alpha: Float = 1f,
            maxWidth: Float? = null, right: Boolean = false, tracking: Float = 0f,
        ): Float {
            val p = paint(size, bold, color, alpha)
            if (tracking != 0f) p.letterSpacing = tracking
            val shown = if (maxWidth != null) TextUtils.ellipsize(s, p, maxWidth * u, TextUtils.TruncateAt.END).toString() else s
            val width = p.measureText(shown)
            canvas.drawText(shown, if (right) x * u - width else x * u, y * u, p)
            return width / u
        }

        fun width(s: String, size: Float, bold: Int = 600): Float = paint(size, bold).measureText(s) / u

        fun roundRect(x: Float, y: Float, w: Float, h: Float, r: Float, color: Int) {
            canvas.drawRoundRect(RectF(x * u, y * u, (x + w) * u, (y + h) * u), r * u, r * u, Paint(Paint.ANTI_ALIAS_FLAG).apply { this.color = color })
        }

        /** Translucent capsule with text (iOS `chip`); returns its width. */
        fun chip(s: String, x: Float, y: Float, light: Boolean): Float {
            val w = width(s, 12f) + 18f
            roundRect(x, y, w, 24f, 12f, Color.White.copy(alpha = if (light) 0.3f else 0.16f).toArgb())
            text(s, x + 9f, y + 16.5f, 12f)
            return w
        }

        fun axis(first: String?, last: String?, x: Float, w: Float, y: Float) {
            first?.let { text(it, x, y, 11f, alpha = 0.7f) }
            last?.let { text(it, x + w, y, 11f, alpha = 0.7f, right = true) }
        }
    }

    private fun Color.withAlpha(a: Float) = copy(alpha = a).toArgb()

    /** iOS `SkyNowcastBars`: one bar per 15 minutes, wet bars in the rain tint, dry stubs faint. */
    private fun Pen.nowcastBars(values: List<Double>, x: Float, y: Float, w: Float, h: Float, wet: Int, dry: Int) {
        if (values.isEmpty()) return
        val gap = 4f
        val bar = (w - gap * (values.size - 1)) / values.size
        val top = maxOf(1.0, values.maxOrNull() ?: 1.0)
        values.forEachIndexed { i, v ->
            val isWet = v >= 0.1
            val ratio = if (isWet) (v / top).coerceIn(0.18, 1.0) else 0.06
            val bh = (h * ratio).toFloat()
            roundRect(x + i * (bar + gap), y + h - bh, bar, bh, minOf(4f, bar / 2), if (isWet) wet else dry)
        }
    }

    /** iOS `SkyTempCurve`: smooth-ish polyline with a soft fill under it. */
    private fun Pen.tempCurve(values: List<Double>, x: Float, y: Float, w: Float, h: Float, stroke: Int) {
        if (values.size < 2) return
        val lo = values.min()
        val hi = values.max()
        val span = (hi - lo).takeIf { it > 0.5 } ?: 1.0
        val pts = values.mapIndexed { i, v ->
            val px = x + w * i / (values.size - 1)
            val py = y + h - (h * 0.15f + (h * 0.7f) * ((v - lo) / span).toFloat())
            px * u to py * u
        }
        val line = Path().apply {
            moveTo(pts[0].first, pts[0].second)
            for (i in 1 until pts.size) {
                val (px, py) = pts[i - 1]
                val (cx, cy) = pts[i]
                val mx = (px + cx) / 2
                cubicTo(mx, py, mx, cy, cx, cy)
            }
        }
        val fill = Path(line).apply {
            lineTo(pts.last().first, (y + h) * u)
            lineTo(pts.first().first, (y + h) * u)
            close()
        }
        canvas.drawPath(fill, Paint(Paint.ANTI_ALIAS_FLAG).apply { color = stroke; alpha = 46 })
        canvas.drawPath(line, Paint(Paint.ANTI_ALIAS_FLAG).apply {
            color = stroke; style = Paint.Style.STROKE; strokeWidth = 2.5f * u; strokeCap = Paint.Cap.ROUND
        })
        // Lowest and highest value labels.
        val iMin = values.indexOf(lo)
        val iMax = values.indexOf(hi)
        for (i in setOf(iMin, iMax)) {
            val (px, py) = pts[i]
            canvas.drawCircle(px, py, 3.5f * u, Paint(Paint.ANTI_ALIAS_FLAG).apply { color = stroke })
            val label = NotifyEngine.degrees(values[i])
            val lx = (px / u).coerceIn(x + 12f, x + w - 12f)
            text(label, lx - width(label, 11f) / 2, py / u - 7f, 11f)
        }
    }

    private fun Pen.scaleRow(label: String, value: String, ratio: Double, tone: Int, x: Float, y: Float, w: Float) {
        text(label.uppercase(), x, y + 12f, 12f, bold = 700, alpha = 0.75f, tracking = 0.05f)
        text(value, x + w, y + 12f, 14f, right = true)
        roundRect(x, y + 18f, w, 8f, 4f, Color(ink).withAlpha(0.22f))
        roundRect(x, y + 18f, (w * ratio).toFloat().coerceAtLeast(8f), 8f, 4f, tone)
    }

    // endregion
    // region Full picture

    /** Expanded picture of a notification (BigPictureStyle). */
    fun picture(card: NoticeCard, dark: Boolean): Bitmap {
        val scene = scene(card)
        val bitmap = backdrop(scene, dark, WIDTH, HEIGHT, 1f)
        val u = WIDTH / POINTS
        val pen = Pen(ACanvas(bitmap), u, scene.ink.toArgb())
        val pad = 18f
        val w = POINTS - 2 * pad
        val bottom = HEIGHT / u - pad
        pen.header(card, pad, pad, w)
        val top = pad + 40f
        when (card.kind) {
            NoticeKind.RAIN -> pen.rain(card, scene, pad, top, w, bottom)
            NoticeKind.WARNING -> pen.warning(card, scene, pad, top, w)
            NoticeKind.POLLEN -> pen.pollen(card, scene, pad, top, w)
            NoticeKind.BRIEF, NoticeKind.TEST, NoticeKind.OTHER -> pen.brief(card, scene, pad, top, w, bottom)
        }
        return bitmap
    }

    private fun Pen.header(card: NoticeCard, x: Float, y: Float, w: Float) {
        text(emoji(card), x, y + 20f, 20f)
        val title = (listOf(kindTitle(card)) + listOfNotNull(card.placeName.ifEmpty { null })).joinToString(" · ").uppercase()
        text(title, x + 32f, y + 17f, 13f, bold = 700, alpha = 0.85f, maxWidth = w - 32f, tracking = 0.06f)
    }

    private fun Pen.bigNumber(s: String, unit: String?, x: Float, baseline: Float): Float {
        val width = text(s, x, baseline, 44f, bold = 300)
        unit?.let { text(it, x + width + 5f, baseline, 15f, alpha = 0.75f) }
        return width
    }

    private fun Pen.rain(card: NoticeCard, scene: SkyScene, x: Float, top: Float, w: Float, bottom: Float) {
        val base = top + 40f
        bigNumber(card.startsAt ?: "jetzt", if (card.startsAt == null) null else "Uhr", x, base)
        var ry = top + 14f
        card.totalMm?.takeIf { it >= 0.1 }?.let { text("etwa ${ch.rolfwalker.wetter.core.logic.fixed(it, 1)} mm", x + w, ry, 13f, right = true, alpha = 0.9f); ry += 18f }
        card.dryAt?.let { text("trocken ab $it", x + w, ry, 13f, right = true, alpha = 0.9f) }
        val chipY = bottom - 24f
        val hasChip = card.prob != null
        val barsBottom = if (hasChip) chipY - 22f else bottom - 18f
        val barsTop = base + 14f
        if (card.series.isNotEmpty()) {
            nowcastBars(card.series, x, barsTop, w, barsBottom - barsTop, scene.rainTint.toArgb(), Color(ink).withAlpha(0.22f))
            axis(card.t0 ?: "Jetzt", card.t1, x, w, barsBottom + 14f)
        }
        card.prob?.let { chip("💧 ${it.toInt()} % Wahrscheinlichkeit", x, chipY, scene.isLight) }
    }

    private fun levelName(level: Int) = when {
        level >= 4 -> "Gefahr gross"
        level == 3 -> "Gefahr erheblich"
        else -> "Gefahr mässig"
    }

    private fun Pen.warning(card: NoticeCard, scene: SkyScene, x: Float, top: Float, w: Float) {
        val level = card.level ?: 3
        val tone = LevelColors.warning(level).toArgb()
        val gap = 6f
        val seg = (w - 3 * gap) / 4
        for (step in 1..4) roundRect(x + (step - 1) * (seg + gap), top, seg, 9f, 4.5f, if (step <= level) tone else Color(ink).withAlpha(0.22f))
        val y = top + 44f
        text("Stufe $level von 4", x, y, 24f)
        text(levelName(level), x + w, y, 14f, bold = 700, color = tone, right = true)
        var cx = x
        val chipY = y + 14f
        val from = card.from ?: card.until?.let { "jetzt" }
        when {
            from != null && card.until != null -> cx += chip("🕐 $from – ${card.until}", cx, chipY, scene.isLight) + 8f
            card.from != null -> cx += chip("🕐 ab ${card.from}", cx, chipY, scene.isLight) + 8f
        }
        card.area?.let { if (cx < x + w - 60f) chip("📍 ${TextUtils.ellipsize(it, paint(12f), (x + w - cx - 40f) * u, TextUtils.TruncateAt.END)}", cx, chipY, scene.isLight) }
        (card.headline ?: card.event)?.let { lines(it, x, chipY + 46f, w, 14f, 3) }
    }

    /** Wrapped text, at most [max] lines. */
    private fun Pen.lines(s: String, x: Float, y: Float, w: Float, size: Float, max: Int) {
        val p = paint(size, 400, alpha = 0.9f)
        val words = s.split(' ')
        var line = ""
        var row = 0
        var i = 0
        while (i < words.size && row < max) {
            val next = if (line.isEmpty()) words[i] else "$line ${words[i]}"
            if (p.measureText(next) / u > w && line.isNotEmpty()) {
                val last = row == max - 1
                val shown = if (last) TextUtils.ellipsize("$line ${words.drop(i).joinToString(" ")}", p, w * u, TextUtils.TruncateAt.END).toString() else line
                canvas.drawText(shown, x * u, (y + row * size * 1.35f) * u, p)
                row++
                line = ""
                if (last) return
            } else {
                line = next
                i++
            }
        }
        if (line.isNotEmpty() && row < max) canvas.drawText(line, x * u, (y + row * size * 1.35f) * u, p)
    }

    private fun Pen.pollen(card: NoticeCard, scene: SkyScene, x: Float, top: Float, w: Float) {
        var y = top
        for (s in card.species.take(3)) {
            val ratio = listOf(0.28, 0.55, 0.8, 1.0)[(s.level.coerceIn(1, 4)) - 1]
            val value = "${s.value.toInt()} /m³ · ${listOf("Schwach", "Mässig", "Stark", "Sehr stark")[s.level.coerceIn(1, 4) - 1]}"
            scaleRow(s.name, value, ratio, LevelColors.level(s.level).toArgb(), x, y, w)
            y += 35f
        }
        card.station?.let { chip("📡 Station $it · MeteoSchweiz", x, y + 2f, scene.isLight) }
    }

    private fun Pen.brief(card: NoticeCard, scene: SkyScene, x: Float, top: Float, w: Float, bottom: Float) {
        val base = top + 40f
        bigNumber("${NotifyEngine.degrees(card.tMin)} – ${NotifyEngine.degrees(card.tMax)}", null, x, base)
        card.condition?.let { text(it.replaceFirstChar { c -> c.uppercase() }, x + w, base - 8f, 15f, right = true, alpha = 0.9f) }
        val chipY = bottom - 24f
        val curveTop = base + 22f
        val curveBottom = chipY - 24f
        if (card.series.size >= 2) {
            val stroke = if (scene.isLight) ink else android.graphics.Color.WHITE
            tempCurve(card.series, x, curveTop, w, curveBottom - curveTop, stroke)
            axis(card.t0 ?: "Jetzt", card.t1, x, w, curveBottom + 14f)
        }
        var cx = x
        card.rainProb?.let { cx += chip("💧 ${it.toInt()} %", cx, chipY, scene.isLight) + 8f }
        card.sunrise?.let { cx += chip("🌅 $it", cx, chipY, scene.isLight) + 8f }
        card.sunset?.let { chip("🌇 $it", cx, chipY, scene.isLight) }
    }

    // endregion
    // region Thumbnail

    /** Square large icon of the collapsed notification (iOS `.thumbnail`): one glyph, one number. */
    fun thumbnail(card: NoticeCard, dark: Boolean, size: Int = 256): Bitmap {
        val scene = scene(card)
        val bitmap = backdrop(scene, dark, size, size, 0.5f)
        val u = size / 100f
        val pen = Pen(ACanvas(bitmap), u, scene.ink.toArgb())
        val headline = when (card.kind) {
            NoticeKind.RAIN -> card.startsAt ?: "jetzt"
            NoticeKind.WARNING -> "Stufe ${card.level ?: 3}"
            NoticeKind.POLLEN -> card.species.firstOrNull()?.name ?: "Pollen"
            NoticeKind.BRIEF, NoticeKind.TEST -> "${NotifyEngine.degrees(card.tMin)}–${NotifyEngine.degrees(card.tMax)}"
            NoticeKind.OTHER -> card.headline ?: "Wetter"
        }
        pen.text(emoji(card), 50f - pen.width(emoji(card), 30f) / 2, 38f, 30f)
        val hs = if (headline.length > 5) 19f else 24f
        val hw = pen.width(headline, hs).coerceAtMost(92f)
        pen.text(headline, 50f - hw / 2, 66f, hs, maxWidth = 92f)
        when (card.kind) {
            NoticeKind.WARNING -> pen.roundRect(0f, 92f, 100f, 8f, 0f, LevelColors.warning(card.level ?: 3).toArgb())
            NoticeKind.RAIN -> if (card.series.isNotEmpty()) {
                pen.nowcastBars(card.series, 12f, 74f, 76f, 16f, scene.rainTint.toArgb(), Color(pen.ink).withAlpha(0.25f))
            }
            else -> {
                val caption = when (card.kind) {
                    NoticeKind.POLLEN -> card.species.firstOrNull()?.let { listOf("schwach", "mässig", "stark", "sehr stark")[it.level.coerceIn(1, 4) - 1] } ?: ""
                    else -> card.placeName
                }
                val cw = pen.width(caption, 10f).coerceAtMost(90f)
                pen.text(caption, 50f - cw / 2, 84f, 10f, alpha = 0.75f, maxWidth = 90f)
            }
        }
        return bitmap
    }

    // endregion

    /** Sky accent of a notice (notification colour). */
    fun accentColor(card: NoticeCard): Int = when (card.kind) {
        NoticeKind.WARNING -> LevelColors.warning(card.level ?: 3).toArgb()
        else -> scene(card).accent.toArgb()
    }
}
