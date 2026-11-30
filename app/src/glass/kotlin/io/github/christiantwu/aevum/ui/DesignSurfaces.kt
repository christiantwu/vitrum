package io.github.christiantwu.aevum.ui

import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.shape.CornerBasedShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.runtime.Composable
import androidx.compose.runtime.compositionLocalOf
import androidx.compose.runtime.getValue
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.GraphicsLayerScope
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.Shape
import androidx.compose.ui.graphics.drawscope.DrawScope
import androidx.compose.ui.graphics.drawscope.scale
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalWindowInfo
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.IntSize
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.kyant.backdrop.Backdrop
import com.kyant.backdrop.backdrops.rememberCanvasBackdrop
import com.kyant.backdrop.drawBackdrop
import com.kyant.backdrop.effects.blur
import com.kyant.backdrop.effects.lens
import com.kyant.backdrop.effects.vibrancy
import io.github.christiantwu.aevum.LocalAevum
import kotlin.math.roundToInt

// Vitrum's surfaces: liquid glass that blurs and refracts what is behind it.

/** What glass panels refract. Null outside the glass skin, and inside the scene glass draws. */
val LocalGlassBackdrop = compositionLocalOf<Backdrop?> { null }

/**
 * The wallpaper alone, for glass that only ever sits over the wallpaper (the dock). Glass redoes
 * its blur and refraction whenever what it looks through changes; the whole scene changes on every
 * frame of a page swipe or a feed scroll, but the wallpaper does not.
 */
val LocalWallpaperBackdrop = compositionLocalOf<Backdrop?> { null }

/**
 * A panel: glass that blurs, refracts and highlights what is behind it, tinted with [tint]; without
 * a backdrop to refract (no Aevum-owned wallpaper) a quiet translucent plate. [color] and
 * [elevation] are Material You's; they do nothing here.
 *
 * Anything that moves or fades the panel goes in [layerBlock] rather than an outer graphicsLayer:
 * glass has to know its own transform to keep the refracted image registered with the scene.
 */
@Composable
fun Modifier.panel(
    shape: CornerBasedShape,
    color: Color = skin.card,
    elevation: Dp = 14.dp,
    blur: Dp = 6.dp,
    refraction: Boolean = true,
    tint: Color = Color.White.copy(alpha = 0.10f),
    layerBlock: (GraphicsLayerScope.() -> Unit)? = null,
): Modifier = glassPanel(shape, blur, refraction, tint, layerBlock, source = null)

@Composable
private fun Modifier.glassPanel(
    shape: CornerBasedShape,
    blur: Dp,
    refraction: Boolean,
    tint: Color,
    layerBlock: (GraphicsLayerScope.() -> Unit)?,
    /** What this glass looks through; the whole scene unless the caller knows better. */
    source: Backdrop?,
): Modifier {
    val backdrop = source ?: LocalGlassBackdrop.current
    // The user's frosted-to-clear setting scales how much every glass surface tints and blurs.
    val clarity = LocalAevum.current.prefs.glassClarity
    val tintScale = glassTintScale(clarity)
    val surfaceTint = tint.copy(alpha = (tint.alpha * tintScale).coerceAtMost(0.85f))
    val blurRadius = blur * glassBlurScale(clarity)
    return if (backdrop != null) {
        drawBackdrop(
            backdrop = backdrop,
            shape = { shape },
            effects = {
                vibrancy()
                if (blurRadius > 0.5.dp) blur(blurRadius.toPx())
                if (refraction) lens(14.dp.toPx(), 26.dp.toPx())
            },
            layerBlock = layerBlock,
            onDrawSurface = { drawRect(surfaceTint) },
        )
    } else {
        (if (layerBlock != null) graphicsLayer(layerBlock) else this)
            .clip(shape)
            .background(Color(0xFF1B1F26).copy(alpha = (0.66f * tintScale).coerceIn(0.12f, 0.95f)))
            .border(0.5.dp, Color.White.copy(alpha = 0.14f), shape)
    }
}

/**
 * The dock's plate: glass. Only wallpaper is ever behind the dock: looking at that alone, it never
 * has to redo its glass while pages slide or the feed scrolls.
 */
