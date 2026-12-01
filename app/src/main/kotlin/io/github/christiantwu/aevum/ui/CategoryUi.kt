package io.github.christiantwu.aevum.ui

import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.spring
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.interaction.collectIsPressedAsState
import androidx.compose.foundation.ExperimentalFoundationApi
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.combinedClickable
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxScope
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.asPaddingValues
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.ime
import androidx.compose.foundation.layout.navigationBars
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.requiredSize
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBars
import androidx.compose.foundation.layout.union
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.layout.windowInsetsPadding
import androidx.compose.foundation.lazy.grid.GridCells
import androidx.compose.foundation.lazy.grid.LazyVerticalGrid
import androidx.compose.foundation.lazy.grid.items
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.derivedStateOf
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.geometry.lerp
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.hapticfeedback.HapticFeedbackType
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.LayoutCoordinates
import androidx.compose.ui.layout.boundsInWindow
import androidx.compose.ui.layout.layout
import androidx.compose.ui.layout.onGloballyPositioned
import androidx.compose.ui.layout.onPlaced
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalFocusManager
import androidx.compose.ui.platform.LocalHapticFeedback
import androidx.compose.ui.platform.LocalSoftwareKeyboardController
import androidx.compose.ui.platform.LocalWindowInfo
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.TextRange
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.input.KeyboardCapitalization
import androidx.compose.ui.text.input.TextFieldValue
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Constraints
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.lerp
import androidx.compose.ui.unit.sp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import io.github.christiantwu.aevum.LocalAevum
import io.github.christiantwu.aevum.data.AppCategory
import io.github.christiantwu.aevum.data.AppEntry
import io.github.christiantwu.aevum.icons.IconStyle
import io.github.christiantwu.aevum.data.Categories
import io.github.christiantwu.aevum.data.ProfileKind
import kotlin.math.roundToInt
import androidx.compose.foundation.layout.wrapContentSize
import androidx.compose.ui.graphics.TransformOrigin
import androidx.compose.runtime.withFrameNanos
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.graphics.CompositingStrategy

// The launcher's "Categories" arrangement: the headings it is cut into, and the sheet that
// files an app or renames a category. Both apps share these; their cards are each app's own.

/** What the category sheet is doing: filing one app, or renaming one category. */
sealed interface CategoryTask {
    data class Assign(val entry: AppEntry) : CategoryTask
    data class Rename(val category: AppCategory) : CategoryTask
}

/**
 * How many category folders fit across the launcher: about 150 dp each, as an App Library's, so
 * two on a phone and five on an unfolded foldable.
 */
@Composable
fun categoryFolderColumns(): Int {
    val width = with(LocalDensity.current) { LocalWindowInfo.current.containerSize.width.toDp() }
    return ((width - 48.dp) / 150.dp).toInt().coerceIn(2, 6)
}

/** Which iOS-style category folder card in the app drawer is currently expanded. */
data class OpenCategoryFolder(
    val profile: ProfileKind,
    val categoryId: Long?,
    val origin: Rect,
) {
    val key: String get() = categoryFolderKey(profile, categoryId)
}

fun categoryFolderKey(profile: ProfileKind, categoryId: Long?): String = "${profile.name}-${categoryId ?: "other"}"

/**
 * An App Library-style category card: its first apps as large icons that open straight away, and,
 * when there are more than four, a cluster of small ones in the last corner that zooms the card
 * open into all of them. A long press on the card (or the cluster) opens the category's options.
 */
