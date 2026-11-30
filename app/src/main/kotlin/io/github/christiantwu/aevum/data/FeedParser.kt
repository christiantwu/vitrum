package io.github.christiantwu.aevum.data

import org.w3c.dom.Element
import org.w3c.dom.Node
import org.xml.sax.InputSource
import java.io.ByteArrayInputStream
import java.net.URI
import java.time.Instant
import java.time.LocalDate
import java.time.LocalDateTime
import java.time.OffsetDateTime
import java.time.ZoneOffset
import java.time.ZonedDateTime
import java.time.format.DateTimeFormatter
import java.util.Locale
import javax.xml.parsers.DocumentBuilderFactory

class ParsedItem(
    val id: String,
    val title: String,
    val link: String,
    val summary: String,
    val image: String?,
    /** Epoch milliseconds, or null when the feed gives no usable date. */
    val published: Long?,
    /** The story's HTML as the feed carries it, whole or just a teaser. */
    val body: String? = null,
)

class ParsedFeed(val title: String?, val items: List<ParsedItem>)

/**
 * Reads RSS 2.0, RSS 1.0 (RDF) and Atom. Feeds in the wild are loose about all three, so this
 * goes by element names rather than by schema, and takes whatever it can find for each field.
 * Pure JVM code: no Android classes, so it is tested on its own.
 */
object FeedParser {
    private const val MEDIA = "http://search.yahoo.com/mrss/"
    private const val CONTENT = "http://purl.org/rss/1.0/modules/content/"
    private const val DC = "http://purl.org/dc/elements/1.1/"

    /** @return null when [bytes] is not a feed at all (an HTML page, an error document). */
    fun parse(bytes: ByteArray, baseUrl: String): ParsedFeed? {
        val root = runCatching {
            val factory = DocumentBuilderFactory.newInstance().apply {
                isNamespaceAware = true
                isExpandEntityReferences = false
                // Never fetch anything a feed points at while parsing it.
                runCatching { setFeature("http://xml.org/sax/features/external-general-entities", false) }
                runCatching { setFeature("http://xml.org/sax/features/external-parameter-entities", false) }
                runCatching { setFeature("http://apache.org/xml/features/nonvalidating/load-external-dtd", false) }
            }
            val builder = factory.newDocumentBuilder().apply { setEntityResolver { _, _ -> InputSource(ByteArrayInputStream(ByteArray(0))) } }
            builder.parse(InputSource(ByteArrayInputStream(bytes))).documentElement
        }.getOrNull() ?: return null

        return when (root.localName?.lowercase()) {
            "rss" -> root.child("channel")?.let { channel -> ParsedFeed(channel.text("title"), channel.children("item").mapNotNull { rssItem(it, baseUrl) }) }
            // RSS 1.0 keeps its items beside the channel, not inside it.
            "rdf" -> ParsedFeed(root.child("channel")?.text("title"), root.children("item").mapNotNull { rssItem(it, baseUrl) })
            "feed" -> ParsedFeed(root.text("title"), root.children("entry").mapNotNull { atomEntry(it, baseUrl) })
            else -> null
        }
    }

    private fun rssItem(item: Element, baseUrl: String): ParsedItem? {
        val link = item.text("link")?.let { resolve(baseUrl, it) }
            ?: item.child("guid")?.takeIf { it.getAttribute("isPermaLink") != "false" }?.textContent?.trim()?.takeIf { it.startsWith("http") }
            ?: return null
        val description = item.text("description")
        val body = item.child("encoded", CONTENT)?.textContent ?: description
        val title = item.text("title")?.let(::plainText)?.takeIf { it.isNotBlank() }
            ?: description?.let(::plainText)?.take(120)?.takeIf { it.isNotBlank() }
            ?: return null
        return ParsedItem(
            id = item.text("guid") ?: link,
            title = title,
            link = link,
            summary = excerpt(description ?: body),
            image = mediaImage(item, baseUrl) ?: firstImage(body, baseUrl) ?: firstImage(description, baseUrl),
            published = parseDate(item.text("pubDate") ?: item.child("date", DC)?.textContent),
            body = body,
        )
    }

    private fun atomEntry(entry: Element, baseUrl: String): ParsedItem? {
        val links = entry.children("link")
        val href = (links.firstOrNull { it.getAttribute("rel").let { rel -> rel.isEmpty() || rel == "alternate" } } ?: links.firstOrNull())
            ?.getAttribute("href")?.takeIf { it.isNotBlank() } ?: return null
        val link = resolve(baseUrl, href)
        val summary = entry.text("summary")
        val content = entry.text("content")
        val group = entry.child("group", MEDIA)
        val title = entry.text("title")?.let(::plainText)?.takeIf { it.isNotBlank() } ?: return null
        return ParsedItem(
            id = entry.text("id") ?: link,
            title = title,
            link = link,
            summary = excerpt(summary ?: content ?: group?.child("description", MEDIA)?.textContent),
            image = mediaImage(entry, baseUrl) ?: group?.let { mediaImage(it, baseUrl) }
                ?: firstImage(content, baseUrl) ?: firstImage(summary, baseUrl),
            published = parseDate(entry.text("published") ?: entry.text("updated")),
            body = content ?: summary,
        )
    }

