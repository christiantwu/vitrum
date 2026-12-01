package io.github.christiantwu.aevum.icons

import android.content.Context
import android.graphics.Bitmap
import android.graphics.BitmapShader
import android.graphics.BlurMaskFilter
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.ColorFilter
import android.graphics.ColorMatrix
import android.graphics.ColorMatrixColorFilter
import android.graphics.LinearGradient
import android.graphics.Matrix
import android.graphics.Paint
import android.graphics.Path
import android.graphics.RectF
import android.graphics.Shader
import android.graphics.drawable.AdaptiveIconDrawable
import android.graphics.drawable.Drawable
import android.util.Log
import android.util.LruCache
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.asAndroidBitmap
import androidx.compose.ui.graphics.asImageBitmap
import androidx.graphics.shapes.CornerRounding
import androidx.graphics.shapes.RoundedPolygon
import androidx.graphics.shapes.circle
import androidx.graphics.shapes.rectangle
import androidx.graphics.shapes.star
import androidx.graphics.shapes.toPath
import io.github.christiantwu.aevum.data.AppEntry
import io.github.christiantwu.aevum.data.AppRepository
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.nio.ByteBuffer
import java.util.concurrent.ConcurrentHashMap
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
 * What every icon the launcher draws becomes. Grayscale is the app's own artwork with the colour
 * taken out. Wallpaper is a single-colour glyph on a plate in Android's wallpaper palette: the
 * app's own monochrome layer where it ships a usable one, otherwise a glyph made from its artwork,
 * and where even that fails a fallback that still draws only the two colours, so no icon is left
 * in its own colours.
 */
enum class IconTheme(val label: String) {
    Off("Off"),
    Grayscale("Grayscale"),
    Wallpaper("Wallpaper"),
}

/**
 * How an icon is dressed before it is masked. The default leaves the app's own artwork alone.
 * Every field is a value (colours as ARGB ints), so the style itself is the cache key and can be
 * read off the main thread.
 *
 * Only the skins make one; screens take theirs from the skin, or its [mini]. Folder minis once
 * drew a style of their own and stayed in full colour when Themed icons was on.
 */
data class IconStyle(
    /** A soft light from above, and a shadow beneath: the icon sits on the surface rather than in it. */
    val lit: Boolean = false,
    val theme: IconTheme = IconTheme.Off,
    /**
     * The plate under a Wallpaper glyph, top to bottom, and the glyph's colour. Zero in the other
     * themes, where nothing draws them: a palette change then leaves the style, and so every
     * rendered icon, as it was.
     */
    val plateTop: Int = 0,
    val plateBottom: Int = 0,
    val glyph: Int = 0,
    val shadow: Int = 0,
    /** Liquid glass lighting: a lit rim, strongest top-left with a softer return bottom-right, and a gloss. */
    val glassRim: Boolean = false,
) {
    /**
     * The same icon as a folder or category mini: the theme and its colours stay, so a mini matches
     * the icons around it; light, shadow and rim go, which at that size only blur it.
     */
    fun mini(): IconStyle = copy(lit = false, shadow = 0, glassRim = false)
}

/**
 * Renders app icons under Aevum's own mask instead of the system's, so the shape is a launcher
 * setting. Adaptive icons are composed from their layers; legacy icons sit on a neutral plate.
 *
 * The bitmap is larger than the icon by [BLEED] so a lit icon's shadow has room; the icon itself
 * is centred in it at the requested size.
 */
class IconCache(private val context: Context, private val repo: AppRepository) {
    /**
     * The newest icon of each app at each shape and size, with the style it was drawn in. A palette
     * or theme change makes every style new, and a screen built meanwhile would otherwise show no
     * icons until each had rendered again. One in another style stands in only while a new look is
     * being drawn, never for the other of two styles on screen at once. Pruned by [retain], and as
     * the cache lets go of the icon one holds.
     */
    private val placeholders = ConcurrentHashMap<Place, Held>()

    /** The styles last passed to [retain]: those of the look on screen, every other one still being drawn. */
    @Volatile private var live: Set<IconStyle> = emptySet()

