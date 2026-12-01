package io.github.christiantwu.aevum.ui

import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.VectorConverter
import androidx.compose.animation.core.spring
import androidx.compose.runtime.Stable
import androidx.compose.runtime.State
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.geometry.lerp
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.util.lerp
import io.github.christiantwu.aevum.data.AppEntry
import io.github.christiantwu.aevum.data.DOCK_CAPACITY
import io.github.christiantwu.aevum.data.DropTarget
import io.github.christiantwu.aevum.data.FolderItem
import io.github.christiantwu.aevum.data.HomeItem
import io.github.christiantwu.aevum.data.HomeLayout
import io.github.christiantwu.aevum.data.HomeStore
import io.github.christiantwu.aevum.data.WidgetItem
import io.github.christiantwu.aevum.data.spanX
import io.github.christiantwu.aevum.data.spanY
import io.github.christiantwu.aevum.icons.IconStyle
import kotlin.math.floor
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.CoroutineStart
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
    /**
     * An app, drawn in the [style] of the icon it was lifted from: the launcher's icons can be
     * dressed differently from the home screen's, and a lifted icon that changed plate would
     * look like another app.
     */
    data class App(val entry: AppEntry, val style: IconStyle) : DragVisual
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

/** How much larger than life an app is drawn while it is in the air. */
internal const val APP_LIFT = 1.16f

/** How far past its icon's size a folder's plate grows while an app is held over it. */
internal const val MERGE_GROW = 0.18f

/** The plate growing as an app arrives over it and closing when the app moves on, with a small bounce. */
internal val MergeHoverSpring = spring<Float>(dampingRatio = 0.6f, stiffness = 500f)

/** A drop into a folder. It never swings past its end: the hand-over there must not run backwards. */
internal val MergeSpring = spring<Float>(dampingRatio = 1f, stiffness = 400f, visibilityThreshold = 0.005f)

// What an item is doing in a drag, as bits, so one observed value says all of it.
internal const val ROLE_HIDDEN = 1
internal const val ROLE_RECEIVING = 2
internal const val ROLE_ARRIVING = 4

/**
 * The item an app is being held over: how far its plate has grown ([grow], 0 to 1 and a little
 * past in its bounce) and where its icon is ([spot]).
 */
class MergeReceiver(val id: Long, val grow: State<Float>, val spot: IconPosition)

/**
 * A drop into a folder, from the finger lifting until the folder shows the app itself. The layout
 * already holds the finished folder; this only says how to draw the way there, so dropping it at
 * any moment leaves the folder as it will be. Everything is a function of [progress], read while
 * placing and drawing.
 */
