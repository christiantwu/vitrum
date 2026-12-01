package io.github.christiantwu.aevum.ui

import android.graphics.RuntimeShader
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.CornerBasedShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.runtime.staticCompositionLocalOf
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.ShaderBrush
import androidx.compose.ui.graphics.asAndroidBitmap
import androidx.compose.ui.graphics.drawOutline
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.drawscope.scale
import androidx.compose.ui.layout.LayoutCoordinates
import androidx.compose.ui.layout.onGloballyPositioned
import androidx.compose.ui.layout.positionInWindow
import androidx.compose.ui.platform.LocalWindowInfo
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.kyant.backdrop.effects.blur
import com.kyant.backdrop.effects.lens
import io.github.christiantwu.aevum.LocalAevum
import io.github.christiantwu.aevum.icons.IconShape

// Lensed glass for folders, category cards and the small folder plates, and how the transparency
// setting scales every glass surface.

/** How much a glass tint is strengthened (frosted) or thinned (clear); 1 at the standard look. */
fun glassTintScale(clarity: Float): Float =
    if (clarity <= 0.5f) 2.4f + (1f - 2.4f) * (clarity / 0.5f) else 1f + (0.15f - 1f) * ((clarity - 0.5f) / 0.5f)

/** The same for blur: twice as soft when frosted, a fifth when clear. */
fun glassBlurScale(clarity: Float): Float =
    if (clarity <= 0.5f) 2f + (1f - 2f) * (clarity / 0.5f) else 1f + (0.2f - 1f) * ((clarity - 0.5f) / 0.5f)

/**
 * The picture the studio's carousel is on, while its preview shows one, for [lensedPlate] to look
 * through in place of the wallpaper. Asked for while drawing, so a new picture redraws the plates
 * and rebuilds nothing.
 */
val LocalLensCandidate = staticCompositionLocalOf<() -> ImageBitmap?> { { null } }

/**
 * Liquid glass for folders and category cards, drawn in a single pass: a shader samples the
 * wallpaper (sharp, under the blurred copy, as the launcher's sheet does) exactly where it is
 * behind this plate, and bends it near the edges as a lens would. No offscreen layer and no image
 * filter, so it costs what drawing a picture costs, and a launcher full of them can move, scroll
 * and resize every frame. (An image-filter lens on every card re-ran a dozen filters per frame.)
 *
 * [shape] and [tint] are read while drawing, so an animated plate never recomposes. The lens bends
 * along a rounded rectangle; clip to anything else before this.
 */
