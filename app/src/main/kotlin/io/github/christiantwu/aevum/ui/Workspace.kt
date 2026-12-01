package io.github.christiantwu.aevum.ui

import androidx.compose.foundation.ExperimentalFoundationApi
import androidx.compose.foundation.combinedClickable
import androidx.compose.foundation.gestures.Orientation
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.pager.PagerDefaults
import androidx.compose.foundation.pager.rememberPagerState
import androidx.compose.ui.input.nestedscroll.NestedScrollConnection
import androidx.compose.ui.input.nestedscroll.NestedScrollSource
import androidx.compose.ui.layout.onPlaced
import androidx.compose.runtime.DisposableEffect
import androidx.compose.ui.unit.Velocity
import io.github.christiantwu.aevum.LocalAevum
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import io.github.christiantwu.aevum.data.QUARTERS
import io.github.christiantwu.aevum.data.quarterRect
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.foundation.layout.IntrinsicSize
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.animation.core.Animatable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.ui.graphics.TransformOrigin
import kotlin.math.abs
import kotlin.math.ceil
import kotlin.math.floor
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.launch
import androidx.compose.animation.core.animateDpAsState
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.animateIntOffsetAsState
import androidx.compose.animation.core.spring
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxScope
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.asPaddingValues
import androidx.compose.foundation.layout.displayCutout
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.navigationBars
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.requiredSize
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBars
import androidx.compose.foundation.layout.systemBars
import androidx.compose.foundation.layout.union
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.layout.windowInsetsPadding
import androidx.compose.foundation.pager.HorizontalPager
import androidx.compose.foundation.pager.PagerState
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.SideEffect
import androidx.compose.runtime.derivedStateOf
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.runtime.snapshotFlow
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.geometry.lerp
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.CompositingStrategy
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.boundsInWindow
import androidx.compose.ui.layout.layout
import androidx.compose.ui.layout.onGloballyPositioned
import androidx.compose.ui.layout.onSizeChanged
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalLayoutDirection
import androidx.compose.ui.platform.LocalWindowInfo
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.Constraints
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.IntSize
import androidx.compose.ui.unit.LayoutDirection
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.lerp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.util.lerp
import io.github.christiantwu.aevum.data.AppEntry
import io.github.christiantwu.aevum.data.AppItem
import io.github.christiantwu.aevum.data.DropTarget
import io.github.christiantwu.aevum.data.FolderItem
import io.github.christiantwu.aevum.data.HomeItem
import io.github.christiantwu.aevum.data.HomeLayout
import io.github.christiantwu.aevum.data.WidgetItem
import io.github.christiantwu.aevum.data.spanX
import io.github.christiantwu.aevum.data.spanY
import io.github.christiantwu.aevum.icons.IconCache
import kotlin.math.roundToInt

/** What home-screen items can do; bundled so it threads through the grid as one stable value. */
class HomeActions(
    val launch: (AppEntry, Rect, String) -> Unit,
    val openFolder: (Long, Rect, Int) -> Unit,
)

private val PlacementSpring = spring<IntOffset>(dampingRatio = 0.8f, stiffness = 400f)
private val FolderSizeSpring = spring<Dp>(dampingRatio = 0.8f, stiffness = 360f)
private val FolderMorphSpring = spring<Float>(dampingRatio = 0.8f, stiffness = 360f)

// ---------------------------------------------------------------------------------------------
// Pages
// ---------------------------------------------------------------------------------------------

/** Space kept clear under the grid for the page dots and the floating dock. */
private val DotsHeight = 24.dp
private val DockReserve = 108.dp

/**
 * The pages. With [feedPages] set to 1 the first pager page is [feed], drawn edge to edge; the
 * home pages follow it. Home pages keep clear of the system bars and of the dock themselves.
 */
@Composable
fun Workspace(
    layout: HomeLayout,
    apps: Map<String, AppEntry>,
    pager: PagerState,
    pagesPerScreen: Int,
    feedPages: Int,
    feedReveal: () -> Float,
    feed: @Composable () -> Unit,
    editor: HomeEditor,
    openFolderId: Long?,
    actions: HomeActions,
    onLongPressEmpty: () -> Unit,
    modifier: Modifier = Modifier,
) {
    val density = LocalDensity.current
    val direction = LocalLayoutDirection.current
    // System bars and cutout only. safeDrawing also contains the keyboard, and the keyboard moves
    // on every frame of a search pull: the whole home screen would re-lay-out with it.
    val insets = WindowInsets.systemBars.union(WindowInsets.displayCutout)
    var pagerBounds by remember { mutableStateOf(Rect.Zero) }
    val left = insets.getLeft(density, direction)
    val top = insets.getTop(density)
    val right = insets.getRight(density, direction)
    val bottom = insets.getBottom(density) + with(density) { (DotsHeight + DockReserve).roundToPx() }
    SideEffect {
        editor.grid = if (pagerBounds.isEmpty) Rect.Zero else Rect(
            pagerBounds.left + left, pagerBounds.top + top, pagerBounds.right - right, pagerBounds.bottom - bottom,
        )
    }

    Box(modifier.fillMaxSize().pointerInput(Unit) { detectTapGestures(onLongPress = { onLongPressEmpty() }) }) {
        HorizontalPager(
            state = pager,
            modifier = Modifier.fillMaxSize().onGloballyPositioned { pagerBounds = it.boundsInWindow() },
            // While an icon is in the air the pager only turns when the icon is held at an edge.
            userScrollEnabled = editor.session == null && editor.resizing == null,
            beyondViewportPageCount = 1,
            pageNestedScrollConnection = rememberHomePagerLink(pager),
        ) { index ->
            if (index < feedPages) {
                feed()
            } else {
                val screen = index - feedPages
                Row(Modifier.fillMaxSize().windowInsetsPadding(insets).padding(bottom = DotsHeight + DockReserve)) {
                    repeat(pagesPerScreen) { slot ->
                        PageGrid(
                            page = screen * pagesPerScreen + slot,
                            layout = layout,
                            apps = apps,
                            editor = editor,
                            openFolderId = openFolderId,
                            actions = actions,
                            modifier = Modifier.weight(1f).fillMaxHeight(),
                        )
                    }
                }
            }
        }
        Row(
            Modifier
                .align(Alignment.BottomCenter)
                .windowInsetsPadding(WindowInsets.navigationBars)
                .padding(bottom = DockReserve)
                .fillMaxWidth()
                .height(DotsHeight)
                .graphicsLayer { alpha = 1f - feedReveal() },
            horizontalArrangement = Arrangement.Center,
            verticalAlignment = Alignment.CenterVertically,
        ) {
            if (pager.pageCount > 1) {
                repeat(pager.pageCount) { i ->
                    PageMark(here = i == pager.currentPage, leftPage = i < feedPages)
                }
            }
        }
    }
}

