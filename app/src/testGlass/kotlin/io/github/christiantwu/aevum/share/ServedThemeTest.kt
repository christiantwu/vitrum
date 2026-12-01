package io.github.christiantwu.aevum.share

import org.junit.Assert.assertEquals
import org.junit.Test

/** The icon theme Vitrum serves before it has saved one: it never had themed icons. */
class ServedThemeTest {
    @Test fun `an install from before Icon theme serves its icons as their apps drew them`() {
        for (saved in listOf(emptyMap<String, Any>(), mapOf("themed_icons" to true), mapOf("themed_icons" to false))) {
            assertEquals("Off", SetupContract.servedPrefs(saved, fresh = false)["icon_theme"])
        }
    }
}
