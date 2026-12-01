package io.github.christiantwu.aevum.ui

import androidx.compose.ui.graphics.vector.PathNode
import androidx.compose.ui.graphics.vector.PathParser
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import kotlin.math.abs

/**
 * The glyphs are path data typed in by hand and never looked at by the compiler. A slip (a lost
 * minus sign, two numbers run together) still parses, as a line that shoots off somewhere; so
 * each is walked through here and every point it passes through has to stay on its 24-unit box.
 */
class StudioGlyphsTest {
    private val glyphs = with(StudioGlyphs) {
        mapOf(
            "Photos" to Photos, "Widgets" to Widgets, "Settings" to Settings, "Wallpaper" to Wallpaper, "Layout" to Layout,
            "Drop" to Drop, "Palette" to Palette, "More" to More, "Minus" to Minus, "Plus" to Plus,
        )
    }

    /** One closed shape of a glyph: where it began, where the pen was when it closed, and whether it got there by a curve. */
    private class Closed(val gapX: Float, val gapY: Float, val curved: Boolean)

    /** Walks [name]'s path, checking each point it reaches against the box, and returns its closed shapes. */
    private fun walk(name: String): List<Closed> {
        val nodes = PathParser().parsePathString(glyphs.getValue(name).pathData).toNodes()
        assertTrue("$name is empty", nodes.isNotEmpty())
        val closed = ArrayList<Closed>()
        var x = 0f
        var y = 0f
        var startX = 0f
        var startY = 0f
        var curved = false
        fun to(toX: Float, toY: Float, curve: Boolean) {
            x = toX
            y = toY
            curved = curve
            assertTrue("$name leaves its box at $x, $y", x in 0f..24f && y in 0f..24f)
        }
        for (node in nodes) {
            when (node) {
                is PathNode.MoveTo -> { to(node.x, node.y, false); startX = x; startY = y }
                is PathNode.RelativeMoveTo -> { to(x + node.dx, y + node.dy, false); startX = x; startY = y }
                is PathNode.LineTo -> to(node.x, node.y, false)
                is PathNode.RelativeLineTo -> to(x + node.dx, y + node.dy, false)
                is PathNode.HorizontalTo -> to(node.x, y, false)
                is PathNode.RelativeHorizontalTo -> to(x + node.dx, y, false)
                is PathNode.VerticalTo -> to(x, node.y, false)
                is PathNode.RelativeVerticalTo -> to(x, y + node.dy, false)
                is PathNode.CurveTo -> to(node.x3, node.y3, true)
                is PathNode.RelativeCurveTo -> to(x + node.dx3, y + node.dy3, true)
                is PathNode.ArcTo -> to(node.arcStartX, node.arcStartY, true)
                is PathNode.RelativeArcTo -> to(x + node.arcStartDx, y + node.arcStartDy, true)
                is PathNode.Close -> {
                    closed += Closed(x - startX, y - startY, curved)
                    x = startX
                    y = startY
                }
                else -> throw AssertionError("$name uses $node, which this test cannot follow")
            }
        }
        return closed
    }

    @Test
    fun `every glyph stays on its box`() {
        glyphs.keys.forEach(::walk)
    }

    @Test
    fun `round shapes come back to where they began`() {
        // Closing draws a straight line back to the start. After straight edges that is the last
        // edge (the Widgets diamond's), but after a curve or an arc it would be a seam: the curve
        // was meant to arrive there itself, and if a number in it were mistyped, it does not.
        glyphs.keys.forEach { name ->
            walk(name).filter { it.curved }.forEach {
                assertTrue("$name: a shape closes ${it.gapX}, ${it.gapY} from its start", abs(it.gapX) < 0.001f && abs(it.gapY) < 0.001f)
            }
        }
    }

    @Test
    fun `each glyph has the shapes it is drawn with`() {
        // Three tiles and a diamond; a frame and the sun; the three dots.
        assertEquals(4, walk("Widgets").size)
        assertEquals(2, walk("Photos").size)
        assertEquals(3, walk("More").size)
        assertEquals(4, walk("Palette").size)
    }
}