@Composable
private fun PageGrid(
    page: Int,
    layout: HomeLayout,
    apps: Map<String, AppEntry>,
    editor: HomeEditor,
    openFolderId: Long?,
    actions: HomeActions,
    modifier: Modifier = Modifier,
) {
    BoxWithConstraints(modifier) {
        val density = LocalDensity.current
        // Icons sit as far from the page's edges as from each other (see pageSideInset).
        val iconPx = with(density) { LocalIconSize.current.toPx() }
        val inset = pageSideInset(constraints.maxWidth.toFloat(), layout.columns, iconPx).roundToInt()
        val cellW = (constraints.maxWidth - 2 * inset) / layout.columns
        val cellH = constraints.maxHeight / layout.rows
        val cellWidth = with(density) { cellW.toDp() }
        val cellHeight = with(density) { cellH.toDp() }

        DropCellMark(page, editor, inset, cellW, cellH, cellWidth, cellHeight)

        layout.desktop.forEach { placed ->
            if (placed.page == page) {
                key(placed.item.id) {
                    // Widgets sit at their quarter-cell rectangle; everything else fills its cells.
                    val q = placed.quarterRect()
                    val offset by animateIntOffsetAsState(
                        if (q != null) IntOffset(inset + q.x * cellW / QUARTERS, q.y * cellH / QUARTERS) else IntOffset(inset + placed.col * cellW, placed.row * cellH),
                        PlacementSpring,
                        label = "cell",
                    )
                    val targetW = if (q != null) cellWidth * q.w / QUARTERS else cellWidth * placed.item.spanX
                    val targetH = if (q != null) cellHeight * q.h / QUARTERS else cellHeight * placed.item.spanY
                    val boxW = if (placed.item is FolderItem) animateDpAsState(targetW, FolderSizeSpring, label = "folderW").value else targetW
                    val boxH = if (placed.item is FolderItem) animateDpAsState(targetH, FolderSizeSpring, label = "folderH").value else targetH
                    Box(
                        Modifier.offset { offset }.size(boxW, boxH),
                        contentAlignment = Alignment.Center,
                    ) {
                        HomeItemView(placed.item, apps, editor, openFolderId, actions, showLabel = true, cellWidth = cellWidth, cellHeight = cellHeight)
                    }
                }
            }
        }
    }
}

/**
 * Where the icon in the air would land on this page. On its own so that the drop target changing,
 * as it does all through a drag, rebuilds this mark and not the page's whole grid.
 */
@Composable
private fun DropCellMark(page: Int, editor: HomeEditor, inset: Int, cellW: Int, cellH: Int, cellWidth: Dp, cellHeight: Dp) {
    val target = editor.target
    if (target is DropTarget.Cell && target.page == page) {
        val spanX = editor.session?.spanX ?: 1
        val spanY = editor.session?.spanY ?: 1
        val wide = spanX > 1 || spanY > 1
        Box(
            Modifier
                .offset { IntOffset(inset + target.col * cellW, target.row * cellH) }
                .size(cellWidth * spanX, cellHeight * spanY)
                .padding(horizontal = if (wide) 6.dp else 10.dp, vertical = if (wide) 6.dp else 14.dp)
                .clip(RoundedCornerShape(26.dp))
                .background(skin.outline.copy(alpha = 0.12f))
                .border(1.5.dp, skin.outline.copy(alpha = 0.55f), RoundedCornerShape(26.dp)),
        )
    }
}

/**
 * One item of the home screen or dock, and its part in a drag. An app held over it means "into
 * it": behind an app a folder's plate grows out, a small folder's face grows, a large folder
 * swells a little. A drop then lands on the folder's face (see [MergeLanding]).
 */