@Composable
fun Modifier.lensedPlate(
    shape: () -> CornerBasedShape,
    tint: () -> Color,
    refraction: Dp = 12.dp,
    depth: Dp = 20.dp,
    /** Black laid over the picture before [tint], for glass over a dimmed screen (search). */
    dim: () -> Float = { 0f },
): Modifier {
    val env = LocalAevum.current
    val sharp by env.wallpaper.bitmap.collectAsStateWithLifecycle()
    val frosted by env.wallpaper.frosted.collectAsStateWithLifecycle()
    val clarity = env.prefs.glassClarity
    val window = LocalWindowInfo.current.containerSize
    val candidate = LocalLensCandidate.current
    val spot = remember { PlateSpot() }
    // As the launcher's sheet: the sharp wallpaper under the blurred one, more of it as it clears.
    val frostAlpha = if (clarity <= 0.5f) 1f else 1f - 0.55f * ((clarity - 0.5f) / 0.5f)
    val lens = remember(sharp, frosted, window) {
        val s = sharp
        val f = frosted
        if (s == null || f == null || window.width <= 0) {
            null
        } else {
            // A shader the GPU's compiler refuses would otherwise take the home screen down with it.
            runCatching { LensPaint.obtain(s, f, window.width, window.height) }
                .onFailure { android.util.Log.w("VitrumLens", "lens shader unavailable", it) }
                .getOrNull()
        }
    }
    if (lens == null) {
        // No wallpaper of Aevum's to look through: a plain dark plate.
        val plain = Color(0xFF1B1F26).copy(alpha = (0.56f * glassTintScale(clarity)).coerceIn(0.10f, 0.88f))
        return drawBehind {
            drawOutline(shape().createOutline(size, layoutDirection, this), plain)
            drawOutline(shape().createOutline(size, layoutDirection, this), PlateRim, style = Stroke(1.dp.toPx()))
        }
    }
    return this
        // Moved (a page turning, the launcher sliding or scrolling, a zoom): draw again, so the
        // wallpaper in it stays put while the plate moves over it. Cheap: one shaded shape.
        .onGloballyPositioned {
            spot.coordinates = it
            spot.moves++
        }
        .drawBehind {
            spot.moves
            val coords = spot.coordinates?.takeIf { it.isAttached }
            val origin = coords?.positionInWindow() ?: Offset.Zero
            // A layer above may scale the plate (search's panel zooms in; a lifted folder grows):
            // what is drawn at a local point lands that much further out, so sample from there.
            val far = coords?.localToWindow(Offset(size.width, size.height))
            val scaleX = if (far != null && size.width > 0f) (far.x - origin.x) / size.width else 1f
            val scaleY = if (far != null && size.height > 0f) (far.y - origin.y) / size.height else 1f
            val plate = shape()
            val outline = plate.createOutline(size, layoutDirection, this)
            val radius = plate.topStart.toPx(size, this).coerceAtMost(size.minDimension / 2f)
            val band = refraction.toPx().coerceAtMost(size.minDimension * 0.25f)
            val bend = depth.toPx().coerceAtMost(size.minDimension * 0.35f)
            // While the studio's preview shows a picture from its carousel, that picture stands in
            // for both copies of the wallpaper. It takes over at once rather than with the
            // preview's fade, which would take two lenses a plate.
            val paint = candidate()?.let { LensPaint.forPicture(it, window.width, window.height) } ?: lens
            paint.set(size.width, size.height, radius, band, bend, origin.x, origin.y, scaleX, scaleY, frostAlpha)
            drawOutline(outline, paint.brush)
            val shade = dim()
            if (shade > 0f) drawOutline(outline, Color.Black.copy(alpha = shade.coerceIn(0f, 1f)))
            drawOutline(outline, tint())
            drawOutline(outline, PlateRim, style = Stroke(1.dp.toPx()))
        }
}

/**
 * The lens shader and the wallpaper it samples. The pictures are mapped to window pixels once
 * (cropped to fill the window, centred, as everywhere else); each draw only moves the plate.
 *
 * One is shared by every plate: each sets its own uniforms just before it draws, and Android takes
 * a copy of them as the draw is recorded, so plates never see each other's. Compiling the shader
 * once instead of per plate keeps a screen of new folders from stalling a frame.
 */
private class LensPaint private constructor(
    private val sharp: ImageBitmap,
    private val frosted: ImageBitmap,
    private val windowWidth: Int,
    private val windowHeight: Int,
) {
    companion object {
        private var shared: LensPaint? = null

        /**
         * The one for the studio's carousel picture, kept apart from [shared]: a plate composed
         * while it is showing must still find the wallpaper's ready, not compile it again.
         */
        private var picture: LensPaint? = null

        /** Drawing happens on the main thread only, so one cached instance needs no locking. */
        fun obtain(sharp: ImageBitmap, frosted: ImageBitmap, windowWidth: Int, windowHeight: Int): LensPaint {
            shared?.let {
                if (it.sharp === sharp && it.frosted === frosted && it.windowWidth == windowWidth && it.windowHeight == windowHeight) return it
            }
            return LensPaint(sharp, frosted, windowWidth, windowHeight).also { shared = it }
        }

        /**
         * One with [image] standing in for both copies, or null if the shader cannot be had. Every
         * plate asks for it as it draws; the first to draw with a new picture makes it.
         */
        fun forPicture(image: ImageBitmap, windowWidth: Int, windowHeight: Int): LensPaint? {
            picture?.let {
                if (it.sharp === image && it.windowWidth == windowWidth && it.windowHeight == windowHeight) return it
            }
            return runCatching { LensPaint(image, image, windowWidth, windowHeight) }.getOrNull()?.also { picture = it }
        }
    }

    private val shader = RuntimeShader(LENS_SHADER)
    val brush = ShaderBrush(shader)

    init {
        shader.setInputShader("sharp", fill(sharp.asAndroidBitmap(), windowWidth, windowHeight))
        shader.setInputShader("frost", fill(frosted.asAndroidBitmap(), windowWidth, windowHeight))
    }

    fun set(
        width: Float,
        height: Float,
        radius: Float,
        band: Float,
        bend: Float,
        x: Float,
        y: Float,
        scaleX: Float,
        scaleY: Float,
        frostAlpha: Float,
    ) {
        shader.setFloatUniform("size", width, height)
        shader.setFloatUniform("radius", radius)
        shader.setFloatUniform("band", band.coerceAtLeast(1f))
        shader.setFloatUniform("bend", bend)
        shader.setFloatUniform("origin", x, y)
        shader.setFloatUniform("scale", scaleX, scaleY)
        shader.setFloatUniform("frostAlpha", frostAlpha)
    }

    private fun fill(bitmap: android.graphics.Bitmap, w: Int, h: Int): android.graphics.Shader {
        val scale = maxOf(w.toFloat() / bitmap.width, h.toFloat() / bitmap.height)
        val matrix = android.graphics.Matrix().apply {
            setScale(scale, scale)
            postTranslate((w - bitmap.width * scale) / 2f, (h - bitmap.height * scale) / 2f)
        }
        return android.graphics.BitmapShader(bitmap, android.graphics.Shader.TileMode.CLAMP, android.graphics.Shader.TileMode.CLAMP)
            .apply {
                // As an input to a RuntimeShader the default is nearest-neighbour: the blurred copy
                // (an eighth of the size, enlarged) would show as a mosaic.
                filterMode = android.graphics.BitmapShader.FILTER_MODE_LINEAR
                setLocalMatrix(matrix)
            }
    }
}

