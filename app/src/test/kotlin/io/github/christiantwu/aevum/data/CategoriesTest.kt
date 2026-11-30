package io.github.christiantwu.aevum.data

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertSame
import org.junit.Assert.assertTrue
import org.junit.Test

class CategoriesTest {
    private fun key(name: String, serial: Long = 0) = "pkg.$name/.Main#$serial"

    /** Games (chess, go), then Social (chat). */
    private val base = Categories(
        list = listOf(
            AppCategory(1, "Games", setOf(key("chess"), key("go"))),
            AppCategory(2, "Social", setOf(key("chat"))),
        ),
        nextId = 3,
    )

    @Test fun `an app joins one category and leaves the one it was in`() {
        val moved = base.withApp(key("go"), 2)
        assertEquals(setOf(key("chess")), moved.byId(1)!!.apps)
        assertEquals(setOf(key("chat"), key("go")), moved.byId(2)!!.apps)
    }

    @Test fun `taking out the last app drops the category`() {
        val moved = base.withApp(key("chat"), null)
        assertEquals(listOf(1L), moved.list.map { it.id })
        assertNull(moved.of(key("chat")))
    }

    @Test fun `assigning where it already is changes nothing`() {
        assertSame(base, base.withApp(key("chess"), 1))
        assertSame(base, base.withApp(key("maps"), null))
        assertSame(base, base.withApp(key("maps"), 99))
    }

    @Test fun `a new category goes at the end with its app`() {
        val added = base.withNew("  Tools  ", key("go"))
        assertEquals(listOf("Games", "Social", "Tools"), added.list.map { it.name })
        assertEquals(3L, added.of(key("go"))!!.id)
        assertEquals(4L, added.nextId)
        assertEquals(setOf(key("chess")), added.byId(1)!!.apps)
    }

    @Test fun `a new category with an existing name reuses it`() {
        val added = base.withNew("social", key("go"))
        assertEquals(2, added.list.size)
        assertEquals(2L, added.of(key("go"))!!.id)
    }

    @Test fun `blank names are refused and long ones cut`() {
        assertSame(base, base.withNew("   ", key("go")))
        assertSame(base, base.withRenamed(1, ""))
        val long = base.withRenamed(1, "A really very long category name indeed")
        assertEquals(Categories.MAX_NAME, long.byId(1)!!.name.length)
    }

    @Test fun `renaming onto another name merges into that one`() {
        val merged = base.withRenamed(2, "GAMES")
        assertEquals(listOf(1L), merged.list.map { it.id })
        assertEquals("Games", merged.list.single().name)
        assertEquals(setOf(key("chess"), key("go"), key("chat")), merged.list.single().apps)
    }

    @Test fun `renaming to its own name in another case just renames`() {
        assertEquals("GAMES", base.withRenamed(1, "GAMES").byId(1)!!.name)
    }

    @Test fun `deleting a category ungroups its apps`() {
        val removed = base.withRemoved(1)
        assertEquals(listOf(2L), removed.list.map { it.id })
        assertNull(removed.of(key("chess")))
    }

    @Test fun `moving stops at either end`() {
        assertEquals(listOf(2L, 1L), base.withMoved(2, -1).list.map { it.id })
        assertSame(base, base.withMoved(1, -1))
        assertSame(base, base.withMoved(2, 1))
    }

    @Test fun `an uninstalled app leaves its category, only in its own profile`() {
        val withWork = base.withApp(key("chat", 10), 2)
        val gone = withWork.withoutPackage("pkg.chat", 0)
        assertEquals(setOf(key("chat", 10)), gone.byId(2)!!.apps)
        assertEquals(listOf(1L), gone.withoutPackage("pkg.chat", 10).list.map { it.id })
        assertSame(base, base.withoutPackage("pkg.maps", 0))
    }

    @Test fun `grouping keeps the given order inside each category, then the rest`() {
        val apps = listOf("chat", "chess", "go", "maps", "notes").map { key(it) }
        val groups = base.group(apps) { it }
        assertEquals(listOf<Long?>(1, 2, null), groups.map { it.first?.id })
        assertEquals(listOf(key("chess"), key("go")), groups[0].second)
        assertEquals(listOf(key("maps"), key("notes")), groups[2].second)
    }

