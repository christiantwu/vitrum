package io.github.christiantwu.aevum.data

import android.Manifest
import android.content.pm.PackageManager
import android.content.Context
import android.util.AtomicFile
import android.util.Log
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.async
import kotlinx.coroutines.awaitAll
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import org.json.JSONArray
import org.json.JSONObject
import java.io.ByteArrayOutputStream
import java.io.File
import java.net.HttpURLConnection
import java.net.URL
import io.github.christiantwu.aevum.R
import io.github.christiantwu.aevum.share.forCopy

data class FeedSource(
    val id: Long,
    val title: String,
    val url: String,
    val enabled: Boolean = true,
    val etag: String? = null,
    val lastModified: String? = null,
    /** Why the last refresh of this source failed, if it did. */
    val error: String? = null,
)

data class FeedItem(
    val sourceId: Long,
    val id: String,
    val title: String,
    val link: String,
    val summary: String,
    val image: String?,
    val published: Long,
    val read: Boolean = false,
) {
    val key: String get() = "$sourceId|$id"
}

/** A widget in the left page's stack: full width, with a height of its own. */
data class StackWidget(val id: Long, val appWidgetId: Int, val provider: String, val userSerial: Long, val heightDp: Int)

data class FeedState(
    val sources: List<FeedSource> = emptyList(),
    /** Newest first. */
    val items: List<FeedItem> = emptyList(),
    val stack: List<StackWidget> = emptyList(),
    val lastRefresh: Long = 0,
    val nextId: Long = 1,
    val refreshing: Boolean = false,
)

class SuggestedSource(val title: String, val url: String, val about: String)

/** What opening a story gives: the article, or why not, with whatever the feed itself had. */
sealed interface ArticleResult {
    data class Ready(val article: Article) : ArticleResult
    data class Failed(val reason: String, val fallback: Article?) : ArticleResult
}

/**
 * The left page's content: which feeds the user follows, the articles fetched from them, and the
 * stack of widgets above. Feeds are fetched straight from their publishers, only while the page
 * is being looked at (or on a pull to refresh); nothing runs in the background and no third
 * party sits in between.
 */
class FeedStore(private val context: Context, repo: AppRepository, private val widgets: Widgets) {
    /**
     * Whether Aevum may use the network at all. Some systems (GrapheneOS) let the user switch it
     * off per app, and an app that gains network access in an update starts with it off there.
     */
    fun networkAllowed(): Boolean =
        context.checkSelfPermission(Manifest.permission.INTERNET) == PackageManager.PERMISSION_GRANTED

    private val file = AtomicFile(File(context.filesDir, "feed.json"))

    /** Aevum or Vitrum: each app names itself, in its messages (whose settings to look in) and to the servers it fetches from. */
    private val appName = context.getString(R.string.app_name)
    private val noNetwork = "$appName isn't allowed to use the network. Allow it above, then try again."
    private val userAgent = "$appName feed reader (Android)"

    /** Each story's HTML, from its feed or its page, so it opens instantly and offline. */
    private val articles = File(context.cacheDir, "articles")