/**
 * Samples the wallpaper behind a rounded rectangle of [size] at [origin] (window pixels), drawn
 * [scale] times larger on screen by any layers above it: in the
 * middle as it is, and within [band] of the edge pulled in from further inside, by up to [bend]
 * at the very edge along a circular profile, as the rim of a slab of glass bends what is behind it.
 * The blurred wallpaper lies over the sharp one at [frostAlpha], and colour is lifted a little.
 */
private const val LENS_SHADER = """
uniform shader sharp;
uniform shader frost;
uniform float2 size;
uniform float radius;
uniform float band;
uniform float bend;
uniform float2 origin;
uniform float2 scale;
uniform float frostAlpha;

float box(float2 p, float2 b, float r) {
    float2 q = abs(p) - b + r;
    return min(max(q.x, q.y), 0.0) + length(max(q, 0.0)) - r;
}

half4 main(float2 coord) {
    float2 h = size * 0.5;
    float2 p = coord - h;
    float d = box(p, h, radius);
    float inside = -d;
    float2 at = coord;
    if (inside < band) {
        float e = 0.75;
        float2 n = float2(
            box(p + float2(e, 0.0), h, radius) - box(p - float2(e, 0.0), h, radius),
            box(p + float2(0.0, e), h, radius) - box(p - float2(0.0, e), h, radius));
        float len = length(n);
        if (len > 0.0001) {
            n /= len;
            float t = clamp(1.0 - inside / band, 0.0, 1.0);
            float k = 1.0 - sqrt(max(1.0 - t * t, 0.0));
            at = coord - n * k * bend;
        }
    }
    float2 w = origin + at * scale;
    half4 c = mix(sharp.eval(w), frost.eval(w), half(frostAlpha));
    half l = dot(c.rgb, half3(0.299, 0.587, 0.114));
    c.rgb = clamp(mix(half3(l), c.rgb, 1.25), 0.0, 1.0);
    return half4(c.rgb, 1.0);
}
"""

/** Where a [lensedPlate] is on screen, and a count bumped whenever that changes, to redraw it. */
private class PlateSpot {
    var coordinates: LayoutCoordinates? = null
    var moves by mutableIntStateOf(0)
}

/** The rounded rectangle nearest each icon shape, for a lens, which knows no other shape. */
fun IconShape.lensShape(): CornerBasedShape = when (this) {
    IconShape.Circle -> CircleShape
    IconShape.Squircle -> RoundedCornerShape(30)
    IconShape.Rounded -> RoundedCornerShape(22)
    IconShape.Teardrop -> RoundedCornerShape(40)
    IconShape.Hexagon -> RoundedCornerShape(34)
    IconShape.Clover -> RoundedCornerShape(40)
    IconShape.Scallop -> RoundedCornerShape(46)
}

/** A rim lit from the top left, as on the dock and the launcher. */
private val PlateRim = Brush.linearGradient(
    0f to Color.White.copy(alpha = 0.55f),
    0.3f to Color.White.copy(alpha = 0.14f),
    0.7f to Color.White.copy(alpha = 0.04f),
    1f to Color.White.copy(alpha = 0.28f),
)
