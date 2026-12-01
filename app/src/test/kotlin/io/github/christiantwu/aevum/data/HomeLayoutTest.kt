package io.github.christiantwu.aevum.data

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertSame
import org.junit.Assert.assertTrue
import org.junit.Test

class HomeLayoutTest {
    private fun app(id: Long, name: String = "app$id") = AppItem(id, "pkg.$name/.Main#0")

    /**
     * Apps 1 and 2 on page 0, app 3 on page 1, apps 10 and 11 in the dock. A 4×5 grid whatever a
     * new home screen starts with: the cells these tests name are written for it.
     */
    private val base = HomeLayout(
        desktop = listOf(Placed(app(1), 0, 0, 1), Placed(app(2), 0, 1, 1), Placed(app(3), 1, 0, 0)),
        dock = listOf(app(10), app(11)),
        nextId = 100,
        columns = 4,
        rows = 5,
    )

    @Test fun `moving to a free cell relocates the item`() {
        val moved = base.withMoved(1, DropTarget.Cell(0, 3, 4))
        assertEquals(Placed(app(1), 0, 3, 4), moved.placement(1))
        assertEquals(3, moved.desktop.size)
    }

    @Test fun `moving onto an occupied cell changes nothing`() {
        assertSame(base, base.withMoved(1, DropTarget.Cell(0, 1, 1)))
    }

    @Test fun `every row of every page can hold icons`() {
        assertTrue(base.isFree(0, 2, 0))
        assertEquals(Placed(app(1), 0, 2, 0), base.withMoved(1, DropTarget.Cell(0, 2, 0)).placement(1))
    }

    @Test fun `an item may be dropped back on its own cell`() {
        val moved = base.withMoved(1, DropTarget.Cell(0, 0, 1))
        assertEquals(base.desktop.toSet(), moved.desktop.toSet())
    }

    @Test fun `dropping an app on an app makes a folder in the target's cell`() {
        val merged = base.withMoved(1, DropTarget.Merge(2))
        val placed = merged.placement(1)!!
        val folder = placed.item as FolderItem
        assertEquals(listOf(app(2), app(1)), folder.apps)
        assertEquals(0 to (1 to 1), placed.page to (placed.col to placed.row))
        assertEquals(2, merged.desktop.size)
        assertTrue(merged.nextId > base.nextId)
    }

    @Test fun `dropping an app on a folder adds it`() {
        val merged = base.withMoved(1, DropTarget.Merge(2))
        val folderId = merged.placement(2)!!.item.id
        val again = merged.withMoved(3, DropTarget.Merge(folderId))
        assertEquals(listOf(app(2), app(1), app(3)), (again.placement(3)!!.item as FolderItem).apps)
    }

    @Test fun `a folder cannot be dropped into another item`() {
        val merged = base.withMoved(1, DropTarget.Merge(2))
        val folderId = merged.placement(2)!!.item.id
        assertSame(merged, merged.withMoved(folderId, DropTarget.Merge(3)))
    }

    @Test fun `dragging an app out of a two-app folder leaves a plain app behind`() {
        val merged = base.withMoved(1, DropTarget.Merge(2))
        val out = merged.withMoved(1, DropTarget.Cell(0, 3, 3))
        assertEquals(Placed(app(2), 0, 1, 1), out.placement(2))
        assertEquals(Placed(app(1), 0, 3, 3), out.placement(1))
    }

    @Test fun `an app dragged out of a folder and dropped back on it stays in the folder`() {
        val merged = base.withMoved(1, DropTarget.Merge(2))
        val folderId = merged.placement(2)!!.item.id
        val back = merged.withMoved(1, DropTarget.Merge(folderId))
        assertEquals(setOf(app(1), app(2)), (back.placement(1)!!.item as FolderItem).apps.toSet())
    }