    /** media:thumbnail, an image media:content, or an image enclosure. */
    private fun mediaImage(parent: Element, baseUrl: String): String? {
        parent.child("thumbnail", MEDIA)?.getAttribute("url")?.takeIf { it.isNotBlank() }?.let { return resolve(baseUrl, it) }
        parent.children("content", MEDIA).firstOrNull {
            val type = it.getAttribute("type")
            val medium = it.getAttribute("medium")
            type.startsWith("image/") || medium == "image" || (type.isEmpty() && medium.isEmpty() && looksLikeImage(it.getAttribute("url")))
        }?.getAttribute("url")?.takeIf { it.isNotBlank() }?.let { return resolve(baseUrl, it) }
        parent.children("enclosure").firstOrNull { it.getAttribute("type").startsWith("image/") }
            ?.getAttribute("url")?.takeIf { it.isNotBlank() }?.let { return resolve(baseUrl, it) }
        parent.children("link").firstOrNull { it.getAttribute("rel") == "enclosure" && it.getAttribute("type").startsWith("image/") }
            ?.getAttribute("href")?.takeIf { it.isNotBlank() }?.let { return resolve(baseUrl, it) }
        return null
    }

    private fun looksLikeImage(url: String): Boolean =
        url.substringBefore('?').lowercase().let { it.endsWith(".jpg") || it.endsWith(".jpeg") || it.endsWith(".png") || it.endsWith(".webp") || it.endsWith(".gif") }

    private val imgTag = Regex("""<img\b[^>]*>""", RegexOption.IGNORE_CASE)
    private val imgSrc = Regex("""\bsrc\s*=\s*["']([^"']+)["']""", RegexOption.IGNORE_CASE)
    private val tinyImg = Regex("""\b(?:width|height)\s*=\s*["']?[012](?:px)?["'\s/>]""", RegexOption.IGNORE_CASE)

    /** The first picture in a chunk of HTML, skipping tracking pixels and emoji. */
    fun firstImage(html: String?, baseUrl: String): String? {
        html ?: return null
        for (match in imgTag.findAll(html)) {
            val tag = match.value.lowercase()
            val rawSrc = imgSrc.find(match.value)?.groupValues?.get(1) ?: continue
            val src = decodeEntities(rawSrc)
            if (src.startsWith("data:", ignoreCase = true)) continue
            if (tinyImg.containsMatchIn(tag)) continue
            val lower = src.lowercase()
            val path = lower.substringBefore('?').substringBefore('#')
            val file = path.substringAfterLast('/')
            if (
                path.endsWith(".svg") || "emoji" in tag || "smilies" in lower || "feedburner" in lower ||
                "tracking" in lower || "1x1" in lower || file == "pixel" || file.startsWith("pixel.")
            ) {
                continue
            }
            return resolve(baseUrl, src)
        }
        return null
    }

    fun resolve(baseUrl: String, link: String): String =
        runCatching { URI(baseUrl).resolve(link.trim()).toString() }.getOrDefault(link.trim())

    // -----------------------------------------------------------------------------------------
    // Text
    // -----------------------------------------------------------------------------------------

    private val blockTags = Regex("""<\s*(br|/p|/div|/li|/h[1-6])\b[^>]*>""", RegexOption.IGNORE_CASE)
    private val dropped = Regex("""<(script|style|figcaption)\b.*?</\1>""", setOf(RegexOption.IGNORE_CASE, RegexOption.DOT_MATCHES_ALL))
    private val anyTag = Regex("""<[^>]+>""")
    private val spaces = Regex("""\s+""")

    /** HTML to a single line of readable text. */
    fun plainText(html: String): String {
        val stripped = anyTag.replace(blockTags.replace(dropped.replace(html, " "), " "), "")
        return spaces.replace(decodeEntities(stripped), " ").trim()
    }

    private fun excerpt(html: String?): String {
        val text = plainText(html ?: return "")
        if (text.length <= 280) return text
        val cut = text.lastIndexOf(' ', 280).takeIf { it > 160 } ?: 280
        return text.substring(0, cut).trimEnd(',', ';', ':', '.', ' ') + "…"
    }

    private val entity = Regex("""&(#x[0-9a-fA-F]+|#[0-9]+|[a-zA-Z]+);""")
    private val named = mapOf(
        "amp" to "&", "lt" to "<", "gt" to ">", "quot" to "\"", "apos" to "'", "nbsp" to " ",
        "ndash" to "–", "mdash" to "—", "hellip" to "…", "lsquo" to "‘", "rsquo" to "’",
        "ldquo" to "“", "rdquo" to "”", "copy" to "©", "reg" to "®", "trade" to "™", "deg" to "°",
    )