@Composable
private fun HomeItemView(
    item: HomeItem,
    apps: Map<String, AppEntry>,
    editor: HomeEditor,
    openFolderId: Long?,
    actions: HomeActions,
    showLabel: Boolean,
    cellWidth: Dp? = null,
    cellHeight: Dp? = null,
) {
    val id = item.id
    // Named once, so an app's icon and the ghost of it that turns into a folder cannot differ.
    val style = skin.iconAccent
    // The drag's state is the same for every item; through this only the ones it concerns rebuild.
    val role by remember(id, editor) { derivedStateOf { editor.role(id) } }
    val hidden = (role and ROLE_HIDDEN) != 0 || openFolderId == id
    val receiving = (role and ROLE_RECEIVING) != 0
    val arrival = if ((role and ROLE_ARRIVING) != 0) editor.merging?.takeIf { it.fits(item) } else null
    val hover = animateFloatAsState(if (receiving) 1f else 0f, MergeHoverSpring, label = "merge")
    // Whether a plate is still closing after the app has moved on. Held from the app arriving
    // until the plate has closed, not read off how far it has grown: an app that only brushes
    // past leaves a plate that has barely started but is still gathering speed, and a line on
    // its size alone took that plate away, put it back a frame later and took it away again.
    var closing by remember { mutableStateOf(false) }
    val large = (item as? FolderItem)?.large == true
    val ring = !large && (receiving || closing)
    val grow: (() -> Float)? = if (ring || (!large && arrival != null)) {
        { 1f + MERGE_GROW * (hover.value + (arrival?.plateGrow() ?: 0f)) }
    } else {
        null
    }
    Box(
        Modifier.graphicsLayer {
            alpha = if (hidden) 0f else 1f
            // A large folder already reaches its neighbours: it only swells enough to be seen.
            val s = if (large) 1f + 0.04f * hover.value else 1f
            scaleX = s
            scaleY = s
        },
    ) {
        if (ring) {
            LaunchedEffect(receiving) {
                if (receiving) {
                    closing = true
                } else {
                    // Closed far enough that nothing of it shows past the icon, and below this
                    // the spring's last rebound never brings it back into view.
                    snapshotFlow { hover.value <= 0.02f }.first { it }
                    closing = false
                }
            }
            val spot = remember { IconPosition() }
            if (receiving) {
                DisposableEffect(spot) {
                    val mine = MergeReceiver(id, hover, spot)
                    editor.receiver = mine
                    onDispose { if (editor.receiver === mine) editor.receiver = null }
                }
            }
            // Exactly over the icon, which is the first child of the item's column and centred in
            // it. Behind an app this is the folder's plate growing out from under it; over a
            // folder it draws nothing and only tells a drop where the face is. Its position is
            // taken outside the plate's scaling: the icon's own box, whatever the plate has grown to.
            Box(
                Modifier
                    .align(Alignment.TopCenter)
                    .onPlaced { spot.coordinates = it }
                    .size(LocalIconSize.current)
                    .then(if (item is AppItem) Modifier.folderGlyphPlate(grow) else Modifier),
            )
        }
        when (item) {
            is AppItem -> {
                val entry = apps[item.appKey]
                if (entry != null) {
                    AppIcon(
                        entry,
                        onLaunch = { e, bounds -> actions.launch(e, bounds, "home") },
                        showLabel = showLabel,
                        trackHomeBounds = true,
                        style = style,
                        onLongPress = { e, bounds, lifted -> editor.begin(DragSource.Existing(item.id), DragVisual.App(e, lifted), bounds) },
                    )
                }
            }
            is FolderItem -> {
                val entries = remember(item, apps) { item.apps.mapNotNull { apps[it.appKey] } }
                // An app that cannot be shown leaves the face one short of the layout's numbering.
                val arriving = arrival?.takeIf { entries.size == item.apps.size }
                if (cellWidth != null && cellHeight != null) {
                    AnimatedHomeFolder(
                        folder = item,
                        apps = entries,
                        cellWidth = cellWidth,
                        cellHeight = cellHeight,
                        showLabel = showLabel,
                        onLaunch = { app, bounds -> actions.launch(app, bounds, "folder") },
                        onOpen = { bounds, page -> actions.openFolder(item.id, bounds, page) },
                        onLongPress = { bounds, page ->
                            editor.begin(DragSource.Existing(item.id), DragVisual.Folder(item, page), bounds, spanX = item.spanX, spanY = item.spanY)
                        },
                        grow = grow,
                        arrival = arriving,
                    )
                } else {
                    FolderIcon(
                        folder = item,
                        apps = entries,
                        onOpen = { bounds -> actions.openFolder(item.id, bounds, 0) },
                        onLongPress = { bounds -> editor.begin(DragSource.Existing(item.id), DragVisual.Folder(item), bounds) },
                        showLabel = showLabel,
                        grow = grow,
                        arrival = arriving,
                    )
                }
                val made = arriving?.takeIf { it.madeFrom != null }
                if (made != null) {
                    val rtl = LocalLayoutDirection.current == LayoutDirection.Rtl
                    // The app the folder was made around, where its own icon was a frame ago,
                    // shrinking into its place on the face. Touches pass through it to the folder.
                    IconGhost(
                        entries[0],
                        showLabel,
                        style,
                        iconLayer = {
                            val p = made.progress.value
                            val s = lerp(1f, FOLDER_MINI, p)
                            scaleX = s
                            scaleY = s
                            translationX = folderSlotDx(0, size.width, rtl) * p
                            translationY = folderSlotDy(0, made.count, size.width) * p
                            alpha = made.flyerAlpha()
                            // An offscreen buffer would cut the icon's shadow off at its box.
                            compositingStrategy = CompositingStrategy.ModulateAlpha
                        },
                        labelAlpha = { made.oldLabelAlpha() },
                    )
                }
            }
            is WidgetItem -> WidgetView(item, editor)
        }
    }
}

/**
 * Smoothly morphs a home-screen folder between its compact 1×1 icon and its enlarged 2×2 3×3-grid
 * plate. Settled states render [FolderIcon] or [LargeFolder] directly with zero extra overhead.
 */
