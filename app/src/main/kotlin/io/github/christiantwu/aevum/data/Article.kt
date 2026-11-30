package io.github.christiantwu.aevum.data

import org.jsoup.Jsoup
import org.jsoup.nodes.Document
import org.jsoup.nodes.Element
import org.jsoup.nodes.Node
import org.jsoup.nodes.TextNode
import kotlin.math.min

/** A run of article text with the little styling a reader needs. */
data class Span(
    val text: String,
    val bold: Boolean = false,
    val italic: Boolean = false,
    val code: Boolean = false,
    val link: String? = null,
)

/** One piece of an article, in reading order. */
sealed interface ArticleBlock {
    data class Heading(val text: String, val level: Int) : ArticleBlock
    data class Paragraph(val spans: List<Span>) : ArticleBlock
    data class Quote(val spans: List<Span>) : ArticleBlock
    data class Bullet(val spans: List<Span>, val marker: String, val depth: Int) : ArticleBlock
    /** [ratio] is width over height when the page says, so the space can be kept before it loads. */
    data class Picture(val url: String, val caption: String?, val ratio: Float? = null) : ArticleBlock
    data class Code(val text: String) : ArticleBlock
}

/** An article ready to read: its blocks, and a picture to lead with if the page names one. */
data class Article(val blocks: List<ArticleBlock>, val image: String? = null) {
    /** Characters of readable text, to tell a whole story from a teaser. */
    val textLength: Int
        get() = blocks.sumOf { block ->
            when (block) {
                is ArticleBlock.Heading -> block.text.length
                is ArticleBlock.Paragraph -> block.spans.sumOf { it.text.length }
                is ArticleBlock.Quote -> block.spans.sumOf { it.text.length }
                is ArticleBlock.Bullet -> block.spans.sumOf { it.text.length }
                is ArticleBlock.Code -> block.text.length
                is ArticleBlock.Picture -> 0
            }
        }
}

/**
 * Turns HTML into [ArticleBlock]s: the full-content field a feed carries, or a whole web page,
 * from which it finds the article the way reader modes do: by where the paragraphs are.
 */
object ArticleExtractor {
    /** Below this much text, a feed's content is a teaser and the page is worth fetching. */
    const val WHOLE_STORY = 700

    /** Blocks from a fragment of article HTML, as in a feed's content field. */
    fun fromFragment(html: String, baseUrl: String, title: String? = null): Article {
        val body = Jsoup.parseBodyFragment(html, baseUrl).body()
        body.select(JUNK_TAGS).remove()
        return Article(tidy(Builder().apply { container(body, 0) }.blocks, title))
    }

    /** The article in a whole page and the cleaned HTML it came from, or null if there is none. */
    fun fromPage(document: Document, title: String? = null): Pair<Article, String>? {
        val image = document.selectFirst("meta[property=og:image], meta[name=twitter:image]")
            ?.absUrl("content")?.takeIf { it.startsWith("http") }
        document.select(JUNK_TAGS).remove()
        document.select("[role=navigation], [role=complementary], [role=banner], [role=contentinfo], [aria-hidden=true], [hidden]").remove()
        // Reader modes' rule of thumb: things whose class or id say comments, sharing, related
        // links and the like are not the story, unless they also say they are the content.
        document.select("[class], [id]").filter { el ->
            val hints = (el.className() + " " + el.id()).lowercase()
            el.tagName() !in setOf("body", "html", "article", "main") && UNLIKELY.containsMatchIn(hints) && !MAYBE.containsMatchIn(hints)
        }.forEach { it.remove() }

        val root = document.selectFirst("[itemprop=articleBody]")
            ?: document.select("article").maxByOrNull(::paragraphText)?.takeIf { paragraphText(it) >= 400 }
            ?: bestByParagraphs(document)
            ?: return null
        val blocks = tidy(Builder().apply { container(root, 0) }.blocks, title)
        val article = Article(blocks, image)
        if (article.textLength < 200) return null
        return article to root.outerHtml()
    }

    // -----------------------------------------------------------------------------------------

    private const val JUNK_TAGS = "script, style, noscript, iframe, form, nav, header, footer, aside, button, svg, template, input, select, textarea, link, meta"
    private val UNLIKELY = Regex(
        "-ad-|\\bads?\\b|banner|breadcrumb|combx|comment|community|cookie|disqus|extra|gdpr|legends|menu|newsletter|" +
            "paywall|popup|promo|related|remark|replies|rss|share|sharing|shoutbox|sidebar|skyscraper|social|sponsor|subscribe|" +
            "supplemental|tags|toolbar|pagination|pager|byline-share|recirc",
    )
    private val MAYBE = Regex("and|article|body|column|content|main|story|post-text|entry")