    private val cache = object : LruCache<Key, ImageBitmap>(MIN_BYTES) {
        override fun sizeOf(key: Key, value: ImageBitmap) = value.asAndroidBitmap().allocationByteCount

        // An icon the budget let go must not live on as a placeholder, or native memory grows past
        // the budget by one bitmap per app at every size it was ever drawn.
        override fun entryRemoved(evicted: Boolean, key: Key, oldValue: ImageBitmap, newValue: ImageBitmap?) {
            if (evicted) placeholders.computeIfPresent(Place(key.app, key.shape, key.sizePx)) { _, held -> held.takeIf { it.bitmap !== oldValue } }
        }
    }

    /**
     * What a Wallpaper glyph is made from, decided once per app and shape at [ANALYSIS_SIZE] and used
     * at every size. Decided again at each size, an icon near a threshold could be a light glyph
     * in the dock and inverted in its folder mini.
     */
    private val analyses = ConcurrentHashMap<Pair<String, IconShape>, Analysis>()
    private val regions = ConcurrentHashMap<IconShape, ShapeRegions>()
    private val locks = ConcurrentHashMap<String, Any>()

    private val densityDpi: Int get() = context.resources.displayMetrics.densityDpi

    init {
        // An updated app is worked out again from its new artwork; one uninstalled leaves nothing behind.
        val scope = CoroutineScope(SupervisorJob() + Dispatchers.Default)
        scope.launch { repo.changed.collect { (packageName, serial) -> forget(packageName, serial) } }
        scope.launch { repo.removed.collect { (packageName, serial) -> forget(packageName, serial) } }
    }

    /**
     * The icon if it is ready, or else the app's last icon at this shape and size, to show while
     * [get] renders this one; null when there is neither. The last icon may be in another style
     * only while [style] belongs to a look still being drawn: a skin can draw one app on two plates
     * at once, on home and in the drawer, and one must not flash in the other's.
     */
    fun peek(entry: AppEntry, shape: IconShape, sizePx: Int, style: IconStyle): ImageBitmap? =
        cache.get(Key(entry.key, shape, sizePx, style))
            ?: placeholders[Place(entry.key, shape, sizePx)]?.takeIf { it.style == style || style !in live }?.bitmap

    /** Null when the app's icon cannot be loaded or drawn. */
    suspend fun get(entry: AppEntry, shape: IconShape, sizePx: Int, style: IconStyle): ImageBitmap? {
        val key = Key(entry.key, shape, sizePx, style)
        cache.get(key)?.let { return it }
        return withContext(Dispatchers.Default) {
            guarded(entry.key) {
                locked(entry.component.packageName) {
                    // A request for the same icon that waited for the lock finds it here instead of drawing it again.
                    cache.get(key) ?: draw(entry, key)
                }
            }
        }
    }

    /**
     * [drawable] dressed as an app icon in [style], for icons that are not an app's own launcher
     * icon (an app's shortcuts, a widget's app). Not cached, and a Wallpaper glyph is decided
     * afresh each time. Nothing else may draw [drawable] meanwhile: drawables are not safe to
     * draw on two threads. It is drawn with [packageName], the app it came from, locked, since it
     * can share its pictures with that app's own icon. Null when it cannot be drawn.
     */
    suspend fun renderDrawable(drawable: Drawable, packageName: String, shape: IconShape, sizePx: Int, style: IconStyle): ImageBitmap? =
        withContext(Dispatchers.Default) {
            guarded("a drawable of $packageName") {
                locked(packageName) {
                    render(drawable, shape, sizePx, style) { analysisOf(drawable, shape) }.asImageBitmap()
                }
            }
        }

    /**
     * Runs [work], which draws a drawable loaded from [packageName], with that package locked, as
     * the launcher's own icons are drawn. For pictures of an app that are not dressed as icons (a
     * widget's preview, an icon left in its own colours).
     */
    fun <T> drawLocked(packageName: String, work: () -> T): T = locked(packageName, work)

    /** Render every icon ahead of need, so a scrolling list never waits on one. */
    suspend fun prewarm(apps: List<AppEntry>, shape: IconShape, sizePx: Int, styles: List<IconStyle>) {
        makeRoom(apps.size * styles.size, sizePx)
        for (style in styles) for (app in apps) get(app, shape, sizePx, style)
    }