@Composable
private fun AnimatedHomeFolder(
    folder: FolderItem,
    apps: List<AppEntry>,
    cellWidth: Dp,
    cellHeight: Dp,
    showLabel: Boolean,
    onLaunch: (AppEntry, Rect) -> Unit,
    onOpen: (Rect, Int) -> Unit,
    onLongPress: (Rect, Int) -> Unit,
    grow: (() -> Float)? = null,
    arrival: MergeLanding? = null,
) {
    val morph by animateFloatAsState(if (folder.large) 1f else 0f, FolderMorphSpring, label = "folderMorph")
    when {
        morph <= 0.002f && !folder.large -> FolderIcon(
            folder = folder,
            apps = apps,
            onOpen = { bounds -> onOpen(bounds, 0) },
            onLongPress = { bounds -> onLongPress(bounds, 0) },
            showLabel = showLabel,
            grow = grow,
            arrival = arrival,
        )
        morph >= 0.998f && folder.large -> LargeFolder(
            folder = folder,
            apps = apps,
            onLaunch = onLaunch,
            onOpen = onOpen,
            onLongPress = onLongPress,
        )
        else -> {
            val t = morph.coerceIn(0f, 1f)
            val icon = LocalIconSize.current
            val lift = 11.dp
            val left = (cellWidth - icon) / 2
            val top = (cellHeight - icon) / 2 - lift
            val plateW = lerp(icon, cellWidth + icon, t)
            val plateH = lerp(icon, cellHeight + icon, t)
            val largeW = cellWidth + icon
            val largeH = cellHeight + icon
            val corner = lerp(icon * 0.5f, icon * 0.42f, t)
            val shape = RoundedCornerShape(corner)
            // At rest small, a folder is a flat plate in the icon shape (see FolderGlyph); large, a
            // frosted one. The small plate gives way to the frosted one early, so neither end jumps.
            val smallPlate = (1f - t / 0.35f).coerceIn(0f, 1f)
            Box(Modifier.fillMaxSize()) {
                Box(Modifier.offset(left, top).size(plateW, plateH)) {
                    if (smallPlate < 1f) {
                        Box(
                            Modifier
                                .matchParentSize()
                                .graphicsLayer { alpha = 1f - smallPlate }
                                .folderPlate(shape, elevation = lerp(0.dp, 8.dp, t)),
                        )
                    }
                    if (smallPlate > 0f) {
                        Box(
                            Modifier
                                .size(minOf(plateW, plateH))
                                .graphicsLayer { alpha = smallPlate }
                                .folderGlyphPlate(),
                        )
                    }
                    Box(
                        Modifier
                            .matchParentSize()
                            .clip(shape),
                        contentAlignment = Alignment.Center,
                    ) {
                        // Compact 2×2 preview scales up and fades out as the folder enlarges.
                        val smallAlpha = (1f - t / 0.45f).coerceIn(0f, 1f)
                        if (smallAlpha > 0.01f) {
                            val mini = icon * FOLDER_MINI
                            val gap = icon * FOLDER_GAP
                            val s = (plateW / icon).coerceAtLeast(0.01f)
                            Box(
                                Modifier
                                    .requiredSize(icon, icon)
                                    .graphicsLayer {
                                        scaleX = s
                                        scaleY = s
                                        alpha = smallAlpha
                                    },
                                contentAlignment = Alignment.Center,
                            ) {
                                Column(verticalArrangement = Arrangement.spacedBy(gap)) {
                                    // As FolderGlyph draws them, so neither end of the morph jumps.
                                    val miniStyle = skin.iconAccent.mini()
                                    apps.take(4).chunked(2).forEach { row ->
                                        Row(horizontalArrangement = Arrangement.spacedBy(gap)) {
                                            row.forEach { IconImage(it, mini, style = miniStyle) }
                                            if (row.size == 1) Spacer(Modifier.size(mini))
                                        }
                                    }
                                }
                            }
                        }
                        // Enlarged 3×3 grid scales in smoothly inside the growing plate.
                        val largeAlpha = ((t - 0.2f) / 0.55f).coerceIn(0f, 1f)
                        if (largeAlpha > 0.01f) {
                            val s = (plateW / largeW).coerceAtLeast(0.01f)
                            Box(
                                Modifier
                                    .requiredSize(largeW, largeH)
                                    .graphicsLayer {
                                        scaleX = s
                                        scaleY = s
                                        alpha = largeAlpha
                                    },
                                contentAlignment = Alignment.Center,
                            ) {
                                LargeFolderGrid(apps, page = 0, width = largeW, height = largeH)
                            }
                        }
                    }
                }
                if (showLabel) {
                    Text(
                        folder.title.ifBlank { "Folder" },
                        style = OnWallpaper,
                        fontSize = 12.sp,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                        textAlign = TextAlign.Center,
                        // As wide as a small folder's label, growing to a large one's.
                        modifier = Modifier
                            .align(Alignment.TopCenter)
                            .offset(y = top + plateH + 6.dp)
                            .widthIn(max = lerp(icon + 20.dp, cellWidth * 2, t)),
                    )
                }
            }
        }
    }
}

/**
 * A large folder: its apps as a 3×3 grid on a plate, launched straight from here. More than nine
 * swipe in pages of nine. A tap between the apps opens the folder; a long press anywhere lifts it.
 *
 * The plate's edges are where the outer edges of a 2×2 block of app icons would be, and its name
 * sits where the bottom row's labels would: it reads as part of the grid, not something over it.
 */
@OptIn(ExperimentalFoundationApi::class)
@Composable
private fun LargeFolder(
    folder: FolderItem,
    apps: List<AppEntry>,
    onLaunch: (AppEntry, Rect) -> Unit,
    onOpen: (Rect, Int) -> Unit,
    onLongPress: (Rect, Int) -> Unit,
) {
    val env = LocalAevum.current
    val current = skin
    val plate = remember { IconPosition() }
    val pages = ((apps.size + 8) / 9).coerceAtLeast(1)
    val pager = rememberPagerState { pages }
    // Apps not on the current page of a multi-page folder fall back to the folder's plate.
    val visibleStart = pager.currentPage * 9
    val offPageApps = remember(apps, visibleStart) {
        apps.filterIndexed { index, _ -> index !in visibleStart until (visibleStart + 9) }
    }
    DisposableEffect(offPageApps, plate) {
        val slots = offPageApps.map { it.key to plate }
        offPageApps.forEachIndexed { i, app -> env.homeIcons[slots[i]] = app to plate }
        onDispose { slots.forEach { env.homeIcons.remove(it) } }
    }
    val icon = LocalIconSize.current
    BoxWithConstraints(Modifier.fillMaxSize()) {
        val cellW = maxWidth / 2
        val cellH = maxHeight / 2
        // An icon sits this far above its cell's centre, to leave room for its label.
        val lift = 11.dp
        val plateW = cellW + icon
        val plateH = cellH + icon
        val left = (cellW - icon) / 2
        val top = (cellH - icon) / 2 - lift
        val shape = RoundedCornerShape(icon * 0.42f)
        val inset = minOf(plateW, plateH) * 0.05f
        val mini = minOf((plateW - inset * 2) / 3, (plateH - inset * 2) / 3) * 0.74f
        Box(
            Modifier
                .offset(left, top)
                .size(plateW, plateH)
                .onPlaced { plate.coordinates = it }
                // Lensed glass over the blurred wallpaper: no live blur, so pages still swipe freely.
                .folderPlate(shape, elevation = 8.dp)
                .combinedClickable(
                    interactionSource = remember { MutableInteractionSource() },
                    indication = null,
                    onLongClick = { onLongPress(plate.bounds(), pager.currentPage) },
                    onClick = { onOpen(plate.bounds(), pager.currentPage) },
                ),
        ) {
            HorizontalPager(
                state = pager,
                modifier = Modifier.fillMaxSize(),
                // With a single page, a swipe here belongs to the home screen's pages.
                userScrollEnabled = pages > 1,
            ) { page ->
                Column(Modifier.fillMaxSize().padding(inset)) {
                    apps.drop(page * 9).take(9).chunked(3).let { rows -> rows + List(3 - rows.size) { emptyList() } }.forEach { row ->
                        Row(Modifier.weight(1f).fillMaxWidth()) {
                            row.forEach { app ->
                                val position = remember { IconPosition() }
                                // Swiping home from this app shrinks it back into this exact spot.
                                DisposableEffect(app.key, position) {
                                    val slot = app.key to position
                                    env.homeIcons[slot] = app to position
                                    onDispose { env.homeIcons.remove(slot) }
                                }
                                Box(
                                    Modifier
                                        .weight(1f)
                                        .fillMaxHeight()
                                        .combinedClickable(
                                            interactionSource = remember { MutableInteractionSource() },
                                            indication = null,
                                            onLongClick = { onLongPress(plate.bounds(), pager.currentPage) },
                                            onClick = { onLaunch(app, position.bounds()) },
                                        )
                                        .semantics { contentDescription = app.label },
                                    contentAlignment = Alignment.Center,
                                ) {
                                    IconImage(app, mini, Modifier.onPlaced { position.coordinates = it })
                                }
                            }
                            repeat(3 - row.size) { Spacer(Modifier.weight(1f)) }
                        }
                    }
                }
            }
            if (pages > 1) {
                Row(
                    Modifier.align(Alignment.BottomCenter).padding(bottom = 4.dp),
                    horizontalArrangement = Arrangement.spacedBy(4.dp),
                ) {
                    repeat(pages) { i ->
                        Box(
                            Modifier
                                .size(4.dp)
                                .clip(CircleShape)
                                .background(current.onSurface.copy(alpha = if (i == pager.currentPage) 0.9f else 0.35f)),
                        )
                    }
                }
            }
        }
        Text(
            folder.title.ifBlank { "Folder" },
            style = OnWallpaper,
            fontSize = 12.sp,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis,
            modifier = Modifier.align(Alignment.TopCenter).offset(y = top + plateH + 6.dp),
        )
    }
}

