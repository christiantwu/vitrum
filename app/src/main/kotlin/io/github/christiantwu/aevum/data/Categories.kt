package io.github.christiantwu.aevum.data

/**
 * One of the user's groups in the launcher's "Categories" arrangement. Its apps are app keys
 * ([AppEntry.key]); they are listed in the launcher's own order (A to Z), not the order added.
 */
data class AppCategory(val id: Long, val name: String, val apps: Set<String>)

/**
 * The user's categories, in the order they are shown. An app is in at most one; an app in none is
 * listed after them all, under "Other". A category whose last app leaves it is dropped, as a
 * folder is. Plain Kotlin with no Android in it, so it has its own tests.
 */
data class Categories(
    val list: List<AppCategory> = emptyList(),
    val nextId: Long = 1,
    /** Whether the starting set ([suggested]) has been offered; it is only ever offered once. */
    val seeded: Boolean = false,
    /** How the starting set was made; below [SEED_VERSION] it came from an older, poorer rule. */
    val seedVersion: Int = 0,
    /**
     * Every app Aevum has already filed or left unfiled on purpose. A new app (one not in here) is
     * filed by itself; one the user has moved, or taken out of a category, is never filed again.
     */
    val seen: Set<String> = emptySet(),
) {
    fun of(key: String): AppCategory? = list.firstOrNull { key in it.apps }

    fun byId(id: Long): AppCategory? = list.firstOrNull { it.id == id }

    fun named(name: String): AppCategory? = list.firstOrNull { it.name.equals(name.trim(), ignoreCase = true) }

    /** [key] into category [id] and out of any other; a null [id] takes it out of all of them. */
    fun withApp(key: String, id: Long?): Categories {
        if (id != null && byId(id) == null) return this
        if (of(key)?.id == id) return this
        val list = list.mapNotNull { c ->
            when {
                c.id == id -> c.copy(apps = c.apps + key)
                key in c.apps -> c.copy(apps = c.apps - key).takeIf { it.apps.isNotEmpty() }
                else -> c
            }
        }
        return copy(list = list)
    }

    /**
     * A new category called [name], at the end, holding [key]. A category that already has that
     * name (in any case) is used instead, so there are never two of one name.
     */
    fun withNew(name: String, key: String): Categories {
        val clean = clean(name) ?: return this
        named(clean)?.let { return withApp(key, it.id) }
        return copy(list = list + AppCategory(nextId, clean, emptySet()), nextId = nextId + 1).withApp(key, nextId)
    }

    /** Renaming onto another category's name merges the two, in the other one's place. */
    fun withRenamed(id: Long, name: String): Categories {
        val clean = clean(name) ?: return this
        val category = byId(id) ?: return this
        val other = named(clean)?.takeIf { it.id != id }
        val list = if (other == null) {
            list.map { if (it.id == id) it.copy(name = clean) else it }
        } else {
            list.mapNotNull {
                when (it.id) {
                    id -> null
                    other.id -> it.copy(apps = it.apps + category.apps)
                    else -> it
                }
            }
        }
        return if (list == this.list) this else copy(list = list)
    }

    /** Deleting a category only ungroups its apps; they go back to "Other". */
    fun withRemoved(id: Long): Categories =
        if (byId(id) == null) this else copy(list = list.filterNot { it.id == id })

    /** One place earlier ([by] < 0) or later; past either end it stays where it is. */
    fun withMoved(id: Long, by: Int): Categories {
        val from = list.indexOfFirst { it.id == id }
        if (from < 0) return this
        val to = (from + by).coerceIn(0, list.lastIndex)
        if (to == from) return this
        val list = list.toMutableList().apply { add(to, removeAt(from)) }
        return copy(list = list)
    }

    /**
     * An uninstalled app leaves its category (keys are "package/activity#profile"), and is
     * forgotten, so installing it again files it again.
     */
    fun withoutPackage(packageName: String, userSerial: Long): Categories {
        fun gone(key: String) = key.startsWith("$packageName/") && key.endsWith("#$userSerial")
        if (list.none { c -> c.apps.any(::gone) } && seen.none(::gone)) return this
        return copy(
            list = list.mapNotNull { c -> c.copy(apps = c.apps.filterNot(::gone).toSet()).takeIf { it.apps.isNotEmpty() } },
            seen = seen.filterNot(::gone).toSet(),
        )
    }

    /**
     * Files apps that are new since the last look, given as (key, starting category name or null).
     * Each joins the category of that name if there is one; new apps that share a name with no
     * category yet make one when there are two or more of them. Apps already seen are left alone.
     */
    fun withNewApps(classified: List<Pair<String, String?>>): Categories {
        val fresh = classified.filter { (key, _) -> key !in seen && of(key) == null }
        if (fresh.isEmpty()) return this
        var next = this
        fresh.groupBy({ it.second }, { it.first }).forEach { (name, keys) ->
            if (name == null) return@forEach
            val into = next.named(name)
            next = when {
                into != null -> keys.fold(next) { acc, key -> acc.withApp(key, into.id) }
                keys.size >= 2 -> keys.drop(1).fold(next.withNew(name, keys.first())) { acc, key -> acc.withApp(key, acc.named(name)!!.id) }
                else -> next
            }
        }
        return next.copy(seen = seen + fresh.map { it.first })
    }

    /**
     * [apps], kept in the order given, cut into the categories in the user's order, then the rest
     * under null. A category none of [apps] is in (another profile's, say) is left out.
     */
    fun <T> group(apps: List<T>, key: (T) -> String): List<Pair<AppCategory?, List<T>>> {
        val owner = HashMap<String, Long>()
        list.forEach { c -> c.apps.forEach { owner[it] = c.id } }
        val runs = apps.groupBy { owner[key(it)] }
        return list.mapNotNull { c -> runs[c.id]?.let { c to it } } + listOfNotNull(runs[null]?.let { null to it })
    }

    /**
     * The starting set made again from [declared], for a list whose starting set came from an
     * older, wrong rule. Categories with a starting name are rebuilt; the user's own categories,
     * and the apps in them, are left as they are, after the rebuilt ones.
     */
    fun reseeded(classified: List<Pair<String, String?>>): Categories {
        val own = list.filter { it.name !in STARTING_NAMES }
        val taken = own.flatMapTo(HashSet()) { it.apps }
        var next = nextId
        val fresh = suggested(classified.filter { (key, _) -> key !in taken }).list.map { it.copy(id = next++) }
        return Categories(fresh + own, next, seeded = true, seedVersion = SEED_VERSION, seen = seen + classified.map { it.first })
    }

    companion object {
        const val MAX_NAME = 24

        /**
         * 3: from what the phone can tell about each app ([AppClassifier]): well-known apps, their
         * own declared category, what they handle, and their names. 2 used the declared category
         * alone, which most apps never set; 1 also believed installers.
         */
        const val SEED_VERSION = 3

        private fun clean(name: String): String? = name.trim().replace(Regex("\\s+"), " ").take(MAX_NAME).trim().ifEmpty { null }

        /** Names Aevum itself has ever given a starting category; anything else is the user's. */
        val STARTING_NAMES: Set<String> = AppKind.entries.map { it.label }.toSet() +
            setOf("Games", "Music & audio", "Video", "Photos", "Social", "News", "Maps", "Productivity", "Accessibility")

        /**
         * A starting set from apps sorted by [AppClassifier], given as (key, category name or null):
         * one category for each name two or more apps share, the largest first. The rest, and
         * apps that fit nowhere, start under "Other".
         */
        fun suggested(classified: List<Pair<String, String?>>): Categories {
            val order = AppKind.entries.map { it.label }
            val runs = classified
                .filter { (_, name) -> name != null }
                .groupBy({ it.second!! }, { it.first })
                .filterValues { it.size >= 2 }
                .entries
                .sortedWith(
                    compareByDescending<Map.Entry<String, List<String>>> { it.value.size }
                        .thenBy { order.indexOf(it.key).let { i -> if (i < 0) Int.MAX_VALUE else i } }
                        .thenBy { it.key },
                )
            val list = runs.mapIndexed { i, (name, keys) -> AppCategory(i + 1L, name, keys.toSet()) }
            return Categories(list, nextId = list.size + 1L, seeded = true, seedVersion = SEED_VERSION, seen = classified.map { it.first }.toSet())
        }
    }
}
