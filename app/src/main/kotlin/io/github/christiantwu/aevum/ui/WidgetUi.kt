package io.github.christiantwu.aevum.ui

import io.github.christiantwu.aevum.data.QUARTERS
import io.github.christiantwu.aevum.data.QuarterRect
import io.github.christiantwu.aevum.data.quarterRect
import androidx.compose.ui.platform.LocalHapticFeedback
import androidx.compose.ui.hapticfeedback.HapticFeedbackType
import androidx.compose.ui.graphics.PointMode
import androidx.compose.ui.geometry.Rect
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.input.KeyboardCapitalization
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.geometry.Offset
import androidx.compose.foundation.Canvas
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.compose.foundation.layout.height
import android.appwidget.AppWidgetHostView
import android.graphics.Bitmap
import android.graphics.Canvas
import android.os.Bundle
import android.util.SizeF
import android.view.View
import android.view.ViewGroup
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.spring
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.awaitEachGesture
import androidx.compose.foundation.gestures.awaitFirstDown
import androidx.compose.foundation.gestures.detectDragGestures
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxScope
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.asPaddingValues
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.navigationBars
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBars
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.derivedStateOf
import androidx.compose.runtime.getValue
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.input.pointer.PointerEventPass
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.layout.onPlaced
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalViewConfiguration
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.viewinterop.AndroidView
import androidx.core.graphics.drawable.toBitmap
import io.github.christiantwu.aevum.LocalAevum
import io.github.christiantwu.aevum.icons.IconCache
import io.github.christiantwu.aevum.icons.IconTheme
import androidx.compose.foundation.layout.requiredSize
import io.github.christiantwu.aevum.data.HomeLayout
import io.github.christiantwu.aevum.data.WidgetItem
import io.github.christiantwu.aevum.data.WidgetProvider
import io.github.christiantwu.aevum.data.Widgets
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import kotlin.math.roundToInt
import io.github.christiantwu.aevum.data.PLACEHOLDER_WIDGET_ID

val WidgetShape = RoundedCornerShape(24.dp)

// ---------------------------------------------------------------------------------------------
// A widget on the home screen
// ---------------------------------------------------------------------------------------------

/**
 * Watches a widget for the two things its own view would otherwise hide from the launcher: where
 * a touch began (so swipes that start on it can still turn pages and scroll), and a long press.
 * Both are observed ahead of the view, without taking anything from a tap or a scroll inside it.
 */
fun Modifier.widgetTouches(
    key: Any,
    editor: HomeEditor,
    holder: Array<AppWidgetHostView?>,
    slop: Float,
    onLongPress: () -> Unit,
): Modifier = pointerInput(key) {
    awaitEachGesture {
        val down = awaitFirstDown(requireUnconsumed = false, pass = PointerEventPass.Initial)
        val view = holder[0]
        editor.widgetTouch = WidgetTouch(view.scrolls(vertical = true), view.scrolls(vertical = false))
        val ended = withTimeoutOrNull(viewConfiguration.longPressTimeoutMillis) {
            while (true) {
                val event = awaitPointerEvent(PointerEventPass.Initial)
                val change = event.changes.firstOrNull { it.id == down.id } ?: break
                if (!change.pressed || (change.position - down.position).getDistance() > slop) break
            }
            true
        }
        // Still held, still in place.
        if (ended == null) {
            onLongPress()
            // The rest of this touch belongs to the launcher. Without this the widget would still
            // see the finger lift and treat the long press as a tap.
            while (true) {
                val event = awaitPointerEvent(PointerEventPass.Initial)
                event.changes.forEach { it.consume() }
                if (event.changes.none { it.pressed }) break
            }
        }
    }
}.pointerInput(Unit) {
    // Claim the touch-down after the widget has had it, so a press on a part of the widget that
    // ignores touches is not also read as a long press on the empty home screen behind it.
    awaitEachGesture { awaitFirstDown(requireUnconsumed = false).consume() }
}

