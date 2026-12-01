package io.github.christiantwu.aevum.ui

import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.LinearEasing
import androidx.compose.animation.core.animate
import androidx.compose.animation.core.spring
import androidx.compose.animation.core.tween
import androidx.compose.runtime.Stable
import androidx.compose.runtime.derivedStateOf
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.runtime.snapshotFlow
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.util.lerp
import io.github.christiantwu.aevum.data.HomeLayout
import io.github.christiantwu.aevum.data.HomeStore
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.CoroutineStart
import kotlinx.coroutines.Job
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.launch

/** The pages of Home settings. [Design] is the one each app fills with its own settings. */
enum class StudioTab { Wallpaper, Layout, Design, More }

/**
 * The studio: a long press on the home screen draws it small, as a live preview, above a sheet of
 * wallpapers, and that sheet grows into Home settings.
 *
 * Two things move. [reveal] brings the sheet up and the home screen down to size; [grow] takes the
 * sheet from wallpapers to settings, which makes it taller and the home screen smaller still.
 * Everything drawn from them ([sheetVisible], [scale], [shiftY], [candidateFade]) changes every
 * frame while they run, so it is for draw and layer blocks only; read in composition it would
 * rebuild the home screen sixty times a second.
 */
@Stable
class StudioState(private val scope: CoroutineScope) {
    /**
     * 0 closed, 1 open; a finger on the sheet moves it directly. It settles without a bounce: the
     * sheet is pinned to the bottom edge and the home screen must never pass full size.
     */
    val reveal = RevealState(scope).apply {
        damping = 1f
        stiffness = 340f
    }

    private val growth = Animatable(0f)

    // Where grow is headed, kept apart from the animation's own target: that one changes only once
    // the animation's coroutine has started, a frame later, and Back pressed in that frame would
    // close the studio instead of going back to the wallpapers.
    private var growTarget by mutableFloatStateOf(0f)

    /** 0 the wallpaper sheet, 1 Home settings. */
    val grow: Float get() = growth.value.coerceIn(0f, 1f)

    /** Home settings is showing, or on its way in. */
    val inSettings: Boolean get() = growTarget >= 0.5f

    /**
     * Anything of the studio is on screen. True until the closing spring has ended, so nothing
     * treats a half-shrunk home screen as one at rest.
     */
    val active: Boolean by derivedStateOf { reveal.progress > 0f || !reveal.settled }

    /** The page of Home settings last looked at; it opens there again. */
    var tab by mutableStateOf(StudioTab.Layout)

    // The window and the sheet, in pixels, written by the sheet whenever it is laid out. Kept here
    // so what draws the home screen small and what moves the sheet work from the same numbers.

    var windowWidth by mutableFloatStateOf(0f)
    var windowHeight by mutableFloatStateOf(0f)

    /** The status bar's height: the small home screen stays clear of it. */
    var topInset by mutableFloatStateOf(0f)

    /** How tall the sheet stands as the wallpaper sheet. */
    var wallpaperHeight by mutableFloatStateOf(0f)

    /** How tall it stands as Home settings, which is also the height it is laid out at. */
    var sheetHeight by mutableFloatStateOf(0f)

    /** Pixels per dp, for the margins around the small home screen. */
    var density by mutableFloatStateOf(1f)

    /** [reveal] as it is drawn: a hard flick can carry the spring a hair past either end. */
    val shown: Float get() = reveal.progress.coerceIn(0f, 1f)

    /** How much of the sheet is above the bottom edge now. */
    val sheetVisible: Float get() = shown * lerp(wallpaperHeight, sheetHeight, grow)

    /** How small the home screen is drawn now: 1 is full size. */
    val scale: Float get() = lerp(1f, lerp(scaleOver(wallpaperHeight), scaleOver(sheetHeight), grow), shown)

    /** How far down its middle has moved from the window's (negative is up). */
    val shiftY: Float get() = lerp(0f, lerp(shiftOver(wallpaperHeight), shiftOver(sheetHeight), grow), shown)

    /**
     * The home screen's size above a sheet standing [sheet] tall; 1 when there is no room to
     * draw it small, or before the window has been measured.
     */
    private fun scaleOver(sheet: Float): Float =
        if (windowWidth <= 0f || windowHeight <= 0f) {
            1f
        } else {
            studioScale(
                windowWidth, windowHeight, topInset, sheet,
                margin = STUDIO_MARGIN * density, side = STUDIO_SIDE * density, minRegion = STUDIO_MIN_REGION * density,
            )
        }

    /** Where it sits above such a sheet; at full size it stays put, under the sheet. */
    private fun shiftOver(sheet: Float): Float =
        if (scaleOver(sheet) < 1f) studioCenterY(windowHeight, topInset, sheet) - windowHeight / 2f else 0f

    // The picture the carousel is on, shown in the preview in place of the wallpaper: what choosing
    // it would look like. One picture fades into the next.

