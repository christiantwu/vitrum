package io.github.christiantwu.aevum.ui

import io.github.christiantwu.aevum.data.ApplyState
import io.github.christiantwu.aevum.data.CuratedWallpaper
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.File

class StudioGeometryTest {
    // The catalog the app ships, read as text (org.json is not available to plain JVM tests): the
    // carousel is these fifty pictures, so its rules are checked against them.
    private val catalog = File("src/main/assets/wallpapers/catalog.json").readText()

    private fun values(key: String): List<String> =
        Regex("\"$key\": \"((?:[^\"\\\\]|\\\\.)*)\"").findAll(catalog).map { it.groupValues[1] }.toList()

    private val curated = values("id").zip(values("collection")) { id, collection ->
        CuratedWallpaper(id, collection, title = id, credit = "", license = "", licenseUrl = "", source = "", url = "", width = 0, height = 0)
    }

    private fun scale(width: Float, height: Float, sheet: Float) =
        studioScale(width, height, topInset = 0f, sheetVisible = sheet, margin = 16f, side = 24f, minRegion = 160f)

    @Test
    fun `the home screen shrinks to what the wallpaper sheet leaves, and further over settings`() {
        assertEquals(0.5616f, scale(390f, 844f, 338f), 0.0001f)
        assertEquals(0.4597f, scale(390f, 844f, 424f), 0.0001f)
    }

    @Test
    fun `it is centred between the status bar and the sheet`() {
        assertEquals(253f, studioCenterY(844f, 0f, 338f), 0.001f)
        assertEquals(210f, studioCenterY(844f, 0f, 424f), 0.001f)
        assertEquals(277f, studioCenterY(844f, 48f, 338f), 0.001f)
    }

    @Test
    fun `a window too short for a miniature keeps the home screen full size`() {
        assertEquals(1f, scale(390f, 400f, 338f), 0f)
        // Exactly the least room is still room.
        assertEquals(160f / 530f, scale(390f, 530f, 338f), 0.0001f)
    }

    @Test
    fun `the side margins hold when the height would let it grow wider`() {
        // A wide window has height to spare for nothing: its sheet decides.
        assertEquals(430f / 800f, scale(1280f, 800f, 338f), 0.0001f)
        // A tall narrow one would fill its width, and stops 24 short of each side instead.
        assertEquals(252f / 300f, scale(300f, 2000f, 100f), 0.0001f)
    }

    private fun widths(count: Int, current: Int) = carouselDots(count, current).map { it.width }

    @Test
    fun `five dots around the page, fewer at either end`() {
        assertEquals(listOf(18f, 6f, 4f), widths(51, 0))
        assertEquals(listOf(6f, 18f, 6f, 4f), widths(51, 1))
        assertEquals(listOf(4f, 6f, 18f, 6f, 4f), widths(51, 25))
        assertEquals(listOf(4f, 6f, 18f), widths(51, 50))
        assertEquals(listOf(18f), widths(1, 0))
        assertTrue(carouselDots(0, 0).isEmpty())
    }

    @Test
    fun `dots get smaller and fainter away from the page`() {
        val dots = carouselDots(51, 25)
        assertEquals(listOf(4f, 6f, 6f, 6f, 4f), dots.map { it.height })
        assertEquals(listOf(0.36f, 0.48f, 1f, 0.48f, 0.36f), dots.map { it.alpha })
    }

    @Test
    fun `a wallpaper from the catalog is its own card`() {
        val cards = studioCards(curated, owned = true, currentId = "whirlpool")
        assertEquals(50, cards.list.size)
        assertEquals(curated.indexOfFirst { it.id == "whirlpool" }, cards.current)
        assertEquals(StudioCard.Curated(curated[cards.current]), cards.list[cards.current])
    }

    @Test
    fun `any other wallpaper gets a card in front of the catalog`() {
        val photo = studioCards(curated, owned = true, currentId = null)
        assertEquals(51, photo.list.size)
        assertEquals(StudioCard.Current(owned = true), photo.list.first())
        assertEquals(0, photo.current)

        val system = studioCards(curated, owned = false, currentId = null)
        assertEquals(51, system.list.size)
        assertEquals(StudioCard.Current(owned = false), system.list.first())
        assertEquals(0, system.current)

        // A picture the catalog no longer has is a photo like any other.
        val gone = studioCards(curated, owned = true, currentId = "not-in-the-catalog")
        assertEquals(StudioCard.Current(owned = true), gone.list.first())
        assertEquals(0, gone.current)

        // An id left over from a wallpaper that has been let go is not a wallpaper.
        val released = studioCards(curated, owned = false, currentId = "whirlpool")
        assertEquals(StudioCard.Current(owned = false), released.list.first())
        assertEquals(0, released.current)
    }