    /**
     * Drops every icon that is not in [shape] and one of [styles], and the placeholders that no
     * icon kept still backs. [styles] must be every style still drawn, the [IconStyle.mini] of
     * each included, not only those prewarmed, or every prewarm throws the minis away. Call it
     * once the new icons are ready: until then the old ones are the placeholders.
     */
    fun retain(shape: IconShape, styles: Collection<IconStyle>) {
        live = styles.toHashSet()
        val kept = HashSet<ImageBitmap>()
        for ((key, bitmap) in cache.snapshot()) {
            if (key.shape == shape && key.style in styles) kept += bitmap else cache.remove(key)
        }
        placeholders.values.removeIf { it.bitmap !in kept }
    }

    /**
     * Drops what was drawn and decided for [packageName]'s apps in the profile [serial], so they
     * are drawn from their current artwork next time. Taken under the package's lock, so a draw
     * already under way cannot put back what it worked out from the old artwork. Placeholders
     * stay, to show until the new icons are in.
     */
    private fun forget(packageName: String, serial: Long) = locked(packageName) {
        analyses.keys.removeIf { ownedBy(it.first, packageName, serial) }
        for (key in cache.snapshot().keys) if (ownedBy(key.app, packageName, serial)) cache.remove(key)
    }

    /**
     * Grows the budget to hold [count] icons at [sizePx] with room to spare for the other sizes,
     * so a prewarm never evicts its own work. It never shrinks: the next prewarm would only grow it
     * back.
     */
    private fun makeRoom(count: Int, sizePx: Int) {
        val side = (sizePx * BLEED).roundToInt().toLong()
        val need = (count * side * side * 4 + SPARE_BYTES).coerceAtMost(MAX_BYTES.toLong()).toInt()
        if (need > cache.maxSize()) cache.resize(need)
    }

    private fun draw(entry: AppEntry, key: Key): ImageBitmap? {
        val drawable = repo.activityInfo(entry)?.getIcon(densityDpi) ?: return null
        val bitmap = render(drawable, key.shape, key.sizePx, key.style) {
            analyses.getOrPut(entry.key to key.shape) {
                analysisOf(drawable, key.shape).also { Log.d(TAG, "${entry.key}\t${key.shape}\t$it") }
            }
        }.asImageBitmap()
        cache.put(key, bitmap)
        placeholders[Place(entry.key, key.shape, key.sizePx)] = Held(key.style, bitmap)
        return bitmap
    }

    /**
     * Runs [work] with [packageName] locked. Drawables loaded twice from one package share state
     * (a vector's render cache is resized per draw with no locking), so every draw of an app's
     * drawables goes through here, the cache's and [drawLocked]'s alike.
     */
    private inline fun <T> locked(packageName: String, work: () -> T): T =
        synchronized(locks.computeIfAbsent(packageName) { Any() }) { work() }

    /** An icon that cannot be drawn is left out and logged, rather than taking the launcher down. */
    private inline fun <T> guarded(what: String, work: () -> T?): T? = try {
        work()
    } catch (e: Exception) {
        Log.w(TAG, "could not draw the icon of $what", e)
        null
    } catch (e: OutOfMemoryError) {
        Log.w(TAG, "could not draw the icon of $what", e)
        null
    }

    private fun render(drawable: Drawable, shape: IconShape, size: Int, style: IconStyle, analysis: () -> Analysis): Bitmap {
        // Draw the full square first, then stamp it through the mask with an anti-aliased paint.
        val square = Bitmap.createBitmap(size, size, Bitmap.Config.ARGB_8888)
        val canvas = Canvas(square)
        // A theme's filter is applied as the square is stamped, so the shadow and the rim drawn
        // outside it keep their own colour; the sheen inside it is white, which grey leaves white.
        val filter: ColorFilter? = when (style.theme) {
            IconTheme.Off -> {
                drawArtwork(canvas, drawable, size)
                null
            }
            IconTheme.Grayscale -> {
                drawArtwork(canvas, drawable, size)
                ColorMatrixColorFilter(ColorMatrix().apply { setSaturation(0f) })
            }
            IconTheme.Wallpaper -> drawGlyph(canvas, drawable, size, style, analysis())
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
            colorFilter = filter
        }
        target.drawPath(mask, paint)
        if (style.glassRim) drawGlassRim(target, mask, margin, size)
        square.recycle()
        return out
    }