/**
 * The open folder's plate: behind the contents, at the same in-between rect. It reads the zoom's
 * progress while composing, so it alone is rebuilt each frame; it holds no children.
 */
@Composable
private fun FolderPlate(frame: Modifier, progress: () -> Float, originCorner: Dp) {
    val current = skin
    val p = progress().coerceIn(0f, 1f)
    Box(
        frame.panel(
            RoundedCornerShape(lerp(originCorner, 36.dp, p)),
            color = current.folder,
            elevation = 16.dp,
            blur = 14.dp,
            tint = androidx.compose.ui.graphics.lerp(Color.White.copy(alpha = 0.10f), Color.Black.copy(alpha = 0.26f), p),
        ),
    )
}

/** Static 3×3 grid matching [LargeFolder], used while dragging or zooming open. */
@Composable
private fun LargeFolderGrid(apps: List<AppEntry>, page: Int, width: Dp, height: Dp, modifier: Modifier = Modifier) {
    val inset = minOf(width, height) * 0.05f
    val mini = minOf((width - inset * 2) / 3, (height - inset * 2) / 3) * 0.74f
    Column(modifier.size(width, height).padding(inset)) {
        apps.drop(page * 9).take(9).chunked(3).let { rows -> rows + List(3 - rows.size) { emptyList() } }.forEach { row ->
            Row(Modifier.weight(1f).fillMaxWidth()) {
                row.forEach { app ->
                    Box(Modifier.weight(1f).fillMaxHeight(), contentAlignment = Alignment.Center) {
                        IconImage(app, mini)
                    }
                }
                repeat(3 - row.size) { Spacer(Modifier.weight(1f)) }
            }
        }
    }
}

// ---------------------------------------------------------------------------------------------
// Dock
// ---------------------------------------------------------------------------------------------

/** One home page's width between the system bars, in pixels: what its columns are set across. */
@Composable
private fun homePageWidth(pagesPerScreen: Int): Float {
    val density = LocalDensity.current
    val direction = LocalLayoutDirection.current
    val insets = WindowInsets.systemBars.union(WindowInsets.displayCutout)
    val width = LocalWindowInfo.current.containerSize.width - insets.getLeft(density, direction) - insets.getRight(density, direction)
    return width.toFloat() / pagesPerScreen.coerceAtLeast(1)
}

@Composable
fun Dock(
    layout: HomeLayout,
    apps: Map<String, AppEntry>,
    editor: HomeEditor,
    openFolderId: Long?,
    actions: HomeActions,
    pagesPerScreen: Int,
    modifier: Modifier = Modifier,
    layerBlock: androidx.compose.ui.graphics.GraphicsLayerScope.() -> Unit,
) {
    // While an icon is being dragged the dock shows what a drop would produce: the dragged item
    // is taken out, and a gap opens where it would be inserted.
    val lifted = if (editor.dragging) editor.draggedId else null
    val items = layout.dock.filter { it.id != lifted }
    // Only a target in the dock moves anything here; the drag's target changes all over the pages.
    val gap = remember(editor) { derivedStateOf { (editor.target as? DropTarget.Dock)?.index } }.value
    val slots = (items.size + if (gap != null) 1 else 0).coerceAtLeast(1)

    BoxWithConstraints(
        modifier
            .windowInsetsPadding(WindowInsets.navigationBars)
            .padding(horizontal = 16.dp, vertical = 12.dp)
            .widthIn(max = 520.dp)
            .fillMaxWidth()
            .height(84.dp)
            .onGloballyPositioned { editor.dock = it.boundsInWindow() }
            .dockPlate(layerBlock),
    ) {
        val density = LocalDensity.current
        val icon = LocalIconSize.current
        val iconPx = with(density) { icon.roundToPx() }
        // The dock's icons sit as far apart as the home page's columns, in the middle of the
        // plate: with as many of them as there are columns, each is under a column.
        val cell = pageCellWidth(homePageWidth(pagesPerScreen), layout.columns, iconPx.toFloat())
        SideEffect { editor.dockCell = cell }
        val slotW = dockSlotWidth(constraints.maxWidth.toFloat(), slots, cell, iconPx.toFloat())
        val first = (constraints.maxWidth - slots * slotW) / 2f
        val top = (constraints.maxHeight - iconPx) / 2
        items.forEachIndexed { index, item ->
            val slot = if (gap != null && index >= gap) index + 1 else index
            key(item.id) {
                val offset by animateIntOffsetAsState(
                    IntOffset((first + slot * slotW + (slotW - iconPx) / 2f).roundToInt(), top),
                    PlacementSpring,
                    label = "dock",
                )
                Box(Modifier.offset { offset }) { HomeItemView(item, apps, editor, openFolderId, actions, showLabel = false) }
            }
        }
    }
}

// ---------------------------------------------------------------------------------------------
// Drag overlay, remove target, icon menu
// ---------------------------------------------------------------------------------------------

