package io.github.christiantwu.aevum.ui

import kotlin.math.exp
import kotlin.math.ln
import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.spring
import androidx.compose.foundation.ExperimentalFoundationApi
import androidx.compose.foundation.combinedClickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.shape.GenericShape
import androidx.compose.ui.graphics.Shape
import androidx.compose.ui.graphics.asComposePath
import io.github.christiantwu.aevum.data.FolderItem
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.interaction.collectIsPressedAsState
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.requiredSize
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.CornerBasedShape
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.material3.darkColorScheme
import androidx.compose.material3.dynamicDarkColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.Stable
import androidx.compose.runtime.compositionLocalOf
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.CompositingStrategy
import androidx.compose.ui.graphics.GraphicsLayerScope
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.Shadow
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.layout.boundsInWindow
import androidx.compose.ui.layout.LayoutCoordinates
import androidx.compose.ui.layout.onPlaced
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import io.github.christiantwu.aevum.LocalAevum
import io.github.christiantwu.aevum.data.AppEntry
import io.github.christiantwu.aevum.data.ProfileKind
import io.github.christiantwu.aevum.icons.IconCache
import io.github.christiantwu.aevum.icons.IconStyle
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.CoroutineStart
import kotlinx.coroutines.launch
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.imeAnimationTarget
import androidx.compose.foundation.layout.union
import androidx.compose.foundation.layout.navigationBars
import androidx.compose.foundation.layout.asPaddingValues
import androidx.compose.foundation.layout.WindowInsets

/** The size of app icons on the home screen, dock and launcher; the user's choice. */
val LocalIconSize = compositionLocalOf { 56.dp }

/** Text that sits directly on the wallpaper. */
val OnWallpaper = TextStyle(
    color = Color.White,
    shadow = Shadow(Color.Black.copy(alpha = 0.45f), Offset(0f, 1f), 6f),
)

// ---------------------------------------------------------------------------------------------
// Motion
// ---------------------------------------------------------------------------------------------

/**
 * Room to leave at the bottom for the keyboard (or the navigation bar, whichever is taller), as it
 * will be once the keyboard has finished moving. Read in composition, so it must not change every
 * frame of the keyboard's animation: that rebuilt and resized whole glass panels each frame.
 */
@OptIn(ExperimentalLayoutApi::class)
@Composable
fun keyboardBottom(): Dp =
    WindowInsets.imeAnimationTarget.union(WindowInsets.navigationBars).asPaddingValues().calculateBottomPadding()

/**
 * A surface that is revealed by a gesture: 0 = hidden, 1 = fully shown. The finger moves it
 * directly; on release a spring carries on from the finger's velocity. Grabbing it mid-flight
 * takes over from wherever it is, so no transition ever has to be waited out.
 */
@Stable
class RevealState(private val scope: CoroutineScope) {
    private val anim = Animatable(0f)
    private var dragging = false

    /** Where the finger has taken it, before any resistance past fully open. */
    private var raw = 0f

    /** What is shown for [raw]: the same up to 1, then rubber-banded. */
    private var dragTarget = 0f

    val progress: Float get() = anim.value

    /** True once the surface has come to rest at 0 or 1. */
    var settled by mutableStateOf(true)
        private set

    val isOpen: Boolean get() = anim.targetValue >= 0.5f

    /** A finger is on it; false once released, while it springs to rest. Not observable. */
    val isDragging: Boolean get() = dragging

    /** How briskly it settles after release. Lower is slower and more deliberate. */
    var stiffness: Float = 300f

    /** How springy the settle is: 1 comes to rest without overshoot, lower bounces past it first. */
    var damping: Float = 0.86f

    /**
     * How far past fully open a pull may stretch it, in progress units. 0 stops it dead at 1.
     * Above that the pull meets growing resistance and can never quite reach 1 + [stretch];
     * releasing springs it back to 1. Progress can also overshoot 1 briefly in a bouncy settle.
     */
    var stretch: Float = 0f

