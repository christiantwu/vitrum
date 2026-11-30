package io.github.christiantwu.aevum.icons

import android.content.Context
import android.graphics.Bitmap
import android.graphics.BitmapShader
import android.graphics.BlurMaskFilter
import android.graphics.LinearGradient
import android.graphics.Canvas
import android.graphics.Matrix
import android.graphics.Paint
import android.graphics.Path
import android.graphics.Shader
import android.graphics.drawable.AdaptiveIconDrawable
import android.graphics.drawable.Drawable
import android.util.LruCache
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.asImageBitmap
import androidx.graphics.shapes.CornerRounding
import androidx.graphics.shapes.RoundedPolygon
import androidx.graphics.shapes.circle
import androidx.graphics.shapes.rectangle
import androidx.graphics.shapes.star
import androidx.graphics.shapes.toPath
import io.github.christiantwu.aevum.data.AppEntry
import io.github.christiantwu.aevum.data.AppRepository
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import kotlin.math.roundToInt

/** Icon masks. Each is a rounded polygon, so any two can later be morphed into each other. */
enum class IconShape(val label: String) {
    Circle("Circle"),
    Squircle("Squircle"),
    Rounded("Rounded"),
    Teardrop("Teardrop"),
    Hexagon("Hexagon"),
    Clover("Clover"),
    Scallop("Scallop");

    fun polygon(): RoundedPolygon = when (this) {
        Circle -> RoundedPolygon.circle(numVertices = 12)
        Squircle -> RoundedPolygon.rectangle(2f, 2f, CornerRounding(0.5f, smoothing = 1f))
        Rounded -> RoundedPolygon.rectangle(2f, 2f, CornerRounding(0.44f))
        Teardrop -> RoundedPolygon.rectangle(
            2f, 2f,
            perVertexRounding = listOf(
                CornerRounding(0.24f), CornerRounding(1f), CornerRounding(1f), CornerRounding(1f),
            ),
        )
        Hexagon -> RoundedPolygon(6, rounding = CornerRounding(0.3f))
        Clover -> RoundedPolygon.star(
            4, innerRadius = 0.62f,
            rounding = CornerRounding(0.55f), innerRounding = CornerRounding(0.2f),
        )
        Scallop -> RoundedPolygon.star(
            10, innerRadius = 0.86f,
            rounding = CornerRounding(0.2f), innerRounding = CornerRounding(0.2f),
        )
    }.normalized()

    /** The mask as a path filling a [size] × [size] box. */
    fun path(size: Float): Path = polygon().toPath().apply {
        transform(Matrix().apply { setScale(size, size) })
    }
}

/**
 * How an icon is dressed before it is masked. The default leaves the app's own artwork alone.
 * Colours are ARGB ints so the style can be used as a cache key off the main thread.
 */
data class IconStyle(
    /** A soft light from above, and a shadow beneath: the icon sits on the surface rather than in it. */
    val lit: Boolean = false,
    /** Where the app offers a monochrome icon, draw that glyph on a tonal plate instead of its artwork. */
    val themed: Boolean = false,
    val plateTop: Int = 0,
    val plateBottom: Int = 0,
    val glyph: Int = 0,
    val shadow: Int = 0,
    /** Liquid glass lighting: a lit rim, strongest top-left with a softer return bottom-right, and a gloss. */
    val glassRim: Boolean = false,
) {
    companion object {
        val Plain = IconStyle()
    }
}

/**
 * Renders app icons under Aevum's own mask instead of the system's, so the shape is a launcher
 * setting. Adaptive icons are composed from their layers; legacy icons sit on a neutral plate.
 *
 * The bitmap is larger than the icon by [BLEED] so a lit icon's shadow has room; the icon itself
 * is centred in it at the requested size.
 */
class IconCache(private val context: Context, private val repo: AppRepository) {
    private val cache = LruCache<String, ImageBitmap>(900)

    fun peek(entry: AppEntry, shape: IconShape, sizePx: Int, style: IconStyle = IconStyle.Plain): ImageBitmap? =
        cache.get(cacheKey(entry, shape, sizePx, style))

