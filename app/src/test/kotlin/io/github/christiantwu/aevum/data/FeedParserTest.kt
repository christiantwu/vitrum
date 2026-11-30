package io.github.christiantwu.aevum.data

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Assume.assumeTrue
import org.junit.Test
import java.io.File
import java.time.Instant

class FeedParserTest {
    private fun parse(xml: String, base: String = "https://example.org/feed") = FeedParser.parse(xml.trimIndent().toByteArray(), base)

    @Test fun `rss 2 items carry title, link, date, summary and image`() {
        val feed = parse(
            """
            <?xml version="1.0" encoding="UTF-8"?>
            <rss version="2.0" xmlns:media="http://search.yahoo.com/mrss/" xmlns:content="http://purl.org/rss/1.0/modules/content/">
              <channel>
                <title>Example News</title>
                <link>https://example.org/</link>
                <item>
                  <title>First &amp; foremost</title>
                  <link>https://example.org/a</link>
                  <guid isPermaLink="false">tag:1</guid>
                  <pubDate>Thu, 26 Nov 2026 08:15:00 GMT</pubDate>
                  <description><![CDATA[<p>Hello <b>world</b>.</p><p>Second&nbsp;paragraph.</p>]]></description>
                  <media:thumbnail url="https://img.example.org/a.jpg" width="240" height="135"/>
                </item>
                <item>
                  <title>Image from the body</title>
                  <link>/relative/b</link>
                  <pubDate>Wed, 25 Nov 2026 20:00:00 -0800</pubDate>
                  <description>Short.</description>
                  <content:encoded><![CDATA[<img src="https://t.example.org/pixel.gif" width="1" height="1"><figure><img src="/pics/b.png" alt=""></figure><p>Body</p>]]></content:encoded>
                </item>
                <item><description>No link, so it is dropped.</description></item>
              </channel>
            </rss>
            """,
        )!!
        assertEquals("Example News", feed.title)
        assertEquals(2, feed.items.size)
        val (a, b) = feed.items
        assertEquals("First & foremost", a.title)
        assertEquals("https://example.org/a", a.link)
        assertEquals("tag:1", a.id)
        assertEquals("Hello world. Second paragraph.", a.summary)
        assertEquals("https://img.example.org/a.jpg", a.image)
        assertEquals(Instant.parse("2026-11-26T08:15:00Z").toEpochMilli(), a.published)
        assertEquals("https://example.org/relative/b", b.link)
        assertEquals("https://example.org/pics/b.png", b.image)
        assertEquals(Instant.parse("2026-11-26T04:00:00Z").toEpochMilli(), b.published)
    }

    @Test fun `atom entries prefer the alternate link and read html content`() {
        val feed = parse(
            """
            <feed xmlns="http://www.w3.org/2005/Atom">
              <title>Atom Blog</title>
              <entry>
                <title type="html">Shipping &lt;em&gt;things&lt;/em&gt;</title>
                <link rel="self" href="https://example.org/self"/>
                <link rel="alternate" type="text/html" href="https://example.org/post"/>
                <id>urn:post:1</id>
                <updated>2026-11-20T10:00:00Z</updated>
                <published>2026-11-19T09:30:00+01:00</published>
                <content type="html">&lt;p&gt;Lead paragraph.&lt;/p&gt;&lt;img src="https://example.org/hero.webp"&gt;</content>
              </entry>
            </feed>
            """,
        )!!
        val entry = feed.items.single()
        assertEquals("Shipping things", entry.title)
        assertEquals("https://example.org/post", entry.link)
        assertEquals("Lead paragraph.", entry.summary)
        assertEquals("https://example.org/hero.webp", entry.image)
        assertEquals(Instant.parse("2026-11-19T08:30:00Z").toEpochMilli(), entry.published)
    }

    @Test fun `youtube style atom takes its thumbnail and description from media group`() {
        val feed = parse(
            """
            <feed xmlns:yt="http://www.youtube.com/xml/schemas/2015" xmlns:media="http://search.yahoo.com/mrss/" xmlns="http://www.w3.org/2005/Atom">
              <title>Channel</title>
              <entry>
                <id>yt:video:abc</id>
                <title>A video</title>
                <link rel="alternate" href="https://www.youtube.com/watch?v=abc"/>
                <published>2026-11-01T00:00:00+00:00</published>
                <media:group>
                  <media:title>A video</media:title>
                  <media:content url="https://www.youtube.com/v/abc" type="application/x-shockwave-flash"/>
                  <media:thumbnail url="https://i.ytimg.com/vi/abc/hqdefault.jpg" width="480" height="360"/>
                  <media:description>What the video is about.</media:description>
                </media:group>
              </entry>
            </feed>
            """,
        )!!
        val video = feed.items.single()
        assertEquals("https://i.ytimg.com/vi/abc/hqdefault.jpg", video.image)
        assertEquals("What the video is about.", video.summary)
    }

