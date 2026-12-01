package io.github.christiantwu.aevum.data

/** What the one-time sheet after setup puts to Android, decided as it opens. */
data class SearchAccessPlan(val dialogs: List<SearchSource>, val allFiles: Boolean) {
    val isEmpty: Boolean get() = dialogs.isEmpty() && !allFiles
}

/**
 * Contacts and calendar where missing and never asked before; All files whenever it is off.
 * Photos and media are never asked for here: All files covers them, and that is two prompts
 * fewer. A source Android has already asked about is left to the chips and Home settings, so
 * nothing refused once is asked again unprompted.
 */
internal fun searchAccessPlan(permissions: SpotlightPermissions, asked: (SearchSource) -> Boolean) =
    SearchAccessPlan(
        dialogs = listOf(SearchSource.Contacts, SearchSource.Calendar).filter { !permissions.has(it) && !asked(it) },
        allFiles = !permissions.allFiles,
    )

/** The sources a permission result speaks for. */
internal fun searchSourcesIn(permissions: Set<String>): List<SearchSource> =
    SearchSource.entries.filter { source -> source.permissions.any { it in permissions } }

/**
 * The sources Android really answered for in [result]: allowed, or refused with the refusal on
 * record ([refused]: Android would now show its rationale). Backing out of the first of several
 * prompts ends the request with every permission refused, those never shown included; they are
 * left out, so their chip still gets Android's prompt rather than the page in Settings.
 */
internal fun searchSourcesAnswered(result: Map<String, Boolean>, refused: (String) -> Boolean): List<SearchSource> =
    searchSourcesIn(result.keys).filter { source -> source.permissions.any { result[it] == true || refused(it) } }

/** A list as it is said: "a", "a and b", "a, b and c". */
internal fun inWords(parts: List<String>): String = when (parts.size) {
    0 -> ""
    1 -> parts[0]
    else -> parts.dropLast(1).joinToString(", ") + " and " + parts.last()
}

/** Everything the plan asks for, in the order the sheet names it. */
private val SearchAccessPlan.sources: List<SearchSource>
    get() = if (allFiles) dialogs + SearchSource.AllFiles else dialogs

/** What the sheet calls a source. */
private val SearchSource.word: String
    get() = when (this) {
        SearchSource.Contacts -> "contacts"
        SearchSource.Calendar -> "calendar"
        SearchSource.Media -> "photos"
        SearchSource.AllFiles -> "files"
    }

/** What search finds in a source. */
private val SearchSource.found: String
    get() = when (this) {
        SearchSource.Contacts -> "people"
        SearchSource.Calendar -> "calendar events"
        SearchSource.Media -> "your photos"
        SearchSource.AllFiles -> "your files"
    }

/** The sheet's question. */
internal fun SearchAccessPlan.title(): String = "Search ${inWords(sources.map { it.word })} too?"

/** What allowing it adds to search, and that none of it leaves the phone. */
internal fun SearchAccessPlan.finds(): String =
    "Search always finds apps. Allow this and it also finds ${inWords(sources.map { it.found })}. " +
        "Everything is read on this phone and never leaves it."

/** What happens after Allow, so neither Android's prompts nor a page of Settings comes as a surprise. */
internal fun SearchAccessPlan.steps(): String {
    val asks = "Android asks about ${inWords(dialogs.map { it.word })}"
    val settings = "Settings opens for files: turn on all files access there and come back."
    return when {
        dialogs.isEmpty() -> if (allFiles) settings else ""
        allFiles -> "$asks, then $settings"
        else -> "$asks."
    }
}