    private fun rubber(x: Float): Float =
        if (x <= 1f || stretch <= 0f) x.coerceIn(0f, 1f) else 1f + stretch * (1f - exp(-(x - 1f) / stretch))

    private fun unrubber(v: Float): Float =
        if (v <= 1f || stretch <= 0f) v.coerceIn(0f, 1f) else 1f - stretch * ln(1f - ((v - 1f) / stretch).coerceAtMost(0.999f))

    fun dragBy(delta: Float) {
        if (!dragging) {
            dragging = true
            // Grabbed mid-bounce: carry on from what is on screen.
            raw = unrubber(anim.value)
        }
        settled = false
        raw = (raw + delta).coerceIn(0f, if (stretch > 0f) 1f + 8f * stretch else 1f)
        dragTarget = rubber(raw)
        val to = dragTarget
        // Undispatched: the surface moves in the same frame as the finger, not one frame later.
        scope.launch(start = CoroutineStart.UNDISPATCHED) { anim.snapTo(to) }
    }

    /**
     * Release with [velocity] in progress units per second. Returns whether it is heading open,
     * which [isOpen] only says a frame later, once the spring has started.
     */
    fun settle(velocity: Float): Boolean {
        // The finger's last position is authoritative; the animated value can trail it by a frame
        // when the UI thread is busy, and deciding from that would snap a completed pull shut.
        val from = if (dragging) dragTarget else anim.value
        val projected = from + velocity * 0.12f
        val open = projected > 0.5f
        animateTo(if (open) 1f else 0f, velocity)
        return open
    }

    fun open() = animateTo(1f, 0f)

    fun close() = animateTo(0f, 0f)

    fun snapClosed() {
        dragging = false
        scope.launch(start = CoroutineStart.UNDISPATCHED) {
            anim.snapTo(0f)
            settled = true
        }
    }

    private fun animateTo(target: Float, velocity: Float) {
        dragging = false
        settled = false
        scope.launch {
            anim.animateTo(target, spring(dampingRatio = damping, stiffness = stiffness, visibilityThreshold = 0.0005f), velocity)
            settled = true
        }
    }
}

// ---------------------------------------------------------------------------------------------
// Icons
// ---------------------------------------------------------------------------------------------

/**
 * Where an icon is on screen, worked out only when someone asks. Scrolling a grid of icons moves
 * every one of them every frame; nothing should be computed or written for that.
 */
class IconPosition {
    var coordinates: LayoutCoordinates? = null

    fun bounds(): Rect = coordinates?.takeIf { it.isAttached }?.boundsInWindow() ?: Rect.Zero
}

/** Just the picture: an app's icon under the current mask, with its profile badge. */
@Composable
fun IconImage(entry: AppEntry, size: Dp, modifier: Modifier = Modifier, style: IconStyle = skin.iconAccent) {
    val env = LocalAevum.current
    val sizePx = with(LocalDensity.current) { size.roundToPx() }
    val shape = env.prefs.iconShape
    val bitmap by produceState<ImageBitmap?>(env.icons.peek(entry, shape, sizePx, style), entry.key, shape, sizePx, style) {
        value = env.icons.get(entry, shape, sizePx, style)
    }
    Box(modifier.size(size), contentAlignment = Alignment.Center) {
        // The bitmap is larger than the icon so its shadow has room; let it spill past the box.
        bitmap?.let { Image(it, contentDescription = null, modifier = Modifier.requiredSize(size * IconCache.BLEED)) }
        if (entry.profile != ProfileKind.Personal && size >= 40.dp) {
            Box(
                Modifier
                    .align(Alignment.BottomEnd)
                    .size(14.dp)
                    .clip(CircleShape)
                    .background(if (entry.profile == ProfileKind.Private) Color(0xFF7C5CFF) else Color(0xFF1A73E8))
                    .border(1.5.dp, Color.White, CircleShape),
            )
        }
    }
}