@Stable
class MergeLanding(
    val folderId: Long,
    /** The app the drop made the folder around, by id; null when it joined a folder that was there. */
    val madeFrom: Long?,
    val appId: Long,
    /** The dropped app's place among the folder's apps. */
    val slot: Int,
    /** How many apps the folder holds after the drop. */
    val count: Int,
    /** How far the plate had grown around [madeFrom] at release. A folder that was there closes on its own spring. */
    val grow0: Float,
    /** The lifted icon's top-left corner at release, and where it is once centred on its slot (or on the folder). */
    val from: Offset,
    val to: Offset,
    /** What the lifted icon shrinks to on top of its lift, to end as large as a mini icon. */
    val endScale: Float,
    /** The folder's face shows the app at [slot], so the lifted icon lands on that and hands over to it. */
    val handsOver: Boolean,
    /** That mini icon was not already drawn there before the drop, so it stays hidden until the hand-over. */
    val hidesSlot: Boolean,
    /** The face went from one row to two. */
    val rowsGrow: Boolean,
) {
    /** 0 as the finger lifts, 1 when the folder is drawn as it will stay. */
    val progress = Animatable(0f)

    /** False once the folder is no longer what the drop left (an app was uninstalled meanwhile): it is then drawn plainly. */
    fun fits(item: HomeItem): Boolean = item is FolderItem && !item.large && item.id == folderId &&
        item.apps.size == count && item.apps.getOrNull(slot)?.id == appId &&
        (madeFrom == null || item.apps.first().id == madeFrom)

    /** Whether the mini icon at [index] waits for an icon flying to it. */
    fun hides(index: Int): Boolean = (hidesSlot && index == slot) || (madeFrom != null && index == 0)

    /** What is left of the plate's growth at release. */
    fun plateGrow(): Float = grow0 * (1f - progress.value)
    fun miniAlpha(): Float = mergeMiniAlpha(progress.value)
    fun flyerAlpha(): Float = mergeFlyerAlpha(progress.value, handsOver)
    fun oldLabelAlpha(): Float = mergeOldLabelAlpha(progress.value)
    fun newLabelAlpha(): Float = mergeNewLabelAlpha(progress.value)

    /** How far the row that was there still is from its new place: 1 in the middle of the face, 0 moved up. */
    fun rowShift(): Float = if (rowsGrow) 1f - progress.value else 0f
}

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

    /** The drop into a folder that is landing now; null for every other landing. */
    var merging by mutableStateOf<MergeLanding?>(null)
        private set

    /** Kept current by the item an app is held over, so a drop can ask it before it is gone. Not observable. */
    var receiver: MergeReceiver? = null

    /** The screen reads right to left: a folder's first app is then on the right of its face. */
    var rtl = false

    /** Whether the app with this key can be drawn right now. One that cannot (its profile is paused) is left off a folder's face. */
    var shows: (String) -> Boolean = { true }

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
            landing -> merging?.let { lerp(it.from, it.to, it.progress.value) } ?: flight.value
            moved -> pointer - s.grab
            else -> s.origin.topLeft
        }
    }

    /** How much the lifted icon has shrunk on its way into a folder; 1 for anything else. */
    fun overlayScale(): Float = merging?.let { lerp(1f, it.endScale, it.progress.value) } ?: 1f

    /** The lifted icon fading as the folder takes over from it; 1 for anything else. */
    fun overlayAlpha(): Float = merging?.flyerAlpha() ?: 1f

    /**
     * What [id] is doing in the drag, as ROLE_ bits. Meant to be read through derivedStateOf: the
     * drag's state changes for every item at once, but only the items it concerns are redrawn.
     */
    fun role(id: Long): Int {
        var r = 0
        if (hiddenId == id) r = r or ROLE_HIDDEN
        val m = merging
        // An app a folder was just made around keeps its plate for as long as it is still drawn.
        if ((target as? DropTarget.Merge)?.targetId == id || m?.madeFrom == id) r = r or ROLE_RECEIVING
        if (m?.folderId == id) r = r or ROLE_ARRIVING
        return r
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
        val mergeId = (chosen as? DropTarget.Merge)?.targetId
        // Asked before the layout changes: an app a folder is made around is gone once it does.
        val held = receiver?.takeIf { it.id == mergeId }
        val grown = held?.grow?.value ?: 0f
        val glyph = held?.spot?.bounds()?.takeUnless { it.isEmpty }?.center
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
        val id = landedId
        val destination = if (removed || id == null) null else locate(after, id)
        if (id == null || destination == null) {
            finish()
            return
        }
        // Fly the lifted icon to where the item now lives, then hand over to the real one.
        hiddenId = id
        val size = s.origin.size
        val from = pointer - s.grab
        val merge = if (mergeId != null && s.visual is DragVisual.App) {
            mergeLanding(s, before, after, mergeId, id, from, destination, glyph, grown)
        } else {
            null
        }
        merging = merge
        flightJob?.cancel()
        // Undispatched: the landing has begun by the time this returns, so no pointer event can
        // arrive in between and be taken for the drag still going on.
        flightJob = scope.launch(start = CoroutineStart.UNDISPATCHED) {
            if (merge == null) flight.snapTo(from)
            landing = true
            if (merge != null) {
                merge.progress.animateTo(1f, MergeSpring)
            } else {
                flight.animateTo(
                    destination - Offset(size.width / 2f, size.height / 2f),
                    spring(dampingRatio = 0.8f, stiffness = 420f),
                )
            }
            finish()
        }
    }

    /**
     * How a drop on [targetId] that put [appId] into a folder lands, or null when it did not (the
     * drop was refused, or the folder is in the dock): the lifted icon then flies as for any drop.
     * [glyph] is the centre of the target's icon as it was drawn and [grown] how far its plate had
     * grown, when the target had said; [fallback] is where the folder is worked out to be, and
     * [glyph] is believed only where the two agree to within half an icon.
     */
    private fun mergeLanding(
        s: DragSession,
        before: HomeLayout,
        after: HomeLayout,
        targetId: Long,
        appId: Long,
        from: Offset,
        fallback: Offset,
        glyph: Offset?,
        grown: Float,
    ): MergeLanding? {
        if (iconSize <= 0f || s.origin.width <= 0f) return null
        val folder = after.placement(appId)?.item as? FolderItem ?: return null
        val slot = folder.apps.indexOfFirst { it.id == appId }
        if (slot < 0) return null
        val created = folder.id != targetId
        // A refused drop leaves the app in the folder it was lifted out of, which is not the target.
        if (created && folder.apps.first().id != targetId) return null
        val was = before.item(folder.id) as? FolderItem
        val count = folder.apps.size
        // With an app left off it, the face is a place short of the folder's own numbering, and
        // the slot worked out here would be the wrong one: the icon goes into the middle instead.
        val whole = folder.apps.all { shows(it.appKey) }
        val handsOver = whole && !folder.large && slot < 4
        // The target says where it was drawn, which is not where it comes to rest while its page
        // is still turning under the drop: its word is taken only when it is close to the worked-out place.
        val seen = glyph?.takeIf { (it - fallback).getDistance() < iconSize / 2f } ?: fallback
        val centre = when {
            // A large folder's apps are not on a face this small: into the middle of its plate.
            folder.large -> fallback
            handsOver -> seen + Offset(folderSlotDx(slot, iconSize, rtl), folderSlotDy(slot, count, iconSize))
            else -> seen
        }
        return MergeLanding(
            folderId = folder.id,
            madeFrom = if (created) targetId else null,
            appId = appId,
            slot = slot,
            count = count,
            grow0 = if (created) grown else 0f,
            from = from,
            to = centre - Offset(s.origin.width / 2f, s.origin.height / 2f),
            // By the size it was lifted at, which is not always the home icon's: search rows are smaller.
            endScale = iconSize * FOLDER_MINI / (s.origin.width * APP_LIFT),
            handsOver = handsOver,
            // Dropped back into the folder it was lifted from, in the same place, it never left the face.
            hidesSlot = handsOver && was?.apps?.getOrNull(slot)?.id != appId,
            rowsGrow = !created && !folder.large && count == 3 && was?.apps?.size == 2,
        )
    }

    /**
     * Ends a drop into a folder at once. The folder is already what it will be, so a touch during
     * the landing meets the finished folder: a tap opens it, a long press lifts it.
     */
    fun settleMerge() {
        if (merging == null) return
        flightJob?.cancel()
        flightJob = null
        finish()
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
        merging = null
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
