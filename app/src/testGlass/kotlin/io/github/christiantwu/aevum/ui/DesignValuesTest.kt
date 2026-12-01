package io.github.christiantwu.aevum.ui

import androidx.compose.ui.unit.dp
import io.github.christiantwu.aevum.share.siblingPackage
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

/** Vitrum's own design values, which used to sit beside the Material ones in shared code. */
class DesignValuesTest {
    @Test fun `the page stays where it is under search`() {
        assertEquals(1f, homeScaleUnderSearch(0.7f), 1e-6f)
    }

    @Test fun `stories in one column, two on a wide screen`() {
        assertEquals(1, feedColumns(wide = false))
        assertEquals(2, feedColumns(wide = true))
    }

    @Test fun `the reader dims what is behind it lightly`() {
        assertEquals(0.38f, READER_SCRIM_ALPHA, 1e-6f)
    }

    @Test fun `picker lists start under the status bar without a wallpaper to frost`() {
        assertEquals(30.dp, pickerListTop(null, 10.dp))
    }

    @Test fun `transparency scales how much glass tints and blurs`() {
        assertEquals(2.4f, glassTintScale(0f), 1e-6f)
        assertEquals(1f, glassTintScale(0.5f), 1e-6f)
        assertEquals(0.15f, glassTintScale(1f), 1e-6f)
        assertEquals(2f, glassBlurScale(0f), 1e-6f)
        assertEquals(1f, glassBlurScale(0.5f), 1e-6f)
        assertEquals(0.2f, glassBlurScale(1f), 1e-6f)
    }

    @Test fun `the other app is Aevum`() {
        assertEquals("io.github.christiantwu.aevum", siblingPackage("io.github.christiantwu.vitrum"))
        assertEquals("io.github.christiantwu.aevum.debug", siblingPackage("io.github.christiantwu.vitrum.debug"))
    }

    @Test fun `its page of Home settings is Glass`() {
        assertEquals("Glass", studioDesignTab().label)
    }

    @Test fun `the wallpaper rows have something to say`() {
        assertTrue(wallpaperReleaseConfirm().isNotBlank())
        assertTrue(wallpaperMissingHint().isNotBlank())
    }
}