    @Test
    fun `each collection is found at its first picture`() {
        val collections = curated.map { it.collection }.distinct()
        assertEquals(8, collections.size)
        val plain = studioCards(curated, owned = true, currentId = curated.first().id)
        val led = studioCards(curated, owned = false, currentId = null)
        collections.forEach { collection ->
            val first = curated.indexOfFirst { it.collection == collection }
            assertEquals(collection, first, plain.firstOf(collection))
            // The card in front moves every picture along by one.
            assertEquals(collection, first + 1, led.firstOf(collection))
        }
        assertEquals(plain.current, plain.firstOf("No such collection"))
    }

    @Test
    fun `the button on a card says what tapping it would do`() {
        val (a, b) = curated
        val failed = "The picture could not be set."

        // The centred card is the one the state is about.
        val centred = StudioCard.Curated(a)
        assertEquals("Set wallpaper", applyLabel(ApplyState.Idle, centred, isCurrent = false))
        assertEquals("Allow network", applyLabel(ApplyState.NeedsNetwork(a), centred, isCurrent = false))
        assertEquals("Downloading…", applyLabel(ApplyState.Downloading(a, null), centred, isCurrent = false))
        assertEquals("0%", applyLabel(ApplyState.Downloading(a, 0f), centred, isCurrent = false))
        assertEquals("42%", applyLabel(ApplyState.Downloading(a, 0.42f), centred, isCurrent = false))
        assertEquals("100%", applyLabel(ApplyState.Downloading(a, 1f), centred, isCurrent = false))
        assertEquals("Setting…", applyLabel(ApplyState.Setting(a), centred, isCurrent = false))
        assertEquals("Try again", applyLabel(ApplyState.Failed(a, failed), centred, isCurrent = false))
        // The system has just taken it, and it is now the wallpaper: still being set until that is over.
        assertEquals("Setting…", applyLabel(ApplyState.Setting(a), centred, isCurrent = true))

        // Another card offers itself, except while a set is under way, which nothing can interrupt.
        val other = StudioCard.Curated(b)
        assertEquals("Set wallpaper", applyLabel(ApplyState.Idle, other, isCurrent = false))
        assertEquals("Set wallpaper", applyLabel(ApplyState.NeedsNetwork(a), other, isCurrent = false))
        assertEquals("Set wallpaper", applyLabel(ApplyState.Downloading(a, 0.42f), other, isCurrent = false))
        assertEquals("Set wallpaper", applyLabel(ApplyState.Failed(a, failed), other, isCurrent = false))
        assertEquals("Set wallpaper", applyLabel(ApplyState.Failed(null, failed), other, isCurrent = false))
        assertNull(applyLabel(ApplyState.Setting(a), other, isCurrent = false))
        assertNull(applyLabel(ApplyState.Setting(null), other, isCurrent = false))

        // The wallpaper on the screen now has no button, whichever kind of card it is.
        val states = listOf(
            ApplyState.Idle,
            ApplyState.NeedsNetwork(a),
            ApplyState.Downloading(a, null),
            ApplyState.Downloading(a, 0.42f),
            ApplyState.Setting(a),
            ApplyState.Setting(null),
            ApplyState.Failed(a, failed),
            ApplyState.Failed(null, failed),
        )
        states.forEach { state ->
            assertNull("$state", applyLabel(state, other, isCurrent = true))
            assertNull("$state", applyLabel(state, StudioCard.Current(owned = true), isCurrent = true))
            assertNull("$state", applyLabel(state, StudioCard.Current(owned = false), isCurrent = true))
        }
    }

    @Test
    fun `a slider's value is kept to whole steps`() {
        assertEquals(0.5f, quantized(0.513f, 0.05f), 1e-6f)
        assertEquals(0.15f, quantized(0.15000001f, 0.05f), 0f)
        assertEquals(0f, quantized(0.02f, 0.05f), 0f)
        assertEquals(1f, quantized(0.99f, 0.05f), 1e-6f)
        assertEquals(0.513f, quantized(0.513f, 0f), 0f)
    }
}