/** The widget's own view, or a note in its place when its provider has gone. */
@Composable
fun HostedWidget(appWidgetId: Int, holder: Array<AppWidgetHostView?>, modifier: Modifier = Modifier) {
    val env = LocalAevum.current
    val density = LocalDensity.current.density
    val info = remember(appWidgetId) { env.widgets.info(appWidgetId) }
    if (info == null) {
        // The provider is gone (app removed or disabled), or the widget was copied from the other
        // Aevum app and has to be added again; keep the slot so it can be removed by hand.
        Box(modifier.fillMaxSize().background(Color.Black.copy(alpha = 0.30f)), contentAlignment = Alignment.Center) {
            Text(if (appWidgetId <= PLACEHOLDER_WIDGET_ID) "Widget not copied" else "Widget unavailable", color = Color.White.copy(alpha = 0.7f), fontSize = 13.sp)
        }
        return
    }
    AndroidView(
        modifier = modifier.fillMaxSize(),
        factory = { context ->
            env.widgets.host.createView(context, appWidgetId, info).apply {
                setPadding(0, 0, 0, 0)
                // Tell the provider how much room it has whenever that changes: on resize, and
                // when the same layout is shown on a different screen.
                addOnLayoutChangeListener { _, l, t, r, b, ol, ot, or, ob ->
                    if (r - l != or - ol || b - t != ob - ot) {
                        runCatching { updateAppWidgetSize(Bundle(), listOf(SizeF((r - l) / density, (b - t) / density))) }
                    }
                }
                holder[0] = this
            }
        },
    )
}

/** A live widget on the home grid: lifted by a long press, like an icon. */
@Composable
fun WidgetView(item: WidgetItem, editor: HomeEditor, modifier: Modifier = Modifier) {
    val slop = LocalViewConfiguration.current.touchSlop
    val holder = remember(item.appWidgetId) { arrayOfNulls<AppWidgetHostView>(1) }
    val position = remember { IconPosition() }
    val current = rememberUpdatedState(item)
    Box(
        modifier
            .fillMaxSize()
            .padding(6.dp)
            .onPlaced { position.coordinates = it }
            .graphicsLayer {
                alpha = if (editor.hiddenId == item.id) 0f else 1f
                clip = true
                shape = WidgetShape
            }
            .widgetTouches(item.id, editor, holder, slop) {
                val widget = current.value
                editor.begin(
                    DragSource.Existing(widget.id),
                    DragVisual.Widget(holder[0]?.snapshot()),
                    position.bounds(),
                    spanX = widget.spanX,
                    spanY = widget.spanY,
                )
            },
    ) {
        HostedWidget(item.appWidgetId, holder)
    }
}

private fun View?.scrolls(vertical: Boolean): Boolean {
    this ?: return false
    if (vertical && (canScrollVertically(1) || canScrollVertically(-1))) return true
    if (!vertical && (canScrollHorizontally(1) || canScrollHorizontally(-1))) return true
    if (this is ViewGroup) {
        for (i in 0 until childCount) if (getChildAt(i).scrolls(vertical)) return true
    }
    return false
}

/** A picture of the view for the drag overlay; null when it cannot be drawn in software. */
private fun View.snapshot(): ImageBitmap? = runCatching {
    if (width <= 0 || height <= 0) return@runCatching null
    Bitmap.createBitmap(width, height, Bitmap.Config.ARGB_8888).also { draw(Canvas(it)) }.asImageBitmap()
}.getOrNull()

// ---------------------------------------------------------------------------------------------
// Resizing
// ---------------------------------------------------------------------------------------------

private enum class Edge { Left, Top, Right, Bottom }