    suspend fun get(entry: AppEntry, shape: IconShape, sizePx: Int, style: IconStyle = IconStyle.Plain): ImageBitmap? {
        val key = cacheKey(entry, shape, sizePx, style)
        cache.get(key)?.let { return it }
        return withContext(Dispatchers.Default) {
            val drawable = repo.activityInfo(entry)?.getIcon(context.resources.displayMetrics.densityDpi)
                ?: return@withContext null
            render(drawable, shape, sizePx, style).asImageBitmap().also { cache.put(key, it) }
        }
    }

    /** Render every icon ahead of need, so a scrolling list never waits on one. */
    suspend fun prewarm(apps: List<AppEntry>, shape: IconShape, sizePx: Int, styles: List<IconStyle>) {
        for (style in styles) for (app in apps) get(app, shape, sizePx, style)
    }

    private fun cacheKey(entry: AppEntry, shape: IconShape, sizePx: Int, style: IconStyle) =
        "${entry.key}|${shape.name}|$sizePx|${style.hashCode()}"

    private fun render(drawable: Drawable, shape: IconShape, size: Int, style: IconStyle): Bitmap {
        // Draw the full square first, then stamp it through the mask with an anti-aliased paint.
        val square = Bitmap.createBitmap(size, size, Bitmap.Config.ARGB_8888)
        val canvas = Canvas(square)
        // Layers are 108dp for a 72dp viewport: 1.5× the visible icon, centred.
        val layer = (size * 1.5f).roundToInt()
        val offset = (size - layer) / 2
        val monochrome = if (style.themed && drawable is AdaptiveIconDrawable) drawable.monochrome else null
        if (monochrome != null) {
            val plate = Paint().apply {
                shader = LinearGradient(0f, 0f, size * 0.36f, size.toFloat(), style.plateTop, style.plateBottom, Shader.TileMode.CLAMP)
            }
            canvas.drawRect(0f, 0f, size.toFloat(), size.toFloat(), plate)
            monochrome.mutate().apply {
                setTint(style.glyph)
                setBounds(offset, offset, offset + layer, offset + layer)
                draw(canvas)
            }
        } else if (drawable is AdaptiveIconDrawable) {
            for (part in listOf(drawable.background, drawable.foreground)) {
                part?.setBounds(offset, offset, offset + layer, offset + layer)
                part?.draw(canvas)
            }
        } else {
            canvas.drawColor(0xFFF1F3F6.toInt())
            val inset = (size * 0.17f).roundToInt()
            drawable.setBounds(inset, inset, size - inset, size - inset)
            drawable.draw(canvas)
        }
        if (style.lit) {
            // Light from above: a sheen that fades out by the middle of the icon.
            val sheen = Paint().apply {
                shader = LinearGradient(0f, 0f, 0f, size * 0.55f, 0x2EFFFFFF, 0x00FFFFFF, Shader.TileMode.CLAMP)
            }
            canvas.drawRect(0f, 0f, size.toFloat(), size * 0.55f, sheen)
        }

        val full = (size * BLEED).roundToInt()
        val margin = (full - size) / 2f
        val out = Bitmap.createBitmap(full, full, Bitmap.Config.ARGB_8888)
        val target = Canvas(out)
        val mask = shape.path(size.toFloat()).apply { offset(margin, margin) }
        if (style.lit && style.shadow != 0) {
            val cast = Paint(Paint.ANTI_ALIAS_FLAG).apply {
                color = style.shadow
                maskFilter = BlurMaskFilter(size * 0.09f, BlurMaskFilter.Blur.NORMAL)
            }
            target.save()
            target.translate(0f, size * 0.07f)
            target.drawPath(mask, cast)
            target.restore()
        }
        val paint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            shader = BitmapShader(square, Shader.TileMode.CLAMP, Shader.TileMode.CLAMP).apply {
                setLocalMatrix(Matrix().apply { setTranslate(margin, margin) })
            }
        }
        target.drawPath(mask, paint)
        if (style.glassRim) drawGlassRim(target, mask, margin, size)
        square.recycle()
        return out
    }

    companion object {
        /** Bitmap size relative to the icon it holds. */
        const val BLEED = 1.34f
    }
}
