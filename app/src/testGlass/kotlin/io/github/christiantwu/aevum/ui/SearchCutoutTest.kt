package io.github.christiantwu.aevum.ui

import androidx.compose.ui.geometry.Rect
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Test

class SearchCutoutTest {
    @Test fun `inner display portrait uses top-right camera path`() {
        val top = Rect(1940f, 0f, 2076f, 160f)
        val path = Rect(1948f, 40.5f, 2027f, 119.5f)
        val result = resolveTopCutoutRect(top, listOf(top), path, 2076f, 2152f, 160f)
        assertEquals(path, result)
    }

    @Test fun `inner display rotation 90 uses top-left camera path`() {
        val top = Rect(0f, 0f, 160f, 136f)
        val path = Rect(40.5f, 49f, 119.5f, 128f)
        val result = resolveTopCutoutRect(top, listOf(top), path, 2152f, 2076f, 136f)
        assertEquals(path, result)
    }

    @Test fun `inner display rotated 180 or 270 with bottom camera falls back to center`() {
        val bottom = Rect(0f, 1992f, 136f, 2152f)
        val path = Rect(49f, 2032.5f, 128f, 2111.5f)
        val result = resolveTopCutoutRect(null, listOf(bottom), path, 2076f, 2152f, 96f)
        assertNull(result)
    }

    @Test fun `stale inner display cutout is rejected after folding to outer display`() {
        val staleInnerTop = Rect(1940f, 0f, 2076f, 160f)
        val stalePath = Rect(1948f, 40.5f, 2027f, 119.5f)
        val result = resolveTopCutoutRect(staleInnerTop, listOf(staleInnerTop), stalePath, 1080f, 2364f, 120f)
        assertNull(result)
    }

    @Test fun `outer display uses centered camera path`() {
        val outerTop = Rect(490f, 0f, 590f, 120f)
        val path = Rect(500f, 25f, 580f, 105f)
        val result = resolveTopCutoutRect(outerTop, listOf(outerTop), path, 1080f, 2364f, 120f)
        assertEquals(path, result)
    }

    @Test fun `corner cutout classified on side edge still resolves when inside top bar`() {
        val sideCorner = Rect(0f, 0f, 120f, 110f)
        val path = Rect(24f, 24f, 96f, 96f)
        val result = resolveTopCutoutRect(null, listOf(sideCorner), path, 2152f, 2076f, 110f)
        assertNotNull(result)
        assertEquals(path, result)
    }
}