    private fun paragraphText(el: Element): Int = el.select("p").sumOf { it.text().length }

    /** The element that directly holds the most paragraph text, the way readability scores it. */
    private fun bestByParagraphs(document: Document): Element? {
        val scores = HashMap<Element, Double>()
        for (p in document.select("p, pre, td")) {
            val text = p.text()
            if (text.length < 25) continue
            val score = 1.0 + text.count { it == ',' } + min(text.length / 100.0, 3.0)
            p.parent()?.let { scores[it] = (scores[it] ?: 0.0) + score }
            p.parent()?.parent()?.let { scores[it] = (scores[it] ?: 0.0) + score / 2 }
        }
        return scores.maxByOrNull { it.value }?.key
    }

    /** Drop a heading that only repeats the story's title, and pictures shown twice. */
    private fun tidy(blocks: List<ArticleBlock>, title: String?): List<ArticleBlock> {
        val seen = HashSet<String>()
        val wanted = title?.let(::squash)
        return blocks.filter { block ->
            when (block) {
                is ArticleBlock.Heading -> wanted == null || squash(block.text) != wanted
                is ArticleBlock.Picture -> seen.add(block.url)
                else -> true
            }
        }
    }

    private fun squash(text: String) = text.lowercase().filter { it.isLetterOrDigit() }

    private data class Style(val bold: Boolean = false, val italic: Boolean = false, val code: Boolean = false, val link: String? = null)

    private val BLOCKS = setOf(
        "p", "div", "section", "article", "main", "ul", "ol", "li", "blockquote", "pre", "figure", "table", "tbody", "thead",
        "tr", "h1", "h2", "h3", "h4", "h5", "h6", "hr", "dl", "dt", "dd", "header", "center", "details", "summary",
    )

    private class Builder {
        val blocks = mutableListOf<ArticleBlock>()
        private var run = mutableListOf<Span>()

        /** Ends the paragraph being gathered from loose text, if any. */
        fun flush(make: (List<Span>) -> ArticleBlock = { ArticleBlock.Paragraph(it) }) {
            val spans = normalize(run)
            run = mutableListOf()
            if (spans.isNotEmpty()) blocks += make(spans)
        }

        fun container(el: Element, depth: Int) {
            for (child in el.childNodes()) {
                when (child) {
                    is TextNode -> inline(child, Style())
                    is Element -> element(child, depth)
                }
            }
            flush()
        }

        fun element(el: Element, depth: Int) {
            when (val tag = el.normalName()) {
                "p", "dd", "dt", "summary" -> {
                    flush()
                    el.childNodes().forEach { inline(it, Style()) }
                    flush()
                }
                "h1", "h2", "h3", "h4", "h5", "h6" -> {
                    flush()
                    val text = el.text().trim()
                    if (text.isNotEmpty()) blocks += ArticleBlock.Heading(text, tag[1].digitToInt())
                }
                "blockquote" -> {
                    flush()
                    // A quote is one block of text, however many paragraphs it had.
                    el.childNodes().forEach { node ->
                        if (node is Element && node.normalName() == "p" && run.isNotEmpty()) run += Span("\n")
                        inline(node, Style(italic = true), blocks = false)
                    }
                    flush { ArticleBlock.Quote(it) }
                }
                "ul", "ol" -> {
                    flush()
                    var n = el.attr("start").toIntOrNull() ?: 1
                    for (li in el.children()) {
                        if (li.normalName() != "li") continue
                        val nested = li.children().filter { it.normalName() == "ul" || it.normalName() == "ol" }
                        li.childNodes().forEach { if (it !in nested) inline(it, Style(), blocks = false) }
                        val marker = if (tag == "ol") "${n++}." else "•"
                        flush { ArticleBlock.Bullet(it, marker, depth) }
                        nested.forEach { element(it, depth + 1) }
                    }
                }
                "pre" -> {
                    flush()
                    val text = el.wholeText().trimEnd().trimStart('\n')
                    if (text.isNotBlank()) blocks += ArticleBlock.Code(text)
                }
                "img" -> {
                    flush()
                    picture(el, null)
                }
                "figure" -> {
                    flush()
                    val img = el.selectFirst("img")
                    if (img != null) {
                        picture(img, el.selectFirst("figcaption")?.text()?.trim()?.takeIf { it.isNotEmpty() })
                    } else {
                        container(el, depth)
                    }
                }
                "picture" -> {
                    flush()
                    el.selectFirst("img")?.let { picture(it, null) }
                }
                "br" -> run += Span("\n")
                "hr" -> flush()
                "table" -> {
                    flush()
                    for (row in el.select("tr")) {
                        val cells = row.select("th, td").map { it.text().trim() }.filter { it.isNotEmpty() }
                        if (cells.isNotEmpty()) blocks += ArticleBlock.Paragraph(listOf(Span(cells.joinToString("  ·  "))))
                    }
                }
                "li" -> {
                    flush()
                    el.childNodes().forEach { inline(it, Style()) }
                    flush { ArticleBlock.Bullet(it, "•", depth) }
                }
                in BLOCKS -> {
                    flush()
                    container(el, depth)
                }
                else -> inline(el, Style())
            }
        }

