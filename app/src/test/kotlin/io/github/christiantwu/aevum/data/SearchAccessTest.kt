package io.github.christiantwu.aevum.data

import android.Manifest
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class SearchAccessTest {
    private val nothing = SpotlightPermissions(contacts = false, allFiles = false, media = false, calendar = false)
    private val everything = SpotlightPermissions(contacts = true, allFiles = true, media = true, calendar = true)
    private val neverAsked: (SearchSource) -> Boolean = { false }

    private val full = SearchAccessPlan(listOf(SearchSource.Contacts, SearchSource.Calendar), allFiles = true)
    private val dialogsOnly = SearchAccessPlan(listOf(SearchSource.Contacts, SearchSource.Calendar), allFiles = false)
    private val filesOnly = SearchAccessPlan(emptyList(), allFiles = true)

    @Test fun `with nothing allowed and nothing asked, contacts, calendar and all files are offered`() {
        assertEquals(full, searchAccessPlan(nothing, neverAsked))
    }

    @Test fun `with everything allowed there is nothing to offer`() {
        assertTrue(searchAccessPlan(everything, neverAsked).isEmpty)
    }

    @Test fun `photos and media allowed without all files still leaves all files to offer`() {
        val plan = searchAccessPlan(everything.copy(allFiles = false), neverAsked)
        assertEquals(filesOnly, plan)
        assertFalse(plan.isEmpty)
    }

    @Test fun `all files allowed with contacts missing offers only contacts`() {
        assertEquals(
            SearchAccessPlan(listOf(SearchSource.Contacts), allFiles = false),
            searchAccessPlan(everything.copy(contacts = false), neverAsked),
        )
    }

    @Test fun `a source Android has already asked about is not offered again`() {
        assertEquals(
            SearchAccessPlan(listOf(SearchSource.Calendar), allFiles = true),
            searchAccessPlan(nothing) { it == SearchSource.Contacts },
        )
        // All that is missing was refused before: the sheet has nothing to say.
        assertTrue(searchAccessPlan(everything.copy(contacts = false)) { it == SearchSource.Contacts }.isEmpty)
    }

    @Test fun `all files has no count of refusals, so it is offered whenever it is off`() {
        assertTrue(searchAccessPlan(nothing) { true }.allFiles)
    }

    @Test fun `photos and media and all files never go to Android's prompts`() {
        val asked = searchAccessPlan(nothing, neverAsked).dialogs
        assertFalse(SearchSource.Media in asked)
        assertFalse(SearchSource.AllFiles in asked)
    }

    @Test fun `a permission result speaks for the sources whose permissions are in it`() {
        assertEquals(
            listOf(SearchSource.Contacts, SearchSource.Calendar),
            searchSourcesIn(setOf(Manifest.permission.READ_CONTACTS, Manifest.permission.READ_CALENDAR)),
        )
        assertEquals(listOf(SearchSource.Media), searchSourcesIn(setOf(Manifest.permission.READ_MEDIA_AUDIO)))
    }

    @Test fun `a request cut short speaks for no source, and none ever speaks for all files`() {
        assertEquals(emptyList<SearchSource>(), searchSourcesIn(emptySet()))
        val every = SearchSource.entries.flatMap { it.permissions.asList() }.toSet()
        assertFalse(SearchSource.AllFiles in searchSourcesIn(every))
    }

    @Test fun `backing out of the first prompt answers for no source`() {
        val backedOut = mapOf(Manifest.permission.READ_CONTACTS to false, Manifest.permission.READ_CALENDAR to false)
        assertEquals(emptyList<SearchSource>(), searchSourcesAnswered(backedOut) { false })
        assertEquals(emptyList<SearchSource>(), searchSourcesAnswered(emptyMap()) { true })
    }

    @Test fun `a refusal on record answers for its source, and not for one whose prompt never came up`() {
        val result = mapOf(Manifest.permission.READ_CONTACTS to false, Manifest.permission.READ_CALENDAR to false)
        assertEquals(
            listOf(SearchSource.Contacts),
            searchSourcesAnswered(result) { it == Manifest.permission.READ_CONTACTS },
        )
    }

    @Test fun `an allowed source is answered for`() {
        val result = mapOf(Manifest.permission.READ_CONTACTS to true, Manifest.permission.READ_CALENDAR to false)
        assertEquals(listOf(SearchSource.Contacts), searchSourcesAnswered(result) { false })
    }

    @Test fun `lists are said with and before the last part and no comma there`() {
        assertEquals("", inWords(emptyList()))
        assertEquals("contacts", inWords(listOf("contacts")))
        assertEquals("contacts and calendar", inWords(listOf("contacts", "calendar")))
        assertEquals("contacts, calendar and files", inWords(listOf("contacts", "calendar", "files")))
    }

    @Test fun `the sheet names everything it asks for`() {
        assertEquals("Search contacts, calendar and files too?", full.title())
        assertEquals(
            "Search always finds apps. Allow this and it also finds people, calendar events and your files. " +
                "Everything is read on this phone and never leaves it.",
            full.finds(),
        )
        assertEquals(
            "Android asks about contacts and calendar, then Settings opens for files: " +
                "turn on all files access there and come back.",
            full.steps(),
        )
    }

    @Test fun `with all files already on, the sheet speaks only of Android's prompts`() {
        assertEquals("Search contacts and calendar too?", dialogsOnly.title())
        assertEquals(
            "Search always finds apps. Allow this and it also finds people and calendar events. " +
                "Everything is read on this phone and never leaves it.",
            dialogsOnly.finds(),
        )
        assertEquals("Android asks about contacts and calendar.", dialogsOnly.steps())
    }

    @Test fun `with only all files to ask for, the sheet never mentions Android's prompts`() {
        assertEquals("Search files too?", filesOnly.title())
        assertEquals(
            "Search always finds apps. Allow this and it also finds your files. " +
                "Everything is read on this phone and never leaves it.",
            filesOnly.finds(),
        )
        assertEquals("Settings opens for files: turn on all files access there and come back.", filesOnly.steps())
        assertFalse("Android asks" in filesOnly.steps())
    }

    @Test fun `a single prompt is named on its own`() {
        val calendar = SearchAccessPlan(listOf(SearchSource.Calendar), allFiles = true)
        assertEquals("Search calendar and files too?", calendar.title())
        assertEquals(
            "Android asks about calendar, then Settings opens for files: turn on all files access there and come back.",
            calendar.steps(),
        )
        assertEquals("Android asks about contacts.", SearchAccessPlan(listOf(SearchSource.Contacts), allFiles = false).steps())
    }
}
