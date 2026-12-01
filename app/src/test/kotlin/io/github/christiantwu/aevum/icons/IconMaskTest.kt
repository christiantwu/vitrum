package io.github.christiantwu.aevum.icons

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class IconMaskTest {
    private fun grey(v: Int) = (0xFF shl 24) or (v shl 16) or (v shl 8) or v
    private fun rgb(r: Int, g: Int, b: Int) = (0xFF shl 24) or (r shl 16) or (g shl 8) or b
    private val clear = 0

    /** A full layer of [size] pixels: [background] everywhere, a centred square of [glyph] a quarter as wide. */
    private fun layer(size: Int, background: Int, glyph: Int): IntArray {
        val from = size * 3 / 8
        val to = size * 5 / 8
        return IntArray(size * size) { i ->
            val x = i % size
            val y = i / size
            if (x in from until to && y in from until to) grey(glyph) else grey(background)
        }
    }

    /** A [size] square image from a function of x and y. */
    private fun image(size: Int, pixel: (Int, Int) -> Int) = IntArray(size * size) { pixel(it % size, it / size) }

    /** A circular icon shape over a [size] square. */
    private fun circle(size: Int) = BooleanArray(size * size) {
        val dx = it % size + 0.5f - size / 2f
        val dy = it / size + 0.5f - size / 2f
        dx * dx + dy * dy <= size * size / 4f
    }

    /** Each pixel the average of a [factor] x [factor] block, as drawing the artwork smaller does. */
    private fun shrink(pixels: IntArray, size: Int, factor: Int): IntArray {
        val small = size / factor
        return image(small) { x, y ->
            var sum = 0
            for (dy in 0 until factor) for (dx in 0 until factor) sum += brightness(pixels[(y * factor + dy) * size + x * factor + dx])
            grey(sum / (factor * factor))
        }
    }

    /**
     * A three-level picture: a 144 layer of [background] with a white part and a dark part, each
     * a fraction of the visible square, side by side inside the icon.
     */
    private fun threeLevel(background: Int, white: Float, dark: Float): IntArray {
        val pixels = IntArray(144 * 144) { grey(background) }
        val whiteCount = (96 * 96 * white).toInt()
        val darkCount = (96 * 96 * dark).toInt()
        var n = 0
        for (y in 40 until 104) for (x in 40 until 104) {
            if (n < whiteCount) pixels[y * 144 + x] = grey(255) else if (n < whiteCount + darkCount) pixels[y * 144 + x] = grey(10)
            n++
        }
        return pixels
    }

    private fun alphaAt(mask: ByteArray, size: Int, x: Int, y: Int) = mask[y * size + x].toInt() and 0xFF
    private fun alphaOf(params: MaskParams, level: Int, curve: Float = CURVE) = alphaTable(params, curve)[level].toInt() and 0xFF

    @Test fun `a white glyph on a dark background is not flipped`() {
        val size = 144
        val pixels = layer(size, background = 30, glyph = 240)
        val params = analyse(pixels, size, size, layerRegions(size))
        assertFalse(params.flip)
        assertTrue(params.usable)
        val mask = applyMask(pixels, params, CURVE)
        assertEquals(255, alphaAt(mask, size, size / 2, size / 2))
        assertEquals(0, alphaAt(mask, size, size / 4, size / 4))
    }

    @Test fun `a dark glyph on a light background flips`() {
        val size = 144
        val pixels = layer(size, background = 245, glyph = 40)
        val params = analyse(pixels, size, size, layerRegions(size))
        assertTrue(params.flip)
        assertTrue(params.usable)
        val mask = applyMask(pixels, params, CURVE)
        assertEquals(255, alphaAt(mask, size, size / 2, size / 2))
        assertEquals(0, alphaAt(mask, size, size / 4, size / 4))
    }

    @Test fun `one outlier pixel does not change the range`() {
        val size = 144
        val clean = layer(size, background = 100, glyph = 200)
        val dirty = clean.copyOf().also {
            it[size * (size / 3) + size / 3] = grey(0)
            it[size * (size / 3) + size / 3 + 1] = grey(255)
        }
        val expected = analyse(clean, size, size, layerRegions(size))
        val actual = analyse(dirty, size, size, layerRegions(size))
        assertEquals(100, actual.low)
        assertEquals(200, actual.high)
        assertEquals(expected.flip, actual.flip)
    }

    @Test fun `a uniform image is unusable`() {
        val size = 144
        val pixels = IntArray(size * size) { grey(128) }
        assertFalse(analyse(pixels, size, size, layerRegions(size)).usable)
    }

    @Test fun `a nearly flat image is unusable`() {
        val size = 144
        val params = analyse(layer(size, background = 120, glyph = 130), size, size, layerRegions(size))
        assertFalse(params.usable)
    }

    @Test fun `a blob and a blank are unusable`() {
        assertFalse(maskUsable(range = 200, coverage = 0.95f))
        assertFalse(maskUsable(range = 200, coverage = 0.75f))
        assertFalse(maskUsable(range = 200, coverage = 0.01f))
        assertTrue(maskUsable(range = 200, coverage = 0.3f))
    }

    @Test fun `coverage is measured inside the shape`() {
        // A bright disc nine tenths as wide as the icon: 64% of the square, but 81% of a round
        // icon, which is a blob.
        val size = 144
        val pixels = image(size) { x, y ->
            val dx = x + 0.5f - 72
            val dy = y + 0.5f - 72
            if (dx * dx + dy * dy <= 43.2f * 43.2f) grey(240) else grey(30)
        }
        val square = analyse(pixels, size, size, layerRegions(size))
        val round = analyse(pixels, size, size, layerRegions(size, circle(96)))
        assertEquals(0.64f, square.coverage, 0.02f)
        assertTrue(square.usable)
        assertEquals(0.81f, round.coverage, 0.02f)
        assertFalse(round.usable)
    }

    @Test fun `a mid background keeps its white glyph and stays clear`() {
        // The background sits between a white glyph and a small dark outline or shadow. It must
        // come out clear and the white glyph solid, not the plate solid with the glyph a hole.
        for ((background, name) in listOf(150 to "orange", 170 to "yellow")) {
            val pixels = threeLevel(background, white = 0.20f, dark = 0.03f)
            val params = analyse(pixels, 144, 144, layerRegions(144, circle(96)))
            assertTrue(name, params.usable)
            assertFalse(name, params.flip)
            for (curve in listOf(0f, CURVE, MAX_CURVE)) {
                assertEquals("$name background at $curve", 0, alphaOf(params, background, curve))
            }
            assertEquals("$name glyph", 255, alphaOf(params, 255))
            assertEquals("$name outline", 0, alphaOf(params, 10))
            assertEquals(name, 0.20f / 0.785f, params.coverage, 0.02f)
        }
    }

    @Test fun `a dark figure on a vignetted background still flips`() {
        // The background is a little brighter in the middle than at the edge. That shading
        // must not outvote a small dark figure.
        val size = 144
        val pixels = image(size) { x, y ->
            val dx = x - 72
            val dy = y - 72
            when {
                x in 60 until 84 && y in 52 until 92 -> grey(0)
                dx * dx + dy * dy < 40 * 40 -> grey(130)
                else -> grey(100)
            }
        }
        val params = analyse(pixels, size, size, layerRegions(size, circle(96)))
        assertTrue(params.flip)
        assertTrue(params.usable)
        assertEquals(255, alphaOf(params, 0))
        assertEquals(0, alphaOf(params, 100))
        assertEquals(0, alphaOf(params, 130))
    }

    @Test fun `no mix of three levels fills the background`() {
        // Every mix of background level, white share and dark share.
        val regions = layerRegions(144, circle(96))
        for (background in listOf(90, 110, 130, 150, 170, 190)) {
            for (white in listOf(0.06f, 0.12f, 0.20f, 0.30f)) {
                for (dark in listOf(0.03f, 0.06f, 0.12f)) {
                    val name = "background $background white $white dark $dark"
                    val pixels = threeLevel(background, white, dark)
                    val params = analyse(pixels, 144, 144, regions)
                    assertTrue(name, params.usable)
                    assertEquals(name, 0, alphaOf(params, background, 0f))
                    assertEquals(name, 0, alphaOf(params, background))
                    // One of the two figures is the glyph, whole; the other is dropped.
                    assertEquals(name, if (params.flip) 0 else 255, alphaOf(params, 255))
                    assertEquals(name, if (params.flip) 255 else 0, alphaOf(params, 10))
                    val share = (if (params.flip) dark else white) / 0.785f
                    assertEquals(name, share, params.coverage, 0.02f)
                }
            }
        }
    }

    @Test fun `stored parameters keep the polarity a small analysis would change`() {
        // Thin white lines carry the picture at full size and blur into the background when
        // it is drawn an eighth as large, where only the dark block is left to vote. Analysed
        // again at that size the icon would turn inside out; with the stored parameters it
        // cannot.
        val big = 144
        val small = 18
        val pixels = image(big) { x, y ->
            when {
                x in 24 until 88 && y in 24 until 88 && x % 8 == 0 -> grey(255)
                x in 96 until 120 && y in 96 until 120 -> grey(0)
                else -> grey(100)
            }
        }
        val tiny = shrink(pixels, big, big / small)
        val stored = analyse(pixels, big, big, layerRegions(big))
        val again = analyse(tiny, small, small, layerRegions(small))
        assertFalse(stored.flip)
        assertTrue(again.flip)
        assertNotEquals(stored.low to stored.high, again.low to again.high)

        // A straight ramp, so the blurred lines are faint instead of cut off.
        val atBig = applyMask(pixels, stored, 0f)
        val atSmall = applyMask(tiny, stored, 0f)
        assertEquals(255, alphaAt(atBig, big, 24, 40))
        assertTrue(alphaAt(atSmall, small, 5, 5) > 0)
        for ((mask, size, block) in listOf(Triple(atBig, big, 100), Triple(atSmall, small, 13))) {
            assertEquals("dark block at $size", 0, alphaAt(mask, size, block, block))
            assertEquals("background at $size", 0, alphaAt(mask, size, size / 2, size - 1))
        }
    }

    @Test fun `a legacy icon on the light plate flips from its ring`() {
        val size = 96
        val pixels = image(size) { x, y -> if (x in 30 until 66 && y in 30 until 66) grey(20) else grey(0xF3) }
        val params = analyse(pixels, size, size, composedRegions(size))
        assertTrue(params.flip)
        assertTrue(params.usable)
    }

    /** A legacy icon on its own: a [tile]-coloured square with a [glyph] square on it, transparent around. */
    private fun tileIcon(tile: Int, glyph: Int) = image(96) { x, y ->
        when {
            x in 38 until 58 && y in 38 until 58 -> glyph
            x in 17 until 79 && y in 17 until 79 -> tile
            else -> clear
        }
    }

    @Test fun `a legacy tile gives its glyph, not its tile`() {
        val size = 96
        val cases = listOf(
            Triple("white on blue", rgb(40, 90, 200), grey(255)),
            Triple("colour on black", grey(0), rgb(230, 60, 60)),
            Triple("dark on pale", grey(240), grey(30)),
        )
        for ((name, tile, glyph) in cases) {
            val pixels = tileIcon(tile, glyph)
            val ring = tileRing(pixels, size, size)
            assertNotNull(name, ring)
            assertTrue(name, ring!![20 * size + 20])
            assertFalse("$name: the ring stays off the glyph", ring[48 * size + 48])
            assertFalse("$name: nothing outside the tile", ring[5 * size + 5])
            val params = analyse(pixels, size, size, Regions(ring, circle(size)))
            assertTrue(name, params.usable)
            val mask = applyMask(pixels, params, CURVE)
            assertEquals("$name glyph", 255, alphaAt(mask, size, 48, 48))
            assertEquals("$name tile", 0, alphaAt(mask, size, 25, 48))
            assertEquals("$name outside", 0, alphaAt(mask, size, 5, 48))
        }
    }

    @Test fun `a free-form legacy logo is not a tile`() {
        // A cross fills well under 60% of its bounding box.
        val size = 96
        val cross = image(size) { x, y ->
            if ((x in 40 until 56 && y in 17 until 79) || (y in 40 until 56 && x in 17 until 79)) grey(20) else clear
        }
        assertNull(tileRing(cross, size, size))
        assertNull(tileRing(IntArray(size * size), size, size))
    }

    @Test fun `curve zero is a straight ramp wherever the pivot is`() {
        for (midpoint in listOf(MIDPOINT_MIN, 0.25f, 0.5f, 0.75f, MIDPOINT_MAX)) {
            for (alpha in listOf(0f, 0.1f, 0.25f, 0.5f, 0.75f, 1f)) {
                assertEquals("alpha $alpha pivot $midpoint", alpha, contrast(alpha, midpoint, 0f), 1e-6f)
            }
        }
    }

    @Test fun `the full curve is nearly a threshold at the pivot`() {
        assertEquals(0.5f, contrast(0.3f, 0.3f, MAX_CURVE), 1e-4f)
        assertEquals(0f, contrast(0.25f, 0.3f, MAX_CURVE), 1e-4f)
        assertEquals(1f, contrast(0.35f, 0.3f, MAX_CURVE), 1e-4f)
        assertEquals(0f, contrast(0.3f, 0.5f, 1f), 1e-4f)
        assertEquals(1f, contrast(0.7f, 0.5f, 1f), 1e-4f)
    }

    @Test fun `the adaptive pivot keeps a pale logo on white`() {
        // A logo in mid-bright colours on white: a fixed 0.5 pivot would drop its paler part.
        val size = 144
        val pixels = image(size) { x, y ->
            when {
                x in 50 until 72 && y in 50 until 94 -> grey(110)
                x in 72 until 94 && y in 50 until 94 -> grey(160)
                else -> grey(255)
            }
        }
        val params = analyse(pixels, size, size, layerRegions(size))
        assertTrue(params.flip)
        val mask = applyMask(pixels, params, CURVE)
        assertTrue(alphaAt(mask, size, 60, 70) > 200)
        assertTrue(alphaAt(mask, size, 80, 70) > 200)
        assertEquals(0, alphaAt(mask, size, 30, 30))
    }

    @Test fun `the fallback shows flat artwork on either side of the background`() {
        val size = 144
        // Too flat for a mask, so these are fallbacks. The figure must be plainly visible and
        // the background must still be the plate.
        for ((background, figure) in listOf(120 to 140, 250 to 230, 18 to 50, 140 to 120)) {
            val name = "$figure on $background"
            val pixels = layer(size, background, figure)
            val params = analyse(pixels, size, size, layerRegions(size))
            assertFalse(name, params.usable)
            val mask = applyFallback(pixels, params)
            assertEquals(name, 0, alphaAt(mask, size, 2, 2))
            assertEquals(name, 0, alphaAt(mask, size, size / 4, size / 4))
            assertTrue(name, alphaAt(mask, size, size / 2, size / 2) >= 128)
        }
    }

    @Test fun `the fallback shows a figure that differs only in hue`() {
        val size = 144
        // Red on blue at the same brightness: nothing for the mask to stretch.
        val pixels = image(size) { x, y -> if (x in 54 until 90 && y in 54 until 90) rgb(200, 40, 60) else rgb(40, 60, 200) }
        val params = analyse(pixels, size, size, layerRegions(size))
        assertFalse(params.usable)
        val mask = applyFallback(pixels, params)
        assertEquals(255, alphaAt(mask, size, size / 2, size / 2))
        assertEquals(0, alphaAt(mask, size, size / 4, size / 4))
    }

    @Test fun `the fallback of a single flat colour is a blank plate`() {
        val size = 144
        val flat = IntArray(size * size) { grey(250) }
        assertEquals(0, alphaAt(applyFallback(flat, analyse(flat, size, size, layerRegions(size))), size, 70, 70))
    }

    @Test fun `a translucent monochrome layer counts as ink`() {
        val size = 144
        val visible = layerRegions(size, circle(96)).visible
        // A tonal layer drawn at 40% alpha: a real glyph, though no pixel is half opaque.
        val tonal = image(size) { x, y -> if (x in 52 until 92 && y in 52 until 92) (102 shl 24) or 0xFFFFFF else clear }
        val measured = ink(tonal, visible)
        assertEquals(1600f / visible.count { it }, measured.coverage, 0.001f)
        assertTrue(nativeUsable(measured.coverage))
        assertEquals(0.4f * measured.coverage, measured.meanAlpha, 0.001f)

        assertFalse(nativeUsable(ink(IntArray(size * size), visible).coverage))
        assertFalse(nativeUsable(ink(IntArray(size * size) { grey(255) }, visible).coverage))
    }

    @Test fun `duotone maps black and white onto the pair`() {
        val m = duotoneMatrix(dark = 0xFF102030.toInt(), light = 0xFFE0D0C0.toInt())
        fun channel(row: Int, v: Float) = m[row * 5] * v + m[row * 5 + 1] * v + m[row * 5 + 2] * v + m[row * 5 + 4]
        assertEquals(0x10.toFloat(), channel(0, 0f), 0.5f)
        assertEquals(0xE0.toFloat(), channel(0, 255f), 0.5f)
        assertEquals(0x30.toFloat(), channel(2, 0f), 0.5f)
        assertEquals(0xC0.toFloat(), channel(2, 255f), 0.5f)
    }
}