    /** The app's own artwork filling a [size] square: adaptive layers at 1.5× the icon, legacy icons inset on a plate. */
    private fun drawArtwork(canvas: Canvas, drawable: Drawable, size: Int) {
        if (drawable is AdaptiveIconDrawable) {
            val layer = layerSide(size)
            val offset = (size - layer) / 2
            for (part in listOf(drawable.background, drawable.foreground)) {
                part?.setBounds(offset, offset, offset + layer, offset + layer)
                part?.draw(canvas)
            }
        } else {
            canvas.drawColor(LEGACY_PLATE)
            drawInset(canvas, drawable, size)
        }
    }

    private fun drawInset(canvas: Canvas, drawable: Drawable, size: Int) {
        val inset = (size * LEGACY_INSET).roundToInt()
        drawable.setBounds(inset, inset, size - inset, size - inset)
        drawable.draw(canvas)
    }

    /**
     * A Wallpaper icon: the plate, then the app's monochrome layer, a glyph generated from its
     * artwork, or the fallback, in [IconStyle.glyph]. Gives the filter to stamp with when the
     * fallback is a duotone of the artwork instead.
     */
    private fun drawGlyph(canvas: Canvas, drawable: Drawable, size: Int, style: IconStyle, analysis: Analysis): ColorFilter? {
        val monochrome = (drawable as? AdaptiveIconDrawable)?.monochrome
        when {
            analysis.path == GlyphPath.Native && monochrome != null -> {
                drawPlate(canvas, size, style)
                val layer = layerSide(size)
                drawMonochrome(canvas, monochrome, style.glyph, (size - layer) / 2, layer)
            }
            analysis.path == GlyphPath.Generated || FALLBACK_ANCHORED -> {
                val source = maskSource(drawable, size * MASK_SUPERSAMPLE, analysis.tile)
                drawPlate(canvas, size, style)
                val alpha = if (analysis.path == GlyphPath.Generated) {
                    applyMask(source.pixels, analysis.params, CURVE)
                } else {
                    applyFallback(source.pixels, analysis.params)
                }
                val glyph = Paint(Paint.FILTER_BITMAP_FLAG).apply { color = style.glyph }
                // The mask covers the whole source; place it so its visible part fills the square.
                val scale = size.toFloat() / source.visible
                val offset = (size - source.side * scale) / 2f
                val where = RectF(offset, offset, offset + source.side * scale, offset + source.side * scale)
                val mask = alphaBitmap(source, alpha)
                canvas.drawBitmap(mask, null, where, glyph)
                mask.recycle()
            }
            else -> {
                drawArtwork(canvas, drawable, size)
                return duotone(style)
            }
        }
        return null
    }

    private fun drawPlate(canvas: Canvas, size: Int, style: IconStyle) {
        val plate = Paint().apply {
            shader = LinearGradient(0f, 0f, size * 0.36f, size.toFloat(), style.plateTop, style.plateBottom, Shader.TileMode.CLAMP)
        }
        canvas.drawRect(0f, 0f, size.toFloat(), size.toFloat(), plate)
    }

    /**
     * A monochrome layer in [tint], [side] across with its corner at [offset] on both axes. The
     * layer is laid out at the size it was designed for and scaled by the canvas: one built with
     * fixed dp insets (Google Drive's) shrinks to nothing when given smaller bounds, so it would
     * measure as empty at the analysis size and vanish from a folder mini.
     */
    private fun drawMonochrome(canvas: Canvas, layer: Drawable, tint: Int, offset: Int, side: Int) {
        val designed = (LAYER_DP * densityDpi / 160f).roundToInt()
        canvas.save()
        canvas.translate(offset.toFloat(), offset.toFloat())
        canvas.scale(side.toFloat() / designed, side.toFloat() / designed)
        layer.mutate().apply {
            setTint(tint)
            setBounds(0, 0, designed, designed)
            draw(canvas)
        }
        canvas.restore()
    }

