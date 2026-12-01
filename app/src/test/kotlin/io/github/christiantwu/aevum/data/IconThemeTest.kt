package io.github.christiantwu.aevum.data

import io.github.christiantwu.aevum.icons.IconTheme
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class IconThemeTest {
    @Test fun `a fresh install starts with the icons as their apps drew them, in either app`() {
        for (had in listOf(true, false)) {
            assertEquals(IconTheme.Off, startingIconTheme(null, themedIcons = null, fresh = true, hadThemedIcons = had))
        }
    }

    @Test fun `an Aevum install with themed icons on, or never touched, keeps its glyphs`() {
        assertEquals(IconTheme.Wallpaper, startingIconTheme(null, themedIcons = true, fresh = false, hadThemedIcons = true))
        assertEquals(IconTheme.Wallpaper, startingIconTheme(null, themedIcons = null, fresh = false, hadThemedIcons = true))
    }

    @Test fun `an Aevum install with themed icons off stays off`() {
        assertEquals(IconTheme.Off, startingIconTheme(null, themedIcons = false, fresh = false, hadThemedIcons = true))
    }

    @Test fun `a Vitrum install never had themed icons, whatever is saved`() {
        for (themed in listOf(true, false, null)) {
            assertEquals(IconTheme.Off, startingIconTheme(null, themedIcons = themed, fresh = false, hadThemedIcons = false))
        }
    }

    @Test fun `a saved theme wins over everything else`() {
        for (theme in IconTheme.entries) {
            assertEquals(theme, startingIconTheme(theme.name, themedIcons = true, fresh = false, hadThemedIcons = true))
            assertEquals(theme, startingIconTheme(theme.name, themedIcons = false, fresh = true, hadThemedIcons = false))
        }
    }

    @Test fun `a saved name this build does not know is decided again`() {
        assertEquals(IconTheme.Wallpaper, startingIconTheme("Duotone", themedIcons = null, fresh = false, hadThemedIcons = true))
        assertEquals(IconTheme.Off, startingIconTheme("", themedIcons = null, fresh = true, hadThemedIcons = true))
    }

    @Test fun `a theme is read back from its saved name, and nothing from a missing or unknown one`() {
        for (theme in IconTheme.entries) assertEquals(theme, iconThemeOrNull(theme.name))
        assertNull(iconThemeOrNull(null))
        assertNull(iconThemeOrNull("wallpaper"))
        assertNull(iconThemeOrNull("Duotone"))
    }
}
