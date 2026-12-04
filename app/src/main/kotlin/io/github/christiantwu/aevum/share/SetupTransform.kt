package io.github.christiantwu.aevum.share

import io.github.christiantwu.aevum.data.AppItem
import io.github.christiantwu.aevum.data.Categories
import io.github.christiantwu.aevum.data.FeedState
import io.github.christiantwu.aevum.data.FolderItem
import io.github.christiantwu.aevum.data.HomeItem
import io.github.christiantwu.aevum.data.HomeLayout
import io.github.christiantwu.aevum.data.PLACEHOLDER_WIDGET_ID
import io.github.christiantwu.aevum.data.WidgetItem
import io.github.christiantwu.aevum.data.pinnedKeys
import io.github.christiantwu.aevum.data.withoutPins

// The other Aevum app's setup, made ready to be this one's. Pure, so the rules can be tested.

/**
 * The other app's home screen for this one. This app's own icons go: each app hides itself, so
 * they would be invisible occupied cells. So do shortcuts pinned there (a website added from a
 * browser): one is pinned to the home app that was asked, and no other may open it. One already
 * on this app's home screen is pinned here as well, and stays. A widget
 * belongs to the app that hosts it, so widgets keep their place and size but arrive as
 * placeholders to add again, except a widget already bound here as the same item, from the same
 * provider and profile, which keeps its binding.
 */
internal fun HomeLayout.forCopyInto(packageName: String, current: HomeLayout): HomeLayout {
    fun own(app: AppItem) = app.appKey.startsWith("$packageName/")
    val bound = current.desktop.mapNotNull { it.item as? WidgetItem }
        .filter { it.appWidgetId > PLACEHOLDER_WIDGET_ID }
        .associateBy { it.id }
    fun strip(item: HomeItem): HomeItem? = when (item) {
        is AppItem -> item.takeUnless(::own)
        is FolderItem -> item.copy(apps = item.apps.filterNot(::own))
        is WidgetItem -> {
            val here = bound[item.id]?.takeIf { it.provider == item.provider && it.userSerial == item.userSerial }
            item.copy(appWidgetId = here?.appWidgetId ?: PLACEHOLDER_WIDGET_ID)
        }
    }
    return copy(
        desktop = desktop.mapNotNull { placed -> strip(placed.item)?.let { placed.copy(item = it) } },
        dock = dock.mapNotNull(::strip),
    ).withoutPins(held = current.pinnedKeys).normalized()
}

/** The other app's categories, without this app's own entries (in any profile), and without categories left empty. */
internal fun Categories.withoutAppsOf(packageName: String): Categories {
    fun own(key: String) = key.startsWith("$packageName/")
    return copy(
        list = list.map { it.copy(apps = it.apps.filterNot(::own).toSet()) }.filter { it.apps.isNotEmpty() },
        seen = seen.filterNot(::own).toSet(),
    )
}

/**
 * The other app's feeds for this one. The stories come along but not the article cache, so the
 * sources forget their validators and the next refresh fetches each feed whole once. Stack widgets
 * are treated as on the home screen.
 */
internal fun FeedState.forCopy(current: FeedState): FeedState {
    val bound = current.stack.filter { it.appWidgetId > PLACEHOLDER_WIDGET_ID }.associateBy { it.id }
    return copy(
        sources = sources.map { it.copy(etag = null, lastModified = null, error = null) },
        stack = stack.map { widget ->
            val here = bound[widget.id]?.takeIf { it.provider == widget.provider && it.userSerial == widget.userSerial }
            widget.copy(appWidgetId = here?.appWidgetId ?: PLACEHOLDER_WIDGET_ID)
        },
        lastRefresh = 0,
        refreshing = false,
    )
}

/** How many widgets bound here copying the other app's setup would remove: those it has no place for. */
internal fun widgetsRemovedByCopy(
    packageName: String,
    current: HomeLayout,
    incoming: HomeLayout,
    currentFeed: FeedState,
    incomingFeed: FeedState?,
): Int {
    val home = current.widgetIds - incoming.forCopyInto(packageName, current).widgetIds
    val ownStack = currentFeed.stack.map { it.appWidgetId }.filter { it > PLACEHOLDER_WIDGET_ID }.toSet()
    val keptStack = (incomingFeed ?: FeedState()).forCopy(currentFeed).stack.map { it.appWidgetId }.toSet()
    return home.size + (ownStack - keptStack).size
}