@OptIn(ExperimentalFoundationApi::class)
@Composable
fun CategoryFolderCard(
    title: String,
    apps: List<AppEntry>,
    /** Whether this category is open over the launcher: its card makes way. Read while drawing. */
    hidden: () -> Boolean,
    onOpen: (Rect) -> Unit,
    onMenu: ((Rect) -> Unit)?,
    onLaunch: (AppEntry, Rect) -> Unit,
    onLongPress: (AppEntry, Rect, IconStyle) -> Unit,
    modifier: Modifier = Modifier,
) {
    val env = LocalAevum.current
    val current = skin
    val haptics = LocalHapticFeedback.current
    val anchor = remember { Anchor() }
    val sorted = remember(apps) { apps.sortedBy { it.label.lowercase() } }
    val menu: (() -> Unit)? = onMenu?.let { handler ->
        {
            haptics.performHapticFeedback(HapticFeedbackType.LongPress)
            handler(anchor.bounds())
        }
    }

    Column(
        modifier.fillMaxWidth(),
        horizontalAlignment = Alignment.CenterHorizontally,
    ) {
        Box(
            Modifier
                .fillMaxWidth()
                .aspectRatio(1f)
                // Only the card makes way while it is open; its name stays, as on an iPhone.
                .graphicsLayer { alpha = if (hidden()) 0f else 1f }
                .onPlaced { anchor.coordinates = it }
                .categoryCardSurface()
                // Between the icons a tap does nothing; a long press is the category's.
                .combinedClickable(
                    interactionSource = remember { MutableInteractionSource() },
                    indication = null,
                    onClick = {},
                    onLongClick = menu,
                    onLongClickLabel = if (onMenu != null) "Category options" else null,
                )
                .semantics { contentDescription = "$title, ${sorted.size} apps" },
        ) {
            CategoryPreviewGrid(
                sorted,
                Modifier.fillMaxSize(),
                taps = PreviewTaps(
                    onApp = onLaunch,
                    onAppLongPress = onLongPress,
                    onCluster = { onOpen(anchor.bounds()) },
                    onClusterLongPress = menu,
                    clusterLabel = "Open $title, ${sorted.size} apps",
                ),
            )
        }
        Spacer(Modifier.height(8.dp))
        Text(
            title,
            color = current.onSurface,
            fontSize = 14.sp,
            fontWeight = FontWeight.Medium,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis,
            textAlign = TextAlign.Center,
            modifier = Modifier.padding(horizontal = 4.dp),
        )
    }
}

/** What a card's icons do when touched; a preview without these (the one that zooms) is a picture. */
private class PreviewTaps(
    val onApp: (AppEntry, Rect) -> Unit,
    val onAppLongPress: (AppEntry, Rect, IconStyle) -> Unit,
    val onCluster: () -> Unit,
    val onClusterLongPress: (() -> Unit)?,
    val clusterLabel: String,
)

/** Shrinks a little while pressed, as an icon does, so a tap is seen to land. */
@OptIn(ExperimentalFoundationApi::class)
@Composable
private fun Modifier.pressable(
    onClick: () -> Unit,
    onLongClick: (() -> Unit)?,
    label: String,
): Modifier {
    val interaction = remember { MutableInteractionSource() }
    val pressed by interaction.collectIsPressedAsState()
    val scale by animateFloatAsState(if (pressed) 0.88f else 1f, spring(dampingRatio = 0.55f, stiffness = 600f), label = "press")
    return this
        .graphicsLayer {
            scaleX = scale
            scaleY = scale
        }
        .combinedClickable(interactionSource = interaction, indication = null, onClick = onClick, onLongClick = onLongClick)
        .semantics { contentDescription = label }
}

/** One of a card's large icons: opens its app, from where it is. */
@Composable
private fun PreviewIcon(app: AppEntry, size: Dp, style: IconStyle, taps: PreviewTaps?) {
    if (taps == null) {
        IconImage(app, size, style = style)
        return
    }
    val spot = remember { Anchor() }
    IconImage(
        app,
        size,
        Modifier
            .onPlaced { spot.coordinates = it }
            .pressable(
                onClick = { taps.onApp(app, spot.bounds()) },
                onLongClick = { taps.onAppLongPress(app, spot.bounds(), style) },
                label = app.label,
            ),
        style = style,
    )
}

/**
 * 2×2 iOS App Library preview inside a category folder card: the first three slots show full-size
 * app icons, and the fourth slot shows either the fourth app or a 2×2 mini cluster of apps 4..7.
 * With [taps], the large icons open their apps and the cluster opens the category.
 */
