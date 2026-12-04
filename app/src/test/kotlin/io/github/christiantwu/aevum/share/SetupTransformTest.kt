package io.github.christiantwu.aevum.share

import io.github.christiantwu.aevum.data.AppCategory
import io.github.christiantwu.aevum.data.AppItem
import io.github.christiantwu.aevum.data.Categories
import io.github.christiantwu.aevum.data.FeedItem
import io.github.christiantwu.aevum.data.FeedSource
import io.github.christiantwu.aevum.data.FeedState
import io.github.christiantwu.aevum.data.FolderItem
import io.github.christiantwu.aevum.data.HomeItem
import io.github.christiantwu.aevum.data.HomeLayout
import io.github.christiantwu.aevum.data.PLACEHOLDER_WIDGET_ID
import io.github.christiantwu.aevum.data.Placed
import io.github.christiantwu.aevum.data.SEARCH_ACCESS_OFFERED
import io.github.christiantwu.aevum.data.SETUP_OFFER_DONE
import io.github.christiantwu.aevum.data.StackWidget
import io.github.christiantwu.aevum.data.WidgetItem
import io.github.christiantwu.aevum.data.mergeLaunchLogs
import io.github.christiantwu.aevum.data.pinnedKey
import io.github.christiantwu.aevum.data.pinnedKeys
import io.github.christiantwu.aevum.icons.IconTheme
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class SetupTransformTest {
    private val material = "io.github.christiantwu.aevum"
    private val glass = "io.github.christiantwu.vitrum"
    private val glassKey = "$glass/io.github.christiantwu.aevum.MainActivity#0"
    private val glassWorkKey = "$glass/io.github.christiantwu.aevum.MainActivity#10"
    private val materialKey = "$material/.MainActivity#0"
    private val maps = "com.google.android.apps.maps/com.google.android.maps.MapsActivity#0"
    private val clock = "com.google.android.deskclock/.DeskClock#0"

    private fun widget(id: Long, appWidgetId: Int, provider: String = "com.example/.Clock", user: Long = 0) =
        WidgetItem(id, appWidgetId, provider, user, spanX = 2, spanY = 2, insetLeft = 1, insetTop = 0, insetRight = 2, insetBottom = 3)

    private fun HomeLayout.appKeys(): List<String> =
        (desktop.map { it.item } + dock).flatMap { if (it is FolderItem) it.apps else listOf(it) }.filterIsInstance<AppItem>().map { it.appKey }

    @Test fun `shortcuts pinned in the other app do not come along`() {
        val site = pinnedKey("org.mozilla.firefox", "https://news.example/", 0)
        val theirs = HomeLayout(
            desktop = listOf(
                Placed(AppItem(1, maps), 0, 0, 0),
                Placed(AppItem(2, site), 0, 1, 0),
                Placed(FolderItem(3, "Tools", listOf(AppItem(4, clock), AppItem(5, site))), 0, 2, 0),
            ),
            dock = listOf(AppItem(6, site)),
            nextId = 7,
        )
        assertEquals(listOf(maps, clock), theirs.forCopyInto(glass, HomeLayout()).appKeys())
    }

    @Test fun `a shortcut pinned here as well keeps its place in the copy, and the rest go`() {
        val news = pinnedKey("org.mozilla.firefox", "https://news.example/", 0)
        val mail = pinnedKey("org.mozilla.firefox", "https://mail.example/", 0)
        val workNews = pinnedKey("org.mozilla.firefox", "https://news.example/", 10)
        val here = HomeLayout(desktop = listOf(Placed(AppItem(1, news), 0, 3, 3), Placed(AppItem(2, clock), 0, 0, 0)), nextId = 3)
        val theirs = HomeLayout(
            desktop = listOf(
                Placed(AppItem(1, maps), 0, 0, 0),
                Placed(AppItem(2, news), 0, 1, 0),
                Placed(FolderItem(3, "Sites", listOf(AppItem(4, mail), AppItem(5, workNews), AppItem(6, news))), 0, 2, 0),
            ),
            dock = listOf(AppItem(7, mail)),
            nextId = 8,
        )
        val copied = theirs.forCopyInto(glass, here)
        assertEquals(listOf(maps, news, news), copied.appKeys())
        assertEquals(setOf(news), copied.pinnedKeys)
        assertTrue(copied.dock.isEmpty())
        // What leaves the home screen is given back to Android; the one kept is not among it.
        assertTrue((here.pinnedKeys - copied.pinnedKeys).isEmpty())
    }

    @Test fun `this app's own icons leave the home screen, dock and folders, in every profile`() {
        val layout = HomeLayout(
            desktop = listOf(
                Placed(AppItem(1, glassKey), 0, 0, 0),
                Placed(AppItem(2, maps), 0, 1, 0),
                Placed(FolderItem(3, "Tools", listOf(AppItem(4, glassWorkKey), AppItem(5, clock))), 0, 2, 0),
                Placed(AppItem(6, materialKey), 0, 3, 0),
            ),
            dock = listOf(AppItem(7, glassKey), AppItem(8, clock)),
            nextId = 9,
        )
        val copied = layout.forCopyInto(glass, HomeLayout())
        assertFalse(copied.appKeys().any { it.startsWith("$glass/") })
        // The other Aevum app is just another app here.
        assertTrue(maps in copied.appKeys() && materialKey in copied.appKeys())
        // A folder left with one app becomes that app.
        assertEquals(AppItem(5, clock), copied.desktop.single { it.col == 2 }.item)
        assertEquals(listOf<HomeItem>(AppItem(8, clock)), copied.dock)
    }

    @Test fun `an app whose package name starts with this app's is not taken for this app`() {
        val lookalikeKey = "$material.preview/.Main#0"
        val layout = HomeLayout(desktop = listOf(Placed(AppItem(1, lookalikeKey), 0, 0, 0), Placed(AppItem(2, materialKey), 0, 1, 0)), nextId = 3)
        assertEquals(listOf(lookalikeKey), layout.forCopyInto(material, HomeLayout()).appKeys())
    }

    @Test fun `widgets keep their place and size but arrive unbound`() {
        val clockWidget = widget(10, appWidgetId = 57)
        val layout = HomeLayout(desktop = listOf(Placed(AppItem(1, maps), 0, 0, 0), Placed(clockWidget, 1, 0, 2)), nextId = 11)
        val copied = layout.forCopyInto(glass, HomeLayout())
        assertEquals(Placed(clockWidget.copy(appWidgetId = PLACEHOLDER_WIDGET_ID), 1, 0, 2), copied.desktop.single { it.item is WidgetItem })
        assertTrue(copied.widgetIds.isEmpty())
    }

    @Test fun `a widget already bound here as the same item keeps its binding, and only the others are counted as lost`() {
        val incoming = HomeLayout(desktop = listOf(Placed(widget(10, 57), 0, 0, 0), Placed(widget(11, 58), 0, 2, 0)), nextId = 12)
        val current = HomeLayout(
            desktop = listOf(
                Placed(widget(10, 301), 0, 0, 0),
                Placed(widget(11, 302, provider = "com.other/.Weather"), 0, 2, 0),
                Placed(widget(12, 303), 0, 0, 2),
            ),
            nextId = 13,
        )
        // 10 keeps its binding; 11 is another provider's widget here, and 12 is not in the copy.
        assertEquals(setOf(301), incoming.forCopyInto(material, current).widgetIds)
        assertEquals(2, widgetsRemovedByCopy(material, current, incoming, FeedState(), null))
    }

    @Test fun `copying a setup back to where it came from loses no widget`() {
        val aevum = HomeLayout(desktop = listOf(Placed(widget(10, 301), 0, 0, 0), Placed(AppItem(1, glassKey), 0, 0, 3)), nextId = 11)
        val aevumFeed = FeedState(stack = listOf(StackWidget(4, 77, "com.example/.Clock", 0, 180)))
        val inGlass = aevum.forCopyInto(glass, HomeLayout())
        val feedInGlass = aevumFeed.forCopy(FeedState())
        assertEquals(0, widgetsRemovedByCopy(material, aevum, inGlass, aevumFeed, feedInGlass))
        assertEquals(aevum.widgetIds, inGlass.forCopyInto(material, aevum).widgetIds)
        assertEquals(aevumFeed.stack, feedInGlass.forCopy(aevumFeed).stack)
    }

    @Test fun `placeholders have no widget id to give back`() {
        val layout = HomeLayout(desktop = listOf(Placed(widget(1, PLACEHOLDER_WIDGET_ID), 0, 0, 0), Placed(widget(2, 42), 0, 0, 2)), nextId = 3)
        assertEquals(setOf(42), layout.widgetIds)
    }

    @Test fun `feeds come with their stories but forget their validators`() {
        val state = FeedState(
            sources = listOf(FeedSource(1, "LWN", "https://lwn.net/headlines/rss", etag = "\"abc\"", lastModified = "Tue", error = "Error 500")),
            items = listOf(FeedItem(1, "a", "Title", "https://lwn.net/a", "", null, 1000, read = true)),
            stack = listOf(StackWidget(5, 77, "com.example/.Clock", 0, 180)),
            lastRefresh = 12345,
            nextId = 6,
            refreshing = true,
        )
        val copied = state.forCopy(FeedState())
        assertEquals(listOf(FeedSource(1, "LWN", "https://lwn.net/headlines/rss")), copied.sources)
        assertEquals(state.items, copied.items)
        assertEquals(listOf(StackWidget(5, PLACEHOLDER_WIDGET_ID, "com.example/.Clock", 0, 180)), copied.stack)
        assertEquals(0L, copied.lastRefresh)
        assertEquals(6L, copied.nextId)
        assertFalse(copied.refreshing)
    }

    @Test fun `stack widgets here that the copy has no place for are counted as lost`() {
        val current = FeedState(stack = listOf(StackWidget(5, 77, "com.example/.Clock", 0, 180), StackWidget(6, 78, "com.example/.Notes", 0, 120)))
        val incoming = FeedState(stack = listOf(StackWidget(5, 12, "com.example/.Clock", 0, 200)))
        assertEquals(1, widgetsRemovedByCopy(material, HomeLayout(), HomeLayout(), current, incoming))
        assertEquals(2, widgetsRemovedByCopy(material, HomeLayout(), HomeLayout(), current, null))
    }

    @Test fun `categories lose this app's own entries and any category left empty`() {
        val categories = Categories(
            listOf(AppCategory(1, "Tools", setOf(glassKey, clock)), AppCategory(2, "Launchers", setOf(glassKey, glassWorkKey))),
            3,
            true,
            2,
            setOf(glassKey, glassWorkKey, clock),
        )
        val copied = categories.withoutAppsOf(glass)
        assertEquals(listOf(AppCategory(1, "Tools", setOf(clock))), copied.list)
        assertEquals(setOf(clock), copied.seen)
        assertEquals(3L, copied.nextId)
        assertTrue(copied.seeded)
    }

    @Test fun `what each app has asked and offered stays with it, and settings are served`() {
        assertTrue(SetupContract.neverCopy(SEARCH_ACCESS_OFFERED))
        assertTrue(SetupContract.neverCopy(SETUP_OFFER_DONE))
        assertTrue(SetupContract.neverCopy("asked_Contacts"))
        assertTrue(SetupContract.neverCopy("search_sources_hint_hidden"))
        assertFalse(SetupContract.neverCopy("icon_shape"))
        assertFalse(SetupContract.neverCopy("icon_theme"))
    }

    @Test fun `a saved icon theme is served as it is`() {
        for (theme in IconTheme.entries) {
            val served = SetupContract.servedPrefs(mapOf("icon_theme" to theme.name, "themed_icons" to false), fresh = false)
            assertEquals(theme.name, served["icon_theme"])
        }
    }

    @Test fun `a fresh install with nothing saved serves its icons as their apps drew them`() {
        assertEquals(IconTheme.Off.name, SetupContract.servedPrefs(emptyMap<String, Any>(), fresh = true)["icon_theme"])
    }

    @Test fun `what stays with this app is not served alongside the icon theme`() {
        val served = SetupContract.servedPrefs(mapOf("asked_Contacts" to true, SETUP_OFFER_DONE to true, "icon_shape" to "Circle"), fresh = false)
        assertEquals(setOf("icon_shape", "icon_theme"), served.keys)
    }

    @Test fun `launch logs merge in time order, each line once`() {
        val own = listOf("300,5,home,a#0", "100,1,drawer,b#0", "garbage", "")
        val other = listOf("200,3,search,c#0", "100,1,drawer,b#0", "x,1,home,d#0")
        assertEquals(listOf("100,1,drawer,b#0", "200,3,search,c#0", "300,5,home,a#0"), mergeLaunchLogs(own, other))
    }
}