@Composable
internal fun Modifier.dockPlate(layerBlock: GraphicsLayerScope.() -> Unit): Modifier = glassPanel(
    RoundedCornerShape(34.dp),
    blur = 4.dp,
    refraction = true,
    tint = Color.White.copy(alpha = 0.10f),
    layerBlock = layerBlock,
    source = LocalWallpaperBackdrop.current,
)

/**
 * A large sheet of liquid glass (the launcher, the widget picker). A live blur of the whole screen
 * would cost tens of milliseconds a frame, so it looks through the wallpaper blurred once, ahead of
 * time, drawn exactly where the real one is; on top of that it is real glass: it refracts along its
 * edges, catches light on its rim, and is tinted. How frosted it is follows the transparency
 * setting, but it never turns fully clear.
 *
 * [top] is where the sheet's top edge is on screen, in pixels, read at draw time so the picture
 * behind stays registered while the sheet moves.
 */
@Composable
fun Modifier.frostedGlass(
    shape: CornerBasedShape,
    frosted: ImageBitmap,
    top: () -> Float,
    layerBlock: (GraphicsLayerScope.() -> Unit)? = null,
    /** Drawn over the wallpaper, given the sheet's top: something else the glass should show. */
    extra: (DrawScope.(Float) -> Unit)? = null,
): Modifier {
    val env = LocalAevum.current
    val more = rememberUpdatedState(extra)
    val clarity = env.prefs.glassClarity
    val sharp by env.wallpaper.bitmap.collectAsStateWithLifecycle()
    val window = LocalWindowInfo.current.containerSize
    val frostAlpha = if (clarity <= 0.5f) 1f else 1f - 0.55f * ((clarity - 0.5f) / 0.5f)
    val tint = Color.Black.copy(alpha = (0.22f * glassTintScale(clarity)).coerceIn(0.08f, 0.7f))
    val behind = rememberCanvasBackdrop {
        // The wallpaper fills the window, cropped; this draws in the sheet's own coordinates.
        val dy = top()
        fun place(image: ImageBitmap, alpha: Float) {
            val scale = maxOf(window.width.toFloat() / image.width, window.height.toFloat() / image.height)
            val w = image.width * scale
            val h = image.height * scale
            drawImage(
                image,
                dstOffset = IntOffset(((window.width - w) / 2f).roundToInt(), ((window.height - h) / 2f - dy).roundToInt()),
                dstSize = IntSize(w.roundToInt(), h.roundToInt()),
                alpha = alpha,
            )
        }
        sharp?.let { place(it, 1f) }
        place(frosted, frostAlpha)
        more.value?.invoke(this, dy)
    }
    return drawBackdrop(
        backdrop = behind,
        shape = { shape },
        effects = {
            vibrancy()
            lens(22.dp.toPx(), 44.dp.toPx())
        },
        layerBlock = layerBlock,
        onDrawSurface = { drawRect(tint) },
    )
}

/** Press a surface in: on glass, just its fill. */
fun Modifier.well(shape: Shape, color: Color, skin: Skin): Modifier = clip(shape).background(color)

/** A large folder's plate: lensed glass ([lensedPlate]), lightly tinted. */
@Composable
fun Modifier.folderPlate(shape: CornerBasedShape, elevation: Dp = 8.dp): Modifier {
    val tint = Color.White.copy(alpha = (0.12f * glassTintScale(LocalAevum.current.prefs.glassClarity)).coerceIn(0.02f, 0.34f))
    return lensedPlate(shape = { shape }, tint = { tint })
}

/**
 * The background of a full-screen sheet: the skin's surface colour, and the pre-blurred wallpaper
 * over it when there is one.
 */
@Composable
fun SheetBackdrop(frosted: ImageBitmap?, dim: Float = 0.40f) {
    Box(Modifier.fillMaxSize().background(skin.surface))
    if (frosted != null) {
        Image(frosted, contentDescription = null, modifier = Modifier.fillMaxSize(), contentScale = ContentScale.Crop)
        Box(Modifier.fillMaxSize().background(Color.Black.copy(alpha = dim)))
    }
}