/** The icon in the air. Drawn above everything, so it can travel between pages, the dock and the drawer. */
@Composable
fun DragOverlay(editor: HomeEditor, apps: Map<String, AppEntry>) {
    val session = editor.session ?: return
    val density = LocalDensity.current
    val width = with(density) { session.origin.width.toDp() }
    val height = with(density) { session.origin.height.toDp() }
    val isLargeFolder = (session.visual as? DragVisual.Folder)?.folder?.large == true
    val raised = if (session.visual is DragVisual.Widget || isLargeFolder) 1.04f else APP_LIFT
    // Landing in a folder the icon keeps its lift and shrinks by the landing's own scale instead:
    // two springs letting go of its size at once would not end at a mini icon's.
    val settles = editor.landing && editor.merging == null
    val lift by animateFloatAsState(if (settles) 1f else raised, spring(dampingRatio = 0.6f, stiffness = 500f), label = "lift")
    val icon = LocalIconSize.current
    Box(
        Modifier
            .offset { editor.overlayTopLeft().let { IntOffset(it.x.roundToInt(), it.y.roundToInt()) } }
            .graphicsLayer {
                val s = lift * editor.overlayScale()
                scaleX = s
                scaleY = s
                alpha = editor.overlayAlpha()
                // An offscreen buffer would cut the icon's shadow off at its box as it fades.
                compositingStrategy = CompositingStrategy.ModulateAlpha
            },
    ) {
        when (val visual = session.visual) {
            is DragVisual.App -> {
                // Held over the drawer it keeps the plate it was lifted with. Once it moves the
                // drawer is gone and it can only land among home's icons, so it takes their plate on
                // the way: in a slot or a folder's face it would otherwise change colour as it lands.
                val style = if (editor.dragging) skin.iconAccent else visual.style
                IconImage(visual.entry, width, style = style)
            }
            is DragVisual.Folder -> {
                val entries = remember(visual, apps) { visual.folder.apps.mapNotNull { apps[it.appKey] } }
                if (visual.folder.large) {
                    val shape = RoundedCornerShape(icon * 0.42f)
                    Box(Modifier.size(width, height).folderPlate(shape, elevation = 12.dp)) {
                        LargeFolderGrid(entries, visual.page, width, height)
                    }
                } else {
                    FolderGlyph(entries, width)
                }
            }
            is DragVisual.Widget -> {
                Box(Modifier.size(width, height).clip(RoundedCornerShape(24.dp)).background(Color.White.copy(alpha = 0.18f))) {
                    visual.snapshot?.let { Image(it, contentDescription = null, modifier = Modifier.fillMaxSize()) }
                }
            }
        }
    }
}

@Composable
fun BoxScope.RemoveTarget(editor: HomeEditor) {
    val session = editor.session
    val visible = editor.dragging && !editor.landing
    val shown by animateFloatAsState(if (visible) 1f else 0f, spring(dampingRatio = 0.9f, stiffness = 500f), label = "remove")
    if (shown < 0.01f) return
    val armed = editor.target == DropTarget.Remove
    val label = if (session?.source is DragSource.New) "Cancel" else "Remove"
    Box(
        Modifier
            .align(Alignment.TopCenter)
            .windowInsetsPadding(WindowInsets.statusBars)
            .padding(top = 14.dp)
            .panel(
                RoundedCornerShape(50),
                color = if (armed) skin.dangerFill else skin.card,
                blur = 10.dp,
                tint = if (armed) Color(0xFFE5484D).copy(alpha = 0.55f) else Color.Black.copy(alpha = 0.28f),
                layerBlock = {
                    alpha = shown.coerceIn(0f, 1f)
                    translationY = -(1f - shown) * 40.dp.toPx()
                    val s = if (armed) 1.08f else 1f
                    scaleX = s
                    scaleY = s
                },
            )
            .padding(horizontal = 26.dp, vertical = 12.dp),
    ) {
        Text(label, color = if (armed) skin.onDangerFill else skin.onSurface, fontSize = 15.sp, fontWeight = FontWeight.Medium)
    }
}

/** How large a menu entry's icon is. */
internal val MENU_ICON = 22.dp

class MenuEntry(
    val label: String,
    val destructive: Boolean = false,
    val icon: ImageBitmap? = null,
    /**
     * [icon] is dressed as app icons are, with room around it for a shadow ([IconCache.BLEED]):
     * it is drawn that much larger, so the icon itself fills its place.
     */
    val iconBleeds: Boolean = false,
    /** Draw a hairline above this entry: the line between an app's own actions and Aevum's. */
    val divider: Boolean = false,
    val action: () -> Unit,
)