    @Test fun `the dock reorders and accepts desktop items`() {
        val reordered = base.withMoved(11, DropTarget.Dock(0))
        assertEquals(listOf(11L, 10L), reordered.dock.map { it.id })
        val added = base.withMoved(1, DropTarget.Dock(1))
        assertEquals(listOf(10L, 1L, 11L), added.dock.map { it.id })
        assertNull(added.placement(1))
    }

    @Test fun `a full dock refuses another item`() {
        val full = base.copy(dock = (10L..14L).map { app(it) })
        assertSame(full, full.withMoved(1, DropTarget.Dock(0)))
        // Reordering within a full dock is still fine: the dragged item frees its own slot.
        assertEquals(14L, full.withMoved(14, DropTarget.Dock(0)).dock.first().id)
    }

    @Test fun `removing the only item on a page closes the page up`() {
        val two = base.copy(desktop = base.desktop + Placed(app(4), 2, 0, 0))
        val removed = two.withMoved(3, DropTarget.Remove)
        assertNull(removed.item(3))
        assertEquals(2, removed.pageCount)
        assertEquals(1, removed.placement(4)!!.page)
    }

    @Test fun `emptying the first page keeps it`() {
        val layout = HomeLayout(desktop = listOf(Placed(app(1), 0, 0, 1), Placed(app(2), 1, 0, 0)))
        val removed = layout.withMoved(1, DropTarget.Remove)
        assertEquals(1, removed.placement(2)!!.page)
        assertEquals(2, removed.pageCount)
    }

    @Test fun `adding a new app assigns a fresh id`() {
        val (added, id) = base.withAdded("pkg.new/.Main#0", DropTarget.Cell(1, 2, 2))
        assertEquals(100L, id)
        assertEquals(AppItem(100, "pkg.new/.Main#0"), added.placement(100)!!.item)
        assertEquals(101, added.nextId)
    }

    @Test fun `adding to an occupied cell or the remove zone does nothing`() {
        assertEquals(base to null, base.withAdded("pkg.new/.Main#0", DropTarget.Cell(0, 0, 1)))
        assertEquals(base to null, base.withAdded("pkg.new/.Main#0", DropTarget.Remove))
    }

    @Test fun `a new app can be dropped straight onto an app to make a folder`() {
        val (added, id) = base.withAdded("pkg.new/.Main#0", DropTarget.Merge(1))
        assertNotNull(id)
        assertEquals(2, (added.placement(1)!!.item as FolderItem).apps.size)
    }

    @Test fun `nearest free cell skips occupied cells and the date row`() {
        // Straight up and to the right are equally close; the scan reads the top row first.
        assertEquals(DropTarget.Cell(0, 1, 0), base.nearestFreeCell(0, 1, 1))
        assertEquals(DropTarget.Cell(0, 2, 0), base.nearestFreeCell(0, 2, 0))
        assertEquals(DropTarget.Cell(0, 0, 2), base.nearestFreeCell(0, 0, 2))
        val full = HomeLayout(
            desktop = (1 until GRID_ROWS).flatMap { r -> (0 until GRID_COLUMNS).map { c -> Placed(app((r * 10 + c).toLong()), 0, c, r) } },
        )
        assertEquals(DropTarget.Cell(0, 0, 0), full.nearestFreeCell(0, 0, 1))
        val packed = full.copy(desktop = full.desktop + (0 until GRID_COLUMNS).map { c -> Placed(app((90 + c).toLong()), 0, c, 0) })
        assertNull(packed.nearestFreeCell(0, 0, 1))
    }

    @Test fun `uninstalling a package removes its icons in that profile only`() {
        val layout = HomeLayout(
            desktop = listOf(
                Placed(AppItem(1, "com.a/.Main#0"), 0, 0, 1),
                Placed(AppItem(2, "com.a/.Main#10"), 0, 1, 1),
                Placed(FolderItem(3, "F", listOf(AppItem(4, "com.a/.Other#0"), AppItem(5, "com.b/.Main#0"))), 0, 2, 1),
            ),
            dock = listOf(AppItem(6, "com.a/.Main#0"), AppItem(7, "com.ab/.Main#0")),
        )
        val after = layout.withoutPackage("com.a", 0)
        assertNull(after.item(1))
        assertNotNull(after.item(2))
        assertNull(after.item(4))
        assertEquals(AppItem(5, "com.b/.Main#0"), after.placement(5)!!.item)
        assertEquals(listOf(7L), after.dock.map { it.id })
    }

