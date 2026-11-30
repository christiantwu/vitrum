package io.github.christiantwu.aevum.ui

import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.VectorConverter
import androidx.compose.animation.core.spring
import androidx.compose.runtime.Stable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.ImageBitmap
import io.github.christiantwu.aevum.data.AppEntry
import io.github.christiantwu.aevum.data.DOCK_CAPACITY
import io.github.christiantwu.aevum.data.DropTarget
import io.github.christiantwu.aevum.data.FolderItem
import io.github.christiantwu.aevum.data.HomeLayout
import io.github.christiantwu.aevum.data.HomeStore
import io.github.christiantwu.aevum.data.WidgetItem
import io.github.christiantwu.aevum.data.spanX
import io.github.christiantwu.aevum.data.spanY
import kotlin.math.floor
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Job
import kotlinx.coroutines.NonCancellable
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

sealed interface DragSource {
    /** Something already on the home screen: a top-level item, or an app inside a folder. */
    data class Existing(val id: Long) : DragSource

    /** An app picked up from the drawer or search. */
    data class New(val appKey: String) : DragSource
}

sealed interface DragVisual {
    data class App(val entry: AppEntry) : DragVisual
    data class Folder(val folder: FolderItem, val page: Int = 0) : DragVisual

    /** A picture of the widget as it looked when it was lifted. */
    class Widget(val snapshot: ImageBitmap?) : DragVisual
}

class DragSession(
    val source: DragSource,
    val visual: DragVisual,
    val grab: Offset,
    val origin: Rect,
    val spanX: Int,
    val spanY: Int,
)

/** A touch that began on a widget, and which directions the widget itself wants to scroll in. */
class WidgetTouch(val scrollsVertically: Boolean, val scrollsHorizontally: Boolean)

class ItemMenu(val source: DragSource, val visual: DragVisual, val anchor: Rect)

/**
 * Editing the home screen by hand. A long press lifts an icon and opens its menu; moving the
 * finger turns that into a drag. The drag is tracked from the root of the screen, not from the
 * icon, so it survives its source disappearing (the drawer closing under it, a folder dissolving).
 *
 * All positions are in window pixels.
 */
@Stable
class HomeEditor(private val store: HomeStore, private val scope: CoroutineScope) {
    // Geometry, reported by the layout as it is placed.
    var container = Size.Zero
    var grid = Rect.Zero
    var dock = Rect.Zero
    var pagesPerScreen = 1

    /** Asked for on every use: the pager moves on its own, between recompositions. */
    var currentScreen: () -> Int = { 0 }
    private val screen: Int get() = currentScreen()
    var removeZoneBottom = 0f
    var touchSlop = 24f
    var edgeWidth = 48f

    /** Half the height of an icon's label block: icons sit this far above the centre of their cell. */
    var labelLift = 0f

    /** The size icons are drawn at: with a page's width, it sets how far apart its columns sit. */
    var iconSize = 0f

    /** A home page's cell width as the dock works it out: its icons sit that far apart when they fit. */
    var dockCell = 0f

    var screenCount: () -> Int = { 1 }
    var showScreen: suspend (Int) -> Unit = {}
    var onDragStarted: () -> Unit = {}

    /** Kept current by the root pointer handler, so a long press knows where the finger is. */
    var lastPointer = Offset.Zero

    /** Set by a widget when a touch lands on it, cleared by the root handler on the next touch. */
    var widgetTouch: WidgetTouch? = null

    /** The widget showing its resize frame, by item id. */
    var resizing by mutableStateOf<Long?>(null)

    var session by mutableStateOf<DragSession?>(null)
        private set
    var moved by mutableStateOf(false)
        private set
    var target by mutableStateOf<DropTarget?>(null)
        private set
    var menu by mutableStateOf<ItemMenu?>(null)

    /** The item drawn by the drag overlay instead of in its own place. */
    var hiddenId by mutableStateOf<Long?>(null)
        private set
    var landing by mutableStateOf(false)
        private set

    private var pointer by mutableStateOf(Offset.Zero)
    private var start = Offset.Zero
    private val flight = Animatable(Offset.Zero, Offset.VectorConverter)
    private var flightJob: Job? = null
    private var edgeDirection = 0
    private var edgeJob: Job? = null

    val dragging: Boolean get() = session != null && moved

    /** The id of the top-level item being dragged, if it is one. */
    val draggedId: Long? get() = (session?.source as? DragSource.Existing)?.id

