package io.github.christiantwu.aevum.ui

import androidx.compose.foundation.Image
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.ProvidedValue
import androidx.compose.runtime.Stable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.runtime.snapshotFlow
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.IntSize
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.kyant.backdrop.Backdrop
import com.kyant.backdrop.backdrops.LayerBackdrop
import com.kyant.backdrop.backdrops.layerBackdrop
import com.kyant.backdrop.backdrops.rememberCanvasBackdrop
import com.kyant.backdrop.backdrops.rememberCombinedBackdrop
import com.kyant.backdrop.backdrops.rememberLayerBackdrop
import io.github.christiantwu.aevum.LocalAevum
import io.github.christiantwu.aevum.data.Prefs
import kotlin.math.max
import kotlin.math.roundToInt

// Vitrum's home screen: glass refracts the wallpaper and the scene, search springs out of the
// camera, and the left page frosts the wallpaper.

internal fun RevealState.useSearchMotion() {
    // The glass search morphs out of the camera and back into it, or grows as it comes down as
    // one panel: give either time to be seen.
    stiffness = 170f
    // Glass search bounces as it arrives and stretches if you keep pulling, like the iPhone's.
    // Springy enough for one clear bounce past rest, damped enough that there is no second.
    damping = 0.68f
    stretch = 0.32f
}

/** The wallpaper Vitrum set, blurred once: under its sheets and its left page. */
@Composable
internal fun rememberFrostedWallpaper(): ImageBitmap? {
    val frosted by LocalAevum.current.wallpaper.frosted.collectAsStateWithLifecycle()
    return frosted
}

/** What the home screen's glass looks through: the wallpaper, the scene over it, and both with search's dim. */
@Stable
internal class HomeGlass(
    /** Live glass needs pixels to refract, which only an Aevum-owned wallpaper provides. */
    val on: Boolean,
    val wallpaper: LayerBackdrop,
    val scene: LayerBackdrop,
    val all: Backdrop,
    /** The studio's carousel picture while the preview shows one (not in Home settings), for the lensed plates. */
    val candidate: () -> ImageBitmap?,
)

/**
 * [studio] puts the picture its carousel is on into the wallpaper the glass looks through, so the
 * dock and the folders in its small home screen show what that picture would look like under them.
 */
@Composable
internal fun rememberHomeGlass(wallpaper: ImageBitmap?, search: RevealState, studio: StudioState): HomeGlass {
    // Wallpaper pixels live ONLY inside wallpaperBackdrop's offscreen layer (never drawn onto the
    // Activity window), so the real Android system wallpaper always shows through seamlessly with
    // zero crop/zoom shift during swipe-home transitions.
    val wallpaperNow = rememberUpdatedState(wallpaper)
    val wallpaperBackdrop = rememberLayerBackdrop {
        val img = wallpaperNow.value ?: return@rememberLayerBackdrop
        val scale = maxOf(size.width / img.width, size.height / img.height)
        val w = img.width * scale
        val h = img.height * scale
        drawImage(
            img,
            dstOffset = IntOffset(((size.width - w) / 2f).roundToInt(), ((size.height - h) / 2f).roundToInt()),
            dstSize = IntSize(w.roundToInt(), h.roundToInt()),
        )
        // As the preview draws it, fading with it. Asked first whether there is one, so that with
        // none this is recorded once, as it always was, and not again for every frame of the
        // studio's sheet growing.
        if (studio.showsCandidate) drawStudioCandidate(studio, 1f - studio.grow)
    }
    val sceneBackdrop = rememberLayerBackdrop()
    // Dimming for glass search lives in its own 1-rect canvas backdrop rather than inside
    // sceneBackdrop, so pulling search down never re-records the static Workspace.
    val searchDimBackdrop = rememberCanvasBackdrop {
        val dim = 0.35f * search.progress.coerceIn(0f, 1f)
        if (dim > 0f) drawRect(Color.Black, alpha = dim)
    }
    val all = rememberCombinedBackdrop(wallpaperBackdrop, sceneBackdrop, searchDimBackdrop)
    // One function for the screen's life, whatever the wallpaper: it is provided over everything,
    // and handing down a new one would rebuild the whole home screen. Home settings gives the
    // preview and the dock back their own wallpaper, so the glass in it lets go of the carousel's
    // picture too; that is asked of the tap, not of the sheet's height, so the plates redraw once
    // each way rather than on every frame of the growing.
    val candidate = remember(studio) { { studio.candidate.takeIf { !studio.inSettings } } }
    val on = wallpaper != null
    return remember(on, wallpaperBackdrop, sceneBackdrop, all, candidate) {
        HomeGlass(on, wallpaperBackdrop, sceneBackdrop, all, candidate)
    }
}