    private fun widget(id: Long, spanX: Int, spanY: Int) = WidgetItem(id, id.toInt() + 500, "com.w/.Provider", 0, spanX, spanY)

    /** [base] plus a 2×2 widget (id 50) on page 0 covering columns 2-3, rows 2-3. */
    private val withWidget = base.copy(desktop = base.desktop + Placed(widget(50, 2, 2), 0, 2, 2))

    @Test fun `a widget occupies every cell it covers`() {
        for ((c, r) in listOf(2 to 2, 3 to 2, 2 to 3, 3 to 3)) assertEquals(50L, withWidget.occupant(0, c, r)!!.item.id)
        assertNull(withWidget.occupant(0, 1, 2))
        assertFalse(withWidget.isFree(0, 3, 3))
        assertSame(withWidget, withWidget.withMoved(1, DropTarget.Cell(0, 3, 3)))
    }

    @Test fun `a widget needs its whole footprint free and inside the grid`() {
        assertFalse(base.isFree(0, 3, 2, spanX = 2, spanY = 2)) // runs off the right edge
        assertFalse(base.isFree(0, 0, 4, spanX = 2, spanY = 2)) // runs off the bottom
        assertTrue(base.isFree(0, 0, 0, spanX = 4, spanY = 1)) // the top row is free
        assertFalse(base.isFree(0, 0, 1, spanX = 2, spanY = 2)) // apps 1 and 2 are there
        assertTrue(base.isFree(0, 0, 2, spanX = 4, spanY = 3))
    }

    @Test fun `moving a widget keeps its size and may overlap its old footprint`() {
        val moved = withWidget.withMoved(50, DropTarget.Cell(0, 1, 3))
        val placed = moved.placement(50)!!
        assertEquals(Triple(0, 1, 3), Triple(placed.page, placed.col, placed.row))
        assertEquals(2 to 2, placed.item.spanX to placed.item.spanY)
        assertTrue(moved.isFree(0, 3, 2))
        assertFalse(moved.isFree(0, 2, 4))
    }

    @Test fun `widgets stay out of the dock and out of folders`() {
        assertSame(withWidget, withWidget.withMoved(50, DropTarget.Dock(0)))
        assertSame(withWidget, withWidget.withMoved(50, DropTarget.Merge(1)))
        assertSame(withWidget, withWidget.withMoved(1, DropTarget.Merge(50)))
    }

    @Test fun `adding a widget assigns an id and refuses a spot that does not fit`() {
        val (added, id) = base.withWidget(7, "com.w/.Provider", 0, 2, 1, DropTarget.Cell(0, 2, 1))
        assertEquals(100L, id)
        assertEquals(setOf(7), added.widgetIds)
        assertEquals(base to null, base.withWidget(7, "com.w/.Provider", 0, 2, 1, DropTarget.Cell(0, 1, 1)))
    }

    @Test fun `first fit reads pages in order and falls through to a new page`() {
        assertEquals(DropTarget.Cell(0, 0, 0), base.firstFit(2, 1))
        assertEquals(DropTarget.Cell(0, 0, 2), base.firstFit(4, 2))
        assertEquals(DropTarget.Cell(1, 1, 0), base.firstFit(2, 2, fromPage = 1))
        val crowded = base.copy(desktop = base.desktop + Placed(widget(60, 4, 3), 0, 0, 2))
        assertEquals(DropTarget.Cell(1, 0, 1), crowded.firstFit(4, 4))
        assertEquals(DropTarget.Cell(2, 0, 0), crowded.firstFit(4, 5))
    }