@Composable
private fun CategoryPreviewGrid(apps: List<AppEntry>, modifier: Modifier = Modifier, taps: PreviewTaps? = null) {
    BoxWithConstraints(modifier) {
        val side = minOf(maxWidth, maxHeight)
        val pad = side * 0.10f
        val gap = side * 0.08f
        val cell = ((side - pad * 2 - gap) / 2f).coerceAtLeast(16.dp)
        val miniGap = cell * 0.10f
        val miniIcon = ((cell - miniGap) / 2f).coerceAtLeast(8.dp)
        val iconStyle = skin.iconQuiet

        Column(
            Modifier.fillMaxSize().padding(pad),
            verticalArrangement = Arrangement.spacedBy(gap),
        ) {
            Row(Modifier.weight(1f).fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(gap)) {
                Box(Modifier.weight(1f).fillMaxHeight(), contentAlignment = Alignment.Center) {
                    apps.getOrNull(0)?.let { PreviewIcon(it, cell, iconStyle, taps) }
                }
                Box(Modifier.weight(1f).fillMaxHeight(), contentAlignment = Alignment.Center) {
                    apps.getOrNull(1)?.let { PreviewIcon(it, cell, iconStyle, taps) }
                }
            }
            Row(Modifier.weight(1f).fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(gap)) {
                Box(Modifier.weight(1f).fillMaxHeight(), contentAlignment = Alignment.Center) {
                    apps.getOrNull(2)?.let { PreviewIcon(it, cell, iconStyle, taps) }
                }
                Box(Modifier.weight(1f).fillMaxHeight(), contentAlignment = Alignment.Center) {
                    when {
                        apps.size == 4 -> PreviewIcon(apps[3], cell, iconStyle, taps)
                        apps.size > 4 -> {
                            val overflow = apps.drop(3).take(4)
                            // The theme of the large icons beside them, without what only blurs at this size.
                            val mini = iconStyle.mini()
                            Column(
                                // The cluster is the way in: the whole corner takes the tap.
                                Modifier
                                    .size(cell)
                                    .then(
                                        if (taps == null) Modifier
                                        else Modifier.pressable(taps.onCluster, taps.onClusterLongPress, taps.clusterLabel),
                                    ),
                                verticalArrangement = Arrangement.spacedBy(miniGap, Alignment.CenterVertically),
                                horizontalAlignment = Alignment.CenterHorizontally,
                            ) {
                                Row(horizontalArrangement = Arrangement.spacedBy(miniGap)) {
                                    overflow.getOrNull(0)?.let { IconImage(it, miniIcon, style = mini) } ?: Spacer(Modifier.size(miniIcon))
                                    overflow.getOrNull(1)?.let { IconImage(it, miniIcon, style = mini) } ?: Spacer(Modifier.size(miniIcon))
                                }
                                Row(horizontalArrangement = Arrangement.spacedBy(miniGap)) {
                                    overflow.getOrNull(2)?.let { IconImage(it, miniIcon, style = mini) } ?: Spacer(Modifier.size(miniIcon))
                                    overflow.getOrNull(3)?.let { IconImage(it, miniIcon, style = mini) } ?: Spacer(Modifier.size(miniIcon))
                                }
                            }
                        }
                    }
                }
            }
        }
    }
}

/**
 * Expanded iOS-style category folder overlay. Morphs smoothly from the tapped card's [origin] rect
 * into a centered card holding a vertically scrollable grid of every app in the category, sorted
 * alphabetically.
 */
