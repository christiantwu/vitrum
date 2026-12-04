package io.github.christiantwu.aevum.ui

import android.content.pm.ShortcutInfo
import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.spring
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.ExperimentalFoundationApi
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.combinedClickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.asPaddingValues
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.ime
import androidx.compose.foundation.layout.isImeVisible
import androidx.compose.foundation.layout.navigationBars
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBars
import androidx.compose.foundation.layout.union
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.lazy.grid.GridCells
import androidx.compose.foundation.lazy.grid.GridItemSpan
import androidx.compose.foundation.lazy.grid.LazyVerticalGrid
import androidx.compose.foundation.lazy.grid.items
import androidx.compose.foundation.lazy.grid.rememberLazyGridState
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Text
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.Stable
import androidx.compose.runtime.derivedStateOf
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.runtime.snapshotFlow
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.focus.onFocusChanged
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.CompositingStrategy
import androidx.compose.ui.graphics.GraphicsLayerScope
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.TransformOrigin
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.input.nestedscroll.NestedScrollConnection
import androidx.compose.ui.input.nestedscroll.NestedScrollSource
import androidx.compose.ui.input.nestedscroll.nestedScroll
import androidx.compose.ui.input.pointer.PointerEventPass
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.boundsInWindow
import androidx.compose.ui.layout.layout
import androidx.compose.ui.layout.onGloballyPositioned
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalFocusManager
import androidx.compose.ui.platform.LocalSoftwareKeyboardController
import androidx.compose.ui.platform.LocalWindowInfo
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.input.KeyboardCapitalization
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Constraints
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.IntSize
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import android.graphics.RectF
import androidx.compose.foundation.layout.requiredSize
import androidx.compose.ui.graphics.BlurEffect
import androidx.compose.ui.graphics.TileMode
import androidx.compose.ui.platform.LocalView
import androidx.compose.ui.draw.drawBehind
import androidx.compose.foundation.layout.RowScope
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.ui.unit.Dp
import io.github.christiantwu.aevum.LocalAevum
import io.github.christiantwu.aevum.data.AppCategory
import io.github.christiantwu.aevum.data.AppEntry
import io.github.christiantwu.aevum.icons.IconStyle
import io.github.christiantwu.aevum.data.Categories
import io.github.christiantwu.aevum.data.ProfileKind
import io.github.christiantwu.aevum.data.SpotlightPermissions
import io.github.christiantwu.aevum.data.SpotlightResults
import kotlin.math.roundToInt
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.CoroutineStart
import kotlinx.coroutines.launch

// Vitrum's search and app drawer.

/** Glass that carries text gets a darker tint so white labels stay readable over a bright wallpaper. */
private val PanelTint = Color.Black.copy(alpha = 0.24f)

/** The glass search field's shape, and its icon bed's. */
private val PillShape = RoundedCornerShape(percent = 50)
private val BedShape = RoundedCornerShape(28.dp)

@Composable
internal fun SearchPanel(
    state: RevealState,
    query: String,
    onQueryChange: (String) -> Unit,
    focus: FocusRequester,
    results: List<AppEntry>,
    suggestions: List<AppEntry>,
    spotlight: SpotlightResults,
    permissions: SpotlightPermissions,
    onRefreshPermissions: () -> Unit,
    perRow: Int,
    onLaunch: (AppEntry, Rect) -> Unit,
    onLongPress: (AppEntry, Rect, IconStyle) -> Unit,
    onAppInfo: (AppEntry, Rect) -> Unit,
    hasWidgets: (AppEntry) -> Boolean,
    onWidgets: (AppEntry) -> Unit,
    onShortcut: (ShortcutInfo, Rect) -> Unit,
    onClose: () -> Unit,
    onGo: () -> Unit,
    onFirstShortcutBounds: (Rect) -> Unit,
    /** Where the top app's row is, for Go to open it from there. */
    onFirstResultBounds: (Rect) -> Unit,
) {
    // Liquid glass, arriving one of two ways. From the camera, to begin with: the field grows out
    // of the cutout the way the iPhone's search grows out of its Dynamic Island, and the bed of
    // suggestions zooms in beneath it. Or, chosen on the Glass tab, the two as one panel that
    // comes down together, for anyone who would rather not have the camera in it. Either way every
    // stage is a function of the pull, so the finger drives it all and closing plays it backwards.
    val density = LocalDensity.current
    val container = LocalWindowInfo.current.containerSize
    val statusTop = WindowInsets.statusBars.asPaddingValues().calculateTopPadding()

    // Both panels are lensed glass drawn in one pass (Modifier.lensedPlate) over the wallpaper,
    // darkened as the screen behind them is: the home screen's icons have faded by then, so the
    // wallpaper is what is behind. (Live-blurring the home scene, re-recorded every frame of the
    // pull, dropped frames.)
    val searchDim: () -> Float = { 0.35f * state.progress.coerceIn(0f, 1f) }
    // The panels' tint follows the transparency slider, as every glass panel's does.
    val panelTint = PanelTint.copy(alpha = (PanelTint.alpha * glassTintScale(LocalAevum.current.prefs.glassClarity)).coerceAtMost(0.85f))
    val settledOpen by remember(state) { derivedStateOf { state.settled && state.progress > 0.5f } }
    val imeBottom = if (settledOpen || query.isNotEmpty()) {
        keyboardBottom()
    } else {
        WindowInsets.navigationBars.asPaddingValues().calculateBottomPadding()
    }
    val maxBedHeight = (with(density) { container.height.toDp() } - statusTop - 12.dp - 56.dp - 24.dp - imeBottom)
        .coerceAtLeast(180.dp)
    val field: @Composable RowScope.() -> Unit = { SearchFieldContent(query, onQueryChange, focus, onGo) }
    val bed: @Composable ColumnScope.() -> Unit = {
        SearchBedContent(
            query, results, suggestions, spotlight, permissions, onRefreshPermissions, perRow,
            onLaunch, onLongPress, onShortcut, onClose, onFirstShortcutBounds, onFirstResultBounds,
        )
    }
    if (LocalAevum.current.prefs.searchAsPanel) {
        SearchAsPanel(state, statusTop, maxBedHeight, panelTint, searchDim, field, bed)
    } else {
        SearchFromCamera(state, statusTop, maxBedHeight, panelTint, searchDim, field, bed)
    }
}