    private fun articleFile(key: String): File {
        val hash = java.security.MessageDigest.getInstance("SHA-1").digest(key.toByteArray()).joinToString("") { "%02x".format(it) }
        return File(articles, "$hash.html")
    }
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Default)
    private val writer = Dispatchers.IO.limitedParallelism(1)
    private val lock = Any()

    private val _state = MutableStateFlow(runCatching { decode(String(file.readFully())) }.getOrDefault(FeedState()))
    val state: StateFlow<FeedState> = _state

    init {
        scope.launch {
            repo.removed.collect { (packageName, serial) ->
                change { state ->
                    val kept = state.stack.filterNot { it.provider.startsWith("$packageName/") && it.userSerial == serial }
                    if (kept.size == state.stack.size) state else state.copy(stack = kept)
                }
            }
        }
    }

    /** Counts setup copies taken (under [lock]): a refresh begun before one throws its results away. */
    private var adoptions = 0

    /**
     * Replaces everything with the other Aevum app's feeds (setup copy). Stack widgets bound here as
     * the same item keep their binding; the rest arrive as placeholders to add again.
     */
    fun adopt(incoming: FeedState) = change { current ->
        adoptions++
        incoming.forCopy(current)
    }

    private fun change(transform: (FeedState) -> FeedState) {
        val removedWidgets: Set<Int>
        synchronized(lock) {
            val before = _state.value
            val after = transform(before)
            if (after == before) return
            _state.value = after
            removedWidgets = before.stack.mapNotNullTo(HashSet()) { it.appWidgetId.takeIf { id -> id > PLACEHOLDER_WIDGET_ID } } -
                after.stack.mapTo(HashSet()) { it.appWidgetId }
            scope.launch(writer) {
                val stream = file.startWrite()
                runCatching {
                    stream.write(encode(after).toByteArray())
                    file.finishWrite(stream)
                }.onFailure {
                    file.failWrite(stream)
                    Log.w(TAG, "could not save the feed", it)
                }
            }
        }
        removedWidgets.forEach(widgets::delete)
    }

    // -----------------------------------------------------------------------------------------
    // Sources
    // -----------------------------------------------------------------------------------------

    /**
     * Follow whatever [input] points at: a feed address, or a site that advertises one.
     * @return null on success, otherwise a sentence saying what went wrong.
     */
    suspend fun addSource(input: String, titleHint: String? = null): String? = withContext(Dispatchers.IO) {
        if (!networkAllowed()) return@withContext noNetwork
        val address = FeedParser.normalizeInput(input) ?: return@withContext "That does not look like a web address."
        var url = address
        var response = runCatching { fetch(url) }.getOrElse { return@withContext "Could not reach ${hostOf(url)}." }
        if (response.status !in 200..299) return@withContext "${hostOf(url)} answered with error ${response.status}."
        var feed = FeedParser.parse(response.body, response.url)
        if (feed == null) {
            // Not a feed: perhaps a page that links to one.
            val advertised = FeedParser.discover(String(response.body), response.url)
                ?: return@withContext "No feed found at ${hostOf(url)}. Try the address of its RSS or Atom feed."
            url = advertised
            response = runCatching { fetch(url) }.getOrElse { return@withContext "Could not reach ${hostOf(url)}." }
            feed = FeedParser.parse(response.body, response.url)
                ?: return@withContext "${hostOf(url)} links to a feed, but it could not be read."
        }
        val finalUrl = response.url
        val parsed = feed
        var duplicate = false
        var addedId: Long? = null
        change { state ->
            if (state.sources.any { it.url == finalUrl }) {
                duplicate = true
                return@change state
            }
            val source = FeedSource(
                id = state.nextId,
                title = titleHint ?: parsed.title?.takeIf { it.isNotBlank() } ?: hostOf(finalUrl),
                url = finalUrl,
                etag = response.etag,
                lastModified = response.lastModified,
            )
            addedId = source.id
            state.copy(
                sources = state.sources + source,
                items = merge(state.items, source.id, parsed.items, System.currentTimeMillis()),
                nextId = state.nextId + 1,
            )
        }
        if (duplicate) return@withContext "You already follow that."
        addedId?.let { id ->
            val bodies = parsed.items.mapNotNull { item -> item.body?.let { "$id|${item.id}" to it } }.toMap()
            if (bodies.isNotEmpty()) saveBodies(bodies)
        }
        null
    }

    fun removeSource(id: Long) = change { state ->
        state.copy(sources = state.sources.filter { it.id != id }, items = state.items.filter { it.sourceId != id })
    }

    fun setEnabled(id: Long, enabled: Boolean) = change { state ->
        state.copy(sources = state.sources.map { if (it.id == id) it.copy(enabled = enabled) else it })
    }

    fun markRead(item: FeedItem) = change { state ->
        state.copy(items = state.items.map { if (it.key == item.key) it.copy(read = true) else it })
    }

    // -----------------------------------------------------------------------------------------
    // Refreshing
    // -----------------------------------------------------------------------------------------

    /** Refresh every enabled source. Unless [force]d, does nothing if that happened recently. */
    fun refresh(force: Boolean) {
        if (!networkAllowed()) return
        val enabled: List<FeedSource>
        val startedAt: Int
        synchronized(lock) {
            val current = _state.value
            if (current.refreshing || current.sources.none { it.enabled }) return
            if (!force && System.currentTimeMillis() - current.lastRefresh < STALE_AFTER_MS) return
            enabled = current.sources.filter { it.enabled }
            startedAt = adoptions
            _state.value = current.copy(refreshing = true)
        }
        scope.launch(Dispatchers.IO) {
            val results = coroutineScope {
                enabled.map { source -> async { source to runCatching { fetch(source.url, source.etag, source.lastModified) } } }.awaitAll()
            }
            val now = System.currentTimeMillis()
            val bodies = HashMap<String, String>()
            var adopted = false
            change { state ->
                // The sources were replaced by a setup copy while these were being fetched.
                if (adoptions != startedAt) {
                    adopted = true
                    return@change state
                }
                var items = state.items
                val sources = state.sources.map { source ->
                    val result = results.firstOrNull { it.first.id == source.id }?.second ?: return@map source
                    val response = result.getOrNull() ?: return@map source.copy(error = "Could not reach ${hostOf(source.url)}")
                    when {
                        response.status == 304 -> source.copy(error = null)
                        response.status !in 200..299 -> source.copy(error = "Error ${response.status}")
                        else -> {
                            val feed = FeedParser.parse(response.body, response.url)
                                ?: return@map source.copy(error = "Not a feed any more")
                            items = merge(items, source.id, feed.items, now)
                            feed.items.forEach { item -> item.body?.let { bodies["${source.id}|${item.id}"] = it } }
                            source.copy(etag = response.etag, lastModified = response.lastModified, error = null)
                        }
                    }
                }
                state.copy(sources = sources, items = items, lastRefresh = now, refreshing = false)
            }
            if (!adopted) saveBodies(bodies)
        }
    }

    /** Keep the stories' HTML for the reader; forget it for stories that have left the feed. */
    private fun saveBodies(bodies: Map<String, String>) {
        runCatching {
            articles.mkdirs()
            val keys = _state.value.items.mapTo(HashSet()) { it.key }
            for ((key, html) in bodies) {
                if (key !in keys) continue
                val file = articleFile(key)
                // A page already fetched for a teaser is better than the teaser: keep it.
                if (file.exists() && file.length() > html.length) continue
                file.writeText(html)
            }
            val wanted = keys.mapTo(HashSet()) { articleFile(it).name }
            articles.listFiles()?.filter { it.name !in wanted }?.forEach { it.delete() }
        }.onFailure { Log.w(TAG, "could not keep article text", it) }
    }

    /**
     * The story to read in Aevum. The feed's own copy when it carries the whole story; otherwise
     * the publisher's page, fetched once, with the story picked out of it and kept.
     */
    suspend fun article(item: FeedItem): ArticleResult = withContext(Dispatchers.IO) {
        val file = articleFile(item.key)
        val cached = runCatching { file.takeIf { it.exists() }?.readText() }.getOrNull()
        val fromFeed = cached?.let { ArticleExtractor.fromFragment(it, item.link, item.title) }
        if (fromFeed != null && fromFeed.textLength >= ArticleExtractor.WHOLE_STORY) return@withContext ArticleResult.Ready(fromFeed)
        val teaser = fromFeed?.takeIf { it.blocks.isNotEmpty() }
            ?: item.summary.takeIf { it.isNotBlank() }?.let { Article(listOf(ArticleBlock.Paragraph(listOf(Span(it))))) }
        if (!networkAllowed()) return@withContext ArticleResult.Failed(noNetwork, teaser)
        val response = runCatching { fetch(item.link, accept = PAGE_ACCEPT) }.getOrNull()
            ?: return@withContext ArticleResult.Failed("Could not reach ${hostOf(item.link)}.", teaser)
        if (response.status !in 200..299) return@withContext ArticleResult.Failed("${hostOf(item.link)} answered with error ${response.status}.", teaser)
        val document = runCatching { org.jsoup.Jsoup.parse(java.io.ByteArrayInputStream(response.body), null, response.url) }.getOrNull()
        val found = document?.let { ArticleExtractor.fromPage(it, item.title) }
        if (found == null || found.first.textLength < (teaser?.textLength ?: 0)) {
            return@withContext ArticleResult.Failed("$appName couldn't find the story on this page.", teaser)
        }
        runCatching {
            articles.mkdirs()
            file.writeText(found.second)
        }
        ArticleResult.Ready(found.first)
    }

    /** Fold freshly fetched items into the cache: keep what is known, add what is new, cap the total. */
    private fun merge(existing: List<FeedItem>, sourceId: Long, parsed: List<ParsedItem>, now: Long): List<FeedItem> {
        val known = existing.filter { it.sourceId == sourceId }.associateBy { it.id }
        val fresh = parsed.map { item ->
            val before = known[item.id]
            FeedItem(
                sourceId = sourceId,
                id = item.id,
                title = item.title,
                link = item.link,
                // "Comments" is all some aggregators put in the description.
                summary = item.summary.takeUnless { it.equals("Comments", ignoreCase = true) || it == item.title } ?: "",
                image = item.image,
                // A feed with no dates gets the moment each item was first seen; never the future.
                published = (item.published ?: before?.published ?: now).coerceAtMost(now),
                read = before?.read ?: false,
            )
        }
            // Some publishers list one story several times under different ids; show it once.
            .distinctBy { it.title }
        val freshIds = fresh.mapTo(HashSet()) { it.id }
        val freshTitles = fresh.mapTo(HashSet()) { it.title }
        val kept = known.values.filter { it.id !in freshIds && it.title !in freshTitles }
        val ofSource = (fresh + kept).sortedByDescending { it.published }.take(PER_SOURCE)
        return (existing.filter { it.sourceId != sourceId } + ofSource).sortedByDescending { it.published }.take(TOTAL)
    }

    // -----------------------------------------------------------------------------------------
    // Widget stack
    // -----------------------------------------------------------------------------------------

    fun addStackWidget(appWidgetId: Int, provider: String, userSerial: Long, heightDp: Int) = change { state ->
        state.copy(
            stack = state.stack + StackWidget(state.nextId, appWidgetId, provider, userSerial, heightDp.coerceIn(MIN_HEIGHT, MAX_HEIGHT)),
            nextId = state.nextId + 1,
        )
    }

    fun removeStackWidget(id: Long) = change { state ->
        state.copy(stack = state.stack.filter { it.id != id })
    }

    fun moveStackWidget(id: Long, by: Int) = change { state ->
        val from = state.stack.indexOfFirst { it.id == id }
        val to = (from + by).coerceIn(0, state.stack.lastIndex)
        if (from < 0 || from == to) return@change state
        state.copy(stack = state.stack.toMutableList().apply { add(to, removeAt(from)) })
    }

    fun resizeStackWidget(id: Long, byDp: Int) = change { state ->
        state.copy(stack = state.stack.map { if (it.id == id) it.copy(heightDp = (it.heightDp + byDp).coerceIn(MIN_HEIGHT, MAX_HEIGHT)) else it })
    }

    // -----------------------------------------------------------------------------------------
    // Network
    // -----------------------------------------------------------------------------------------

    private class Response(val status: Int, val body: ByteArray, val url: String, val etag: String?, val lastModified: String?)

    /** A plain GET with a size cap and timeouts. Sends validators so unchanged feeds cost one small request. */
    private fun fetch(address: String, etag: String? = null, lastModified: String? = null, accept: String = FEED_ACCEPT): Response {
        var url = address
        repeat(6) {
            val connection = (URL(url).openConnection() as HttpURLConnection).apply {
                connectTimeout = 10_000
                readTimeout = 15_000
                instanceFollowRedirects = false
                setRequestProperty("User-Agent", userAgent)
                setRequestProperty("Accept", accept)
                if (url == address) {
                    etag?.let { setRequestProperty("If-None-Match", it) }
                    lastModified?.let { setRequestProperty("If-Modified-Since", it) }
                }
            }
            try {
                val status = connection.responseCode
                if (status in 300..399 && status != 304) {
                    val location = connection.getHeaderField("Location") ?: return Response(status, ByteArray(0), url, null, null)
                    val resolved = FeedParser.resolve(url, location)
                    url = if (resolved.startsWith("http://", ignoreCase = true)) "https://" + resolved.substring(7) else resolved
                    return@repeat
                }
                val body = if (status in 200..299) {
                    connection.inputStream.use { input ->
                        val out = ByteArrayOutputStream()
                        val buffer = ByteArray(16 * 1024)
                        while (out.size() < MAX_BYTES) {
                            val n = input.read(buffer)
                            if (n < 0) break
                            out.write(buffer, 0, n)
                        }
                        out.toByteArray()
                    }
                } else {
                    ByteArray(0)
                }
                return Response(status, body, url, connection.getHeaderField("ETag"), connection.getHeaderField("Last-Modified"))
            } finally {
                connection.disconnect()
            }
        }
        throw java.io.IOException("too many redirects")
    }

    companion object {
        private const val TAG = "AevumFeed"
        private const val FEED_ACCEPT = "application/atom+xml, application/rss+xml, application/xml;q=0.9, text/xml;q=0.9, text/html;q=0.5, */*;q=0.1"
        private const val PAGE_ACCEPT = "text/html, application/xhtml+xml;q=0.9, */*;q=0.1"
        private const val STALE_AFTER_MS = 30 * 60 * 1000L
        private const val PER_SOURCE = 40
        private const val TOTAL = 300
        private const val MAX_BYTES = 3 * 1024 * 1024
        const val MIN_HEIGHT = 96
        const val MAX_HEIGHT = 560

        fun hostOf(url: String): String = runCatching { URL(url).host.removePrefix("www.") }.getOrDefault(url)

        /** A few well-known feeds to start from. Each was checked to be live and readable on 2026-11-26. */
        val suggestions = listOf(
            SuggestedSource("BBC News", "https://feeds.bbci.co.uk/news/rss.xml", "World news"),
            SuggestedSource("Ars Technica", "https://feeds.arstechnica.com/arstechnica/index", "Technology and science"),
            SuggestedSource("The Verge", "https://www.theverge.com/rss/index.xml", "Consumer technology"),
            SuggestedSource("Hacker News", "https://hnrss.org/frontpage", "Front page links"),
            SuggestedSource("Quanta Magazine", "https://www.quantamagazine.org/feed/", "Science and mathematics"),
            SuggestedSource("NASA", "https://www.nasa.gov/feed/", "Missions and images"),
            SuggestedSource("LWN.net", "https://lwn.net/headlines/rss", "Linux and free software"),
            SuggestedSource("Android Developers Blog", "https://android-developers.googleblog.com/feeds/posts/default", "Platform news"),
            SuggestedSource("GrapheneOS releases", "https://grapheneos.org/releases.atom", "Changelog"),
            SuggestedSource("xkcd", "https://xkcd.com/atom.xml", "Comics"),
        )

        internal fun encode(state: FeedState): String = JSONObject().apply {
            put("version", 1)
            put("nextId", state.nextId)
            put("lastRefresh", state.lastRefresh)
            put("sources", JSONArray(state.sources.map {
                JSONObject().put("id", it.id).put("title", it.title).put("url", it.url).put("enabled", it.enabled)
                    .putOpt("etag", it.etag).putOpt("lastModified", it.lastModified).putOpt("error", it.error)
            }))
            put("items", JSONArray(state.items.map {
                JSONObject().put("source", it.sourceId).put("id", it.id).put("title", it.title).put("link", it.link)
                    .put("summary", it.summary).putOpt("image", it.image).put("published", it.published).put("read", it.read)
            }))
            put("stack", JSONArray(state.stack.map {
                JSONObject().put("id", it.id).put("widget", it.appWidgetId).put("provider", it.provider)
                    .put("user", it.userSerial).put("height", it.heightDp)
            }))
        }.toString()

        internal fun decode(text: String): FeedState {
            val json = JSONObject(text)
            fun JSONArray.objects() = (0 until length()).map(::getJSONObject)
            fun JSONObject.textOrNull(name: String) = if (isNull(name)) null else optString(name).takeIf { it.isNotEmpty() }
            return FeedState(
                sources = json.getJSONArray("sources").objects().map {
                    FeedSource(it.getLong("id"), it.getString("title"), it.getString("url"), it.optBoolean("enabled", true),
                        it.textOrNull("etag"), it.textOrNull("lastModified"), it.textOrNull("error"))
                },
                items = json.getJSONArray("items").objects().map {
                    FeedItem(it.getLong("source"), it.getString("id"), it.getString("title"), it.getString("link"),
                        it.optString("summary"), it.textOrNull("image"), it.getLong("published"), it.optBoolean("read"))
                },
                stack = json.optJSONArray("stack")?.objects().orEmpty().map {
                    StackWidget(it.getLong("id"), it.getInt("widget"), it.getString("provider"), it.getLong("user"), it.getInt("height"))
                },
                lastRefresh = json.optLong("lastRefresh"),
                nextId = json.getLong("nextId"),
            )
        }
    }
}