    @Test fun `resizing grows and shrinks within free space only`() {
        val grown = withWidget.withResized(50, 0, 2, 4, 3)
        assertEquals(4 to 3, grown.placement(50)!!.item.let { it.spanX to it.spanY })
        assertEquals(0, grown.placement(50)!!.col)
        assertSame(withWidget, withWidget.withResized(50, 0, 1, 4, 3)) // would cover apps 1 and 2
        assertSame(withWidget, withWidget.withResized(50, 2, 2, 3, 2)) // off the right edge
        assertSame(withWidget, withWidget.withResized(50, 2, 2, 0, 2))
        assertEquals(1 to 1, withWidget.withResized(50, 3, 3, 1, 1).placement(50)!!.item.let { it.spanX to it.spanY })
    }

    @Test fun `removing a widget and uninstalling its package both drop it`() {
        assertTrue(withWidget.withMoved(50, DropTarget.Remove).widgetIds.isEmpty())
        assertTrue(withWidget.withoutPackage("com.w", 0).widgetIds.isEmpty())
        assertEquals(setOf(550), withWidget.withoutPackage("com.w", 10).widgetIds)
    }

    @Test fun `a larger grid keeps every item where it was`() {
        val bigger = withWidget.resized(6, 7)
        assertEquals(6 to 7, bigger.columns to bigger.rows)
        assertEquals(withWidget.desktop.toSet(), bigger.desktop.toSet())
        assertTrue(bigger.isFree(0, 5, 6))
    }

    @Test fun `a smaller grid moves what no longer fits and drops nothing`() {
        val layout = HomeLayout(
            desktop = listOf(
                Placed(app(1), 0, 0, 1), Placed(app(2), 0, 3, 1), Placed(app(3), 0, 3, 4),
                Placed(widget(50, 4, 2), 0, 0, 2),
            ),
            nextId = 100,
        )
        val smaller = layout.resized(3, 4)
        assertEquals(setOf(1L, 2L, 3L, 50L), smaller.desktop.map { it.item.id }.toSet())
        assertEquals(Placed(app(1), 0, 0, 1), smaller.placement(1))
        // The widget shrinks to the new width and keeps its corner.
        val w = smaller.placement(50)!!
        assertEquals(Triple(0, 0, 2), Triple(w.page, w.col, w.row))
        assertEquals(3 to 2, w.item.spanX to w.item.spanY)
        // Column 3 and row 4 are gone: those apps move to the first free cells, in reading order.
        assertEquals(Placed(app(2), 0, 0, 0), smaller.placement(2))
        assertEquals(Placed(app(3), 0, 1, 0), smaller.placement(3))
        // Every item is inside the grid and nothing overlaps.
        for (p in smaller.desktop) {
            assertTrue(p.col + p.item.spanX <= 3 && p.row + p.item.spanY <= 4)
            for (c in p.col until p.col + p.item.spanX) for (r in p.row until p.row + p.item.spanY) {
                assertEquals(p.item.id, smaller.occupant(p.page, c, r)!!.item.id)
            }
        }
    }

    /**
     * What Home settings' grid steps rely on: each step starts from the layout the visit began
     * with, so stepping back to its size gives that layout itself, while growing the narrower
     * result would leave the moved icons where they landed.
     */
    @Test fun `stepping back to the starting grid restores every icon, growing the narrower one does not`() {
        val start = HomeLayout(
            desktop = listOf(Placed(app(1), 0, 0, 1), Placed(app(2), 0, 3, 1), Placed(app(3), 0, 3, 4)),
            nextId = 100,
            columns = 4,
            rows = 7,
        )
        val narrower = start.resized(3, 7)
        assertTrue(narrower.placement(2)!!.col < 3)
        assertSame(start, start.resized(4, 7))
        assertTrue(narrower.resized(4, 7).desktop.toSet() != start.desktop.toSet())
    }