@Composable
fun BoxScope.CategoryFolderOverlay(
    title: String,
    category: AppCategory?,
    apps: List<AppEntry>,
    origin: Rect,
    wide: Boolean,
    progress: () -> Float,
    onLaunch: (AppEntry, Rect) -> Unit,
    onLongPress: (AppEntry, Rect, IconStyle) -> Unit,
    onMenu: ((AppCategory, Rect) -> Unit)?,
    onDismiss: () -> Unit,
) {
    val density = LocalDensity.current
    val current = skin
    val sorted = remember(apps) { apps.sortedBy { it.label.lowercase() } }
    val columns = if (wide) 5 else 4
    val statusTop = WindowInsets.statusBars.asPaddingValues().calculateTopPadding()
    val navBottom = WindowInsets.navigationBars.asPaddingValues().calculateBottomPadding()
    val menuAnchor = remember { Anchor() }

    BoxWithConstraints(Modifier.fillMaxSize()) {
        val w = constraints.maxWidth.toFloat()
        val h = constraints.maxHeight.toFloat()
        val targetW = with(density) { minOf(w - 36.dp.toPx(), if (wide) 520.dp.toPx() else 390.dp.toPx()).coerceAtLeast(1f) }
        val maxCardH = with(density) { (h - (statusTop + navBottom + 120.dp).toPx()).coerceAtLeast(240.dp.toPx()) }
        val gridRows = ((sorted.size + columns - 1) / columns).coerceAtLeast(1)
        val desiredH = with(density) { (88.dp + 104.dp * gridRows).toPx() }
        val targetH = minOf(desiredH, maxCardH, with(density) { 560.dp.toPx() }).coerceAtLeast(with(density) { 220.dp.toPx() })
        val target = Rect((w - targetW) / 2f, (h - targetH) / 2f, (w + targetW) / 2f, (h + targetH) / 2f)
        // More rows than the card can show: the grid scrolls, out under the title and off the
        // card's bottom edge.
        val scrolls = desiredH > targetH
        val fromRect = origin.takeUnless { it.isEmpty } ?: target
        val targetWDp = with(density) { targetW.toDp() }
        val targetHDp = with(density) { targetH.toDp() }
        val originWDp = with(density) { fromRect.width.toDp() }
        val originHDp = with(density) { fromRect.height.toDp() }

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

        // The plate: at rest small it is the card itself (same surface, same corners), so neither
        // end of the zoom shows a seam. Its tint deepens a little as it opens, for the labels.
        Box(frame.categoryOpenSurface(progress))

        Box(
            frame
                .clip(CategoryCardShape)
                .pointerInput(Unit) { detectTapGestures { } },
        ) {
            // The card's own preview: grows with the plate and hands over to the full grid early
            // in the zoom (see contentSwap).
            Box(
                Modifier
                    .align(Alignment.Center)
                    .wrapContentSize(Alignment.Center, unbounded = true)
                    .size(originWDp, originHDp)
                    .graphicsLayer {
                        val p = progress()
                        val r = lerp(fromRect, target, p)
                        val s = (r.width / fromRect.width).coerceAtLeast(0.01f)
                        scaleX = s
                        scaleY = s
                        alpha = 1f - contentSwap(p)
                    },
            ) {
                CategoryPreviewGrid(sorted, Modifier.fillMaxSize())
            }

            // Every app in the category, A to Z, scrolling. Grows from the plate's top edge, so its
            // title is in view all the way. Built a frame after the zoom starts (it is invisible
            // until a quarter of the way), so the first frame costs only the card.
            var full by remember { mutableStateOf(false) }
            LaunchedEffect(Unit) {
                withFrameNanos { }
                full = true
            }
            if (full) Column(
                Modifier
                    .align(Alignment.TopCenter)
                    .wrapContentSize(Alignment.TopCenter, unbounded = true)
                    .size(targetWDp, targetHDp)
                    .graphicsLayer {
                        val p = progress()
                        val r = lerp(fromRect, target, p)
                        val s = (r.width / target.width).coerceAtLeast(0.01f)
                        transformOrigin = TransformOrigin(0.5f, 0f)
                        scaleX = s
                        scaleY = s
                        alpha = contentSwap(p)
                    }
                    .padding(top = 20.dp),
            ) {
                Row(
                    Modifier.fillMaxWidth().padding(start = 24.dp, end = 12.dp),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    Column(Modifier.weight(1f)) {
                        Text(
                            title,
                            color = current.onSurface,
                            fontSize = 22.sp,
                            fontWeight = FontWeight.SemiBold,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis,
                        )
                        Text(
                            if (sorted.size == 1) "1 app" else "${sorted.size} apps",
                            color = current.onSurface.copy(alpha = 0.55f),
                            fontSize = 12.sp,
                            fontWeight = FontWeight.Medium,
                        )
                    }
                    if (category != null && onMenu != null) {
                        Box(
                            Modifier
                                .size(40.dp)
                                .clip(CircleShape)
                                .onGloballyPositioned { menuAnchor.coordinates = it }
                                .clickable { onMenu(category, menuAnchor.bounds()) }
                                .semantics { contentDescription = "Category options" },
                            contentAlignment = Alignment.Center,
                        ) {
                            MoreDots(current.onSurface.copy(alpha = 0.72f))
                        }
                    }
                }
                // The grid runs to the card's bottom edge, which cuts it off: the room under the
                // last row and over the first is the grid's own, and scrolls with it. Icons that
                // scroll up under the title fade out across that room instead of being cut on a
                // line.
                LazyVerticalGrid(
                    columns = GridCells.Fixed(columns),
                    modifier = Modifier
                        .fillMaxWidth()
                        .weight(1f)
                        .then(
                            // Its own layer, so the fade thins the icons and not the plate under them.
                            if (scrolls) Modifier.graphicsLayer { compositingStrategy = CompositingStrategy.Offscreen }.fadeTop(GridEdge)
                            else Modifier,
                        ),
                    contentPadding = PaddingValues(start = 12.dp, end = 12.dp, top = GridEdge, bottom = GridEdge),
                    verticalArrangement = Arrangement.spacedBy(16.dp),
                ) {
                    items(sorted, key = { it.key }, contentType = { "app" }) { app ->
                        Box(contentAlignment = Alignment.Center) {
                            AppIcon(
                                app,
                                onLaunch = onLaunch,
                                onWallpaper = false,
                                style = current.iconQuiet,
                                onLongPress = onLongPress,
                            )
                        }
                    }
                }
            }
        }
    }
}

