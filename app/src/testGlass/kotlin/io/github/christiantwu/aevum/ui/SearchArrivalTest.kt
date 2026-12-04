package io.github.christiantwu.aevum.ui

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class SearchArrivalTest {
    private val pulls = (0..100).map { it / 100f }

    @Test fun `closed it is small, clear and above its place`() {
        assertEquals(SEARCH_UNIT_START, searchUnitScale(0f), 1e-6f)
        assertEquals(0f, searchUnitAlpha(0f), 1e-6f)
        assertEquals(1f, searchUnitRise(0f), 1e-6f)
    }

    @Test fun `open it is full size, solid and in its place`() {
        assertEquals(1f, searchUnitScale(1f), 1e-6f)
        assertEquals(1f, searchUnitAlpha(1f), 1e-6f)
        assertEquals(0f, searchUnitRise(1f), 1e-6f)
    }

    @Test fun `it only grows, clears and comes down as the pull goes on`() {
        pulls.zipWithNext { a, b ->
            assertTrue(searchUnitScale(b) >= searchUnitScale(a))
            assertTrue(searchUnitAlpha(b) >= searchUnitAlpha(a))
            assertTrue(searchUnitRise(b) <= searchUnitRise(a))
        }
    }

    @Test fun `it is solid by the middle of the pull`() {
        assertEquals(1f, searchUnitAlpha(0.5f), 1e-6f)
    }

    @Test fun `it takes touches only once it is most of the way solid`() {
        assertTrue(searchUnitAlpha(SEARCH_UNIT_TOUCHABLE) > 0.6f)
        assertTrue(SEARCH_UNIT_TOUCHABLE < 0.5f)
    }

    @Test fun `a pull past open changes only the give`() {
        assertEquals(1f, searchUnitScale(1.4f), 1e-6f)
        assertEquals(1f, searchUnitAlpha(1.4f), 1e-6f)
        assertEquals(0f, searchUnitRise(1.4f), 1e-6f)
        assertEquals(0f, searchUnitGive(1f), 1e-6f)
        assertEquals(0f, searchUnitGive(0.7f), 1e-6f)
        assertTrue(searchUnitGive(1.05f) > 0.04f)
    }

    @Test fun `however far it is pulled, it gives less than two thirds`() {
        assertTrue(searchUnitGive(50f) < 0.625f)
        assertTrue(searchUnitGive(1.3f) < searchUnitGive(1.6f))
    }
}
