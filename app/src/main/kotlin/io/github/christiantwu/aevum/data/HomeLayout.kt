package io.github.christiantwu.aevum.data

/** The grid a new home screen starts with. The user can change it; see [HomeLayout.resized]. */
const val GRID_COLUMNS = 4
const val GRID_ROWS = 5
const val DOCK_CAPACITY = 5

val GRID_COLUMN_RANGE = 3..6
val GRID_ROW_RANGE = 4..8

sealed interface HomeItem {
    val id: Long
}

/** [appKey] is [AppEntry.key]: component plus profile serial. */
data class AppItem(override val id: Long, val appKey: String) : HomeItem

/**
 * A folder. A [large] folder takes 2×2 cells and shows its apps as a 3×3 grid you can launch from
 * directly, swiping through pages of nine; a small one is a single icon that opens.
 */
data class FolderItem(override val id: Long, val title: String, val apps: List<AppItem>, val large: Boolean = false) : HomeItem

const val LARGE_FOLDER_SPAN = 2

/**
 * The [WidgetItem.appWidgetId] of a widget copied from the other Aevum app: it keeps its place and
 * size, but a widget belongs to the app that hosts it, so it has to be added again here.
 */
const val PLACEHOLDER_WIDGET_ID = 0

/** Widgets are placed to a quarter of a cell. */
const val QUARTERS = 4

/**
 * A hosted app widget. [appWidgetId] is the system's handle for the bound instance; [provider] is
 * the flattened component of its provider and [userSerial] the profile it belongs to. The size in
 * cells belongs to the widget, so it travels with it when it is moved.
 */
data class WidgetItem(
    override val id: Long,
    val appWidgetId: Int,
    val provider: String,
    val userSerial: Long,
    val spanX: Int,
    val spanY: Int,
    /**
     * How far the widget is drawn in from each side of its block of [spanX] × [spanY] cells, in
     * quarter cells. The block is what it claims on the grid, so nothing else can sit on a cell it
     * touches; the insets are what let it be placed and sized more finely than whole cells.
     */
    val insetLeft: Int = 0,
    val insetTop: Int = 0,
    val insetRight: Int = 0,
    val insetBottom: Int = 0,
) : HomeItem {
    val hasInsets: Boolean get() = insetLeft != 0 || insetTop != 0 || insetRight != 0 || insetBottom != 0
    fun withoutInsets(): WidgetItem = copy(insetLeft = 0, insetTop = 0, insetRight = 0, insetBottom = 0)
}

val HomeItem.spanX: Int
    get() = when (this) {
        is WidgetItem -> spanX
        is FolderItem -> if (large) LARGE_FOLDER_SPAN else 1
        else -> 1
    }
val HomeItem.spanY: Int
    get() = when (this) {
        is WidgetItem -> spanY
        is FolderItem -> if (large) LARGE_FOLDER_SPAN else 1
        else -> 1
    }

/** Where a widget is drawn, in quarter cells from the page's top-left corner. */
data class QuarterRect(val x: Int, val y: Int, val w: Int, val h: Int)

fun Placed.quarterRect(): QuarterRect? {
    val w = item as? WidgetItem ?: return null
    return QuarterRect(
        col * QUARTERS + w.insetLeft,
        row * QUARTERS + w.insetTop,
        w.spanX * QUARTERS - w.insetLeft - w.insetRight,
        w.spanY * QUARTERS - w.insetTop - w.insetBottom,
    )
}

/** [col] and [row] are the item's top-left cell. */
data class Placed(val item: HomeItem, val page: Int, val col: Int, val row: Int) {
    fun covers(page: Int, col: Int, row: Int): Boolean =
        page == this.page && col in this.col until this.col + item.spanX && row in this.row until this.row + item.spanY
}

/** Where a dragged item is about to land. */
sealed interface DropTarget {
    data class Cell(val page: Int, val col: Int, val row: Int) : DropTarget

    /** Onto another app (makes a folder) or onto a folder (joins it). */
    data class Merge(val targetId: Long) : DropTarget

    /** [index] counts dock items with the dragged one taken out. */
    data class Dock(val index: Int) : DropTarget

    data object Remove : DropTarget
}

/**
 * The whole home screen as an immutable value: every edit returns a new layout. Nothing here
 * touches Android, so the rules of the home screen can be tested on their own.
 *
 * One layout serves every screen size. A wide window just shows two pages side by side.
 */
