package io.github.christiantwu.aevum.ui

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class SpacingTest {
    @Test
    fun `icons sit as far from a page's edges as from each other`() {
        val width = 448f
        val icon = 56f
        val inset = pageSideInset(width, 4, icon)
        val cell = pageCellWidth(width, 4, icon)
        val edge = inset + (cell - icon) / 2f
        val between = cell - icon
        assertEquals(between, edge, 0.001f)
        assertEquals(width, 2f * inset + 4f * cell, 0.001f)
    }

    @Test
    fun `icons too wide for the page share it with no inset`() {
        assertEquals(0f, pageSideInset(300f, 6, 60f), 0f)
        assertEquals(50f, pageCellWidth(300f, 6, 60f), 0.001f)
    }

    @Test
    fun `a dock as full as a row lines up with the grid's columns`() {
        val cell = pageCellWidth(448f, 4, 56f)
        assertEquals(cell, dockSlotWidth(416f, 4, cell, 56f), 0.001f)
    }

    @Test
    fun `a dock too full for that closes up to fit`() {
        val cell = pageCellWidth(448f, 4, 56f)
        assertEquals(416f / 5f, dockSlotWidth(416f, 5, cell, 56f), 0.001f)
    }

    @Test
    fun `dock icons keep apart when the grid's own are crowded`() {
        val cell = pageCellWidth(300f, 6, 60f)
        assertTrue(dockSlotWidth(400f, 3, cell, 60f) > 60f)
    }

    @Test
    fun `a folder's mini icons sit two to a row around the middle of its face`() {
        fun slot(index: Int, count: Int) = folderSlotDx(index, 100f, rtl = false) to folderSlotDy(index, count, 100f)
        fun assertSlot(x: Float, y: Float, at: Pair<Float, Float>) {
            assertEquals(x, at.first, 0.001f)
            assertEquals(y, at.second, 0.001f)
        }
        // Two apps share one row across the middle.
        assertSlot(-20f, 0f, slot(0, 2))
        assertSlot(20f, 0f, slot(1, 2))
        // A third makes a second row.
        assertSlot(-20f, -20f, slot(0, 3))
        assertSlot(-20f, 20f, slot(2, 3))
        assertSlot(20f, 20f, slot(3, 4))
    }

    @Test
    fun `right to left a folder's first app is on the right`() {
        for (index in 0..3) {
            assertEquals(-folderSlotDx(index, 100f, rtl = false), folderSlotDx(index, 100f, rtl = true), 0f)
        }
        assertEquals(20f, folderSlotDx(0, 100f, rtl = true), 0.001f)
    }

    @Test
    fun `apps past the fourth do not move the four on the face`() {
        for (index in 0..3) {
            assertEquals(folderSlotDy(index, 4, 100f), folderSlotDy(index, 9, 100f), 0f)
        }
    }

    @Test
    fun `a slot is where the face lays its mini icon out`() {
        // The face centres a row of two mini icons and the gap between them.
        val mini = 100f * FOLDER_MINI
        val row = 2f * mini + 100f * FOLDER_GAP
        val first = (100f - row) / 2f + mini / 2f
        assertEquals(first, 50f + folderSlotDx(0, 100f, rtl = false), 0.001f)
        assertEquals(first + mini + 100f * FOLDER_GAP, 50f + folderSlotDx(1, 100f, rtl = false), 0.001f)
        // And two such rows, the same gap apart.
        assertEquals(first, 50f + folderSlotDy(0, 4, 100f), 0.001f)
        assertEquals(50f, 50f + folderSlotDy(1, 2, 100f), 0f)
    }

    @Test
    fun `a ramp runs from nought to one between its ends and stays there`() {
        assertEquals(0f, ramp(0.1f, 0.2f, 0.6f), 0f)
        assertEquals(0f, ramp(0.2f, 0.2f, 0.6f), 0f)
        assertEquals(0.5f, ramp(0.4f, 0.2f, 0.6f), 0.001f)
        assertEquals(1f, ramp(0.6f, 0.2f, 0.6f), 0f)
        assertEquals(1f, ramp(0.9f, 0.2f, 0.6f), 0f)
    }

    @Test
    fun `the plate never shows through an icon landing in a folder`() {
        for (step in 0..100) {
            val p = step / 100f
            // The flying icon only starts to fade once the mini icon under it is solid.
            assertTrue("at $p", mergeMiniAlpha(p) == 1f || mergeFlyerAlpha(p, handsOver = true) == 1f)
            // And the two names are never drawn over each other.
            assertTrue("at $p", mergeOldLabelAlpha(p) == 0f || mergeNewLabelAlpha(p) == 0f)
        }
    }

    @Test
    fun `a drop into a folder starts as the drag left it and ends as the folder stays`() {
        assertEquals(0f, mergeMiniAlpha(0f), 0f)
        assertEquals(1f, mergeFlyerAlpha(0f, handsOver = true), 0f)
        assertEquals(1f, mergeFlyerAlpha(0f, handsOver = false), 0f)
        assertEquals(1f, mergeOldLabelAlpha(0f), 0f)
        assertEquals(0f, mergeNewLabelAlpha(0f), 0f)

        assertEquals(1f, mergeMiniAlpha(1f), 0f)
        assertEquals(0f, mergeFlyerAlpha(1f, handsOver = true), 0f)
        assertEquals(0f, mergeFlyerAlpha(1f, handsOver = false), 0f)
        assertEquals(0f, mergeOldLabelAlpha(1f), 0f)
        assertEquals(1f, mergeNewLabelAlpha(1f), 0f)
    }

    @Test
    fun `the keyboard does not dip when search bounces past open and back`() {
        // A bouncy settle toward open: past 1, back under it, then to rest.
        val reveal = listOf(0.6f, 0.9f, 1.1f, 1.04f, 0.97f, 0.99f, 1f)
        var held: Float? = null
        val keyboard = reveal.map { p -> settlingKeyboard(held, p, opening = true).also { held = it } }
        assertEquals(listOf(0.6f, 0.9f, 1f, 1f, 1f, 1f, 1f), keyboard)
    }

    @Test
    fun `the keyboard does not peek back up when search bounces past closed`() {
        val reveal = listOf(0.4f, 0.1f, -0.05f, 0.02f, 0f)
        var held: Float? = null
        val keyboard = reveal.map { p -> settlingKeyboard(held, p, opening = false).also { held = it } }
        assertEquals(listOf(0.4f, 0.1f, 0f, 0f, 0f), keyboard)
    }

    @Test
    fun `a settle turned round carries on from where the keyboard is`() {
        var held: Float? = null
        listOf(0.5f, 0.8f).forEach { p -> held = settlingKeyboard(held, p, opening = true) }
        // Closed again mid-flight while the reveal is still rising for a frame: no jump up.
        assertEquals(0.8f, settlingKeyboard(held, 0.85f, opening = false), 0f)
        assertEquals(0.7f, settlingKeyboard(0.8f, 0.7f, opening = false), 0f)
    }
}