    fun decodeEntities(text: String): String = entity.replace(text) { match ->
        val body = match.groupValues[1]
        when {
            body.startsWith("#x") || body.startsWith("#X") -> body.substring(2).toIntOrNull(16)?.let(::codePoint)
            body.startsWith("#") -> body.substring(1).toIntOrNull()?.let(::codePoint)
            else -> named[body]
        } ?: match.value
    }

    private fun codePoint(code: Int): String? = runCatching { String(Character.toChars(code)) }.getOrNull()

    // -----------------------------------------------------------------------------------------
    // Dates
    // -----------------------------------------------------------------------------------------

    private val zoneNames = mapOf(
        "UT" to "+0000", "UTC" to "+0000", "GMT" to "+0000", "Z" to "+0000",
        "EST" to "-0500", "EDT" to "-0400", "CST" to "-0600", "CDT" to "-0500",
        "MST" to "-0700", "MDT" to "-0600", "PST" to "-0800", "PDT" to "-0700",
    )
    private val rfc822 = listOf(
        "EEE, d MMM yyyy HH:mm:ss Z", "EEE, d MMM yyyy HH:mm Z", "d MMM yyyy HH:mm:ss Z", "d MMM yyyy HH:mm Z",
        "EEE, d MMM yy HH:mm:ss Z",
    ).map { DateTimeFormatter.ofPattern(it, Locale.ENGLISH) }

    /** RFC 822 dates (RSS) and ISO 8601 dates (Atom), with the usual liberties feeds take. */
    fun parseDate(text: String?): Long? {
        val value = text?.trim()?.takeIf { it.isNotEmpty() } ?: return null
        runCatching { return Instant.parse(value).toEpochMilli() }
        runCatching { return OffsetDateTime.parse(value).toInstant().toEpochMilli() }
        runCatching { return ZonedDateTime.parse(value).toInstant().toEpochMilli() }
        runCatching { return LocalDateTime.parse(value).toInstant(ZoneOffset.UTC).toEpochMilli() }
        runCatching { return LocalDate.parse(value).atStartOfDay().toInstant(ZoneOffset.UTC).toEpochMilli() }
        // RFC 822: swap a named zone for its offset, then try the common shapes.
        val zone = value.substringAfterLast(' ')
        val numeric = zoneNames[zone.uppercase()]?.let { value.substringBeforeLast(' ') + " " + it } ?: value
        for (format in rfc822) {
            runCatching { return OffsetDateTime.parse(numeric, format).toInstant().toEpochMilli() }
        }
        return null
    }

    // -----------------------------------------------------------------------------------------
    // Finding a site's feed
    // -----------------------------------------------------------------------------------------

    private val linkTag = Regex("""<link\b[^>]*>""", RegexOption.IGNORE_CASE)
    private fun attribute(tag: String, name: String): String? =
        Regex("""\b$name\s*=\s*["']([^"']*)["']""", RegexOption.IGNORE_CASE).find(tag)?.groupValues?.get(1)

    /** The feed a web page advertises in its head, if any. */
    fun discover(html: String, pageUrl: String): String? =
        linkTag.findAll(html)
            .map { it.value }
            .filter { attribute(it, "rel")?.lowercase()?.contains("alternate") == true }
            .filter { tag ->
                attribute(tag, "type")?.substringBefore(';')?.trim()?.lowercase()
                    .let { it == "application/rss+xml" || it == "application/atom+xml" }
            }
            .mapNotNull { attribute(it, "href") }
            .firstOrNull()
            ?.let { resolve(pageUrl, decodeEntities(it)) }

    /** Turn what someone typed into an address worth fetching: add the scheme and prefer https. */
    fun normalizeInput(input: String): String? {
        val text = input.trim()
        if (text.isEmpty() || text.any { it.isWhitespace() }) return null
        val withScheme = when {
            text.startsWith("https://", ignoreCase = true) -> text
            text.startsWith("http://", ignoreCase = true) -> "https://" + text.substring(7)
            "://" in text -> return null
            else -> "https://$text"
        }
        val uri = runCatching { URI(withScheme) }.getOrNull() ?: return null
        return if (uri.host.isNullOrBlank() || '.' !in uri.host) null else withScheme
    }

    // -----------------------------------------------------------------------------------------
    // DOM helpers
    // -----------------------------------------------------------------------------------------

    private fun Element.children(name: String, namespace: String? = null): List<Element> {
        val result = ArrayList<Element>()
        var node: Node? = firstChild
        while (node != null) {
            if (node is Element && node.localName.equals(name, ignoreCase = true)) {
                // With no namespace asked for, skip media:/dc:/content: look-alikes ("content" vs "media:content").
                val ns = node.namespaceURI
                val matches = if (namespace != null) ns == namespace else ns != MEDIA && ns != CONTENT && ns != DC
                if (matches) result.add(node)
            }
            node = node.nextSibling
        }
        return result
    }

    private fun Element.child(name: String, namespace: String? = null): Element? = children(name, namespace).firstOrNull()

    private fun Element.text(name: String): String? = child(name)?.textContent?.trim()?.takeIf { it.isNotEmpty() }
}