    /** Top-left corner of the lifted icon. */
    fun overlayTopLeft(): Offset {
        val s = session ?: return Offset.Zero
        return when {
            landing -> flight.value
            moved -> pointer - s.grab
            else -> s.origin.topLeft
        }
    }

    fun begin(
        source: DragSource,
        visual: DragVisual,
        origin: Rect,
        draggable: Boolean = true,
        spanX: Int = 1,
        spanY: Int = 1,
    ) {
        if (session != null || origin.isEmpty) return
        resizing = null
        menu = ItemMenu(source, visual, origin)
        if (!draggable) return
        start = lastPointer
        pointer = lastPointer
        moved = false
        target = null
        hiddenId = (source as? DragSource.Existing)?.id
        session = DragSession(source, visual, lastPointer - origin.topLeft, origin, spanX, spanY)
    }

    fun onMove(position: Offset) {
        val s = session ?: return
        if (landing) return
        pointer = position
        if (!moved && (position - start).getDistance() > touchSlop) {
            moved = true
            menu = null
            onDragStarted()
        }
        if (moved) {
            target = computeTarget(s)
            watchEdges(position)
        }
    }

    fun onRelease() {
        val s = session ?: return
        if (landing) return
        edgeJob?.cancel()
        edgeDirection = 0
        if (!moved) {
            // A long press without a drag: the icon settles back and its menu stays open.
            session = null
            hiddenId = null
            return
        }
        val chosen = target
        target = null
        val before = store.layout.value
        var landedId: Long? = (s.source as? DragSource.Existing)?.id
        when (val source = s.source) {
            is DragSource.Existing -> if (chosen != null) store.update { it.withMoved(source.id, chosen) }
            is DragSource.New -> {
                landedId = null
                if (chosen != null) {
                    store.update { layout ->
                        val (next, id) = layout.withAdded(source.appKey, chosen)
                        landedId = id
                        next
                    }
                }
            }
        }
        val after = store.layout.value
        val removed = chosen == DropTarget.Remove && after !== before
        val destination = if (removed) null else landedId?.let { locate(after, it) }
        if (destination == null) {
            finish()
            return
        }
        // Fly the lifted icon to where the item now lives, then hand over to the real one.
        hiddenId = landedId
        val size = s.origin.size
        flightJob?.cancel()
        flightJob = scope.launch {
            flight.snapTo(pointer - s.grab)
            landing = true
            flight.animateTo(
                destination - Offset(size.width / 2f, size.height / 2f),
                spring(dampingRatio = 0.8f, stiffness = 420f),
            )
            finish()
        }
    }

    fun cancel() {
        edgeJob?.cancel()
        flightJob?.cancel()
        flightJob = null
        finish()
        menu = null
    }

    private fun finish() {
        session = null
        hiddenId = null
        landing = false
        moved = false
        target = null
    }

    // -----------------------------------------------------------------------------------------
    // Geometry
    // -----------------------------------------------------------------------------------------

    private val pageWidth: Float get() = grid.width / pagesPerScreen

    /** The space at each side of a page, beside its outer columns. */
    private val pageInset: Float get() = pageSideInset(pageWidth, store.layout.value.columns, iconSize)
    val cellWidth: Float get() = pageCellWidth(pageWidth, store.layout.value.columns, iconSize)
    val cellHeight: Float get() = grid.height / store.layout.value.rows

    /** The first page currently on screen. */
    val firstVisiblePage: Int get() = screen.coerceAtLeast(0) * pagesPerScreen

    /** The area a block of cells covers, or null when that page is not on screen. */
    fun cellRect(page: Int, col: Int, row: Int, spanX: Int = 1, spanY: Int = 1): Rect? {
        val slot = page - screen * pagesPerScreen
        if (slot !in 0 until pagesPerScreen || grid.isEmpty) return null
        val left = grid.left + slot * pageWidth + pageInset + col * cellWidth
        val top = grid.top + row * cellHeight
        return Rect(left, top, left + spanX * cellWidth, top + spanY * cellHeight)
    }

    /** Centre of the icon in a desktop cell, or null when that page is not on screen. */
    fun cellIconCenter(page: Int, col: Int, row: Int): Offset? =
        cellRect(page, col, row)?.center?.let { it.copy(y = it.y - labelLift) }

    /** How far apart [count] icons sit in the dock; they are centred in it. */
    private fun dockSlot(count: Int): Float = dockSlotWidth(dock.width, count, dockCell, iconSize)