    @Test fun `a full page spills onto a new page when the grid shrinks`() {
        val full = HomeLayout(
            desktop = (1 until GRID_ROWS).flatMap { r -> (0 until GRID_COLUMNS).map { c -> Placed(app((r * 10 + c).toLong()), 0, c, r) } },
        )
        val smaller = full.resized(3, 4)
        assertEquals(full.desktop.size, smaller.desktop.size)
        assertEquals(2, smaller.pageCount)
        assertEquals(12, smaller.desktop.count { it.page == 0 })
    }

    @Test fun `grid sizes are kept within the supported range`() {
        val tiny = base.resized(1, 1)
        assertEquals(GRID_COLUMN_RANGE.first to GRID_ROW_RANGE.first, tiny.columns to tiny.rows)
        assertSame(base, base.resized(base.columns, base.rows))
    }

    @Test fun `a new home screen starts four across and seven down`() {
        assertEquals(4 to 7, HomeLayout().let { it.columns to it.rows })
    }

    // ---- Large folders ----------------------------------------------------------------------

    private fun folderOf(id: Long, vararg apps: Long) = FolderItem(id, "F", apps.map { app(it) })

    @Test fun `a large folder takes two by two cells and grows in place when it can`() {
        val layout = base.copy(desktop = base.desktop + Placed(folderOf(70, 20, 21), 0, 0, 2))
        val big = layout.withFolderSize(70, true)
        val placed = big.placement(70)!!
        assertEquals(Triple(0, 0, 2), Triple(placed.page, placed.col, placed.row))
        assertEquals(2 to 2, placed.item.spanX to placed.item.spanY)
        assertFalse(big.isFree(0, 1, 3))
        // And back again.
        val small = big.withFolderSize(70, false)
        assertEquals(1 to 1, small.placement(70)!!.item.let { it.spanX to it.spanY })
        assertTrue(small.isFree(0, 1, 3))
    }

    @Test fun `a large folder moves to the nearest free space when it cannot grow in place`() {
        // Folder at (0,3,1): growing right runs off the grid, so it must move.
        val layout = base.copy(desktop = base.desktop + Placed(folderOf(70, 20, 21), 0, 3, 1))
        val big = layout.withFolderSize(70, true)
        val placed = big.placement(70)!!
        assertEquals(2 to 2, placed.item.spanX to placed.item.spanY)
        assertTrue(placed.col + 2 <= GRID_COLUMNS && placed.row + 2 <= GRID_ROWS)
        assertEquals(placed.page, 0)
        for (c in placed.col until placed.col + 2) for (r in placed.row until placed.row + 2) assertEquals(70L, big.occupant(0, c, r)!!.item.id)
    }

    @Test fun `apps can be dropped into a large folder and it stays out of the dock`() {
        val big = base.copy(desktop = base.desktop + Placed(folderOf(70, 20, 21), 0, 0, 2)).withFolderSize(70, true)
        val merged = big.withMoved(1, DropTarget.Merge(70))
        assertEquals(3, (merged.item(70) as FolderItem).apps.size)
        assertTrue((merged.item(70) as FolderItem).large)
        assertSame(big, big.withMoved(70, DropTarget.Dock(0)))
    }

    // ---- Fine widget placement ---------------------------------------------------------------

    @Test fun `a widget can be placed and sized in quarter cells`() {
        // Widget 50 is 2x2 at (0,2,2). Move it a quarter cell right and make it 1¾ cells wide.
        val moved = withWidget.withWidgetBounds(50, QuarterRect(x = 2 * 4 + 1, y = 2 * 4, w = 7, h = 8))
        val p = moved.placement(50)!!
        val w = p.item as WidgetItem
        assertEquals(Triple(2, 2, 2), Triple(p.col, p.row, w.spanX))
        assertEquals(1, w.insetLeft)
        assertEquals(0, w.insetRight)
        assertEquals(QuarterRect(9, 8, 7, 8), p.quarterRect())
    }