/** [alpha], when given, is read while drawing: the label fades without being rebuilt. */
@Composable
private fun IconLabel(text: String, size: Dp, onWallpaper: Boolean, alpha: (() -> Float)? = null) {
    Spacer(Modifier.height(6.dp))
    Text(
        text,
        maxLines = 1,
        overflow = TextOverflow.Ellipsis,
        textAlign = TextAlign.Center,
        style = if (onWallpaper) OnWallpaper else TextStyle(color = skin.onSurface),
        fontSize = 12.sp,
        modifier = Modifier.width(size + 20.dp).then(
            if (alpha == null) {
                Modifier
            } else {
                Modifier.graphicsLayer {
                    this.alpha = alpha()
                    // Faded as it is drawn: a line of text is not worth an offscreen buffer.
                    compositingStrategy = CompositingStrategy.ModulateAlpha
                }
            },
        ),
    )
}

/**
 * A tappable icon with its label. [onLongPress] gets the icon's bounds and [style], so it can be
 * lifted from there looking as it did.
 */
@OptIn(ExperimentalFoundationApi::class)
@Composable
fun AppIcon(
    entry: AppEntry,
    onLaunch: (AppEntry, Rect) -> Unit,
    modifier: Modifier = Modifier,
    size: Dp = LocalIconSize.current,
    showLabel: Boolean = true,
    onWallpaper: Boolean = true,
    trackHomeBounds: Boolean = false,
    style: IconStyle = skin.iconAccent,
    onLongPress: ((AppEntry, Rect, IconStyle) -> Unit)? = null,
) {
    val env = LocalAevum.current
    val position = remember { IconPosition() }
    if (trackHomeBounds) {
        DisposableEffect(entry.key, position) {
            val slot = entry.key to position
            env.homeIcons[slot] = entry to position
            onDispose { env.homeIcons.remove(slot) }
        }
    }
    val interaction = remember { MutableInteractionSource() }
    val pressed by interaction.collectIsPressedAsState()
    val scale by animateFloatAsState(if (pressed) 0.88f else 1f, spring(dampingRatio = 0.55f, stiffness = 600f), label = "press")

    Column(
        modifier.combinedClickable(
            interactionSource = interaction,
            indication = null,
            onLongClick = onLongPress?.let { handler -> { handler(entry, position.bounds(), style) } },
            onClick = { onLaunch(entry, position.bounds()) },
        ),
        horizontalAlignment = Alignment.CenterHorizontally,
    ) {
        IconImage(
            entry,
            size,
            Modifier
                .onPlaced { position.coordinates = it }
                .graphicsLayer {
                    scaleX = scale
                    scaleY = scale
                },
            style,
        )
        if (showLabel) IconLabel(entry.label, size, onWallpaper)
    }
}

/**
 * An icon and its label with no behaviour, laid out exactly as [AppIcon]: what an app looked like,
 * while it turns into something else. [iconLayer] and [labelAlpha] are read while drawing.
 * [style] is the one the app's own icon was drawn in.
 */
@Composable
internal fun IconGhost(
    entry: AppEntry,
    showLabel: Boolean,
    style: IconStyle,
    iconLayer: GraphicsLayerScope.() -> Unit,
    labelAlpha: () -> Float,
    size: Dp = LocalIconSize.current,
) {
    Column(horizontalAlignment = Alignment.CenterHorizontally) {
        // The size and style the app's own icon had, so its picture is already there to draw and
        // its plate does not change as it turns into the folder.
        IconImage(entry, size, Modifier.graphicsLayer(iconLayer), style)
        if (showLabel) IconLabel(entry.label, size, onWallpaper = true, alpha = labelAlpha)
    }
}

/** The current icon mask as a Compose shape, for things that are not app icons but should match them. */
@Composable
fun rememberIconMask(): Shape {
    val shape = LocalAevum.current.prefs.iconShape
    return remember(shape) {
        GenericShape { size, _ -> addPath(shape.path(size.minDimension).asComposePath()) }
    }
}