/** A frame with a handle on each edge the widget may be resized along. Sizes snap to whole cells. */
@Composable
fun ResizeFrame(editor: HomeEditor, layout: HomeLayout, onBounds: (Long, QuarterRect) -> Boolean) {
    val id = editor.resizing ?: return
    val env = LocalAevum.current
    val density = LocalDensity.current
    val haptics = LocalHapticFeedback.current
    val placed = layout.desktop.firstOrNull { it.item.id == id }
    val widget = placed?.item as? WidgetItem
    val bounds = placed?.quarterRect()
    val page = placed?.let { editor.cellRect(it.page, 0, 0, layout.columns, layout.rows) }
    if (widget == null || bounds == null || page == null) {
        LaunchedEffect(id) { editor.resizing = null }
        return
    }
    // Widgets move and size in quarter cells.
    val qw = page.width / (layout.columns * QUARTERS)
    val qh = page.height / (layout.rows * QUARTERS)
    val rect = Rect(page.left + bounds.x * qw, page.top + bounds.y * qh, page.left + (bounds.x + bounds.w) * qw, page.top + (bounds.y + bounds.h) * qh)
    val limits = remember(id, layout.columns, layout.rows, editor.cellWidth, editor.cellHeight) {
        Widgets.quarterLimits(env.widgets.info(widget.appWidgetId), bounds, editor.cellWidth, editor.cellHeight, layout.columns, layout.rows)
    }
    val current = rememberUpdatedState(bounds)
    val maxX = layout.columns * QUARTERS
    val maxY = layout.rows * QUARTERS
    val qwNow = rememberUpdatedState(qw)
    val qhNow = rememberUpdatedState(qh)
    val maxXNow = rememberUpdatedState(maxX)
    val maxYNow = rememberUpdatedState(maxY)
    val limitsNow = rememberUpdatedState(limits)
    val onBoundsNow = rememberUpdatedState(onBounds)
    fun propose(next: QuarterRect) {
        if (next != current.value && onBoundsNow.value(id, next)) haptics.performHapticFeedback(HapticFeedbackType.SegmentFrequentTick)
    }
    /** Move there if it is free; true when the widget is (now) there. */
    fun tryBounds(next: QuarterRect): Boolean {
        if (next == current.value) return true
        val moved = onBoundsNow.value(id, next)
        if (moved) haptics.performHapticFeedback(HapticFeedbackType.SegmentFrequentTick)
        return moved
    }
    val outline = skin.outline

    Box(
        Modifier
            .fillMaxSize()
            .clickable(interactionSource = remember { MutableInteractionSource() }, indication = null) { editor.resizing = null },
    )
    // The steps it can take, faintly: a dot at every quarter of a cell, a larger one at each cell corner.
    Canvas(Modifier.fillMaxSize()) {
        val small = ArrayList<Offset>()
        val large = ArrayList<Offset>()
        for (x in 0..maxX) for (y in 0..maxY) {
            val point = Offset(page.left + x * qw, page.top + y * qh)
            if (x % QUARTERS == 0 && y % QUARTERS == 0) large += point else small += point
        }
        drawPoints(small, PointMode.Points, outline.copy(alpha = 0.32f), strokeWidth = 2.dp.toPx(), cap = StrokeCap.Round)
        drawPoints(large, PointMode.Points, outline.copy(alpha = 0.6f), strokeWidth = 4.dp.toPx(), cap = StrokeCap.Round)
    }
    // The frame. Dragging inside it moves the widget.
    Box(
        Modifier
            .offset { IntOffset(rect.left.roundToInt(), rect.top.roundToInt()) }
            .size(with(density) { rect.width.toDp() }, with(density) { rect.height.toDp() })
            .pointerInput(id) {
                var travelled = Offset.Zero
                var start = current.value
                detectDragGestures(
                    onDragStart = {
                        travelled = Offset.Zero
                        start = current.value
                    },
                ) { change, drag ->
                    change.consume()
                    travelled += drag
                    val x = (start.x + (travelled.x / qwNow.value).roundToInt()).coerceIn(0, maxXNow.value - start.w)
                    val y = (start.y + (travelled.y / qhNow.value).roundToInt()).coerceIn(0, maxYNow.value - start.h)
                    // Blocked where the finger is, it slides along whatever is in the way.
                    val now = current.value
                    tryBounds(start.copy(x = x, y = y)) || tryBounds(now.copy(x = x)) || tryBounds(now.copy(y = y))
                }
            }
            .padding(2.dp)
            .background(outline.copy(alpha = 0.10f), WidgetShape)
            .border(2.dp, outline, WidgetShape),
    )
    val handle = with(density) { 44.dp.toPx() }
    for (edge in Edge.entries) {
        val horizontal = edge == Edge.Left || edge == Edge.Right
        if (horizontal && limits.minX == limits.maxX) continue
        if (!horizontal && limits.minY == limits.maxY) continue
        val center = when (edge) {
            Edge.Left -> rect.centerLeft
            Edge.Right -> rect.centerRight
            Edge.Top -> rect.topCenter
            Edge.Bottom -> rect.bottomCenter
        }
        Box(
            Modifier
                .offset { IntOffset((center.x - handle / 2).roundToInt(), (center.y - handle / 2).roundToInt()) }
                .size(44.dp)
                .pointerInput(id, edge) {
                    var travelled = 0f
                    var start = current.value
                    detectDragGestures(
                        onDragStart = {
                            travelled = 0f
                            start = current.value
                        },
                    ) { change, drag ->
                        change.consume()
                        travelled += if (horizontal) drag.x else drag.y
                        val step = if (horizontal) qwNow.value else qhNow.value
                        val steps = (travelled / step).roundToInt()
                        val lim = limitsNow.value
                        val next = when (edge) {
                            Edge.Right -> start.copy(w = (start.w + steps).coerceIn(lim.minX, minOf(lim.maxX, maxXNow.value - start.x)))
                            Edge.Bottom -> start.copy(h = (start.h + steps).coerceIn(lim.minY, minOf(lim.maxY, maxYNow.value - start.y)))
                            Edge.Left -> {
                                val w = (start.w - steps).coerceIn(lim.minX, minOf(lim.maxX, start.x + start.w))
                                start.copy(x = start.x + start.w - w, w = w)
                            }
                            Edge.Top -> {
                                val h = (start.h - steps).coerceIn(lim.minY, minOf(lim.maxY, start.y + start.h))
                                start.copy(y = start.y + start.h - h, h = h)
                            }
                        }
                        propose(next)
                    }
                },
            contentAlignment = Alignment.Center,
        ) {
            Box(Modifier.size(18.dp).clip(CircleShape).background(outline))
        }
    }
}