/** What is in the search field: the glyph, the words being typed, and a cross to clear them. */
@Composable
private fun RowScope.SearchFieldContent(
    query: String,
    onQueryChange: (String) -> Unit,
    focus: FocusRequester,
    onGo: () -> Unit,
) {
    SearchGlyph()
    Spacer(Modifier.width(12.dp))
    BasicTextField(
        value = query,
        onValueChange = onQueryChange,
        modifier = Modifier.weight(1f).focusRequester(focus),
        singleLine = true,
        textStyle = TextStyle(color = skin.onSurface, fontSize = 18.sp),
        cursorBrush = SolidColor(skin.onSurface),
        keyboardOptions = KeyboardOptions(
            capitalization = KeyboardCapitalization.None,
            autoCorrectEnabled = false,
            imeAction = ImeAction.Go,
            // The pull gesture drives the keyboard; focus alone must not pop it up.
            // (Changing this while focused restarts the keyboard's connection.)
            showKeyboardOnFocus = false,
        ),
        keyboardActions = KeyboardActions(onGo = { onGo() }),
        decorationBox = { field ->
            Box {
                if (query.isEmpty()) Text("Search apps, contacts, files...", color = skin.onSurface.copy(alpha = 0.6f), fontSize = 17.sp, maxLines = 1, overflow = TextOverflow.Ellipsis)
                field()
            }
        },
    )
    if (query.isNotEmpty()) {
        val clearInk = skin.onSurface.copy(alpha = 0.85f)
        Box(
            Modifier
                .size(34.dp)
                .clip(CircleShape)
                .background(Color.White.copy(alpha = 0.14f))
                .clickable { onQueryChange("") }
                .semantics { contentDescription = "Clear search" },
            contentAlignment = Alignment.Center,
        ) {
            Canvas(Modifier.size(12.dp)) {
                drawLine(clearInk, Offset.Zero, Offset(size.width, size.height), 2.dp.toPx(), StrokeCap.Round)
                drawLine(clearInk, Offset(size.width, 0f), Offset(0f, size.height), 2.dp.toPx(), StrokeCap.Round)
            }
        }
    }
}

/** What is on the bed under the field: suggestions until something is typed, then what was found. */
@Composable
private fun ColumnScope.SearchBedContent(
    query: String,
    results: List<AppEntry>,
    suggestions: List<AppEntry>,
    spotlight: SpotlightResults,
    permissions: SpotlightPermissions,
    onRefreshPermissions: () -> Unit,
    perRow: Int,
    onLaunch: (AppEntry, Rect) -> Unit,
    onLongPress: (AppEntry, Rect, IconStyle) -> Unit,
    onShortcut: (ShortcutInfo, Rect) -> Unit,
    onClose: () -> Unit,
    onFirstShortcutBounds: (Rect) -> Unit,
    onFirstResultBounds: (Rect) -> Unit,
) {
    when {
        query.isBlank() -> {
            SectionLabel("Suggested")
            suggestions.chunked(perRow).forEach { row ->
                Row(Modifier.fillMaxWidth().padding(top = 12.dp), horizontalArrangement = Arrangement.SpaceEvenly) {
                    row.forEach { AppIcon(it, onLaunch, onWallpaper = false, onLongPress = onLongPress) }
                    repeat(perRow - row.size) { Spacer(Modifier.width(76.dp)) }
                }
            }
        }
        else -> {
            if (results.isNotEmpty()) {
                SectionLabel("Apps")
                Spacer(Modifier.height(4.dp))
                results.forEachIndexed { index, app ->
                    ResultRow(
                        app = app,
                        highlighted = index == 0 && spotlight.calculator == null,
                        onLaunch = onLaunch,
                        onLongPress = onLongPress,
                        onBounds = { if (index == 0) onFirstResultBounds(it) },
                    )
                }
            }
            if (results.isEmpty() && !spotlight.foundOnPhone) SectionLabel("Nothing on this phone matches")
            SpotlightSections(
                results = spotlight,
                onShortcut = onShortcut,
                onActionDone = onClose,
                onFirstShortcutBounds = onFirstShortcutBounds,
            )
            Spacer(Modifier.height(8.dp))
            SpotlightPermissionStrip(permissions, onRefreshPermissions = onRefreshPermissions)
        }
    }
}

/**
 * Search out of the camera: a black shape the size of the hole widens into a dark pill, drops and
 * deepens into the field, then clears into glass as its text comes into focus; the icon bed zooms
 * in beneath it, a beat behind. Closing plays it back into the camera.
 */