    @Test fun `rss 1 rdf keeps items beside the channel`() {
        val feed = parse(
            """
            <rdf:RDF xmlns:rdf="http://www.w3.org/1999/02/22-rdf-syntax-ns#" xmlns="http://purl.org/rss/1.0/" xmlns:dc="http://purl.org/dc/elements/1.1/">
              <channel rdf:about="https://example.org/"><title>RDF Site</title></channel>
              <item rdf:about="https://example.org/1">
                <title>Entry</title>
                <link>https://example.org/1</link>
                <dc:date>2026-11-26T07:00:00+00:00</dc:date>
              </item>
            </rdf:RDF>
            """,
        )!!
        assertEquals("RDF Site", feed.title)
        assertEquals(Instant.parse("2026-11-26T07:00:00Z").toEpochMilli(), feed.items.single().published)
    }

    @Test fun `things that are not feeds are rejected`() {
        assertNull(parse("<html><head><title>Hi</title></head><body></body></html>"))
        assertNull(parse("definitely not xml"))
        assertNull(FeedParser.parse(ByteArray(0), "https://example.org"))
    }

    @Test fun `dates in the shapes feeds actually use`() {
        val expected = Instant.parse("2026-11-26T13:05:09Z").toEpochMilli()
        for (text in listOf(
            "Thu, 26 Nov 2026 13:05:09 GMT",
            "Thu, 26 Nov 2026 13:05:09 +0000",
            "Thu, 26 Nov 2026 08:05:09 EST",
            "26 Nov 2026 13:05:09 UT",
            "2026-11-26T13:05:09Z",
            "2026-11-26T14:05:09+01:00",
            "  2026-11-26T13:05:09.000Z ",
        )) assertEquals(text, expected, FeedParser.parseDate(text))
        assertEquals(Instant.parse("2026-01-05T09:00:00Z").toEpochMilli(), FeedParser.parseDate("Mon, 5 Jan 2026 09:00 GMT"))
        assertNull(FeedParser.parseDate("yesterday"))
        assertNull(FeedParser.parseDate(null))
    }

    @Test fun `html is reduced to readable text`() {
        assertEquals("One Two “three” — 4 < 5 é", FeedParser.plainText("<p>One</p><div>Two&nbsp;&ldquo;three&rdquo;</div> &mdash; 4 &lt; 5 &#233;<script>alert(1)</script>"))
        assertEquals("&unknown; stays", FeedParser.plainText("&unknown; stays"))
    }

    @Test fun `a page's advertised feed is found and resolved`() {
        val html = """
            <html><head>
            <link rel="stylesheet" href="/s.css">
            <link href="/feed.xml?a=1&amp;b=2" type="application/atom+xml" rel="alternate" title="Posts">
            <link rel="alternate" type="application/rss+xml" href="https://other.example/rss">
            </head></html>
        """
        assertEquals("https://example.org/feed.xml?a=1&b=2", FeedParser.discover(html, "https://example.org/blog/"))
        assertEquals(
            "https://example.org/rss.xml",
            FeedParser.discover("<link rel=\"alternate\" type=\"application/rss+xml; charset=utf-8\" href=\"/rss.xml\">", "https://example.org"),
        )
        assertNull(FeedParser.discover("<link rel='alternate' hreflang='de' href='/de'>", "https://example.org"))
    }

    @Test fun `first image skips tiny beacons after src but keeps real photos naming pixel`() {
        val html = """
            <img src="https://t.example.org/beacon.gif" width="1" height="1">
            <img src="https://cdn.example.org/logo.svg?v=2">
            <img src="https://cdn.example.org/google-pixel-10.jpg" width="1200" height="800">
        """.trimIndent()
        assertEquals("https://cdn.example.org/google-pixel-10.jpg", FeedParser.firstImage(html, "https://example.org/"))
    }

    @Test fun `typed input becomes a fetchable address`() {
        assertEquals("https://example.org", FeedParser.normalizeInput(" example.org "))
        assertEquals("https://example.org/feed", FeedParser.normalizeInput("http://example.org/feed"))
        assertNull(FeedParser.normalizeInput("r/android"))
        assertNull(FeedParser.normalizeInput("not a url"))
        assertNull(FeedParser.normalizeInput("localhost"))
        assertNull(FeedParser.normalizeInput("file:///etc/passwd"))
        assertNull(FeedParser.normalizeInput(""))
    }

    /**
     * Optional: point AEVUM_FEED_SAMPLES at a directory of downloaded feeds to check the parser
     * against the real thing. Skipped when the variable is not set; no samples live in the repo.
     */
    @Test fun `real feed samples parse when a sample directory is provided`() {
        val dir = System.getenv("AEVUM_FEED_SAMPLES")?.let(::File)
        assumeTrue(dir != null && dir.isDirectory)
        val files = dir!!.listFiles { f -> f.isFile }!!.sortedBy { it.name }
        assertTrue(files.isNotEmpty())
        for (file in files) {
            val feed = FeedParser.parse(file.readBytes(), "https://example.org/")
            assertNotNull("${file.name} did not parse", feed)
            val items = feed!!.items
            println("%-10s %-38s items=%2d dated=%2d images=%2d summaries=%2d".format(
                file.name, feed.title?.take(38), items.size, items.count { it.published != null },
                items.count { it.image != null }, items.count { it.summary.isNotBlank() },
            ))
            assertTrue("${file.name} has no items", items.isNotEmpty())
            assertTrue(items.all { it.title.isNotBlank() && it.link.startsWith("http") })
        }
    }
}