// ---------------------------------------------------------------------------------------------
// Picker
// ---------------------------------------------------------------------------------------------

/** Every widget on offer, grouped by app. Tapping one adds it to the first place it fits. */
@Composable
fun BoxScope.WidgetPicker(
    visible: Boolean,
    onlyPackage: String?,
    frosted: ImageBitmap?,
    editor: HomeEditor,
    onPick: (WidgetProvider, Int, Int) -> Unit,
    onDismiss: () -> Unit,
) {
    val env = LocalAevum.current
    val shown by animateFloatAsState(if (visible) 1f else 0f, spring(dampingRatio = 0.9f, stiffness = 340f), label = "widgets")
    val composed by remember { derivedStateOf { shown > 0.001f } }
    if (!composed && !visible) return

    val providers by produceState(emptyList<WidgetProvider>(), visible) {
        if (visible) value = withContext(Dispatchers.Default) { env.widgets.providers() }
    }
    val grid by env.home.layout.collectAsStateWithLifecycle()
    val columns = grid.columns
    val rows = grid.rows
    var query by remember { mutableStateOf("") }
    LaunchedEffect(visible) { if (!visible) query = "" }
    val groups = remember(providers, onlyPackage, query) {
        val words = query.trim().lowercase().split(' ').filter { it.isNotEmpty() }
        providers
            .filter { onlyPackage == null || it.packageName == onlyPackage }
            // Every word must appear in the widget's name or its app's name.
            .filter { p -> words.all { w -> p.label.lowercase().contains(w) || p.appLabel.lowercase().contains(w) } }
            .groupBy { Triple(it.appLabel, it.packageName, it.userSerial) }
            .toList()
    }
    val top = WindowInsets.statusBars.asPaddingValues().calculateTopPadding()
    val bottom = WindowInsets.navigationBars.asPaddingValues().calculateBottomPadding()

    Box(
        Modifier
            .fillMaxSize()
            .graphicsLayer {
                alpha = shown.coerceIn(0f, 1f)
                val s = 0.96f + 0.04f * shown
                scaleX = s
                scaleY = s
            }
            .clickable(interactionSource = remember { MutableInteractionSource() }, indication = null, onClick = onDismiss),
    ) {
        PickerSheetBackdrop(frosted, top)
        LazyColumn(
            // Keeps the last results above the keyboard while searching.
            modifier = Modifier
                .align(Alignment.TopCenter)
                .widthIn(max = 640.dp)
                .fillMaxSize()
                .imePadding()
                .pickerSheetList(frosted, top),
            contentPadding = PaddingValues(start = 20.dp, end = 20.dp, top = pickerListTop(frosted, top), bottom = bottom + 24.dp),
            verticalArrangement = Arrangement.spacedBy(10.dp),
        ) {
            item(key = "title") {
                Text("Widgets", color = skin.onSurface, fontSize = 28.sp, fontWeight = FontWeight.SemiBold, modifier = Modifier.padding(bottom = 6.dp))
            }
            item(key = "search") {
                Row(
                    Modifier
                        .fillMaxWidth()
                        .height(52.dp)
                        .sheetPlate(RoundedCornerShape(50), skin.field)
                        // A tap on the field must not fall through to the backdrop, which closes the picker.
                        .clickable(interactionSource = remember { MutableInteractionSource() }, indication = null) { }
                        .padding(horizontal = 18.dp),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    val ink = skin.onSurface.copy(alpha = 0.75f)
                    Canvas(Modifier.size(18.dp)) {
                        val r = size.minDimension * 0.34f
                        val c = Offset(size.width * 0.42f, size.height * 0.42f)
                        drawCircle(ink, r, c, style = Stroke(2.dp.toPx()))
                        drawLine(ink, Offset(c.x + r * 0.75f, c.y + r * 0.75f), Offset(size.width * 0.92f, size.height * 0.92f), 2.dp.toPx(), StrokeCap.Round)
                    }
                    Spacer(Modifier.width(12.dp))
                    BasicTextField(
                        value = query,
                        onValueChange = { query = it },
                        singleLine = true,
                        textStyle = TextStyle(color = skin.onSurface, fontSize = 16.sp),
                        cursorBrush = SolidColor(skin.onSurface),
                        keyboardOptions = KeyboardOptions(capitalization = KeyboardCapitalization.None, imeAction = ImeAction.Search),
                        modifier = Modifier.weight(1f),
                        decorationBox = { field ->
                            Box {
                                if (query.isEmpty()) Text("Search widgets", color = skin.onSurface.copy(alpha = 0.6f), fontSize = 16.sp)
                                field()
                            }
                        },
                    )
                    if (query.isNotEmpty()) {
                        Text(
                            "Clear",
                            color = skin.onSurface.copy(alpha = 0.8f),
                            fontSize = 14.sp,
                            fontWeight = FontWeight.Medium,
                            modifier = Modifier.clip(RoundedCornerShape(50)).clickable { query = "" }.padding(horizontal = 10.dp, vertical = 8.dp),
                        )
                    }
                }
            }
            if (groups.isEmpty()) {
                item(key = "empty") {
                    Text(
                        when {
                            providers.isEmpty() -> "Looking for widgets…"
                            query.isNotBlank() -> "No widgets match “${query.trim()}”"
                            else -> "This app has no widgets"
                        },
                        color = skin.onSurface.copy(alpha = 0.6f),
                        fontSize = 15.sp,
                    )
                }
            }
            groups.forEach { (group, widgets) ->
                item(key = "app-${group.second}-${group.third}") {
                    Text(
                        group.first,
                        color = skin.onSurface.copy(alpha = 0.7f),
                        fontSize = 14.sp,
                        fontWeight = FontWeight.Medium,
                        modifier = Modifier.padding(top = 10.dp, start = 4.dp),
                    )
                }
                items(widgets, key = { "${it.info.provider.flattenToShortString()}#${it.userSerial}" }) { provider ->
                    val (spanX, spanY) = remember(provider) {
                        Widgets.defaultSpans(provider.info, editor.cellWidth, editor.cellHeight, columns, rows)
                    }
                    WidgetCard(provider, spanX, spanY) { onPick(provider, spanX, spanY) }
                }
            }
        }
    }
}