/** The room over the open category's first row and under its last; the height of the fade at its top. */
private val GridEdge = 20.dp

/** A category card's corners, the open plate's too: one shape, so the zoom has no seam. */
internal val CategoryCardShape = RoundedCornerShape(28.dp)

/**
 * How far the open plate has swapped the card's preview for the full grid: one short window, the
 * two fading as exact complements, so the plate is never empty and they overlap only briefly.
 */
private fun contentSwap(p: Float): Float = smoothstep(0.20f, 0.38f, p)

/** 0 below [from], 1 above [to], easing between: a fade that starts and ends gently. */
private fun smoothstep(from: Float, to: Float, x: Float): Float {
    val t = ((x - from) / (to - from)).coerceIn(0f, 1f)
    return t * t * (3f - 2f * t)
}

/** Where a heading's options were opened from, kept out of state so scrolling never recomposes it. */
private class Anchor {
    var coordinates: LayoutCoordinates? = null
    fun bounds(): Rect = coordinates?.takeIf { it.isAttached }?.boundsInWindow() ?: Rect.Zero
}

/** Three dots in a row: "this has options". */
@Composable
fun MoreDots(color: Color, modifier: Modifier = Modifier) {
    Canvas(modifier.size(width = 18.dp, height = 4.dp)) {
        val r = size.height / 2f
        for (i in 0..2) drawCircle(color, r, Offset(r + i * (size.width - 2 * r) / 2f, r))
    }
}

/** Under the first heading while there are no categories yet: how to make one. */
@Composable
fun CategoryHint(modifier: Modifier = Modifier) {
    Text(
        "Long-press an app and choose “Add to category” to start a group.",
        color = skin.onSurface.copy(alpha = 0.6f),
        fontSize = 13.sp,
        modifier = modifier.padding(horizontal = 12.dp),
    )
}

/**
 * A sheet from the bottom: file [CategoryTask.Assign]'s app under a category (or a new one), or
 * rename [CategoryTask.Rename]'s category. It rides up on the keyboard while a name is typed.
 */
@OptIn(ExperimentalLayoutApi::class)
@Composable
fun BoxScope.CategorySheet(task: CategoryTask?, onDismiss: () -> Unit) {
    val env = LocalAevum.current
    val categories by env.categories.state.collectAsStateWithLifecycle()
    val progress by animateFloatAsState(
        if (task != null) 1f else 0f,
        spring(dampingRatio = 0.86f, stiffness = 320f),
        label = "category sheet",
    )
    // Held through the slide out, so the sheet does not empty as it leaves. Each new open bumps
    // generation so reopening before the exit spring finishes starts with a fresh field.
    var held by remember { mutableStateOf<CategoryTask?>(null) }
    val tracker = remember { object { var task: CategoryTask? = null; var generation = 0 } }
    if (task != null && task != tracker.task) {
        tracker.generation++
        held = task
    }
    tracker.task = task
    val composed by remember { derivedStateOf { progress > 0.001f } }
    if (!composed && task == null) return
    val shown = task ?: held ?: return

    val focus = LocalFocusManager.current
    val keyboard = LocalSoftwareKeyboardController.current
    val close: () -> Unit = {
        focus.clearFocus()
        keyboard?.hide()
        onDismiss()
    }

    Box(
        Modifier
            .fillMaxSize()
            .background(skin.scrim.copy(alpha = skin.scrim.alpha * progress.coerceIn(0f, 1f)))
            .then(if (task != null) Modifier.clickable(interactionSource = remember { MutableInteractionSource() }, indication = null, onClick = close) else Modifier),
    )
    Column(
        Modifier
            .align(Alignment.BottomCenter)
            .windowInsetsPadding(WindowInsets.ime.union(WindowInsets.navigationBars))
            .padding(12.dp)
            .widthIn(max = 520.dp)
            .fillMaxWidth()
            .panel(
                RoundedCornerShape(32.dp),
                blur = 18.dp,
                tint = Color.Black.copy(alpha = 0.30f),
                layerBlock = {
                    translationY = (1f - progress) * 360.dp.toPx()
                    alpha = progress.coerceIn(0f, 1f)
                },
            )
            .pointerInput(Unit) { detectTapGestures { } }
            .padding(20.dp),
        verticalArrangement = Arrangement.spacedBy(16.dp),
    ) {
        key(tracker.generation) {
            when (shown) {
                is CategoryTask.Assign -> AssignContent(shown.entry, categories, close)
                is CategoryTask.Rename -> RenameContent(shown.category, categories, close)
            }
        }
    }
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun AssignContent(entry: AppEntry, categories: Categories, close: () -> Unit) {
    val env = LocalAevum.current
    val now = categories.of(entry.key)
    Row(verticalAlignment = Alignment.CenterVertically) {
        IconImage(entry, 44.dp)
        Spacer(Modifier.width(14.dp))
        Column {
            Text(entry.label, color = skin.onSurface, fontSize = 20.sp, fontWeight = FontWeight.SemiBold, maxLines = 1, overflow = TextOverflow.Ellipsis)
            Text(
                if (now == null) "Not in a category" else "In ${now.name}",
                color = skin.onSurface.copy(alpha = 0.6f),
                fontSize = 13.sp,
            )
        }
    }
    if (categories.list.isNotEmpty()) {
        FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
            categories.list.forEach { category ->
                PillButton(category.name, selected = category.id == now?.id) {
                    env.categories.update { it.withApp(entry.key, category.id) }
                    close()
                }
            }
            if (now != null) {
                PillButton("No category") {
                    env.categories.update { it.withApp(entry.key, null) }
                    close()
                }
            }
        }
    }
    NameField(
        initial = "",
        placeholder = "New category",
        action = "Add",
        // With nothing to choose from yet, the name is the only thing to do: start typing.
        focusFirst = categories.list.isEmpty(),
    ) { name ->
        env.categories.update { it.withNew(name, entry.key) }
        close()
    }
}

