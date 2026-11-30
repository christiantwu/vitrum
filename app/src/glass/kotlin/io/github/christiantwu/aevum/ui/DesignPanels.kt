package io.github.christiantwu.aevum.ui

import android.content.pm.ShortcutInfo
import android.graphics.RectF
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.ExperimentalFoundationApi
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.combinedClickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.asPaddingValues
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.navigationBars
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.requiredSize
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBars
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.lazy.grid.GridCells
import androidx.compose.foundation.lazy.grid.GridItemSpan
import androidx.compose.foundation.lazy.grid.LazyVerticalGrid
import androidx.compose.foundation.lazy.grid.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.derivedStateOf
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.BlurEffect
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.CompositingStrategy
import androidx.compose.ui.graphics.GraphicsLayerScope
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.TileMode
import androidx.compose.ui.graphics.TransformOrigin
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.input.nestedscroll.NestedScrollConnection
import androidx.compose.ui.input.nestedscroll.nestedScroll
import androidx.compose.ui.layout.boundsInWindow
import androidx.compose.ui.layout.layout
import androidx.compose.ui.layout.onGloballyPositioned
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalView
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
import io.github.christiantwu.aevum.LocalAevum
import io.github.christiantwu.aevum.data.AppCategory
import io.github.christiantwu.aevum.data.AppEntry
import io.github.christiantwu.aevum.data.Categories
import io.github.christiantwu.aevum.data.ProfileKind
import io.github.christiantwu.aevum.data.SpotlightPermissions
import io.github.christiantwu.aevum.data.SpotlightResults
import kotlin.math.roundToInt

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
    onLongPress: (AppEntry, Rect) -> Unit,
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
    // Liquid glass: the field grows out of the camera cutout, the way the iPhone's search grows out
    // of its Dynamic Island. A black shape the size of the hole widens into a dark pill, drops and
    // deepens into the field, then clears into glass as its text comes into focus; the icon bed
    // zooms in beneath it. Every stage is a function of the pull, so the finger drives it all and
    // closing plays it backwards, back into the camera.
    val view = LocalView.current
    val density = LocalDensity.current
    val container = LocalWindowInfo.current.containerSize
    val statusTop = WindowInsets.statusBars.asPaddingValues().calculateTopPadding()
    val statusTopPx = with(density) { statusTop.toPx() }
    val fieldWidth = with(density) { minOf(container.width - 32.dp.toPx(), 560.dp.toPx()) }
    val fieldWidthDp = with(density) { fieldWidth.toDp() }
    val target = with(density) {
        Rect(Offset((container.width - fieldWidth) / 2f, (statusTop + 12.dp).toPx()), Size(fieldWidth, 56.dp.toPx()))
    }
    val cutoutCache = remember(view) { CutoutOriginCache() }

    // Closed (or still opaque camera-black / invisible), draw no glass at all. Both panels are
    // lensed glass drawn in one pass (Modifier.lensedPlate) over the wallpaper, darkened as the
    // screen behind them is: the home screen's icons have faded by then, so the wallpaper is what
    // is behind. (Live-blurring the home scene, re-recorded every frame of the pull, dropped frames.)
    val searchDim: () -> Float = { 0.35f * state.progress.coerceIn(0f, 1f) }
    // The panels' tint follows the transparency slider, as every glass panel's does.
    val panelTint = PanelTint.copy(alpha = (PanelTint.alpha * glassTintScale(LocalAevum.current.prefs.glassClarity)).coerceAtMost(0.85f))
    val pillGlassActive by remember(state) { derivedStateOf { state.progress > 0.28f } }
    val bedGlassActive by remember(state) { derivedStateOf { state.progress > 0.35f } }
    val settledOpen by remember(state) { derivedStateOf { state.settled && state.progress > 0.5f } }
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
        }

        val imeBottom = if (settledOpen || query.isNotEmpty()) {
            keyboardBottom()
        } else {
            WindowInsets.navigationBars.asPaddingValues().calculateBottomPadding()
        }
        val maxBedHeight = (with(density) { container.height.toDp() } - statusTop - 12.dp - 56.dp - 24.dp - imeBottom)
            .coerceAtLeast(180.dp)
        // The icon bed. Always composed, parked off-screen while closed: the first pull has nothing
        // to build mid-gesture, and an invisible panel cannot swallow taps meant for the home screen.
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
    }
}

// ---------------------------------------------------------------------------------------------
// The island morph
// ---------------------------------------------------------------------------------------------

private fun smoothstep(from: Float, to: Float, x: Float): Float {
    val t = ((x - from) / (to - from)).coerceIn(0f, 1f)
    return t * t * (3f - 2f * t)
}

private fun easeOut(t: Float): Float = 1f - (1f - t) * (1f - t) * (1f - t)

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
    onLongPress: (AppEntry, Rect) -> Unit,
    onBounds: (Rect) -> Unit,
) {
    var bounds by remember { mutableStateOf(Rect.Zero) }
    Row(
        Modifier
            .fillMaxWidth()
            .padding(horizontal = 8.dp, vertical = 2.dp)
            .clip(RoundedCornerShape(18.dp))
            .background(if (highlighted) skin.onSurface.copy(alpha = 0.10f) else Color.Transparent)
            .combinedClickable(
                onClick = { onLaunch(app, bounds) },
                onLongClick = { onLongPress(app, bounds) },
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
            IconImage(app, 40.dp)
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
    onLongPress: (AppEntry, Rect) -> Unit,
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
            DrawerGlassSearchBar(
                query = query,
                onQueryChange = onQueryChange,
                onGo = { filtered?.firstOrNull()?.let { onLaunch(it, firstHit[0]) } },
                modifier = Modifier
                    .widthIn(max = 640.dp)
                    .fillMaxWidth()
                    .padding(start = 16.dp, end = 16.dp, top = 16.dp, bottom = 4.dp),
            )
            LazyVerticalGrid(
                columns = GridCells.Fixed(columns),
                // Inside the sheet only: apps scroll up under the search bar and fade out there.
                modifier = Modifier
                    .weight(1f)
                    .fillMaxWidth()
                    .graphicsLayer { compositingStrategy = CompositingStrategy.Offscreen }
                    .fadeTop(20.dp)
                    .nestedScroll(connection),
                contentPadding = PaddingValues(start = 12.dp, end = 12.dp, top = 18.dp, bottom = bottom + 24.dp),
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
    }
}

@Composable
private fun DrawerGlassSearchBar(
    query: String,
    onQueryChange: (String) -> Unit,
    onGo: () -> Unit,
    modifier: Modifier = Modifier,
) {
    Row(
        modifier
            .height(50.dp)
            .clip(CircleShape)
            .background(Color.Black.copy(alpha = 0.24f))
            .border(1.dp, Color.White.copy(alpha = 0.20f), CircleShape)
            .padding(start = 18.dp, end = 8.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        SearchGlyph()
        Spacer(Modifier.width(12.dp))
        BasicTextField(
            value = query,
            onValueChange = onQueryChange,
            modifier = Modifier.weight(1f),
            singleLine = true,
            textStyle = TextStyle(color = skin.onSurface, fontSize = 17.sp),
            cursorBrush = SolidColor(skin.onSurface),
            keyboardOptions = KeyboardOptions(
                capitalization = KeyboardCapitalization.None,
                autoCorrectEnabled = false,
                imeAction = ImeAction.Go,
            ),
            keyboardActions = KeyboardActions(onGo = { onGo() }),
            decorationBox = { field ->
                Box {
                    if (query.isEmpty()) Text("Search apps", color = skin.onSurface.copy(alpha = 0.6f), fontSize = 17.sp)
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
