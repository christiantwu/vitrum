package io.github.christiantwu.aevum.data

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.File

/**
 * The curated wallpaper list ships inside the app, so check it the way F-Droid would: every
 * picture has a preview, a credit, a free licence and a Wikimedia download, and is listed in
 * WALLPAPERS.md. Read as text: org.json is not available to plain JVM tests.
 */
class WallpaperCatalogTest {
    private val assets = File("src/main/assets/wallpapers")
    private val catalog = File(assets, "catalog.json").readText()

    private fun values(key: String): List<String> =
        Regex("\"$key\": \"((?:[^\"\\\\]|\\\\.)*)\"").findAll(catalog).map { it.groupValues[1] }.toList()

    @Test fun `fifty wallpapers with unique ids and a preview each`() {
        val ids = values("id")
        assertEquals(50, ids.size)
        assertEquals(ids.size, ids.toSet().size)
        ids.forEach { assertTrue("no preview for $it", File(assets, "$it.webp").length() > 0) }
        val stray = assets.listFiles { f -> f.extension == "webp" }!!.map { it.nameWithoutExtension }.toSet() - ids.toSet()
        assertTrue("previews not in the list: $stray", stray.isEmpty())
    }

    // The carousel walks the list in its order, and a jump to a collection lands on its first
    // picture: a collection split in two would have half of it out of reach that way.
    @Test fun `each collection is listed in one run`() {
        val runs = values("collection").fold(mutableListOf<String>()) { seen, c -> seen.apply { if (lastOrNull() != c) add(c) } }
        assertEquals("a collection is split: $runs", runs.toSet().size, runs.size)
    }

    @Test fun `only free licences`() {
        val free = Regex("^(Public domain|CC0|CC BY(-SA)? [0-9.]+( [a-z]{2})?|FAL)$")
        values("license").forEach { assertTrue("not a free licence: $it", free.matches(it)) }
    }

    @Test fun `downloads come from Wikimedia over https`() {
        values("url").forEach { assertTrue(it, it.startsWith("https://upload.wikimedia.org/") || it.startsWith("https://thumb.wikimedia.org/")) }
        values("url").forEach { assertTrue("tracking parameters left in $it", '?' !in it) }
        values("source").forEach { assertTrue(it, it.startsWith("https://commons.wikimedia.org/wiki/File:")) }
    }

    @Test fun `every picture is credited, here and in WALLPAPERS md`() {
        val credits = File("../WALLPAPERS.md").readText()
        values("credit").forEach { assertTrue("blank credit", it.isNotBlank()) }
        values("source").forEach { assertTrue("$it is missing from WALLPAPERS.md", it in credits) }
    }
}