@Composable
private fun RenameContent(category: AppCategory, categories: Categories, close: () -> Unit) {
    val env = LocalAevum.current
    // Deleted while the sheet was open (its last app moved out elsewhere): nothing to rename.
    val live = categories.byId(category.id)
    LaunchedEffect(live == null) { if (live == null) close() }
    Text("Rename category", color = skin.onSurface, fontSize = 20.sp, fontWeight = FontWeight.SemiBold)
    NameField(initial = (live ?: category).name, placeholder = "Category name", action = "Save", focusFirst = true) { name ->
        env.categories.update { it.withRenamed(category.id, name) }
        close()
    }
}

/** A name in a field, and the button that uses it; the keyboard's own Done does the same. */
@Composable
private fun NameField(initial: String, placeholder: String, action: String, focusFirst: Boolean, onDone: (String) -> Unit) {
    val current = skin
    var value by remember { mutableStateOf(TextFieldValue(initial, TextRange(0, initial.length))) }
    val requester = remember { FocusRequester() }
    LaunchedEffect(Unit) { if (focusFirst) requester.requestFocus() }
    val ready = value.text.isNotBlank()
    val submit = { if (ready) onDone(value.text) }
    Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(10.dp)) {
        Box(
            Modifier
                .weight(1f)
                .height(52.dp)
                .well(CircleShape, current.field, current)
                .padding(horizontal = 20.dp),
            contentAlignment = Alignment.CenterStart,
        ) {
            BasicTextField(
                value = value,
                onValueChange = { value = it.copy(text = it.text.take(Categories.MAX_NAME)) },
                singleLine = true,
                textStyle = TextStyle(color = current.onSurface, fontSize = 17.sp, fontWeight = FontWeight.Medium),
                cursorBrush = SolidColor(current.accent),
                keyboardOptions = KeyboardOptions(capitalization = KeyboardCapitalization.Words, imeAction = ImeAction.Done),
                keyboardActions = KeyboardActions(onDone = { submit() }),
                modifier = Modifier.fillMaxWidth().focusRequester(requester).semantics { contentDescription = placeholder },
                decorationBox = { field ->
                    Box {
                        if (value.text.isEmpty()) {
                            Text(placeholder, color = current.onSurface.copy(alpha = 0.5f), fontSize = 17.sp, fontWeight = FontWeight.Medium)
                        }
                        field()
                    }
                },
            )
        }
        Box(
            Modifier
                .height(52.dp)
                .clip(CircleShape)
                .background(if (ready) current.pillSelected else current.pill)
                .clickable(enabled = ready, onClick = submit)
                .padding(horizontal = 20.dp),
            contentAlignment = Alignment.Center,
        ) {
            Text(action, color = (if (ready) current.onPillSelected else current.onPill).copy(alpha = if (ready) 1f else 0.5f), fontSize = 15.sp, fontWeight = FontWeight.SemiBold)
        }
    }
}
