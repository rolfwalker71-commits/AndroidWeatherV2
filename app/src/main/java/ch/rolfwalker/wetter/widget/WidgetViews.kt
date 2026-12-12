package ch.rolfwalker.wetter.widget

import android.content.Context
import android.content.res.Configuration
import android.graphics.Bitmap
import android.os.Build
import androidx.compose.runtime.Composable
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.toArgb
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.glance.GlanceModifier
import androidx.glance.Image
import androidx.glance.ImageProvider
import androidx.glance.LocalSize
import androidx.glance.action.clickable
import androidx.glance.appwidget.appWidgetBackground
import androidx.glance.appwidget.cornerRadius
import androidx.glance.background
import androidx.glance.layout.Box
import androidx.glance.layout.ContentScale
import androidx.glance.layout.fillMaxSize
import androidx.glance.layout.size
import androidx.glance.text.FontFamily
import androidx.glance.text.FontWeight
import androidx.glance.text.Text
import androidx.glance.text.TextAlign
import androidx.glance.text.TextStyle
import androidx.glance.unit.ColorProvider
import ch.rolfwalker.wetter.R
import ch.rolfwalker.wetter.core.logic.SkyScene
import ch.rolfwalker.wetter.ui.theme.accent
import ch.rolfwalker.wetter.ui.theme.ink
import ch.rolfwalker.wetter.ui.theme.rainTint

/*
 * Shared building blocks of the widget layouts (Glance). Glance cannot shrink text to fit, layer freely or
 * draw charts, so sizes are budgeted from LocalSize, text sizes come from TextFit and charts are bitmaps.
 * Containers hold at most 10 children (RemoteViews limit).
 */

/** Colours of a sky (`WidgetTheme`), as ARGB ints for bitmaps and providers for text. */
internal class SkyTheme(val scene: SkyScene, private val tonal: TonalColors? = null) {
    val inkColor: Color = tonal?.ink ?: scene.ink
    val ink: Int = inkColor.toArgb()
    val rain: Int = (tonal?.rain ?: scene.rainTint).toArgb()
    val accent: Int = (tonal?.accent ?: scene.accent).toArgb()
    val multicolor: Boolean = tonal == null && !scene.isLight
    val light: Boolean = tonal?.light ?: scene.isLight

    fun ink(alpha: Float): Int = inkColor.copy(alpha = alpha).toArgb()
    fun text(alpha: Float = 1f): ColorProvider = ColorProvider(inkColor.copy(alpha = alpha))

    val track: Int get() = ink(0.18f)
    val dry: Int get() = ink(0.22f)
    val glass: Int get() = if (tonal != null) R.drawable.widget_tonal_panel else if (light) R.drawable.widget_glass_light else R.drawable.widget_glass
    val glassSmall: Int get() = if (tonal != null) R.drawable.widget_tonal_panel_small else if (light) R.drawable.widget_glass_small_light else R.drawable.widget_glass_small
}

/** Material You colours of the widget (Android 12+ system palette): text, highlight and rain tones. */
internal class TonalColors(val ink: Color, val accent: Color, val rain: Color, val light: Boolean)

/** Tonal colours when the widget follows the wallpaper (default on Android 12+), else null for the sky look. */
internal fun tonalColors(ctx: Context): TonalColors? {
    if (Build.VERSION.SDK_INT < Build.VERSION_CODES.S || ch.rolfwalker.wetter.core.store.Preferences.widgetSkyColor) return null
    fun c(id: Int) = Color(ctx.getColor(id))
    return if (isDark(ctx)) {
        TonalColors(c(android.R.color.system_accent1_100), c(android.R.color.system_accent1_200), c(android.R.color.system_accent3_200), false)
    } else {
        TonalColors(c(android.R.color.system_accent1_900), c(android.R.color.system_accent1_600), c(android.R.color.system_accent3_600), true)
    }
}

internal fun isDark(ctx: Context): Boolean =
    (ctx.resources.configuration.uiMode and Configuration.UI_MODE_NIGHT_MASK) == Configuration.UI_MODE_NIGHT_YES

/** Height of one line per sp of a TextView with font padding (Roboto: top −1.056, bottom 0.271). */
internal const val LINE_FACTOR = 1.33f

/** Line height in dp of one text line at [sp] (font padding included, as TextView lays it out). */
internal fun lineDp(ctx: Context, sp: Float): Float = sp * ctx.resources.configuration.fontScale * LINE_FACTOR

/** One line of text. */
@Composable
internal fun T(
    text: String,
    size: Float,
    color: ColorProvider,
    bold: Boolean = false,
    modifier: GlanceModifier = GlanceModifier,
    align: TextAlign = TextAlign.Start,
    light: Boolean = false,
    maxLines: Int = 1,
) = Text(
    text,
    modifier,
    style = TextStyle(
        color = color,
        fontSize = size.sp,
        fontWeight = if (bold) FontWeight.Bold else if (light) FontWeight.Normal else FontWeight.Medium,
        textAlign = align,
        fontFamily = if (light) FontFamily("sans-serif-thin") else null,
    ),
    maxLines = maxLines,
)

/** A bitmap at its dp size. */
@Composable
internal fun Bmp(bitmap: Bitmap, wDp: Float, hDp: Float, description: String? = null, modifier: GlanceModifier = GlanceModifier) =
    Image(ImageProvider(bitmap), description, modifier.size(wDp.dp, hDp.dp), contentScale = ContentScale.FillBounds)

/**
 * The widget frame: [background] bitmap (sky) or drawable, rounded by the launcher on Android 12+, opening the app
 * on [section] when tapped outside the parts with their own action.
 */
@Composable
internal fun Frame(
    ctx: Context,
    section: String,
    sky: Bitmap? = null,
    drawable: Int? = null,
    content: @Composable () -> Unit,
) {
    var m = GlanceModifier.fillMaxSize().appWidgetBackground()
    if (sky != null) m = m.background(ImageProvider(sky), ContentScale.FillBounds)
    if (drawable != null) m = m.background(ImageProvider(drawable))
    if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S && (sky != null || drawable != null)) m = m.cornerRadius(android.R.dimen.system_app_widget_background_radius)
    Box(m.clickable(Widgets.open(ctx, section))) { content() }
}

/** Corner radius baked into the sky bitmap where the launcher does not round widgets (before Android 12). */
internal val bakedCorner: Float get() = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) 0f else 20f

/** Root of every widget: picks the layout of the kind. */
@Composable
internal fun WidgetRoot(ctx: Context, kind: WidgetKind, appWidgetId: Int, tick: Int) {
    val size = LocalSize.current
    when (kind) {
        WidgetKind.WEATHER -> WeatherRoot(ctx, appWidgetId, size.width.value, size.height.value, tick)
        WidgetKind.MOON -> MoonRoot(ctx, appWidgetId, size.width.value, size.height.value, tick)
        WidgetKind.LOCK_RECT -> LockRectRoot(ctx, appWidgetId, size.width.value, size.height.value, tick)
        WidgetKind.LOCK_CIRCLE -> LockCircleRoot(ctx, appWidgetId, size.width.value, size.height.value, tick)
    }
}