/**
 * What a widget card shows: the widget's preview, which is the widget as its app draws it and
 * stays so, or for a widget without one its app's icon. With an icon theme that icon is
 * [dressed] as the launcher's icons are, and drawn at their size.
 */
private class WidgetPicture(val image: ImageBitmap, val dressed: Boolean)

@Composable
private fun WidgetCard(provider: WidgetProvider, spanX: Int, spanY: Int, onClick: () -> Unit) {
    val context = LocalContext.current
    val env = LocalAevum.current
    // On a sheet, as the launcher's own icons are.
    val style = skin.iconQuiet
    val shape = env.prefs.iconShape
    val iconSize = LocalIconSize.current
    val iconPx = with(LocalDensity.current) { iconSize.roundToPx() }
    val picture by produceState<WidgetPicture?>(null, provider, style, shape, iconPx) {
        value = withContext(Dispatchers.IO) {
            runCatching {
                val preview = provider.info.loadPreviewImage(context, 0)
                if (preview == null && style.theme != IconTheme.Off) {
                    env.icons.renderDrawable(provider.info.loadIcon(context, 0), provider.info.provider.packageName, shape, iconPx, style)
                        ?.let { WidgetPicture(it, dressed = true) }
                } else {
                    val drawable = preview ?: provider.info.loadIcon(context, 0)
                    val w = drawable.intrinsicWidth.takeIf { it > 0 } ?: 240
                    val h = drawable.intrinsicHeight.takeIf { it > 0 } ?: 240
                    val scale = minOf(1f, 420f / maxOf(w, h))
                    val bitmap = env.icons.drawLocked(provider.info.provider.packageName) {
                        drawable.toBitmap((w * scale).roundToInt().coerceAtLeast(1), (h * scale).roundToInt().coerceAtLeast(1))
                    }
                    WidgetPicture(bitmap.asImageBitmap(), dressed = false)
                }
            }.getOrNull()
        }
    }
    Row(
        Modifier
            .fillMaxWidth()
            .sheetPlate(RoundedCornerShape(22.dp), skin.card)
            .clickable(onClick = onClick)
            .padding(14.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Box(Modifier.size(width = 132.dp, height = 96.dp), contentAlignment = Alignment.Center) {
            picture?.let {
                if (it.dressed) {
                    // Larger than the icon, as an app icon's bitmap is, so its shadow has room.
                    Image(it.image, contentDescription = null, modifier = Modifier.requiredSize(iconSize * IconCache.BLEED))
                } else {
                    Image(it.image, contentDescription = null, modifier = Modifier.fillMaxSize(), contentScale = ContentScale.Fit)
                }
            }
        }
        Spacer(Modifier.width(16.dp))
        Column {
            Text(provider.label, color = skin.onSurface, fontSize = 16.sp, maxLines = 2, overflow = TextOverflow.Ellipsis)
            Text("$spanX × $spanY", color = skin.onSurface.copy(alpha = 0.6f), fontSize = 13.sp)
        }
    }
}
