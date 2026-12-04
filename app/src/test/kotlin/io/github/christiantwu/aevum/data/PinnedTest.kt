package io.github.christiantwu.aevum.data

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class PinnedTest {
    private val browser = "org.mozilla.firefox"
    private val maps = "com.google.android.apps.maps/com.google.android.maps.MapsActivity#0"
    private val news = pinnedKey(browser, "https://news.example/#top", 0)
    private val mail = pinnedKey(browser, "https://mail.example/inbox", 0)
    private val workWiki = pinnedKey(browser, "https://wiki.example/", 10)
    private val installed = setOf(browser to 0L, browser to 10L)

    private fun layout() = HomeLayout(
        desktop = listOf(
            Placed(AppItem(1, maps), 0, 0, 0),
            Placed(AppItem(2, news), 0, 1, 0),
            Placed(FolderItem(3, "Work", listOf(AppItem(4, mail), AppItem(5, workWiki), AppItem(6, maps))), 0, 2, 0),
        ),
        dock = listOf(AppItem(7, mail)),
        nextId = 8,
    )

    @Test fun `a shortcut's key gives back its app, id and profile`() {
        assertEquals(PinnedRef(browser, "https://news.example/#top", 0), pinnedRef(news))
        assertEquals(PinnedRef(browser, "https://wiki.example/", 10), pinnedRef(workWiki))
    }

    @Test fun `an id may hold slashes and hashes of its own`() {
        val id = "a/b#c#/shortcut:d"
        assertEquals(PinnedRef("com.example", id, 12), pinnedRef(pinnedKey("com.example", id, 12)))
    }

    @Test fun `an app's key is not a shortcut's`() {
        assertNull(pinnedRef(maps))
        assertNull(pinnedRef("com.example/.shortcut#0"))
        assertNull(pinnedRef("com.example/shortcut.Main#0"))
        assertFalse(isPinnedKey("com.example/.Main#0"))
        assertNull(pinnedRef("shortcut:x#0"))
        assertNull(pinnedRef("com.example/shortcut:x"))
        assertNull(pinnedRef("com.example/shortcut:x#work"))
    }

    @Test fun `a shortcut's key is its app's in the eyes of whatever drops an uninstalled app`() {
        val after = layout().withoutPackage(browser, 0)
        assertEquals(setOf(workWiki), after.pinnedKeys)
        assertTrue(after.holdsApp(maps))
        assertTrue(after.dock.isEmpty())
    }

    @Test fun `the pinned keys are found on pages, in folders and in the dock`() {
        assertEquals(setOf(news, mail, workWiki), layout().pinnedKeys)
        assertTrue(layout().holdsApp(workWiki))
        assertFalse(layout().holdsApp(pinnedKey(browser, "https://other.example/", 0)))
    }

    @Test fun `a shortcut Android no longer has leaves the home screen, wherever it was`() {
        val after = layout().withoutMissingPins(present = setOf(news, workWiki), knownSerials = setOf(0, 10), installed)
        assertEquals(setOf(news, workWiki), after.pinnedKeys)
        assertTrue(after.dock.isEmpty())
        assertEquals(listOf(workWiki, maps), (after.item(3) as FolderItem).apps.map { it.appKey })
    }

    @Test fun `a profile that could not be read keeps its shortcuts`() {
        val after = layout().withoutMissingPins(present = setOf(news, mail), knownSerials = setOf(0), installed)
        assertEquals(setOf(news, mail, workWiki), after.pinnedKeys)
    }

    @Test fun `nothing read keeps everything, and apps are never judged`() {
        assertEquals(layout(), layout().withoutMissingPins(present = emptySet(), knownSerials = emptySet(), installed))
        val after = layout().withoutMissingPins(present = emptySet(), knownSerials = setOf(0, 10), installed)
        assertTrue(after.pinnedKeys.isEmpty())
        assertTrue(after.holdsApp(maps))
    }

    @Test fun `a shortcut whose app is not installed yet stays, in that profile only`() {
        // Restored from a backup: the browser is back in the work profile, not yet in the personal one.
        val after = layout().withoutMissingPins(present = emptySet(), knownSerials = setOf(0, 10), installed = setOf(browser to 10L))
        assertEquals(setOf(news, mail), after.pinnedKeys)
        assertEquals(listOf(AppItem(7, mail)), after.dock)
        val none = layout().withoutMissingPins(present = emptySet(), knownSerials = setOf(0, 10), installed = emptySet())
        assertEquals(layout(), none)
    }

    @Test fun `only the apps of shortcuts that could go are asked about, and not those just arrived`() {
        // The news site is present; the mail site is missing in the personal profile; the work
        // profile could not be read.
        assertEquals(setOf(browser to 0L), layout().missingPinOwners(present = setOf(news), knownSerials = setOf(0), settling = emptySet()))
        assertEquals(setOf(browser to 0L, browser to 10L), layout().missingPinOwners(present = emptySet(), knownSerials = setOf(0, 10), settling = emptySet()))
        assertTrue(layout().missingPinOwners(present = setOf(news, mail, workWiki), knownSerials = setOf(0, 10), settling = emptySet()).isEmpty())
        // The browser was just installed again in the personal profile: Android may not have its
        // shortcuts back yet, so they stay until it settles.
        val owners = layout().missingPinOwners(present = emptySet(), knownSerials = setOf(0, 10), settling = setOf(browser to 0L))
        assertEquals(setOf(browser to 10L), owners)
        val after = layout().withoutMissingPins(present = emptySet(), knownSerials = setOf(0, 10), installed = installed.filterTo(HashSet()) { it in owners })
        assertEquals(setOf(news, mail), after.pinnedKeys)
    }

    @Test fun `only the shortcuts a home app holds already come along in a copy`() {
        val after = layout().withoutPins(held = setOf(mail))
        assertEquals(setOf(mail), after.pinnedKeys)
        assertEquals(listOf(AppItem(7, mail)), after.dock)
        assertTrue(after.holdsApp(maps))
    }

    @Test fun `a folder left with one app after its shortcuts go becomes that app`() {
        val after = layout().withoutPins()
        assertTrue(after.pinnedKeys.isEmpty())
        assertEquals(AppItem(6, maps), after.item(6))
        assertNull(after.item(3))
        assertEquals(2, after.desktop.size)
    }

    @Test fun `removing one of an app's shortcuts tells Android the ones still there`() {
        assertEquals(mapOf((browser to 0L) to listOf("https://mail.example/inbox")), pinsToKeep(setOf(news), setOf(mail, workWiki)))
    }

    @Test fun `removing an app's last shortcut in a profile tells Android none are left there`() {
        assertEquals(mapOf((browser to 10L) to emptyList<String>()), pinsToKeep(setOf(workWiki), setOf(news, mail)))
    }

    @Test fun `removing apps tells Android nothing`() {
        assertTrue(pinsToKeep(setOf(maps), setOf(news)).isEmpty())
        assertTrue(pinsToKeep(emptySet(), setOf(news)).isEmpty())
    }
}