data class HomeLayout(
    val desktop: List<Placed> = emptyList(),
    val dock: List<HomeItem> = emptyList(),
    val nextId: Long = 1,
    val columns: Int = GRID_COLUMNS,
    val rows: Int = GRID_ROWS,
    /**
     * How many pages the screen shows side by side while an edit is made (2 on an unfolded
     * foldable); see [normalized]. Not saved: [HomeStore] sets it for each edit.
     */
    val screenPages: Int = 1,
) {
    val pageCount: Int get() = (desktop.maxOfOrNull { it.page } ?: 0) + 1

    fun occupant(page: Int, col: Int, row: Int, ignoreId: Long? = null): Placed? =
        desktop.firstOrNull { it.covers(page, col, row) && it.item.id != ignoreId }

    /** Whether a [spanX] × [spanY] item fits with its top-left corner at ([col], [row]). */
    fun isFree(page: Int, col: Int, row: Int, ignoreId: Long? = null, spanX: Int = 1, spanY: Int = 1): Boolean {
        if (page < 0 || col < 0 || row < 0 || col + spanX > columns || row + spanY > rows) return false
        for (r in row until row + spanY) {
            for (c in col until col + spanX) if (occupant(page, c, r, ignoreId) != null) return false
        }
        return true
    }

    /** The free spot on [page] closest to ([col], [row]), or null when nothing that size fits. */
    fun nearestFreeCell(
        page: Int,
        col: Int,
        row: Int,
        ignoreId: Long? = null,
        spanX: Int = 1,
        spanY: Int = 1,
    ): DropTarget.Cell? {
        var best: DropTarget.Cell? = null
        var bestDistance = Int.MAX_VALUE
        for (r in 0 until rows) {
            for (c in 0 until columns) {
                if (!isFree(page, c, r, ignoreId, spanX, spanY)) continue
                val distance = (c - col) * (c - col) + (r - row) * (r - row)
                if (distance < bestDistance) {
                    bestDistance = distance
                    best = DropTarget.Cell(page, c, r)
                }
            }
        }
        return best
    }

    /** The first place a [spanX] × [spanY] item fits, reading pages from [fromPage] on; a new page if need be. */
    fun firstFit(spanX: Int, spanY: Int, fromPage: Int = 0): DropTarget.Cell? {
        for (page in fromPage.coerceIn(0, pageCount)..pageCount) {
            for (r in 0 until rows) {
                for (c in 0 until columns) {
                    if (isFree(page, c, r, null, spanX, spanY)) return DropTarget.Cell(page, c, r)
                }
            }
        }
        return null
    }

    /** The bound widgets' ids; placeholders ([PLACEHOLDER_WIDGET_ID]) have none. */
    val widgetIds: Set<Int> get() = desktop.mapNotNull { (it.item as? WidgetItem)?.appWidgetId?.takeIf { id -> id > PLACEHOLDER_WIDGET_ID } }.toSet()

    /** A top-level item, or an app inside a folder. */
    fun item(id: Long): HomeItem? {
        for (candidate in desktop.map { it.item } + dock) {
            if (candidate.id == id) return candidate
            if (candidate is FolderItem) candidate.apps.firstOrNull { it.id == id }?.let { return it }
        }
        return null
    }

    private fun HomeItem.holds(id: Long): Boolean =
        this.id == id || (this is FolderItem && apps.any { it.id == id })

    /** Where [id] lives on the desktop; for an app inside a folder, the folder's placement. */
    fun placement(id: Long): Placed? = desktop.firstOrNull { it.item.holds(id) }

    /** Position of [id] (or of the folder holding it) in the dock, or -1. */
    fun dockIndex(id: Long): Int = dock.indexOfFirst { it.holds(id) }

    /** Take [id] out of wherever it is. Folders are not tidied here; see [normalized]. */
    fun detach(id: Long): HomeLayout {
        fun strip(item: HomeItem): HomeItem? = when {
            item.id == id -> null
            item is FolderItem && item.apps.any { it.id == id } -> item.copy(apps = item.apps.filter { it.id != id })
            else -> item
        }
        return copy(
            desktop = desktop.mapNotNull { placed -> strip(placed.item)?.let { placed.copy(item = it) } },
            dock = dock.mapNotNull(::strip),
        )
    }

    private fun place(item: HomeItem, cell: DropTarget.Cell): HomeLayout =
        copy(desktop = desktop + Placed(item, cell.page, cell.col, cell.row))

    private fun insertInDock(item: HomeItem, index: Int): HomeLayout =
        copy(dock = dock.toMutableList().apply { add(index.coerceIn(0, size), item) })

    private fun merge(app: AppItem, targetId: Long): HomeLayout {
        var id = nextId
        fun join(target: HomeItem): HomeItem = when {
            target.id != targetId -> target
            target is FolderItem -> target.copy(apps = target.apps + app)
            target is AppItem -> FolderItem(id++, "", listOf(target, app))
            else -> target
        }

        return copy(
            desktop = desktop.map { it.copy(item = join(it.item)) },
            dock = dock.map(::join),
            nextId = id,
        ).let { it.copy(nextId = id) }
    }

    private fun canApply(item: HomeItem, target: DropTarget): Boolean = when (target) {
        is DropTarget.Cell -> isFree(target.page, target.col, target.row, null, item.spanX, item.spanY)
        // Only apps go into folders, and a widget is never the thing dropped onto.
        is DropTarget.Merge -> item is AppItem && item.id != target.targetId &&
            (desktop.map { it.item } + dock).any { it.id == target.targetId && it !is WidgetItem }
        // The dock holds single icons: no widgets, no large folders.
        is DropTarget.Dock -> item.spanX == 1 && item.spanY == 1 && dock.size < DOCK_CAPACITY
        DropTarget.Remove -> true
    }

    private fun applied(item: HomeItem, target: DropTarget): HomeLayout = when (target) {
        is DropTarget.Cell -> place(item, target)
        is DropTarget.Merge -> merge(item as AppItem, target.targetId)
        is DropTarget.Dock -> insertInDock(item, target.index)
        DropTarget.Remove -> this
    }

    /** Move an existing item. An impossible move leaves the layout exactly as it was. */
    fun withMoved(id: Long, target: DropTarget): HomeLayout {
        val item = item(id) ?: return this
        val base = detach(id)
        if (!base.canApply(item, target)) return this
        return base.applied(item, target).normalized()
    }

    /** Add an app that is not on the home screen yet. Returns the new item's id, or null if it could not land. */
    fun withAdded(appKey: String, target: DropTarget): Pair<HomeLayout, Long?> {
        if (target == DropTarget.Remove) return this to null
        val item = AppItem(nextId, appKey)
        val base = copy(nextId = nextId + 1)
        if (!base.canApply(item, target)) return this to null
        return base.applied(item, target).normalized() to item.id
    }

    /** Place a freshly bound widget. Returns its item id, or null if it does not fit at [cell]. */
    fun withWidget(
        appWidgetId: Int,
        provider: String,
        userSerial: Long,
        spanX: Int,
        spanY: Int,
        cell: DropTarget.Cell,
    ): Pair<HomeLayout, Long?> {
        if (!isFree(cell.page, cell.col, cell.row, null, spanX, spanY)) return this to null
        val item = WidgetItem(nextId, appWidgetId, provider, userSerial, spanX, spanY)
        return copy(nextId = nextId + 1).place(item, cell).normalized() to item.id
    }

    /** Give a widget a new size and corner. Anything that would not fit leaves the layout as it was. */
    fun withResized(id: Long, col: Int, row: Int, spanX: Int, spanY: Int): HomeLayout {
        val placed = desktop.firstOrNull { it.item.id == id } ?: return this
        val widget = placed.item as? WidgetItem ?: return this
        if (spanX < 1 || spanY < 1 || !isFree(placed.page, col, row, id, spanX, spanY)) return this
        val resized = placed.copy(item = widget.withoutInsets().copy(spanX = spanX, spanY = spanY), col = col, row = row)
        return copy(desktop = desktop.map { if (it === placed) resized else it })
    }

    /**
     * The same home screen on a grid of [columns] × [rows]. Everything that still fits stays where
     * it was; the rest moves, in reading order, to the first free place on its own page or a later
     * one. Widgets wider or taller than the new grid shrink to fit. Nothing is ever dropped.
     */
    fun resized(columns: Int, rows: Int): HomeLayout {
        val cols = columns.coerceIn(GRID_COLUMN_RANGE)
        val rws = rows.coerceIn(GRID_ROW_RANGE)
        if (cols == this.columns && rws == this.rows) return this
        fun fitted(item: HomeItem): HomeItem =
            if (item is WidgetItem && (item.spanX > cols || item.spanY > rws)) {
                item.withoutInsets().copy(spanX = item.spanX.coerceAtMost(cols), spanY = item.spanY.coerceAtMost(rws))
            } else {
                item
            }
        val ordered = desktop.sortedWith(compareBy({ it.page }, { it.row }, { it.col })).map { it.copy(item = fitted(it.item)) }
        var out = copy(desktop = emptyList(), columns = cols, rows = rws)
        val moving = ArrayList<Placed>()
        for (placed in ordered) {
            if (out.isFree(placed.page, placed.col, placed.row, null, placed.item.spanX, placed.item.spanY)) {
                out = out.copy(desktop = out.desktop + placed)
            } else {
                moving += placed
            }
        }
        for (placed in moving) {
            val cell = out.firstFit(placed.item.spanX, placed.item.spanY, placed.page)
                ?: DropTarget.Cell(out.pageCount, 0, 0)
            out = out.copy(desktop = out.desktop + Placed(placed.item, cell.page, cell.col, cell.row))
        }
        return out.normalized()
    }

    /**
     * Make a folder large (2×2) or small again. Growing keeps its corner if the space is free,
     * else takes the nearest free 2×2 on its page, else the first one anywhere. Returns the layout
     * unchanged if the folder is not on the home screen (the dock only holds small ones).
     */
    fun withFolderSize(id: Long, large: Boolean): HomeLayout {
        val placed = desktop.firstOrNull { it.item.id == id } ?: return this
        val folder = placed.item as? FolderItem ?: return this
        if (folder.large == large) return this
        val resized = folder.copy(large = large)
        val cell = if (!large || isFree(placed.page, placed.col, placed.row, id, resized.spanX, resized.spanY)) {
            DropTarget.Cell(placed.page, placed.col, placed.row)
        } else {
            nearestFreeCell(placed.page, placed.col, placed.row, id, resized.spanX, resized.spanY)
                ?: detach(id).firstFit(resized.spanX, resized.spanY, placed.page)
                ?: return this
        }
        return copy(desktop = desktop.map { if (it === placed) Placed(resized, cell.page, cell.col, cell.row) else it }).normalized()
    }

    /**
     * Place a widget exactly, in quarter cells. Its block becomes every cell the rectangle
     * touches, and that block must be free of everything else. Anything off the page, or smaller
     * than half a cell either way, leaves the layout as it was.
     */
    fun withWidgetBounds(id: Long, rect: QuarterRect): HomeLayout {
        val placed = desktop.firstOrNull { it.item.id == id } ?: return this
        val widget = placed.item as? WidgetItem ?: return this
        if (rect.w < QUARTERS / 2 || rect.h < QUARTERS / 2) return this
        if (rect.x < 0 || rect.y < 0 || rect.x + rect.w > columns * QUARTERS || rect.y + rect.h > rows * QUARTERS) return this
        val col = rect.x / QUARTERS
        val row = rect.y / QUARTERS
        val spanX = (rect.x + rect.w + QUARTERS - 1) / QUARTERS - col
        val spanY = (rect.y + rect.h + QUARTERS - 1) / QUARTERS - row
        if (!isFree(placed.page, col, row, id, spanX, spanY)) return this
        val moved = widget.copy(
            spanX = spanX,
            spanY = spanY,
            insetLeft = rect.x - col * QUARTERS,
            insetTop = rect.y - row * QUARTERS,
            insetRight = (col + spanX) * QUARTERS - (rect.x + rect.w),
            insetBottom = (row + spanY) * QUARTERS - (rect.y + rect.h),
        )
        return copy(desktop = desktop.map { if (it === placed) Placed(moved, placed.page, col, row) else it })
    }

    fun withRenamed(folderId: Long, title: String): HomeLayout {
        fun rename(item: HomeItem): HomeItem = if (item is FolderItem && item.id == folderId) item.copy(title = title) else item
        return copy(desktop = desktop.map { it.copy(item = rename(it.item)) }, dock = dock.map(::rename))
    }

    /** Drop every icon of an uninstalled package. [userSerial] identifies the profile it was removed from. */
    fun withoutPackage(packageName: String, userSerial: Long): HomeLayout {
        fun gone(app: AppItem) = app.appKey.startsWith("$packageName/") && app.appKey.endsWith("#$userSerial")
        fun strip(item: HomeItem): HomeItem? = when (item) {
            is AppItem -> item.takeUnless(::gone)
            is FolderItem -> item.copy(apps = item.apps.filterNot(::gone))
            is WidgetItem -> item.takeUnless { it.provider.startsWith("$packageName/") && it.userSerial == userSerial }
        }
        return copy(
            desktop = desktop.mapNotNull { placed -> strip(placed.item)?.let { placed.copy(item = it) } },
            dock = dock.mapNotNull(::strip),
        ).normalized()
    }

    /**
     * Tidy up after an edit: a folder left with one app becomes that app, an empty folder goes
     * away, and screens left empty are closed up (the first always stays). A screen is
     * [screenPages] pages side by side, so with two a page left empty beside one still in use
     * stays: moving the last icon off a screen's right-hand page onto a new screen must not pull
     * that new page back into the old screen's empty half.
     */
    fun normalized(): HomeLayout {
        fun collapse(item: HomeItem): HomeItem? = when {
            item is FolderItem && item.apps.isEmpty() -> null
            item is FolderItem && item.apps.size == 1 -> item.apps.single()
            else -> item
        }
        val tidy = desktop.mapNotNull { placed -> collapse(placed.item)?.let { placed.copy(item = it) } }
        val group = screenPages.coerceAtLeast(1)
        val used = (tidy.map { it.page / group } + 0).distinct().sorted()
        val renumber = used.withIndex().associate { (index, screen) -> screen to index }
        return copy(
            desktop = tidy.map { it.copy(page = renumber.getValue(it.page / group) * group + it.page % group) },
            dock = dock.mapNotNull(::collapse),
        )
    }
}
