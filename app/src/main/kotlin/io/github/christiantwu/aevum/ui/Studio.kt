package io.github.christiantwu.aevum.ui

import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.Orientation
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.gestures.draggable
import androidx.compose.foundation.gestures.rememberDraggableState
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxScope
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.navigationBars
import androidx.compose.foundation.layout.statusBars
import androidx.compose.foundation.pager.PagerState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.SideEffect
import androidx.compose.runtime.derivedStateOf
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.runtime.snapshotFlow
import androidx.compose.runtime.snapshots.Snapshot
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalWindowInfo
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.isTraversalGroup
import androidx.compose.ui.semantics.paneTitle
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.Density
import androidx.compose.ui.unit.dp
import androidx.compose.ui.util.lerp
import androidx.compose.ui.zIndex
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import io.github.christiantwu.aevum.LocalAevum
import io.github.christiantwu.aevum.data.ApplyState
import io.github.christiantwu.aevum.share.SetupSource
import kotlinx.coroutines.flow.first

// The studio's sheet: what a long press on the home screen raises under the small home screen.
// Its wallpapers come first; Settings grows the same sheet into Home settings.

/**
 * The studio's sheet, and the cover over the rest of the window while it is up: the home screen
 * under it is drawn small but laid out full size, so a touch anywhere above the sheet would land on
 * an icon somewhere else. A tap there closes the studio instead.
 *
 * The sheet is laid out once, at Home settings' height, and only moved: growing from the
 * wallpapers to Home settings uncovers more of it rather than laying it out again, so neither
 * opening nor growing rebuilds anything. What asks for an activity's result asks from the home
 * screen, which is always there to hear the answer; the studio may be put away meanwhile.
 * [onAllowNetwork] is one of them: the picture chosen could not be fetched because this app's
 * network is switched off. Search's chips on the More page are the exception: Android's prompt
 * for them is a dialog over the studio, which leaves it standing to hear the answer.
 * [onCopySetup] and [onRequestHomeRole] lead on to what the home screen shows over the studio, or
 * to the system's own pages.
 */
