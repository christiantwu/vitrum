package io.github.christiantwu.aevum.icons

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Test

class IconStyleTest {
    private val lit = IconStyle(
        lit = true,
        theme = IconTheme.Wallpaper,
        plateTop = 0xFF203040.toInt(),
        plateBottom = 0xFF102030.toInt(),
        glyph = 0xFFC0D0E0.toInt(),
        shadow = 0x55000000,
        glassRim = true,
    )

    @Test fun `a mini keeps the theme and its colours and drops light, shadow and rim`() {
        val mini = lit.mini()
        assertEquals(IconTheme.Wallpaper, mini.theme)
        assertEquals(lit.plateTop, mini.plateTop)
        assertEquals(lit.plateBottom, mini.plateBottom)
        assertEquals(lit.glyph, mini.glyph)
        assertFalse(mini.lit)
        assertEquals(0, mini.shadow)
        assertFalse(mini.glassRim)
    }

    @Test fun `with no theme a mini is the default style, whatever light, shadow and rim it came from`() {
        assertEquals(IconStyle(), IconStyle(lit = true, shadow = 0x55000000, glassRim = true).mini())
    }

    @Test fun `styles with the same values are the same cache key`() {
        assertEquals(lit, lit.copy())
        assertEquals(lit.hashCode(), lit.copy().hashCode())
    }
}