    /** What [candidate] is fading in over; null is the wallpaper itself. */
    var candidateFrom by mutableStateOf<ImageBitmap?>(null)
        private set

    /** The picture to preview; null to show the wallpaper itself. */
    var candidate by mutableStateOf<ImageBitmap?>(null)
        private set

    /** How far [candidate] has taken over from [candidateFrom], 0 to 1. */
    var candidateFade by mutableFloatStateOf(1f)
        private set

    /**
     * Whether a carousel picture is over the wallpaper at all, still fading or not. For draw
     * blocks that should not even look at [grow] while there is none: one that did would be drawn
     * again on every frame of the sheet growing, for nothing.
     */
    val showsCandidate: Boolean get() = candidate != null || (candidateFrom != null && candidateFade < 1f)

    private var fading: Job? = null

    /** Fades the preview over to [image], or back to the wallpaper itself for null. */
    fun showCandidate(image: ImageBitmap?) {
        if (image === candidate) return
        // Swiped on before the last picture was half in: what is on screen is still mostly the one
        // before it, so fade from that. Starting from the newer one would flash it in whole.
        if (candidateFade >= 0.5f) candidateFrom = candidate
        candidate = image
        // Set here, not in the coroutine: a frame drawn before that started would show the new
        // picture whole and then start it again from nothing.
        candidateFade = 0f
        fading?.cancel()
        fading = scope.launch {
            animate(0f, 1f, animationSpec = tween(CANDIDATE_FADE_MS, easing = LinearEasing)) { value, _ -> candidateFade = value }
        }
    }

    // The grid as it was before this visit's first step, and the last layout a step wrote. Stepping
    // from the layout before, not from each result, is what makes a step back an undo: icons a
    // narrower grid pushed aside return to their own cells instead of staying where they landed.

    private var gridBefore: HomeLayout? = null
    private var gridWritten: HomeLayout? = null

    /**
     * Gives the home screen a grid of [columns] by [rows]. Steps within one visit all start from
     * the layout the visit began with, so 4, 3, 4 columns puts every icon back exactly. A layout
     * changed by anything else since the last step is a new beginning.
     */
    fun stepGrid(home: HomeStore, columns: Int, rows: Int) {
        val now = home.layout.value
        val before = gridBefore?.takeIf { gridWritten === now } ?: now
        gridBefore = before
        // The store says how many pages share the screen for this edit; the layout kept from
        // before does not carry it.
        home.update { before.copy(screenPages = it.screenPages).resized(columns, rows) }
        gridWritten = home.layout.value
    }

    private var resting: Job? = null

    /**
     * Brings the studio up on its wallpapers. Called while it is already up (a photo was picked
     * from Home settings), it goes back to the wallpapers where it stands.
     */
    fun open() {
        if (active) showWallpapers() else rest()
        reveal.open()
        // However it ends up closed (Back, a tap outside, a drag that never calls close), put it
        // away then: the next visit starts on the wallpapers, and no picture is held meanwhile.
        if (resting?.isActive != true) {
            resting = scope.launch {
                snapshotFlow { active }.first { !it }
                rest()
            }
        }
    }

    /** Grows the wallpaper sheet into Home settings. */
    fun openSettings() = growTo(1f)

    /** Shrinks Home settings back to the wallpaper sheet. */
    fun showWallpapers() = growTo(0f)

    /**
     * Puts the sheet away at whatever height it has, and the home screen back to full size over
     * its own wallpaper.
     */
    fun close() {
        // A closed studio stays closed: closing it again would mark it busy for a frame, long
        // enough to cut off a drawer or search pull under the finger.
        if (!active) return
        showCandidate(null)
        forgetGrid()
        reveal.close()
    }

    /** Closed at once, with nothing left to animate: the home screen is about to be looked at. */
    fun snapClosed() {
        reveal.snapClosed()
        rest()
    }

    /** What Back does: from Home settings to the wallpapers, from there to closed. */
    fun back() {
        if (inSettings) showWallpapers() else close()
    }

    private fun growTo(target: Float) {
        growTarget = target
        scope.launch { growth.animateTo(target, spring(dampingRatio = 1f, stiffness = 340f, visibilityThreshold = 0.0005f)) }
    }

    private fun forgetGrid() {
        gridBefore = null
        gridWritten = null
    }

    /** Everything back to how a visit starts. */
    private fun rest() {
        growTarget = 0f
        // Undispatched, as the reveal snaps: nothing may be drawn at the old height first.
        scope.launch(start = CoroutineStart.UNDISPATCHED) { growth.snapTo(0f) }
        fading?.cancel()
        candidateFrom = null
        candidate = null
        candidateFade = 1f
        forgetGrid()
    }

    private companion object {
        const val CANDIDATE_FADE_MS = 220
    }
}
