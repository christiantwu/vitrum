package io.github.christiantwu.aevum.data

// A pinned shortcut: something another app asked to have on the home screen, such as a website from
// a browser's "Add to Home screen". It sits on the home screen as an app does (an AppItem, so it
// can go in the dock or a folder), and is told apart only by its key. Plain strings and layouts, no
// Android in here, so all of it is tested directly.

/**
 * What follows the package in a pinned shortcut's key, where an app's key has its activity. A
 * class name cannot hold a colon, so no app's key can be taken for a shortcut's.
 */
private const val PIN_MARK = "shortcut:"

/** Which shortcut a key names: [id] is the publishing app's own name for it, in [packageName] and the profile [userSerial]. */
data class PinnedRef(val packageName: String, val id: String, val userSerial: Long)

/**
 * The key of a pinned shortcut, in the shape of an app's ("package/…#serial"), so whatever drops an
 * uninstalled package's icons drops its shortcuts with them.
 */
fun pinnedKey(packageName: String, id: String, userSerial: Long): String = "$packageName/$PIN_MARK$id#$userSerial"

/**
 * The shortcut [key] names, or null if it is an app's key. An id is whatever its app made it (a
 * browser uses the page's address), so it is read between the first slash and the last hash.
 */
fun pinnedRef(key: String): PinnedRef? {
    val slash = key.indexOf('/')
    val hash = key.lastIndexOf('#')
    if (slash <= 0 || hash < slash || !key.startsWith(PIN_MARK, slash + 1)) return null
    val serial = key.substring(hash + 1).toLongOrNull() ?: return null
    return PinnedRef(key.substring(0, slash), key.substring(slash + 1 + PIN_MARK.length, hash), serial)
}

fun isPinnedKey(key: String): Boolean = pinnedRef(key) != null

private fun HomeLayout.appKeys(): Sequence<String> =
    (desktop.asSequence().map { it.item } + dock.asSequence()).flatMap { item ->
        when (item) {
            is AppItem -> sequenceOf(item.appKey)
            is FolderItem -> item.apps.asSequence().map { it.appKey }
            is WidgetItem -> emptySequence()
        }
    }

/** The key of every pinned shortcut on the home screen, in the dock or in a folder. */
val HomeLayout.pinnedKeys: Set<String> get() = appKeys().filter(::isPinnedKey).toSet()

/** Whether [key] is anywhere on the home screen. */
fun HomeLayout.holdsApp(key: String): Boolean = appKeys().any { it == key }

/** The layout without the pinned shortcuts [gone] picks out. */
private fun HomeLayout.withoutPins(gone: (String) -> Boolean): HomeLayout {
    fun drop(app: AppItem) = isPinnedKey(app.appKey) && gone(app.appKey)
    fun strip(item: HomeItem): HomeItem? = when (item) {
        is AppItem -> item.takeUnless(::drop)
        is FolderItem -> item.copy(apps = item.apps.filterNot(::drop))
        is WidgetItem -> item
    }
    val stripped = copy(
        desktop = desktop.mapNotNull { placed -> strip(placed.item)?.let { placed.copy(item = it) } },
        dock = dock.mapNotNull(::strip),
    )
    return if (stripped == this) this else stripped.normalized()
}

/**
 * The layout without the pinned shortcuts Android no longer has: their app's data was cleared, or
 * the app took them back. Left in place each would be an empty cell nothing can be put on. Only
 * the profiles in [knownSerials] are judged, those whose shortcuts could be read just now: a
 * locked profile says nothing about what is in it. Nor are those whose app is not among
 * [installed] (package and profile): one restored from a backup before its app is installed again
 * stays, as that app's own icon does, and Android has it again once the app is back.
 */
fun HomeLayout.withoutMissingPins(present: Set<String>, knownSerials: Set<Long>, installed: Set<Pair<String, Long>>): HomeLayout =
    withoutPins { key ->
        val ref = pinnedRef(key)
        key !in present && ref != null && ref.userSerial in knownSerials && (ref.packageName to ref.userSerial) in installed
    }

/**
 * The apps (package and profile) whose being installed decides whether [withoutMissingPins] drops
 * a shortcut: those of the shortcuts not [present] in a profile in [knownSerials]. Not the
 * [settling] ones, installed only just now, whose shortcuts Android may not have restored yet: a
 * shortcut dropped then would be pinned again a moment later with no place to go.
 */
fun HomeLayout.missingPinOwners(present: Set<String>, knownSerials: Set<Long>, settling: Set<Pair<String, Long>>): Set<Pair<String, Long>> =
    pinnedKeys.asSequence()
        .filter { it !in present }
        .mapNotNull(::pinnedRef)
        .filter { it.userSerial in knownSerials }
        .map { it.packageName to it.userSerial }
        .filterTo(HashSet()) { it !in settling }

/**
 * The layout without any pinned shortcut but those in [held]. A shortcut is pinned to the one home
 * app that was asked to hold it and no other may open it, so none can be copied to another but one
 * that home app holds already: Android keeps a pin for each home app, under the same key.
 */
fun HomeLayout.withoutPins(held: Set<String> = emptySet()): HomeLayout = withoutPins { it !in held }

/**
 * What to tell Android after pinned shortcuts left the home screen. Android keeps one list of
 * pinned shortcuts for each app and profile, replaced whole, so for each one that lost any of
 * [removed] this gives the ids still on the home screen ([remaining] is every pinned key still
 * there).
 */
fun pinsToKeep(removed: Set<String>, remaining: Set<String>): Map<Pair<String, Long>, List<String>> {
    val kept = remaining.mapNotNull(::pinnedRef).groupBy({ it.packageName to it.userSerial }, { it.id })
    return removed.mapNotNull(::pinnedRef)
        .map { it.packageName to it.userSerial }
        .distinct()
        .associateWith { kept[it].orEmpty() }
}