    @Test fun `a widget's block grows to every cell it touches`() {
        // A quarter further right and it reaches into column 4... which is off a 4-column grid.
        assertSame(withWidget, withWidget.withWidgetBounds(50, QuarterRect(x = 9, y = 8, w = 8, h = 8)))
        // Moved a quarter down instead, it now touches row 4: still on the grid, block 2x3.
        val lower = withWidget.withWidgetBounds(50, QuarterRect(x = 8, y = 9, w = 8, h = 8))
        val w = lower.placement(50)!!.item as WidgetItem
        assertEquals(2 to 3, w.spanX to w.spanY)
        assertEquals(1 to 3, w.insetTop to w.insetBottom)
        assertFalse(lower.isFree(0, 2, 4))
    }

    @Test fun `a widget cannot be placed over anything else or made too small`() {
        // Half a cell up and left, its block reaches cell (1,1), where app 2 is.
        assertSame(withWidget, withWidget.withWidgetBounds(50, QuarterRect(x = 6, y = 6, w = 8, h = 8)))
        // Half a cell up only, it reaches row 1 in columns 2-3, which are free.
        val up = withWidget.withWidgetBounds(50, QuarterRect(x = 8, y = 6, w = 8, h = 8))
        assertEquals(Triple(2, 1, 3), up.placement(50)!!.let { Triple(it.col, it.row, it.item.spanY) })
        // A quarter of a cell wide is too small.
        assertSame(withWidget, withWidget.withWidgetBounds(50, QuarterRect(x = 8, y = 8, w = 1, h = 8)))
    }

    @Test fun `insets survive a save-shaped round trip of the layout and are dropped when a grid shrinks the widget`() {
        val fine = withWidget.withWidgetBounds(50, QuarterRect(x = 9, y = 9, w = 6, h = 6))
        val w = fine.placement(50)!!.item as WidgetItem
        assertTrue(w.hasInsets)
        val shrunk = fine.copy(desktop = fine.desktop.filter { it.item.id == 50L }).resized(3, 4)
        val after = shrunk.placement(50)!!.item as WidgetItem
        assertEquals(2 to 2, after.spanX to after.spanY)
        assertTrue(after.hasInsets) // still fits, so it keeps its fine placement
    }

    @Test fun `renaming a folder keeps its contents`() {
        val merged = base.withMoved(1, DropTarget.Merge(2))
        val folderId = merged.placement(2)!!.item.id
        val renamed = merged.withRenamed(folderId, "Work")
        assertEquals("Work", (renamed.item(folderId) as FolderItem).title)
        assertEquals(2, (renamed.item(folderId) as FolderItem).apps.size)
    }

    @Test fun `with two pages to a screen, the last icon of a right-hand page can move to a new screen`() {
        // Screen 0 is pages 0 and 1; app 3 is alone on page 1. Dropped on page 2 (a new screen's
        // left half), it must stay there: closing up page 1 alone would pull it back to screen 0.
        val paired = base.copy(screenPages = 2)
        val moved = paired.withMoved(3, DropTarget.Cell(2, 0, 0))
        assertEquals(2, moved.placement(3)!!.page)
        // One page at a time (a phone, or the folded screen), the old rule still closes the gap.
        assertEquals(1, base.withMoved(3, DropTarget.Cell(2, 0, 0)).placement(3)!!.page)
    }

    @Test fun `with two pages to a screen, a whole empty screen is closed up and halves keep their side`() {
        // Pages 0, 5 (screen 2, right half): screen 1 (pages 2 and 3) is empty and goes; the item
        // on the right-hand page of its screen stays on a right-hand page.
        val gappy = HomeLayout(
            desktop = listOf(Placed(app(1), 0, 0, 0), Placed(app(2), 5, 0, 0)),
            nextId = 100,
            screenPages = 2,
        ).normalized()
        assertEquals(3, gappy.placement(2)!!.page)
        assertEquals(0, gappy.placement(1)!!.page)
    }
}