/** What glass panels on the home screen refract, while there is a wallpaper to refract. */
internal fun homeGlassLocals(glass: HomeGlass): Array<ProvidedValue<*>> = arrayOf(
    LocalGlassBackdrop provides (if (glass.on) glass.all else null),
    LocalWallpaperBackdrop provides (if (glass.on) glass.wallpaper else null),
    LocalLensCandidate provides glass.candidate,
)

/** The scene: everything glass can see through to, on top of the wallpaper. */
@Composable
internal fun HomeScene(glass: HomeGlass, overlayOpen: Boolean, content: @Composable () -> Unit) {
    // Offscreen wallpaper backdrop only: draws nothing onto the window, so the real system
    // wallpaper shows cleanly behind the transparent Activity while glass panels still refract it.
    if (glass.on) {
        Box(Modifier.fillMaxSize().layerBackdrop(glass.wallpaper))
    }
    Box(
        Modifier
            .fillMaxSize()
            .then(if (glass.on && overlayOpen) Modifier.layerBackdrop(glass.scene) else Modifier),
    ) {
        // Nothing inside the scene may be glass: the scene is what glass draws, so a glass
        // panel in here would contain itself and the renderer would recurse until it died.
        CompositionLocalProvider(LocalGlassBackdrop provides null, content = content)
    }
}

/**
 * Without an owned wallpaper there are no pixels to refract, so ask the compositor to blur
 * whatever is behind the window instead, as the launcher rises.
 */
@Composable
internal fun WindowBlurEffect(hasWallpaper: Boolean, drawer: RevealState, onWindowBlur: (Int) -> Unit) {
    val env = LocalAevum.current
    val density = LocalDensity.current
    LaunchedEffect(hasWallpaper) {
        if (hasWallpaper) {
            onWindowBlur(0)
        } else {
            val maxRadius = with(density) { 40.dp.toPx() }
            snapshotFlow { (drawer.progress.coerceIn(0f, 1f) * maxRadius * glassBlurScale(env.prefs.glassClarity)).roundToInt() }
                .collect { onWindowBlur(it) }
        }
    }
}

/** What rises behind the left page: the frosted wallpaper, dimmed. */
@Composable
internal fun FeedRevealBackdrop(frost: ImageBitmap?, feedReveal: () -> Float) {
    // Search leaves the wallpaper sharp, as on the iPhone; only the left page frosts it.
    frost?.let {
        Image(
            it,
            contentDescription = null,
            modifier = Modifier.fillMaxSize().graphicsLayer { alpha = feedReveal().coerceIn(0f, 1f) },
            contentScale = ContentScale.Crop,
        )
    }
    Box(
        Modifier
            .fillMaxSize()
            .drawBehind {
                val dim = 0.26f * feedReveal()
                if (dim > 0f) drawRect(Color.Black, alpha = dim)
            },
    )
}

/** Glass keeps the page where it is under search. */
internal fun homeScaleUnderSearch(search: Float): Float = 1f

/** How far the home screen dims under search (0.35, as search's own glass) and the rising launcher. */
internal fun homeDimAlpha(search: Float, drawer: Float, skin: Skin): Float = max(0.35f * search, 0.18f * drawer)

/** How clear the glass is changes how the home screen looks. */
internal fun homeLookKey(prefs: Prefs): Any = prefs.glassClarity