    /** Reads [drawable] once at [ANALYSIS_SIZE] under [shape]: which glyph it gets and how that glyph is made. */
    private fun analysisOf(drawable: Drawable, shape: IconShape): Analysis {
        val regions = regionsFor(shape)
        val adaptive = drawable as? AdaptiveIconDrawable
        var tile = false
        val params = if (adaptive != null) {
            val source = maskSource(drawable, ANALYSIS_SIZE, tile = false)
            analyse(source.pixels, source.side, source.side, regions.layer)
        } else {
            // A legacy icon that carries its own tile is read without the launcher's plate, with
            // the tile as its background. A tile with nothing usable on it is a plain logo.
            val alone = maskSource(drawable, ANALYSIS_SIZE, tile = true)
            val onTile = tileRing(alone.pixels, alone.side, alone.side)
                ?.let { analyse(alone.pixels, alone.side, alone.side, Regions(it, regions.shape)) }
            if (onTile?.usable == true) {
                tile = true
                onTile
            } else {
                val composed = maskSource(drawable, ANALYSIS_SIZE, tile = false)
                analyse(composed.pixels, composed.side, composed.side, regions.composed)
            }
        }
        val native = adaptive?.monochrome?.let { layerInk(it, regions) }
        val path = when {
            native != null && nativeUsable(native.coverage) -> GlyphPath.Native
            params.usable -> GlyphPath.Generated
            else -> GlyphPath.Fallback
        }
        return Analysis(tile, params, path)
    }

    private fun regionsFor(shape: IconShape): ShapeRegions = regions.getOrPut(shape) {
        val mask = shapeMask(shape, ANALYSIS_SIZE)
        ShapeRegions(mask, layerRegions(layerSide(ANALYSIS_SIZE), mask), composedRegions(ANALYSIS_SIZE, mask))
    }

    /** [shape] as a row-by-row mask over a [size] square. */
    private fun shapeMask(shape: IconShape, size: Int): BooleanArray {
        val bitmap = Bitmap.createBitmap(size, size, Bitmap.Config.ARGB_8888)
        Canvas(bitmap).drawPath(shape.path(size.toFloat()), Paint(Paint.ANTI_ALIAS_FLAG).apply { color = Color.WHITE })
        val pixels = pixelsOf(bitmap)
        return BooleanArray(pixels.size) { (pixels[it] ushr 24) > 127 }
    }

    /** How much of the icon's shape a monochrome layer inks, at the analysis size. */
    private fun layerInk(layer: Drawable, regions: ShapeRegions): Ink {
        val side = layerSide(ANALYSIS_SIZE)
        val bitmap = Bitmap.createBitmap(side, side, Bitmap.Config.ARGB_8888)
        drawMonochrome(Canvas(bitmap), layer, Color.WHITE, 0, side)
        return ink(pixelsOf(bitmap), regions.layer.visible)
    }

    /**
     * What a glyph is read from, at [visible] pixels per icon. An adaptive icon gives its whole
     * layer, flat on black as AOSP draws it, so the part outside the visible icon can say which
     * side is background. A legacy icon has no layer: it gives the square the launcher composes,
     * or with [tile] the icon alone at the same inset, transparent around its tile.
     */
    private fun maskSource(drawable: Drawable, visible: Int, tile: Boolean): MaskSource {
        val adaptive = drawable as? AdaptiveIconDrawable
        val side = if (adaptive != null) layerSide(visible) else visible
        val bitmap = Bitmap.createBitmap(side, side, Bitmap.Config.ARGB_8888)
        val canvas = Canvas(bitmap)
        when {
            adaptive != null -> {
                canvas.drawColor(Color.BLACK)
                for (part in listOf(adaptive.background, adaptive.foreground)) {
                    part?.setBounds(0, 0, side, side)
                    part?.draw(canvas)
                }
            }
            tile -> drawInset(canvas, drawable, side)
            else -> drawArtwork(canvas, drawable, side)
        }
        return MaskSource(pixelsOf(bitmap), side, visible)
    }

    /** The pixels of a square [bitmap], which is recycled. */
    private fun pixelsOf(bitmap: Bitmap): IntArray {
        val side = bitmap.width
        val pixels = IntArray(side * side)
        bitmap.getPixels(pixels, 0, side, 0, 0, side, side)
        bitmap.recycle()
        return pixels
    }