@Composable
fun BoxScope.Studio(
    studio: StudioState,
    frosted: ImageBitmap?,
    onPickPhoto: () -> Unit,
    onOpenWidgets: () -> Unit,
    onAllowNetwork: () -> Unit,
    onCopySetup: (SetupSource) -> Unit,
    onRequestHomeRole: () -> Unit,
) {
    val density = LocalDensity.current
    val window = LocalWindowInfo.current.containerSize
    val statusBar = WindowInsets.statusBars.getTop(density)
    // The sheet runs under the navigation bar to the bottom edge; what is on it stays above.
    val bottomPad = with(density) { maxOf(WindowInsets.navigationBars.getBottom(density).toDp(), 16.dp) }
    // On a window too short for both, the sheet stops just short of the status bar and scrolls.
    val tallest = (with(density) { (window.height - statusBar).toDp() } - 8.dp).coerceAtLeast(0.dp)
    // Its rows were measured for text at its standard size; past 1.3 times that they would be cut
    // to nothing, so larger text stops growing here.
    val capped = remember(density) { Density(density.density, density.fontScale.coerceAtMost(1.3f)) }
    val sheet = (400.dp + bottomPad).coerceAtMost(tallest)
    val wallpapersFull = capped.wallpaperPaneHeight(bottomPad)
    val wallpapers = wallpapersFull.coerceAtMost(tallest)
    // Written even while closed, so the first frame of an opening already has the numbers.
    SideEffect {
        studio.windowWidth = window.width.toFloat()
        studio.windowHeight = window.height.toFloat()
        studio.topInset = statusBar.toFloat()
        studio.wallpaperHeight = with(density) { wallpapers.toPx() }
        studio.sheetHeight = with(density) { sheet.toPx() }
        studio.density = density.density
    }
    if (!studio.active) return

    // The carousel, kept here rather than in the wallpaper sheet, which is let go while Home
    // settings is open: back from there, it is on the card it was left on. Made again when what
    // the wallpaper is changes, so the card in front and the current one are right; made again for
    // each visit, so a visit opens on a picture still on its way from the last one, and otherwise
    // on the wallpaper on the screen.
    val env = LocalAevum.current
    // A failure, or a picture waiting for the network, belongs to the visit it happened in: kept,
    // it would greet every later visit, days on, from the caption over the current wallpaper.
    DisposableEffect(env.applier) { onDispose { env.applier.clearFailure() } }
    val owned = env.wallpaper.bitmap.collectAsStateWithLifecycle().value != null
    val curatedId by env.wallpaper.curatedId.collectAsStateWithLifecycle()
    val cards = remember(owned, curatedId) { studioCards(env.curated.all, owned, curatedId) }
    val pager = remember(cards) {
        // Left to download, out of sight, it would be given up by the first swipe toward it; on
        // its card, its progress shows, and turning away from it is what gives it up. Not watched:
        // the studio would be built again for every percent.
        val busy = when (val now = Snapshot.withoutReadObservation { env.applier.state }) {
            is ApplyState.Downloading -> now.picture
            is ApplyState.NeedsNetwork -> now.picture
            is ApplyState.Setting -> now.picture
            else -> null
        }
        val start = busy?.let { picture -> cards.list.indexOfFirst { it is StudioCard.Curated && it.picture.id == picture.id } }
            ?.takeIf { it >= 0 } ?: cards.current
        PagerState(currentPage = start) { cards.list.size }
    }
    FollowCarousel(studio, cards, pager)

    CompositionLocalProvider(LocalDensity provides capped) {
        Box(
            Modifier
                .fillMaxSize()
                .clickable(interactionSource = null, indication = null) { studio.close() }
                .semantics { contentDescription = "Close" },
        )
        StudioSheetSurface(
            frosted,
            sheet,
            top = { studio.windowHeight - studio.sheetVisible },
            layerBlock = { translationY = studio.sheetHeight - studio.sheetVisible },
        )

        // Home settings is built once the sheet has come to rest, not when Settings is tapped,
        // so growing into it builds nothing mid-movement; from then on it stays for the visit.
        var settingsReady by remember { mutableStateOf(false) }
        LaunchedEffect(studio) {
            snapshotFlow { studio.reveal.settled }.first { it }
            settingsReady = true
        }
        val showsSettings by remember { derivedStateOf { settingsReady || studio.grow > 0.001f } }
        val showsWallpapers by remember { derivedStateOf { studio.grow < 0.999f } }
        // Only the page being shown or gone to is there for a screen reader; the other is see-through.
        val inSettings = studio.inSettings
        Box(
            Modifier
                .align(Alignment.BottomCenter)
                .fillMaxWidth()
                .height(sheet)
                .graphicsLayer { translationY = studio.sheetHeight - studio.sheetVisible }
                // A tap on the sheet that misses its controls is not a tap above it.
                .pointerInput(Unit) { detectTapGestures { } }
                // Nor for a screen reader: a finger exploring the sheet's blank parts finds the
                // sheet rather than the Close behind it, and the sheet is announced as it rises.
                .semantics {
                    paneTitle = if (inSettings) "Home settings" else "Wallpapers"
                    isTraversalGroup = true
                },
        ) {
            if (showsSettings) {
                StudioSettingsPane(
                    studio = studio,
                    cards = cards,
                    pager = pager,
                    bottomPad = bottomPad,
                    onPickPhoto = onPickPhoto,
                    onCopySetup = onCopySetup,
                    onRequestHomeRole = onRequestHomeRole,
                    modifier = Modifier
                        // Once Settings is tapped, touches go to the page the sheet is heading
                        // for: the wallpaper sheet fades out long before it is let go, and a tap on
                        // a tab would otherwise land on the invisible card or caption under it.
                        .zIndex(if (inSettings) 1f else 0f)
                        // Its rows stop at 520 dp; on a wider window a tap beside them must not
                        // reach the carousel.
                        .pointerInput(Unit) { detectTapGestures { } }
                        .then(if (inSettings) Modifier else Modifier.clearAndSetSemantics { })
                        .graphicsLayer { alpha = smoothstep(0.4f, 1f, studio.grow) },
                )
            }
            if (showsWallpapers) {
                StudioWallpaperPane(
                    studio = studio,
                    cards = cards,
                    pager = pager,
                    bottomPad = bottomPad,
                    onPickPhoto = onPickPhoto,
                    onOpenWidgets = onOpenWidgets,
                    onAllowNetwork = onAllowNetwork,
                    // Above Home settings on the way back, and taking every touch there: under it,
                    // Home settings is fading out.
                    modifier = Modifier
                        .height(wallpapers)
                        .then(if (inSettings) Modifier.clearAndSetSemantics { } else Modifier)
                        .graphicsLayer { alpha = 1f - smoothstep(0f, 0.45f, studio.grow) },
                    canScroll = wallpapers < wallpapersFull,
                )
            }
        }
    }
}

/** How tall the sheet stands above the bottom edge when fully up, at its height now. */
private val StudioState.standing: Float get() = lerp(wallpaperHeight, sheetHeight, grow).coerceAtLeast(1f)

/**
 * Lets the sheet be pulled down by what this is on: it follows the finger, and on release goes
 * back up or away, whichever the pull and its speed were heading for. Pulled up it stays where it
 * is; Settings is the way up. Sideways drags are left to what is inside.
 */
@Composable
internal fun Modifier.studioSheetDrag(studio: StudioState): Modifier {
    val state = rememberDraggableState { dy -> studio.reveal.dragBy(-dy / studio.standing) }
    return draggable(
        state,
        Orientation.Vertical,
        onDragStopped = { velocity ->
            // Let go to close: the carousel's picture fades back to the wallpaper as it does for
            // Back and Done, instead of riding the home screen back to full size and vanishing on
            // the last frame.
            if (!studio.reveal.settle(-velocity / studio.standing)) studio.showCandidate(null)
        },
    )
}

/** 0 up to [from], 1 from [to] on, easing in and out between. */
private fun smoothstep(from: Float, to: Float, x: Float): Float {
    val t = ((x - from) / (to - from)).coerceIn(0f, 1f)
    return t * t * (3f - 2f * t)
}
