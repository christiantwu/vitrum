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