    @Test fun `grouping leaves out categories with none of the apps`() {
        val groups = base.group(listOf(key("chess"), key("maps"))) { it }
        assertEquals(listOf<Long?>(1, null), groups.map { it.first?.id })
        assertTrue(base.group(listOf(key("chat"))) { it }.none { it.first == null })
    }

    @Test fun `the suggested set takes shared categories, largest first`() {
        val classified = listOf(
            key("chess") to "Games", key("go") to "Games",
            key("chat") to "Social", key("mail") to "Social", key("forum") to "Social",
            key("maps") to "Travel",
            key("notes") to null,
        )
        val suggested = Categories.suggested(classified)
        assertEquals(listOf("Social", "Games"), suggested.list.map { it.name })
        assertEquals(setOf(key("chat"), key("mail"), key("forum")), suggested.list[0].apps)
        assertNull(suggested.of(key("maps")))
        assertEquals(3L, suggested.nextId)
        assertTrue(suggested.seeded)
        assertEquals(Categories.SEED_VERSION, suggested.seedVersion)
        // Every app was looked at, filed or not, so none is filed again later.
        assertEquals(classified.map { it.first }.toSet(), suggested.seen)
    }

    @Test fun `equal sizes follow the starting order`() {
        val suggested = Categories.suggested(
            listOf(key("a") to "Games", key("b") to "Games", key("c") to "Social", key("d") to "Social"),
        )
        assertEquals(listOf("Social", "Games"), suggested.list.map { it.name })
    }

    @Test fun `reseeding rebuilds the starting categories and leaves the user's own`() {
        // An old starting set put nearly everything under Productivity; the user also made "Work".
        val old = Categories(
            list = listOf(
                AppCategory(1, "Productivity", setOf(key("bank"), key("notes"), key("vault"))),
                AppCategory(2, "Work", setOf(key("mail"), key("chess"))),
            ),
            nextId = 3,
            seeded = true,
            seedVersion = 2,
        )
        val classified = listOf(key("bank") to "Finance", key("notes") to "Productivity", key("vault") to null,
            key("docs") to "Productivity", key("chess") to "Games", key("go") to "Games", key("mail") to "Productivity")
        val fresh = old.reseeded(classified)
        // Productivity now holds only what belongs there; chess stays in the user's Work, so Games
        // has only one app and is not made, and Finance has one too.
        assertEquals(listOf("Productivity", "Work"), fresh.list.map { it.name })
        assertEquals(setOf(key("notes"), key("docs")), fresh.named("Productivity")!!.apps)
        assertEquals(old.byId(2), fresh.named("Work"))
        assertNull(fresh.of(key("bank")))
        // New ids never reuse an old one.
        assertTrue(fresh.named("Productivity")!!.id >= 3)
        assertEquals(Categories.SEED_VERSION, fresh.seedVersion)
        assertTrue(key("vault") in fresh.seen)
    }

    @Test fun `a new app joins its category, one the user unfiled stays put`() {
        val start = base.copy(seen = setOf(key("chess"), key("go"), key("chat"), key("mail")))
        val next = start.withNewApps(listOf(key("poker") to "Games", key("mail") to "Social", key("maps") to "Travel"))
        assertEquals(setOf(key("chess"), key("go"), key("poker")), next.named("Games")!!.apps)
        // mail was seen before (the user took it out of Social): not filed again.
        assertNull(next.of(key("mail")))
        // A lone new Travel app does not make a category of one.
        assertNull(next.of(key("maps")))
        assertTrue(key("maps") in next.seen && key("poker") in next.seen)
        assertSame(next, next.withNewApps(listOf(key("poker") to "Games")))
    }

    @Test fun `two new apps of a kind with no category make one`() {
        val next = base.withNewApps(listOf(key("uber") to "Travel", key("maps") to "Travel"))
        assertEquals(setOf(key("uber"), key("maps")), next.named("Travel")!!.apps)
    }

    @Test fun `an uninstalled app is forgotten, so it is filed again if it comes back`() {
        val start = base.copy(seen = setOf(key("chat"), key("maps")))
        assertEquals(setOf(key("chat")), start.withoutPackage("pkg.maps", 0).seen)
    }
}
