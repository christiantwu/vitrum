package io.github.christiantwu.aevum.data

import org.jsoup.Jsoup
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class ArticleExtractorTest {
    private val base = "https://example.org/2026/11/story"

    @Test fun `a feed's content becomes paragraphs, headings, quotes, lists and pictures`() {
        val html = """
            <p>First <b>bold</b> and <a href="/more">a link</a>.</p>
            <h2>Section</h2>
            <p>Second paragraph<br>on two lines.</p>
            <blockquote><p>Quoted.</p></blockquote>
            <ul><li>One</li><li>Two<ul><li>Inner</li></ul></li></ul>
            <figure><img src="/a.jpg"><figcaption>A caption</figcaption></figure>
            <script>alert(1)</script>
        """.trimIndent()
        val blocks = ArticleExtractor.fromFragment(html, base).blocks
        val first = blocks[0] as ArticleBlock.Paragraph
        assertEquals("First bold and a link.", first.spans.joinToString("") { it.text })
        assertTrue(first.spans.single { it.text == "bold" }.bold)
        assertEquals("https://example.org/more", first.spans.single { it.text == "a link" }.link)
        assertEquals(ArticleBlock.Heading("Section", 2), blocks[1])
        assertEquals("Second paragraph\non two lines.", (blocks[2] as ArticleBlock.Paragraph).spans.joinToString("") { it.text })
        assertEquals("Quoted.", (blocks[3] as ArticleBlock.Quote).spans.joinToString("") { it.text })
        val bullets = blocks.filterIsInstance<ArticleBlock.Bullet>()
        assertEquals(listOf("One" to 0, "Two" to 0, "Inner" to 1), bullets.map { b -> b.spans.joinToString("") { it.text } to b.depth })
        assertEquals(ArticleBlock.Picture("https://example.org/a.jpg", "A caption"), blocks.last())
        assertFalse(blocks.any { it is ArticleBlock.Paragraph && it.spans.any { s -> "alert" in s.text } })
    }

    @Test fun `loose text and double line breaks in a feed still read as paragraphs`() {
        val blocks = ArticleExtractor.fromFragment("Plain text from a feed.<br><br>Another line <i>here</i>.", base).blocks
        assertEquals(1, blocks.size)
        assertEquals("Plain text from a feed.\nAnother line here.", (blocks[0] as ArticleBlock.Paragraph).spans.joinToString("") { it.text })
    }

    @Test fun `a page's article is found by its paragraphs, without the page around it`() {
        val story = (1..6).joinToString("") { "<p>Paragraph $it of the story, long enough to count, with commas, and detail, and more words to read.</p>" }
        val page = """
            <html><head><meta property="og:image" content="https://cdn.example.org/lead.jpg"></head><body>
            <nav><p>Home, News, Sport, Weather, a navigation bar with commas, and words, and links</p></nav>
            <div class="main-column"><div class="story-body"><h1>The Title</h1>$story</div>
            <div class="related-links"><p>Related: another story you might like, with commas, and words, and more words</p></div></div>
            <div class="comments"><p>A comment, with commas, saying something, at length, at some length indeed, yes.</p></div>
            <footer><p>Copyright, and some words, and more words, and yet more words in the footer.</p></footer>
            </body></html>
        """.trimIndent()
        val (article, _) = ArticleExtractor.fromPage(Jsoup.parse(page, base), title = "The title")!!
        val text = article.blocks.filterIsInstance<ArticleBlock.Paragraph>().map { p -> p.spans.joinToString("") { it.text } }
        assertEquals(6, text.size)
        assertTrue(text.all { it.startsWith("Paragraph") })
        // The headline repeated at the top of the page is dropped: the reader shows it already.
        assertFalse(article.blocks.any { it is ArticleBlock.Heading })
        assertEquals("https://cdn.example.org/lead.jpg", article.image)
    }

    @Test fun `a page marked up as an article body is taken at its word`() {
        val page = "<html><body><div><p>Short.</p></div><div itemprop=\"articleBody\">" +
            (1..3).joinToString("") { "<p>Body paragraph $it, which goes on for a while to be worth reading as a story.</p>" } + "</div></body></html>"
        val (article, html) = ArticleExtractor.fromPage(Jsoup.parse(page, base))!!
        assertEquals(3, article.blocks.size)
        assertTrue("articleBody" in html)
    }

    @Test fun `a page with no article is refused`() {
        assertNull(ArticleExtractor.fromPage(Jsoup.parse("<html><body><p>Log in to continue.</p></body></html>", base)))
    }

    @Test fun `a picture's stated size is kept so its space can be held`() {
        val pictures = ArticleExtractor.fromFragment("<img src=\"/a.jpg\" width=\"1200\" height=\"800\"><img src=\"/b.jpg\">", base)
            .blocks.filterIsInstance<ArticleBlock.Picture>()
        assertEquals(1.5f, pictures[0].ratio!!, 0.001f)
        assertNull(pictures[1].ratio)
    }

    @Test fun `tracking pixels and repeated pictures are left out`() {
        val blocks = ArticleExtractor.fromFragment(
            "<p>Text</p><img src=\"/a.jpg\"><img src=\"/a.jpg\"><img src=\"/p.gif\" width=\"1\" height=\"1\"><img src=\"/icon.svg?v=1\"><img src=\"/google-pixel-10.jpg\"><img data-src=\"/lazy.jpg\">",
            base,
        ).blocks
        assertEquals(
            listOf("https://example.org/a.jpg", "https://example.org/google-pixel-10.jpg", "https://example.org/lazy.jpg"),
            blocks.filterIsInstance<ArticleBlock.Picture>().map { it.url },
        )
        assertNotNull(blocks.first() as? ArticleBlock.Paragraph)
    }
}