/**
 * A folder's face: its first four apps on a translucent plate cut to the icon mask.
 *
 * [grow], when given, scales the whole face and is read while drawing: an app is held over it.
 * While a drop is landing ([arrival]) the mini icons that icons are still flying to stay hidden,
 * and a row that has to make room glides there. With neither, no layer is added for any of it.
 */
@Composable
fun FolderGlyph(
    apps: List<AppEntry>,
    size: Dp,
    modifier: Modifier = Modifier,
    grow: (() -> Float)? = null,
    arrival: MergeLanding? = null,
) {
    val mini = size * FOLDER_MINI
    val gap = size * FOLDER_GAP
    // In the theme of the home icons around it, which is also what an app dropped in flies as.
    val style = skin.iconAccent.mini()
    Box(
        modifier.size(size).folderGlyphPlate(grow),
        contentAlignment = Alignment.Center,
    ) {
        Column(
            if (arrival?.rowsGrow == true) {
                // One row became two: the row that was there glides up from the middle instead
                // of jumping.
                Modifier.graphicsLayer { translationY = arrival.rowShift() * (mini + gap).toPx() / 2f }
            } else {
                Modifier
            },
            verticalArrangement = Arrangement.spacedBy(gap),
        ) {
            apps.take(4).chunked(2).forEachIndexed { r, row ->
                Row(horizontalArrangement = Arrangement.spacedBy(gap)) {
                    row.forEachIndexed { c, app ->
                        val waiting = arrival?.takeIf { it.hides(r * 2 + c) }
                        IconImage(
                            app,
                            mini,
                            if (waiting == null) {
                                Modifier
                            } else {
                                Modifier.graphicsLayer {
                                    alpha = waiting.miniAlpha()
                                    compositingStrategy = CompositingStrategy.ModulateAlpha
                                }
                            },
                            style = style,
                        )
                    }
                    if (row.size == 1) Spacer(Modifier.size(mini))
                }
            }
        }
    }
}

@OptIn(ExperimentalFoundationApi::class)
@Composable
fun FolderIcon(
    folder: FolderItem,
    apps: List<AppEntry>,
    onOpen: (Rect) -> Unit,
    onLongPress: (Rect) -> Unit,
    modifier: Modifier = Modifier,
    size: Dp = LocalIconSize.current,
    showLabel: Boolean = true,
    grow: (() -> Float)? = null,
    arrival: MergeLanding? = null,
) {
    val env = LocalAevum.current
    val position = remember { IconPosition() }
    // Swiping home from an app that lives in a folder shrinks it into the folder.
    DisposableEffect(apps, position) {
        val slots = apps.map { it.key to position }
        apps.forEachIndexed { i, app -> env.homeIcons[slots[i]] = app to position }
        onDispose { slots.forEach { env.homeIcons.remove(it) } }
    }
    val interaction = remember { MutableInteractionSource() }
    val pressed by interaction.collectIsPressedAsState()
    val scale by animateFloatAsState(if (pressed) 0.88f else 1f, spring(dampingRatio = 0.55f, stiffness = 600f), label = "press")

    Column(
        modifier.combinedClickable(
            interactionSource = interaction,
            indication = null,
            onLongClick = { onLongPress(position.bounds()) },
            onClick = { onOpen(position.bounds()) },
        ),
        horizontalAlignment = Alignment.CenterHorizontally,
    ) {
        FolderGlyph(
            apps,
            size,
            Modifier
                .onPlaced { position.coordinates = it }
                .graphicsLayer {
                    scaleX = scale
                    scaleY = scale
                },
            grow,
            arrival,
        )
        if (showLabel) {
            // A folder just made takes over the label of the app it was made around.
            val made = arrival?.takeIf { it.madeFrom != null }
            IconLabel(folder.title.ifBlank { "Folder" }, size, onWallpaper = true, alpha = made?.let { { it.newLabelAlpha() } })
        }
    }
}