/** The small menu a long press opens next to an icon. */
@Composable
fun ItemMenuPopup(anchor: Rect, entries: List<MenuEntry>, dismissible: Boolean, onDismiss: () -> Unit) {
    val density = LocalDensity.current
    val container = LocalWindowInfo.current.containerSize
    val margin = with(density) { 12.dp.toPx() }
    val top = with(density) { WindowInsets.statusBars.asPaddingValues().calculateTopPadding().toPx() }
    var size by remember { mutableStateOf(IntSize.Zero) }
    val scope = rememberCoroutineScope()

    // The menu grows out of what was pressed (the icon, widget or card) and shrinks back
    // into it when dismissed. 0 is a point at the anchor, 1 the whole menu; the spring overshoots
    // a little on the way in.
    val reveal = remember { Animatable(0f) }
    var placedAt by remember { mutableStateOf(Offset.Zero) }
    // Opening above what was pressed, the list runs bottom-up, so its first entries (an app's
    // quick actions) are always the ones nearest the finger.
    var opensUp by remember { mutableStateOf(false) }
    var leaving by remember { mutableStateOf(false) }
    LaunchedEffect(Unit) { reveal.animateTo(1f, spring(dampingRatio = 0.72f, stiffness = 300f)) }
    val leave: () -> Unit = {
        if (!leaving) {
            leaving = true
            scope.launch {
                reveal.animateTo(0f, spring(dampingRatio = 1f, stiffness = 600f))
                onDismiss()
            }
        }
    }

    if (dismissible) {
        Box(
            Modifier
                .fillMaxSize()
                .clickable(interactionSource = remember { MutableInteractionSource() }, indication = null, onClick = leave),
        )
    }
    Column(
        Modifier
            .offset {
                // Above the icon when there is room, otherwise below; kept on screen sideways.
                val x = (anchor.center.x - size.width / 2f).coerceIn(margin, (container.width - size.width - margin).coerceAtLeast(margin))
                val above = anchor.top - size.height - margin
                val below = anchor.bottom + margin * 2.5f
                // Above when there is room, else below, else (a very tall anchor) over its top.
                val up = above > top + margin
                val y = when {
                    up -> above
                    below + size.height < container.height - margin -> below
                    else -> anchor.top + margin
                }
                if (size != IntSize.Zero && opensUp != up) opensUp = up
                placedAt = Offset(x, y)
                IntOffset(x.roundToInt(), y.roundToInt())
            }
            .onSizeChanged { size = it }
            .widthIn(min = 210.dp, max = 280.dp)
            .width(IntrinsicSize.Max)
            .panel(
                RoundedCornerShape(22.dp),
                blur = 14.dp,
                tint = Color.Black.copy(alpha = 0.34f),
                layerBlock = {
                    val p = reveal.value
                    // Pinned to the anchor, so it grows out of it wherever the menu sits.
                    transformOrigin = if (size == IntSize.Zero) TransformOrigin.Center else TransformOrigin(
                        ((anchor.center.x - placedAt.x) / size.width).coerceIn(0f, 1f),
                        ((anchor.center.y - placedAt.y) / size.height).coerceIn(0f, 1f),
                    )
                    // Wider before it is taller: it opens out like a drop spreading, not a box scaling.
                    scaleX = 0.20f + 0.80f * p
                    scaleY = 0.08f + 0.92f * p
                    alpha = if (size == IntSize.Zero) 0f else (p * 3f).coerceIn(0f, 1f)
                },
            )
            .pointerInput(Unit) { detectTapGestures { } }
            .padding(vertical = 6.dp),
    ) {
        // The words arrive once there is room for them.
        Column(Modifier.graphicsLayer { alpha = ((reveal.value - 0.45f) / 0.45f).coerceIn(0f, 1f) }) {
            val ordered = if (opensUp) entries.asReversed() else entries
            ordered.forEachIndexed { index, entry ->
                // A divider sits between the same two entries whichever way the list runs.
                val line = if (opensUp) index > 0 && ordered[index - 1].divider else entry.divider
                if (line) {
                    Box(Modifier.padding(horizontal = 14.dp, vertical = 4.dp).fillMaxWidth().height(1.dp).background(skin.onSurface.copy(alpha = 0.14f)))
                }
                Row(
                    Modifier
                        .fillMaxWidth()
                        .clickable(enabled = !leaving) {
                            entry.action()
                            leave()
                        }
                        .padding(horizontal = 18.dp, vertical = 12.dp),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    entry.icon?.let {
                        Box(Modifier.size(MENU_ICON), contentAlignment = Alignment.Center) {
                            val side = if (entry.iconBleeds) MENU_ICON * IconCache.BLEED else MENU_ICON
                            Image(it, contentDescription = null, modifier = Modifier.requiredSize(side))
                        }
                        Spacer(Modifier.width(12.dp))
                    }
                    Text(
                        entry.label,
                        color = if (entry.destructive) skin.danger else skin.onSurface,
                        fontSize = 15.sp,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                    )
                }
            }
        }
    }
}

// ---------------------------------------------------------------------------------------------
// Open folder
// ---------------------------------------------------------------------------------------------

/**
 * A folder, opened. The folder itself zooms smoothly out of its [origin] rect into the expanded
 * view and shrinks back into it on close; [progress] is 0 at [origin] and 1 fully open.
 */