@Composable
private fun SearchFromCamera(
    state: RevealState,
    statusTop: Dp,
    maxBedHeight: Dp,
    panelTint: Color,
    searchDim: () -> Float,
    field: @Composable RowScope.() -> Unit,
    bed: @Composable ColumnScope.() -> Unit,
) {
    val view = LocalView.current
    val density = LocalDensity.current
    val container = LocalWindowInfo.current.containerSize
    val statusTopPx = with(density) { statusTop.toPx() }
    val fieldWidth = with(density) { minOf(container.width - 32.dp.toPx(), 560.dp.toPx()) }
    val fieldWidthDp = with(density) { fieldWidth.toDp() }
    val target = with(density) {
        Rect(Offset((container.width - fieldWidth) / 2f, (statusTop + 12.dp).toPx()), Size(fieldWidth, 56.dp.toPx()))
    }
    val cutoutCache = remember(view) { CutoutOriginCache() }
    // Closed (or still opaque camera-black / invisible), draw no glass at all.
    val pillGlassActive by remember(state) { derivedStateOf { state.progress > 0.28f } }
    val bedGlassActive by remember(state) { derivedStateOf { state.progress > 0.35f } }
    Box(Modifier.fillMaxSize()) {
        Box(
            Modifier
                .layout { measurable, constraints ->
                    val p = state.progress.coerceIn(0f, 1f)
                    val wPx = constraints.maxWidth.toFloat()
                    val hPx = constraints.maxHeight.toFloat()
                    // Resolved live from rootWindowInsets so fold/unfold and 90°/180° rotations
                    // always use the active display's current cutout rather than a stale snapshot.
                    val origin = cutoutCache.resolve(view.rootWindowInsets?.displayCutout, wPx, hPx, statusTopPx) ?: run {
                        val d = 18.dp.toPx()
                        val cy = (statusTopPx / 2f).coerceAtLeast(d)
                        Rect(Offset(wPx / 2f - d / 2f, cy - d / 2f), Size(d, d))
                    }
                    // Past fully open (a pull held down, or a bounce): drift down and widen a little.
                    val over = (state.progress - 1f).coerceAtLeast(0f)
                    val g = islandMorph(p, origin, target).let { r ->
                        if (over <= 0f) r else {
                            val grow = r.width * over * 0.10f
                            Rect(r.left - grow / 2f, r.top + over * 70.dp.toPx(), r.right + grow / 2f, r.bottom + over * 70.dp.toPx())
                        }
                    }
                    val placeable = measurable.measure(
                        Constraints.fixed(g.width.roundToInt().coerceAtLeast(1), g.height.roundToInt().coerceAtLeast(1)),
                    )
                    layout(constraints.maxWidth, constraints.maxHeight) {
                        // Parked far above the screen while closed, so it can take no touches.
                        if (p <= 0.001f) placeable.place(0, -100_000) else placeable.place(g.left.roundToInt(), g.top.roundToInt())
                    }
                }
                .graphicsLayer { alpha = if (state.progress <= 0.001f) 0f else 1f }
                .then(
                    if (pillGlassActive) {
                        Modifier.lensedPlate(shape = { PillShape }, tint = { panelTint }, dim = searchDim)
                    } else {
                        Modifier
                    },
                )
                .clip(PillShape)
                // Camera-black at first, so it reads as the hole itself growing; clears into glass.
                .drawBehind {
                    val ink = 1f - smoothstep(0.30f, 0.88f, state.progress)
                    if (ink > 0f) drawRect(Color.Black, alpha = ink)
                },
            contentAlignment = Alignment.Center,
        ) {
            // Laid out at its final size and clipped by the pill, so nothing reflows as it grows.
            Row(
                Modifier
                    .requiredSize(fieldWidthDp, 56.dp)
                    .graphicsLayer {
                        val c = smoothstep(0.55f, 0.95f, state.progress)
                        alpha = c
                        // Comes into focus as it arrives.
                        val r = (1f - c) * 10.dp.toPx()
                        renderEffect = if (c > 0f && r > 0.5f) BlurEffect(r, r, TileMode.Decal) else null
                    }
                    .padding(horizontal = 18.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                field()
            }
        }

        Column(
            Modifier
                .align(Alignment.TopCenter)
                .padding(start = 16.dp, end = 16.dp, top = statusTop + 12.dp + 56.dp + 12.dp)
                .widthIn(max = 560.dp)
                .fillMaxWidth()
                .heightIn(max = maxBedHeight)
                .then(if (bedGlassActive) Modifier else Modifier.graphicsLayer { alpha = 0f; translationY = -100_000f })
                .then(if (!bedGlassActive) Modifier else Modifier.graphicsLayer {
                        // Zooms in from small, a beat behind the field.
                        val q = ((state.progress - 0.35f) / 0.65f).coerceIn(0f, 1f)
                        alpha = smoothstep(0f, 0.55f, q)
                        val s = 0.42f + 0.58f * easeOut(q)
                        // Past fully open it stretches: larger, a little more so downwards, and
                        // further down the screen. A bouncy arrival passes briefly through here too.
                        val over = (state.progress - 1f).coerceAtLeast(0f)
                        // Eased so a small overshoot (a bounce) already shows a few percent, while a
                        // long held pull tops out around a sixth larger, as on the iPhone.
                        val give = over / (1f + 1.6f * over)
                        scaleX = s * (1f + give * 0.65f)
                        scaleY = s * (1f + give * 0.85f)
                        transformOrigin = TransformOrigin(0.5f, 0.15f)
                        translationY = if (state.progress <= 0.001f) -size.height - 4000f else over * 120.dp.toPx()
                    }.lensedPlate(shape = { BedShape }, tint = { panelTint }, dim = searchDim),
                )
                .verticalScroll(rememberScrollState())
                .padding(vertical = 16.dp, horizontal = 8.dp),
        ) {
            bed()
        }
    }
}

/**
 * Search as one panel: the field and the bed of suggestions under it come down from just above
 * their place together, growing and clearing as they come, under one layer, so the field never
 * leads the bed or parts from it.
 */
@Composable
private fun SearchAsPanel(
    state: RevealState,
    statusTop: Dp,
    maxBedHeight: Dp,
    panelTint: Color,
    searchDim: () -> Float,
    field: @Composable RowScope.() -> Unit,
    bed: @Composable ColumnScope.() -> Unit,
) {
    // Closed, draw no glass at all.
    val glassActive by remember(state) { derivedStateOf { state.progress > 0.001f } }
    Box(Modifier.fillMaxSize()) {
        // Always composed, parked far above the screen while closed: the first pull has nothing to
        // build mid-gesture, and an invisible panel cannot swallow taps meant for the home screen.
        Column(
            Modifier
                .align(Alignment.TopCenter)
                .padding(start = 16.dp, end = 16.dp, top = statusTop + 12.dp)
                .widthIn(max = 560.dp)
                .fillMaxWidth()
                .graphicsLayer {
                    val p = state.progress
                    if (p <= 0.001f) {
                        alpha = 0f
                        translationY = -size.height - 100_000f
                    } else {
                        alpha = searchUnitAlpha(p)
                        val s = searchUnitScale(p)
                        // Past fully open it stretches: larger, a little more so downwards, and
                        // further down the screen. A bouncy arrival passes briefly through here too.
                        val give = searchUnitGive(p)
                        scaleX = s * (1f + give * 0.65f)
                        scaleY = s * (1f + give * 0.85f)
                        // From the top, so the field keeps its place in the pair as it grows.
                        transformOrigin = TransformOrigin(0.5f, 0f)
                        translationY = -searchUnitRise(p) * SearchUnitRise.toPx() +
                            (p - 1f).coerceAtLeast(0f) * 120.dp.toPx()
                    }
                }
                // Still too faint to aim at, on the way in or out: a touch on it does nothing. A
                // tap as search springs shut could otherwise open an app that can barely be seen.
                .pointerInput(state) {
                    awaitPointerEventScope {
                        while (true) {
                            val event = awaitPointerEvent(PointerEventPass.Initial)
                            if (state.progress < SEARCH_UNIT_TOUCHABLE) event.changes.forEach { it.consume() }
                        }
                    }
                },
        ) {
            Row(
                Modifier
                    .fillMaxWidth()
                    .height(56.dp)
                    .then(
                        if (glassActive) {
                            Modifier.lensedPlate(shape = { PillShape }, tint = { panelTint }, dim = searchDim)
                        } else {
                            Modifier
                        },
                    )
                    .clip(PillShape)
                    .padding(horizontal = 18.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                field()
            }
            Spacer(Modifier.height(12.dp))
            // The icon bed.
            Column(
                Modifier
                    .fillMaxWidth()
                    .heightIn(max = maxBedHeight)
                    .then(
                        if (glassActive) {
                            Modifier.lensedPlate(shape = { BedShape }, tint = { panelTint }, dim = searchDim)
                        } else {
                            Modifier
                        },
                    )
                    .verticalScroll(rememberScrollState())
                    .padding(vertical = 16.dp, horizontal = 8.dp),
            ) {
                bed()
            }
        }
    }
}

// ---------------------------------------------------------------------------------------------
// How search arrives
// ---------------------------------------------------------------------------------------------

private fun smoothstep(from: Float, to: Float, x: Float): Float {
    val t = ((x - from) / (to - from)).coerceIn(0f, 1f)
    return t * t * (3f - 2f * t)
}

private fun easeOut(t: Float): Float = 1f - (1f - t) * (1f - t) * (1f - t)

/** How far above its place search starts, the field and the bed together. */
private val SearchUnitRise = 36.dp

/** How small search is as the pull begins, as a share of its full size. */
internal const val SEARCH_UNIT_START = 0.62f

/** How far open search has to be before a touch on it counts: by then it is most of the way solid. */
internal const val SEARCH_UNIT_TOUCHABLE = 0.3f

/**
 * How large search is at pull [p], the field and the bed as one: from [SEARCH_UNIT_START], most of
 * the way in the first half of the pull, so it answers the finger at once and eases into place.
 * Full size at and past fully open; the stretch beyond that is [searchUnitGive].
 */
internal fun searchUnitScale(p: Float): Float =
    SEARCH_UNIT_START + (1f - SEARCH_UNIT_START) * easeOut(p.coerceIn(0f, 1f))

/** How solid it is: there by the middle of the pull, so what is left is only its settling in. */
internal fun searchUnitAlpha(p: Float): Float = smoothstep(0f, 0.5f, p)

/**
 * How far above its place it still is, as a share of the whole rise: 1 as the pull begins, 0 once
 * open and beyond. It comes down with the finger.
 */
internal fun searchUnitRise(p: Float): Float = 1f - easeOut(p.coerceIn(0f, 1f))

/**
 * How much it gives when pulled past fully open: nothing until then. Eased so a small overshoot (a
 * bounce) already shows a few percent, while a long held pull tops out around a sixth larger, as on
 * the iPhone.
 */
internal fun searchUnitGive(p: Float): Float {
    val over = (p - 1f).coerceAtLeast(0f)
    return over / (1f + 1.6f * over)
}

/**
 * Where the search field is at pull [p], growing from [origin] (the camera) to [target]. The
 * stages overlap the way the iPhone's do: it widens first, then gains height, then settles down
 * into place.
 */
private fun islandMorph(p: Float, origin: Rect, target: Rect): Rect {
    val w = smoothstep(0.00f, 0.62f, p)
    val h = smoothstep(0.12f, 0.80f, p)
    val y = smoothstep(0.20f, 0.90f, p)
    val width = origin.width + (target.width - origin.width) * w
    val height = origin.height + (target.height - origin.height) * h
    val cx = origin.center.x + (target.center.x - origin.center.x) * w
    val top = origin.top + (target.top - origin.top) * y
    return Rect(Offset(cx - width / 2f, top), Size(width, height))
}

/**
 * Caches the resolved top camera-hole rect per (DisplayCutout, window size) so per-frame layout
 * during a pull allocates nothing while display switches and rotations update immediately.
 */
private class CutoutOriginCache {
    private var lastCutout: android.view.DisplayCutout? = null
    private var lastWidth = -1f
    private var lastHeight = -1f
    private var lastStatusTop = -1f
    private var cached: Rect? = null

    fun resolve(cutout: android.view.DisplayCutout?, windowWidth: Float, windowHeight: Float, statusTopPx: Float): Rect? {
        if (cutout == lastCutout && windowWidth == lastWidth && windowHeight == lastHeight && statusTopPx == lastStatusTop) {
            return cached
        }
        lastCutout = cutout
        lastWidth = windowWidth
        lastHeight = windowHeight
        lastStatusTop = statusTopPx
        cached = if (cutout == null) null else cameraHole(cutout, windowWidth, windowHeight, statusTopPx)
        return cached
    }
}

private fun android.graphics.Rect.toComposeRect(): Rect =
    Rect(left.toFloat(), top.toFloat(), right.toFloat(), bottom.toFloat())

/**
 * The camera hole at the top of the screen, in window pixels, or null when there is none. Uses the
 * hole's real outline where the system provides it, so the morph starts exactly over the camera.
 */
private fun cameraHole(cutout: android.view.DisplayCutout, windowWidth: Float, windowHeight: Float, statusTopPx: Float): Rect? {
    val topRect = cutout.boundingRectTop.takeUnless { it.isEmpty }?.toComposeRect()
    val allRects = cutout.boundingRects.filterNot { it.isEmpty }.map { it.toComposeRect() }
    val pathBounds = cutout.cutoutPath?.takeUnless { it.isEmpty }?.let { path ->
        val b = RectF()
        @Suppress("DEPRECATION")
        path.computeBounds(b, true)
        Rect(b.left, b.top, b.right, b.bottom)
    }
    return resolveTopCutoutRect(topRect, allRects, pathBounds, windowWidth, windowHeight, statusTopPx)
}

/**
 * Pure geometry resolver for the top camera hole, in window pixels, or null when no camera sits
 * along the top edge. Rejects stale cutouts that fall outside the active window during fold/unfold.
 */
internal fun resolveTopCutoutRect(
    topBoundingRect: Rect?,
    allBoundingRects: List<Rect>,
    pathBounds: Rect?,
    windowWidth: Float,
    windowHeight: Float,
    statusTopPx: Float,
): Rect? {
    if (windowWidth <= 0f || windowHeight <= 0f) return null
    fun Rect.fitsWindow(): Boolean =
        width > 0f && height > 0f && left >= -2f && top >= -2f && right <= windowWidth + 2f && bottom <= windowHeight + 2f

    // Top-edge cutout first; also catch corner cutouts classified as left/right that still sit inside
    // the top status bar band.
    val topBand = maxOf(statusTopPx * 1.5f, windowHeight * 0.12f)
    val candidate = topBoundingRect?.takeIf { it.fitsWindow() }
        ?: allBoundingRects.firstOrNull { r ->
            r.fitsWindow() && r.top <= maxOf(statusTopPx, 24f) && r.bottom <= topBand && r.center.y < windowHeight * 0.12f
        }
        ?: return null

    if (pathBounds != null && pathBounds.fitsWindow()) {
        if (pathBounds.overlaps(candidate) &&
            pathBounds.height <= candidate.height + 4f &&
            pathBounds.width <= candidate.width + 4f
        ) {
            return pathBounds
        }
    }
    // Only a bounding box, which runs down to the status bar's height: the hole is a circle at its top.
    val d = minOf(candidate.width, candidate.height) * 0.6f
    return Rect(Offset(candidate.center.x - d / 2f, candidate.top + d * 0.35f), Size(d, d))
}

@OptIn(ExperimentalFoundationApi::class)
@Composable
private fun ResultRow(
    app: AppEntry,
    highlighted: Boolean,
    onLaunch: (AppEntry, Rect) -> Unit,
    onLongPress: (AppEntry, Rect, IconStyle) -> Unit,
    onBounds: (Rect) -> Unit,
) {
    var bounds by remember { mutableStateOf(Rect.Zero) }
    val style = skin.iconAccent
    Row(
        Modifier
            .fillMaxWidth()
            .padding(horizontal = 8.dp, vertical = 2.dp)
            .clip(RoundedCornerShape(18.dp))
            .background(if (highlighted) skin.onSurface.copy(alpha = 0.10f) else Color.Transparent)
            .combinedClickable(
                onClick = { onLaunch(app, bounds) },
                onLongClick = { onLongPress(app, bounds, style) },
            )
            .padding(horizontal = 10.dp, vertical = 8.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Box(
            Modifier.onGloballyPositioned {
                bounds = it.boundsInWindow()
                onBounds(bounds)
            },
        ) {
            IconImage(app, 40.dp, style = style)
        }
        Spacer(Modifier.width(14.dp))
        Text(app.label, color = skin.onSurface, fontSize = 16.sp, maxLines = 1)
        if (app.profile != ProfileKind.Personal) {
            Spacer(Modifier.width(8.dp))
            Text(app.profile.label, color = skin.onSurface.copy(alpha = 0.55f), fontSize = 13.sp)
        }
    }
}

@Composable
private fun SearchGlyph() {
    val ink = skin.onSurface.copy(alpha = 0.85f)
    Canvas(Modifier.size(20.dp)) {
        val stroke = Stroke(width = 2.dp.toPx(), cap = StrokeCap.Round)
        val r = size.minDimension * 0.34f
        val c = Offset(size.width * 0.42f, size.height * 0.42f)
        drawCircle(ink, r, c, style = stroke)
        drawLine(
            ink,
            Offset(c.x + r * 0.75f, c.y + r * 0.75f),
            Offset(size.width * 0.92f, size.height * 0.92f),
            strokeWidth = stroke.width,
            cap = StrokeCap.Round,
        )
    }
}

@Composable
private fun SectionLabel(text: String) {
    Text(
        text,
        color = skin.onSurface.copy(alpha = 0.6f),
        fontSize = 13.sp,
        fontWeight = FontWeight.Medium,
        modifier = Modifier.padding(horizontal = 14.dp),
    )
}

@Composable
internal fun DrawerPanel(
    state: RevealState,
    apps: List<AppEntry>,
    wide: Boolean,
    frosted: ImageBitmap?,
    query: String,
    onQueryChange: (String) -> Unit,
    columns: Int,
    connection: NestedScrollConnection,
    behind: HomeBehind?,
    categories: Categories?,
    /** The category open over the launcher, if any; read while drawing, so opening one rebuilds nothing. */
    openCategoryKey: () -> String?,
    onOpenCategory: (OpenCategoryFolder) -> Unit,
    onCategoryMenu: (AppCategory, Rect) -> Unit,
    onLaunch: (AppEntry, Rect) -> Unit,
    onLongPress: (AppEntry, Rect, IconStyle) -> Unit,
) {
    val env = LocalAevum.current
    val height = LocalWindowInfo.current.containerSize.height.toFloat()
    val windowSize = LocalWindowInfo.current.containerSize
    val usageVersion = env.usage.version
    // Where the top match is, for Go to open it from there; written while laid out, so not state.
    val firstHit = remember { arrayOf(Rect.Zero) }
    val folderCols = categoryFolderColumns()
    val filtered = remember(apps, query, usageVersion) {
        if (query.isBlank()) null else searchApps(apps, query, env.usage)
    }
    // Personal, then work, then Private Space: each profile is its own section.
    val sections = remember(apps) {
        ProfileKind.entries.mapNotNull { kind ->
            apps.filter { it.profile == kind }.takeIf { it.isNotEmpty() }?.let { kind to it }
        }
    }
    val top = WindowInsets.statusBars.asPaddingValues().calculateTopPadding()
    val drawerSettledOpen by remember(state) { derivedStateOf { state.settled && state.progress > 0.5f } }
    val bottom = if (drawerSettledOpen) {
        keyboardBottom()
    } else {
        WindowInsets.navigationBars.asPaddingValues().calculateBottomPadding()
    }

    // Search is a small pill at the bottom that is not there until it is wanted: scrolling down
    // the list brings it in, scrolling back up puts it away, and it stays while it is in use.
    val density = LocalDensity.current
    val scope = rememberCoroutineScope()
    val pill = remember { PillReveal(scope) }
    val gridState = rememberLazyGridState()
    var searching by remember { mutableStateOf(false) }
    val inUse = rememberUpdatedState(searching || query.isNotEmpty())
    // A list too short to scroll has no way to call the pill up, so there it is always in.
    val scrolls by remember(gridState) { derivedStateOf { gridState.canScrollForward || gridState.canScrollBackward } }
    val pillTravel = with(density) { PillTravel.toPx() }
    val pillScroll = remember(pill, pillTravel) {
        object : NestedScrollConnection {
            // What the list itself moved by, so a pull that is closing the drawer does not count.
            override fun onPostScroll(consumed: Offset, available: Offset, source: NestedScrollSource): Offset {
                if (!inUse.value && consumed.y != 0f) pill.scrollBy(-consumed.y / pillTravel)
                return Offset.Zero
            }
        }
    }
    LaunchedEffect(pill, gridState) {
        // At rest it is in or out, never part-way.
        snapshotFlow { inUse.value to gridState.isScrollInProgress }.collect { (used, scrolling) ->
            if (used) pill.settle(shown = true) else if (!scrolling) pill.settle()
        }
    }
    LaunchedEffect(pill, state) {
        // Each time the launcher opens, it opens without it.
        snapshotFlow { state.settled && state.progress <= 0.01f }.collect { closed -> if (closed) pill.hide() }
    }

    val sheetLayer: GraphicsLayerScope.() -> Unit = remember(state, height) {
        {
            val p = state.progress
            translationY = (1f - p).coerceAtLeast(0f) * height
            alpha = if (p <= 0.001f) 0f else 1f
        }
    }
    val glassTop = top + 6.dp
    Box(Modifier.fillMaxSize()) {
        // The sheet is a sibling behind the list, not its parent, so scrolling redraws only the list.
        val sheetShape = RoundedCornerShape(topStart = 36.dp, topEnd = 36.dp, bottomEnd = 0.dp, bottomStart = 0.dp)
        if (frosted != null) {
            // Liquid glass, stopping just under the status bar so its edge stays in view when open.
            val glassTopPx = with(LocalDensity.current) { glassTop.toPx() }
            Box(
                Modifier
                    .fillMaxSize()
                    .padding(top = glassTop)
                    .frostedGlass(
                        sheetShape,
                        frosted,
                        top = { (1f - state.progress).coerceAtLeast(0f) * height + glassTopPx },
                        layerBlock = sheetLayer,
                        // The dock and icons it is sliding over, refracted like the wallpaper,
                        // fading as they fade above it.
                        extra = behind?.let { b ->
                            { dy ->
                                val image = b.image
                                val a = (1f - state.progress.coerceIn(0f, 1f)) * b.shown.value
                                if (image != null && a > 0.004f) {
                                    drawImage(image, dstOffset = IntOffset(0, -dy.roundToInt()), dstSize = IntSize(windowSize.width, windowSize.height), alpha = a)
                                }
                            }
                        },
                    ),
            )
        } else {
            Box(
                Modifier
                    .fillMaxSize()
                    // No wallpaper copy to look through: panel's quiet plate.
                    .padding(top = glassTop)
                    .panel(sheetShape, color = skin.surface, elevation = 0.dp, refraction = false, layerBlock = sheetLayer),
            )
        }
        Column(
            Modifier
                .fillMaxSize()
                .padding(top = glassTop)
                .graphicsLayer(sheetLayer),
            horizontalAlignment = Alignment.CenterHorizontally,
        ) {
            LazyVerticalGrid(
                columns = GridCells.Fixed(columns),
                state = gridState,
                // Inside the sheet only: apps scroll up to its top edge and fade out there.
                modifier = Modifier
                    .weight(1f)
                    .fillMaxWidth()
                    .graphicsLayer { compositingStrategy = CompositingStrategy.Offscreen }
                    .fadeTop(20.dp)
                    .nestedScroll(connection)
                    .nestedScroll(pillScroll),
                // Room under the last row for the search pill, so nothing ends up behind it.
                contentPadding = PaddingValues(start = 12.dp, end = 12.dp, top = 24.dp, bottom = bottom + PillGap + PillHeight + 24.dp),
                verticalArrangement = Arrangement.spacedBy(20.dp),
            ) {
                if (filtered != null) {
                    if (filtered.isEmpty()) {
                        item(key = "drawer-empty", span = { GridItemSpan(maxLineSpan) }, contentType = "empty") {
                            SectionLabel("No apps match “$query”")
                        }
                    } else {
                        items(filtered, key = { "search-${it.key}" }, contentType = { "app" }) { app ->
                            val first = app == filtered.first()
                            Box(
                                if (first) Modifier.onGloballyPositioned { firstHit[0] = it.boundsInWindow() } else Modifier,
                                contentAlignment = Alignment.Center,
                            ) {
                                AppIcon(app, onLaunch, onWallpaper = false, onLongPress = onLongPress)
                            }
                        }
                    }
                } else {
                    sections.forEach { (kind, list) ->
                        // By category: the user's, in their order, then "Other". Private Space is always A to Z.
                        val groups = if (categories == null || kind == ProfileKind.Private) null
                        else categories.group(list) { it.key }.takeIf { runs -> runs.any { it.first != null } }
                        if (groups == null) {
                            if (sections.size > 1) {
                                item(key = "header-${kind.name}", span = { GridItemSpan(maxLineSpan) }, contentType = "header") {
                                    SectionLabel(kind.label)
                                }
                            }
                            if (categories != null && kind == ProfileKind.Personal) {
                                item(key = "hint", span = { GridItemSpan(maxLineSpan) }, contentType = "hint") { CategoryHint() }
                            }
                            items(list, key = { it.key }, contentType = { "app" }) { app ->
                                Box(contentAlignment = Alignment.Center) {
                                    AppIcon(app, onLaunch, onWallpaper = false, onLongPress = onLongPress)
                                }
                            }
                        } else {
                            if (sections.size > 1 && kind != ProfileKind.Personal) {
                                item(key = "header-${kind.name}", span = { GridItemSpan(maxLineSpan) }, contentType = "header") {
                                    SectionLabel(kind.label)
                                }
                            }
                            groups.chunked(folderCols).forEachIndexed { rowIdx, row ->
                                item(
                                    key = "cat-row-${kind.name}-$rowIdx-${row.first().first?.id ?: "other"}",
                                    span = { GridItemSpan(maxLineSpan) },
                                    contentType = "categoryRow",
                                ) {
                                    Row(
                                        Modifier.fillMaxWidth().padding(horizontal = 6.dp),
                                        horizontalArrangement = Arrangement.spacedBy(16.dp),
                                    ) {
                                        row.forEach { (category, catApps) ->
                                            val name = category?.name ?: "Other"
                                            val folderKey = categoryFolderKey(kind, category?.id)
                                            CategoryFolderCard(
                                                title = name,
                                                apps = catApps,
                                                hidden = { openCategoryKey() == folderKey },
                                                onOpen = { origin -> onOpenCategory(OpenCategoryFolder(kind, category?.id, origin)) },
                                                onMenu = category?.let { c -> { anchor -> onCategoryMenu(c, anchor) } },
                                                onLaunch = onLaunch,
                                                onLongPress = onLongPress,
                                                modifier = Modifier.weight(1f),
                                            )
                                        }
                                        repeat(folderCols - row.size) { Spacer(Modifier.weight(1f)) }
                                    }
                                }
                            }
                        }
                    }
                }
            }
        }
        DrawerSearchPill(
            // The pill belongs to the sheet: it comes and goes with it.
            reveal = { if (state.progress <= 0.001f) 0f else if (scrolls) pill.value else 1f },
            query = query,
            onQueryChange = onQueryChange,
            onGo = { filtered?.firstOrNull()?.let { onLaunch(it, firstHit[0]) } },
            onSearchingChange = { searching = it },
            modifier = Modifier.graphicsLayer(sheetLayer),
        )
    }
}

/** The launcher's search pill: how tall, how wide while it only says what it is, how far clear of the bottom. */
private val PillHeight = 48.dp
private val PillWidth = 164.dp
private val PillGap = 14.dp

/** How far the list scrolls to bring the pill all the way in, or put it all the way out. */
private val PillTravel = 56.dp

/**
 * How far in the launcher's search pill is: 0 away, 1 in. The list's scrolling moves it directly,
 * so it grows and shrinks under the finger, and a spring finishes whichever way it was left.
 */
@Stable
private class PillReveal(private val scope: CoroutineScope) {
    private val anim = Animatable(0f)

    val value: Float get() = anim.value

    /** The list moved by this [fraction] of the pill's travel: down the list is positive. */
    fun scrollBy(fraction: Float) {
        val to = (anim.value + fraction).coerceIn(0f, 1f)
        if (to != anim.value) scope.launch(start = CoroutineStart.UNDISPATCHED) { anim.snapTo(to) }
    }

    /** Comes to rest [shown] or not; left alone, whichever it is nearer to. */
    fun settle(shown: Boolean = anim.value >= 0.5f) {
        val to = if (shown) 1f else 0f
        if (anim.value == to && !anim.isRunning) return
        scope.launch { anim.animateTo(to, spring(dampingRatio = 0.82f, stiffness = 380f)) }
    }

    fun hide() {
        scope.launch(start = CoroutineStart.UNDISPATCHED) { anim.snapTo(0f) }
    }
}

/**
 * The launcher's search field: a small glass pill, centred at the bottom of the sheet. It grows
 * out of a dot as [reveal] goes from 0 to 1 (widening, rising and coming up to size, its words
 * arriving last), and plays that backwards to leave. Tapped, it widens into a full field and rides
 * up on the keyboard; with the keyboard put away and nothing typed it is the small pill again.
 */
@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun DrawerSearchPill(
    reveal: () -> Float,
    query: String,
    onQueryChange: (String) -> Unit,
    onGo: () -> Unit,
    /** Whether the field has the keyboard's attention; the pill stays in while it does. */
    onSearchingChange: (Boolean) -> Unit,
    modifier: Modifier = Modifier,
) {
    val focus = remember { FocusRequester() }
    val focusManager = LocalFocusManager.current
    val keyboard = LocalSoftwareKeyboardController.current
    var focused by remember { mutableStateOf(false) }
    val queryNow = rememberUpdatedState(query)
    val wide by animateFloatAsState(
        if (focused || query.isNotEmpty()) 1f else 0f,
        spring(dampingRatio = 0.82f, stiffness = 380f),
        label = "search pill",
    )
    // Read while placing, so the pill follows the keyboard frame for frame and recomposes nothing.
    val under = WindowInsets.ime.union(WindowInsets.navigationBars)
    val keyboardUp = WindowInsets.isImeVisible
    LaunchedEffect(keyboardUp) {
        if (!keyboardUp && focused && queryNow.value.isEmpty()) focusManager.clearFocus()
    }
    val tint = Color.Black.copy(alpha = (0.34f * glassTintScale(LocalAevum.current.prefs.glassClarity)).coerceAtMost(0.85f))

    Box(
        modifier
            .layout { measurable, constraints ->
                val r = reveal().coerceIn(0f, 1f)
                val h = PillHeight.roundToPx()
                val full = minOf(constraints.maxWidth - 32.dp.toPx(), 520.dp.toPx())
                // Out of a dot: as wide as it is tall at first.
                val grown = h + (PillWidth.toPx() - h) * smoothstep(0f, 0.8f, r)
                val w = (grown + (full - grown) * wide).roundToInt().coerceAtLeast(1)
                val placeable = measurable.measure(Constraints.fixed(w, h))
                val rise = ((1f - smoothstep(0f, 1f, r)) * 26.dp.toPx()).roundToInt()
                val bottom = under.getBottom(this) + PillGap.roundToPx()
                layout(constraints.maxWidth, constraints.maxHeight) {
                    // Parked far above the screen while away, so it can take no touches.
                    if (r <= 0.001f) placeable.place(0, -100_000)
                    else placeable.place((constraints.maxWidth - w) / 2, constraints.maxHeight - bottom - h + rise)
                }
            }
            .graphicsLayer {
                val r = reveal().coerceIn(0f, 1f)
                alpha = smoothstep(0f, 0.45f, r)
                val s = 0.72f + 0.28f * smoothstep(0f, 1f, r)
                scaleX = s
                scaleY = s
            }
            .lensedPlate(shape = { PillShape }, tint = { tint })
            .clip(PillShape)
            .clickable(interactionSource = remember { MutableInteractionSource() }, indication = null) {
                focus.requestFocus()
                keyboard?.show()
            },
        contentAlignment = Alignment.Center,
    ) {
        Row(
            Modifier
                // Never laid out narrower than the resting pill: as it grows it uncovers its words
                // rather than squeezing them.
                .layout { measurable, constraints ->
                    val w = maxOf(constraints.maxWidth, PillWidth.roundToPx())
                    val placeable = measurable.measure(Constraints.fixed(w, constraints.maxHeight))
                    layout(constraints.maxWidth, constraints.maxHeight) { placeable.place((constraints.maxWidth - w) / 2, 0) }
                }
                .graphicsLayer { alpha = smoothstep(0.45f, 0.95f, reveal()) }
                .padding(start = 18.dp, end = 6.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            SearchGlyph()
            Spacer(Modifier.width(10.dp))
            BasicTextField(
                value = query,
                onValueChange = onQueryChange,
                modifier = Modifier
                    .weight(1f)
                    .focusRequester(focus)
                    .onFocusChanged {
                        focused = it.isFocused
                        onSearchingChange(it.isFocused)
                    },
                singleLine = true,
                textStyle = TextStyle(color = skin.onSurface, fontSize = 16.sp),
                cursorBrush = SolidColor(skin.onSurface),
                keyboardOptions = KeyboardOptions(
                    capitalization = KeyboardCapitalization.None,
                    autoCorrectEnabled = false,
                    imeAction = ImeAction.Go,
                ),
                keyboardActions = KeyboardActions(onGo = { onGo() }),
                decorationBox = { field ->
                    Box {
                        if (query.isEmpty()) Text("Search apps", color = skin.onSurface.copy(alpha = 0.72f), fontSize = 16.sp, maxLines = 1, softWrap = false)
                        field()
                    }
                },
            )
            if (query.isNotEmpty()) {
                Box(
                    Modifier
                        .size(36.dp)
                        .clip(CircleShape)
                        .background(Color.White.copy(alpha = 0.14f))
                        .clickable { onQueryChange("") }
                        .semantics { contentDescription = "Clear search" },
                    contentAlignment = Alignment.Center,
                ) {
                    val clearInk = skin.onSurface.copy(alpha = 0.85f)
                    Canvas(Modifier.size(12.dp)) {
                        drawLine(clearInk, Offset.Zero, Offset(size.width, size.height), 2.dp.toPx(), StrokeCap.Round)
                        drawLine(clearInk, Offset(size.width, 0f), Offset(0f, size.height), 2.dp.toPx(), StrokeCap.Round)
                    }
                }
            }
        }
    }
}