        fun inline(node: Node, style: Style, blocks: Boolean = true) {
            when (node) {
                is TextNode -> {
                    val text = node.text()
                    if (text.isNotEmpty()) run += Span(text, style.bold, style.italic, style.code, style.link)
                }
                is Element -> when (val tag = node.normalName()) {
                    "b", "strong" -> node.childNodes().forEach { inline(it, style.copy(bold = true), blocks) }
                    "i", "em", "cite", "dfn" -> node.childNodes().forEach { inline(it, style.copy(italic = true), blocks) }
                    "code", "kbd", "samp", "tt" -> node.childNodes().forEach { inline(it, style.copy(code = true), blocks) }
                    "a" -> {
                        val href = node.absUrl("href").takeIf { it.startsWith("http://") || it.startsWith("https://") }
                        node.childNodes().forEach { inline(it, style.copy(link = href ?: style.link), blocks) }
                    }
                    "br" -> run += Span("\n")
                    "img" -> if (blocks) {
                        flush()
                        picture(node, null)
                    }
                    else -> if (blocks && tag in BLOCKS) {
                        element(node, 0)
                    } else {
                        if (tag in BLOCKS && run.isNotEmpty()) run += Span(" ")
                        node.childNodes().forEach { inline(it, style, blocks) }
                    }
                }
            }
        }

        private fun picture(img: Element, caption: String?) {
            val src = sequenceOf("src", "data-src", "data-lazy-src", "data-original")
                .map { img.absUrl(it) }
                .firstOrNull { it.startsWith("http") && !it.startsWith("data:") }
                ?: img.attr("srcset").split(',').firstOrNull()?.trim()?.substringBefore(' ')?.let { first ->
                    runCatching { java.net.URI(img.baseUri()).resolve(first).toString() }.getOrNull()
                }?.takeIf { it.startsWith("http") }
                ?: return
            val tiny = listOf("width", "height").any { (img.attr(it).toIntOrNull() ?: 99) <= 2 }
            val lower = src.lowercase()
            val path = lower.substringBefore('?').substringBefore('#')
            val file = path.substringAfterLast('/')
            if (
                tiny || path.endsWith(".svg") || file == "pixel" || file.startsWith("pixel.") ||
                "1x1" in lower || "feedburner" in lower || "emoji" in lower || "tracking" in lower
            ) {
                return
            }
            val w = img.attr("width").toFloatOrNull()
            val h = img.attr("height").toFloatOrNull()
            val ratio = if (w != null && h != null && w > 2f && h > 2f) (w / h).coerceIn(0.4f, 3f) else null
            blocks += ArticleBlock.Picture(src, caption, ratio)
        }

        /** Collapse spaces across runs, trim the ends, and merge neighbours that look alike. */
        private fun normalize(spans: List<Span>): List<Span> {
            val out = mutableListOf<Span>()
            for (span in spans) {
                var text = span.text.replace(Regex("[ \\t\\r\\f\\u00A0]+"), " ")
                if (text == "\n") {
                    // Not at the very start, and never two line breaks in a row.
                    if (out.isEmpty() || out.last().text.endsWith("\n")) continue
                    out.add(out.removeAt(out.lastIndex).let { it.copy(text = it.text.trimEnd(' ')) })
                    out += Span("\n")
                    continue
                }
                val previous = out.lastOrNull()
                if (previous == null || previous.text.endsWith(" ") || previous.text.endsWith("\n")) text = text.trimStart(' ')
                if (text.isEmpty()) continue
                if (previous != null && previous.copy(text = "") == span.copy(text = "") && previous.text != "\n") {
                    out[out.lastIndex] = previous.copy(text = previous.text + text)
                } else {
                    out += span.copy(text = text)
                }
            }
            while (out.isNotEmpty() && out.last().text.isBlank()) out.removeAt(out.lastIndex)
            if (out.isNotEmpty()) out[out.lastIndex] = out.last().let { it.copy(text = it.text.trimEnd()) }
            return out.filter { it.text.isNotEmpty() }
        }
    }
}