@Composable
fun BoxScope.FolderPanel(
    folder: FolderItem,
    apps: Map<String, AppEntry>,
    origin: Rect,
    page: Int,
    progress: () -> Float,
    editor: HomeEditor,
    onLaunch: (AppEntry, Rect) -> Unit,
    onRename: (String) -> Unit,
    onDismiss: () -> Unit,
) {
    val density = LocalDensity.current
    val current = skin
    val columns = 4
    val icon: Dp = LocalIconSize.current
    val entries = remember(folder, apps) { folder.apps.mapNotNull { apps[it.appKey] } }
    val gridRows = ((folder.apps.size + columns - 1) / columns).coerceIn(1, 4)

    BoxWithConstraints(Modifier.fillMaxSize()) {
        val w = constraints.maxWidth.toFloat()
        val h = constraints.maxHeight.toFloat()
        val targetW = with(density) { minOf(w - 40.dp.toPx(), 380.dp.toPx()).coerceAtLeast(1f) }
        val gridHeightDp = 96.dp * gridRows
        val targetH = with(density) {
            minOf((40.dp + 32.dp + 18.dp + gridHeightDp).toPx(), (h - 120.dp.toPx()).coerceAtLeast(200.dp.toPx()))
        }
        val target = Rect((w - targetW) / 2f, (h - targetH) / 2f, (w + targetW) / 2f, (h + targetH) / 2f)
        val fromRect = origin.takeUnless { it.isEmpty } ?: target
        val targetWDp = with(density) { targetW.toDp() }
        val targetHDp = with(density) { targetH.toDp() }
        val originWDp = with(density) { fromRect.width.toDp() }
        val originHDp = with(density) { fromRect.height.toDp() }

        val originCorner = if (folder.large) icon * 0.42f else icon * 0.5f
        // The progress is read only while laying out and drawing, never while composing: the zoom
        // moves and reshapes the folder each frame without rebuilding its icons and name field.
        // Only FolderPlate, which holds nothing, is rebuilt (its corners and tint change).
        val frame = Modifier.layout { measurable, _ ->
            val r = lerp(fromRect, target, progress())
            val placeable = measurable.measure(
                Constraints.fixed(r.width.roundToInt().coerceAtLeast(1), r.height.roundToInt().coerceAtLeast(1)),
            )
            layout(constraints.maxWidth, constraints.maxHeight) {
                placeable.place(r.left.roundToInt(), r.top.roundToInt())
            }
        }

        Box(
            Modifier
                .fillMaxSize()
                .graphicsLayer { alpha = progress().coerceIn(0f, 1f) }
                .background(current.scrim)
                .clickable(interactionSource = remember { MutableInteractionSource() }, indication = null, onClick = onDismiss),
        )

        FolderPlate(frame, progress, originCorner)

        Box(
            frame
                .graphicsLayer {
                    shape = RoundedCornerShape(lerp(originCorner, 36.dp, progress().coerceIn(0f, 1f)))
                    clip = true
                }
                .pointerInput(Unit) { detectTapGestures { } },
            contentAlignment = Alignment.Center,
        ) {
            // Compact folder contents at origin: seamlessly zooms and crossfades out as it opens.
            Box(
                Modifier
                    .requiredSize(originWDp, originHDp)
                    .graphicsLayer {
                        val p = progress()
                        val r = lerp(fromRect, target, p)
                        val s = (r.width / fromRect.width).coerceAtLeast(0.01f)
                        scaleX = s
                        scaleY = s
                        alpha = (1f - p.coerceIn(0f, 1f) / 0.42f).coerceIn(0f, 1f)
                    },
                contentAlignment = Alignment.Center,
            ) {
                if (folder.large) {
                    LargeFolderGrid(entries, page, originWDp, originHDp)
                } else {
                    val mini = originWDp * FOLDER_MINI
                    val gap = originWDp * FOLDER_GAP
                    // The folder's own face, which this zooms out of.
                    val miniStyle = current.iconAccent.mini()
                    Column(verticalArrangement = Arrangement.spacedBy(gap)) {
                        entries.take(4).chunked(2).forEach { row ->
                            Row(horizontalArrangement = Arrangement.spacedBy(gap)) {
                                row.forEach { IconImage(it, mini, style = miniStyle) }
                                if (row.size == 1) Spacer(Modifier.size(mini))
                            }
                        }
                    }
                }
            }

            // Expanded folder contents: laid out at target size, zoomed in smoothly with the plate.
            Column(
                Modifier
                    .requiredSize(targetWDp, targetHDp)
                    .graphicsLayer {
                        val p = progress()
                        val r = lerp(fromRect, target, p)
                        val s = (r.width / target.width).coerceAtLeast(0.01f)
                        scaleX = s
                        scaleY = s
                        alpha = ((p.coerceIn(0f, 1f) - 0.16f) / 0.54f).coerceIn(0f, 1f)
                    }
                    .padding(horizontal = 12.dp, vertical = 20.dp),
                horizontalAlignment = Alignment.CenterHorizontally,
            ) {
                var title by remember(folder.id) { mutableStateOf(folder.title) }
                BasicTextField(
                    value = title,
                    onValueChange = {
                        title = it
                        onRename(it)
                    },
                    singleLine = true,
                    textStyle = TextStyle(color = current.onSurface, fontSize = 20.sp, fontWeight = FontWeight.SemiBold),
                    cursorBrush = SolidColor(current.onSurface),
                    modifier = Modifier.fillMaxWidth().padding(horizontal = 16.dp),
                    decorationBox = { field ->
                        Box {
                            if (title.isEmpty()) {
                                Text("Folder", color = current.onSurface.copy(alpha = 0.5f), fontSize = 20.sp, fontWeight = FontWeight.SemiBold)
                            }
                            field()
                        }
                    },
                )
                Spacer(Modifier.height(18.dp))
                Column(
                    Modifier.fillMaxWidth().weight(1f).verticalScroll(rememberScrollState()),
                    verticalArrangement = Arrangement.spacedBy(14.dp),
                ) {
                    folder.apps.chunked(columns).forEach { row ->
                        Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceEvenly) {
                            row.forEach { item ->
                                val entry = apps[item.appKey]
                                Box(Modifier.width(icon + 20.dp), contentAlignment = Alignment.Center) {
                                    if (entry != null) {
                                        AppIcon(
                                            entry,
                                            onLaunch = onLaunch,
                                            onWallpaper = false,
                                            onLongPress = { e, bounds, lifted -> editor.begin(DragSource.Existing(item.id), DragVisual.App(e, lifted), bounds) },
                                            modifier = Modifier.graphicsLayer { alpha = if (editor.hiddenId == item.id) 0f else 1f },
                                        )
                                    }
                                }
                            }
                            repeat(columns - row.size) { Spacer(Modifier.width(icon + 20.dp)) }
                        }
                    }
                }
            }
        }
    }
}

/**
 * How the home pages hear from a scrollable inside one of them (a large folder's own pager):
 * Compose's usual link, with two changes.
 *
 * It never moves the pages under an animation already moving them. A swipe that starts on a
 * folder while the pages are still settling from the swipe before cuts that settle short; the
 * pager then starts a fresh one aimed at a page it picks at that moment, and if the folder's
 * swipe went on nudging the pages meanwhile, that settle ended between two pages, and the
 * settle meant for the folder swipe's end was skipped because the first was still running: the
 * pages were left stuck part-turned.
 *
 * And a swipe let go of with the pages part-turned finishes the turn toward where it was
 * heading, as a swipe anywhere else on the screen does, instead of falling back to the nearer
 * page whatever its speed.
 */
@Composable
private fun rememberHomePagerLink(pager: PagerState): NestedScrollConnection {
    val usual = PagerDefaults.pageNestedScrollConnection(pager, Orientation.Horizontal)
    return remember(pager, usual) {
        object : NestedScrollConnection {
            override fun onPreScroll(available: Offset, source: NestedScrollSource): Offset =
                if (pager.isScrollInProgress) Offset.Zero else usual.onPreScroll(available, source)

            override fun onPostScroll(consumed: Offset, available: Offset, source: NestedScrollSource): Offset =
                usual.onPostScroll(consumed, available, source)

            override suspend fun onPreFling(available: Velocity): Velocity = usual.onPreFling(available)

            override suspend fun onPostFling(consumed: Velocity, available: Velocity): Velocity {
                if (abs(pager.currentPageOffsetFraction) <= 0.001f) return usual.onPostFling(consumed, available)
                // Part-turned, the finger was moving the pages, so its whole speed counts: a folder
                // pager held at its first or last page reports the speed as its own, though its
                // snap went nowhere.
                pager.animateScrollToPage(pager.restingPage(consumed.x + available.x))
                return Velocity(available.x, 0f)
            }
        }
    }
}

/**
 * The page a sideways swipe let go of at [velocityX] (px/s, positive toward the left-hand page)
 * comes to rest on: the next page its way if it was moving fast enough, else the nearer one.
 */
internal fun PagerState.restingPage(velocityX: Float): Int {
    val at = currentPage + currentPageOffsetFraction
    return when {
        velocityX < -PAGE_TURN_SPEED -> ceil(at)
        velocityX > PAGE_TURN_SPEED -> floor(at)
        else -> at.roundToInt().toFloat()
    }.toInt().coerceIn(0, pageCount - 1)
}

/** How fast (px/s) a released swipe must be moving to turn the page even short of halfway. */
private const val PAGE_TURN_SPEED = 800f