    fun dockSlotCenter(index: Int, count: Int): Offset {
        val slots = count.coerceAtLeast(1)
        return Offset(dock.center.x + (index + 0.5f - slots / 2f) * dockSlot(slots), dock.center.y)
    }

    /** Where [id] is drawn in [layout]: its cell, its dock slot, or the folder that holds it. */
    private fun locate(layout: HomeLayout, id: Long): Offset? {
        layout.placement(id)?.let {
            return when {
                it.item is FolderItem && it.item.large ->
                    cellRect(it.page, it.col, it.row, it.item.spanX, it.item.spanY)?.center?.let { c -> c.copy(y = c.y - labelLift) }
                it.item.spanX > 1 || it.item.spanY > 1 || it.item is WidgetItem ->
                    cellRect(it.page, it.col, it.row, it.item.spanX, it.item.spanY)?.center
                else -> cellIconCenter(it.page, it.col, it.row)
            }
        }
        val index = layout.dockIndex(id)
        return if (index >= 0) dockSlotCenter(index, layout.dock.size) else null
    }

    private fun computeTarget(s: DragSession): DropTarget? {
        val layout = store.layout.value
        val ignore = draggedId
        val wide = s.spanX > 1 || s.spanY > 1
        // An icon is aimed by its centre; a widget by the centre of its top-left cell.
        val icon = if (wide) {
            pointer - s.grab + Offset(cellWidth / 2f, cellHeight / 2f)
        } else {
            pointer - s.grab + Offset(s.origin.width / 2f, s.origin.height / 2f)
        }

        if (pointer.y < removeZoneBottom) return DropTarget.Remove

        if (s.visual !is DragVisual.Widget && !wide && pointer.y > dock.top && pointer.x in dock.left..dock.right) {
            val others = layout.dock.count { it.id != ignore }
            if (others >= DOCK_CAPACITY) return null
            val slot = dockSlot(others + 1)
            val first = dock.center.x - (others + 1) * slot / 2f
            return DropTarget.Dock(floor((icon.x - first) / slot).toInt().coerceIn(0, others))
        }

        if (grid.isEmpty || !grid.contains(icon)) return null
        val slot = ((icon.x - grid.left) / pageWidth).toInt().coerceIn(0, pagesPerScreen - 1)
        val page = screen * pagesPerScreen + slot
        val col = floor((icon.x - grid.left - slot * pageWidth - pageInset) / cellWidth).toInt().coerceIn(0, (layout.columns - s.spanX).coerceAtLeast(0))
        val row = ((icon.y - grid.top) / cellHeight).toInt().coerceIn(0, (layout.rows - s.spanY).coerceAtLeast(0))

        val occupant = layout.occupant(page, col, row, ignore)
        // A large folder is one big target: anywhere over it means "into it".
        if (occupant != null && s.visual is DragVisual.App && (occupant.item as? FolderItem)?.large == true) {
            return DropTarget.Merge(occupant.item.id)
        }
        if (occupant != null && s.visual is DragVisual.App && occupant.item !is WidgetItem) {
            // Close to the middle of another item means "into it"; near its edge means "next to it".
            val center = cellIconCenter(page, col, row)
            if (center != null && (icon - center).getDistance() < 0.32f * minOf(cellWidth, cellHeight)) {
                return DropTarget.Merge(occupant.item.id)
            }
        }
        return if (layout.isFree(page, col, row, ignore, s.spanX, s.spanY)) {
            DropTarget.Cell(page, col, row)
        } else {
            layout.nearestFreeCell(page, col, row, ignore, s.spanX, s.spanY)
        }
    }

    /** Holding an icon against a side edge turns the page, and keeps turning while it stays there. */
    private fun watchEdges(position: Offset) {
        val direction = when {
            position.x < edgeWidth -> -1
            position.x > container.width - edgeWidth -> 1
            else -> 0
        }
        if (direction == edgeDirection) return
        edgeDirection = direction
        edgeJob?.cancel()
        if (direction == 0) return
        edgeJob = scope.launch {
            while (true) {
                delay(650)
                val next = screen + direction
                if (next !in 0 until screenCount()) break
                // A turn once begun is finished even if the icon leaves the edge meanwhile: cut
                // short, it would leave the pages resting part-turned under the icon.
                withContext(NonCancellable) {
                    showScreen(next)
                    session?.let { target = computeTarget(it) }
                }
            }
        }
    }
}