    private fun alphaBitmap(source: MaskSource, alpha: ByteArray): Bitmap {
        val bitmap = Bitmap.createBitmap(source.side, source.side, Bitmap.Config.ALPHA_8)
        if (bitmap.rowBytes == source.side) {
            bitmap.copyPixelsFromBuffer(ByteBuffer.wrap(alpha))
        } else {
            // Rows padded beyond the width: copy row by row into a padded buffer.
            val padded = ByteArray(bitmap.rowBytes * source.side)
            for (y in 0 until source.side) System.arraycopy(alpha, y * source.side, padded, y * bitmap.rowBytes, source.side)
            bitmap.copyPixelsFromBuffer(ByteBuffer.wrap(padded))
        }
        return bitmap
    }

    /** Brightness mapped from the darker of the plate and glyph to the lighter. */
    private fun duotone(style: IconStyle): ColorFilter {
        val plateIsDark = luma(style.plateTop) <= luma(style.glyph)
        val dark = if (plateIsDark) style.plateTop else style.glyph
        val light = if (plateIsDark) style.glyph else style.plateTop
        return ColorMatrixColorFilter(duotoneMatrix(dark, light))
    }

    private data class Key(val app: String, val shape: IconShape, val sizePx: Int, val style: IconStyle)

    private data class Place(val app: String, val shape: IconShape, val sizePx: Int)

    private class Held(val style: IconStyle, val bitmap: ImageBitmap)

    private class ShapeRegions(val shape: BooleanArray, val layer: Regions, val composed: Regions)

    companion object {
        /** Bitmap size relative to the icon it holds. */
        const val BLEED = 1.34f

        private const val TAG = "AevumIcons"

        /** The plate under a legacy icon, and how far the icon is inset on it. */
        private const val LEGACY_PLATE = 0xFFF1F3F6.toInt()
        private const val LEGACY_INSET = 0.17f

        /** The size an adaptive icon's layers are designed at, in dp. */
        private const val LAYER_DP = 108

        /**
         * A generated glyph is made at this multiple of the output size and scaled down, so the
         * steep curve still leaves smooth edges instead of stair steps.
         */
        private const val MASK_SUPERSAMPLE = 2

        /**
         * The cache's starting budget in bytes, and how far [prewarm] may grow it. Bitmaps live in
         * native memory, so this is not bounded by the Java heap; 384 MB holds two styles of 400
         * apps at the largest icon size on a 3.5x screen.
         */
        private const val MIN_BYTES = 32 * 1024 * 1024
        private const val MAX_BYTES = 384 * 1024 * 1024

        /** Room beyond the prewarmed icons, for the other sizes: search rows, the drawer's, folder minis. */
        private const val SPARE_BYTES = 48L * 1024 * 1024
    }
}

private fun layerSide(visible: Int) = (visible * LAYER_SCALE).roundToInt()

/**
 * Whether the app [key] (an [AppEntry.key], "package/Activity#serial") belongs to [packageName] in
 * the profile [serial]. A package whose name begins another's ("com.foo", "com.foobar") is not it.
 */
internal fun ownedBy(key: String, packageName: String, serial: Long): Boolean =
    key.startsWith("$packageName/") && key.endsWith("#$serial")

/** How an icon gets its Wallpaper glyph. */
private enum class GlyphPath {
    /** The app's own monochrome layer, tinted. */
    Native,
    /** A mask generated from the artwork. */
    Generated,
    /** The generated mask was unusable: the artwork's difference from its background instead. */
    Fallback,
}

/** What was decided about one app's icon, once, at [ANALYSIS_SIZE]. */
private class Analysis(
    /** A legacy icon that carries its own tile: the glyph is read from the icon alone, without the tile. */
    val tile: Boolean,
    val params: MaskParams,
    val path: GlyphPath,
) {
    override fun toString() = "$path\ttile=$tile\t$params"
}

/**
 * The artwork a glyph is made from, [side] across, of which the visible icon is the centred
 * [visible]: an adaptive icon's whole layer on black, a legacy icon composed on the launcher's
 * plate, or a legacy tile on its own with transparency around it.
 */
private class MaskSource(val pixels: IntArray, val side: Int, val visible: Int)
