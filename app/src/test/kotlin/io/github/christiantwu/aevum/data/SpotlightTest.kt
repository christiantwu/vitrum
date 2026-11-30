package io.github.christiantwu.aevum.data

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class SpotlightTest {
    @Test fun `calculator evaluates arithmetic with precedence and parentheses`() {
        assertEquals("432", SpotlightCalculator.evaluate("24 * 18")?.formatted)
        assertEquals("65", SpotlightCalculator.evaluate("(150 + 45) / 3")?.formatted)
        assertEquals("1,024", SpotlightCalculator.evaluate("2^10")?.formatted)
        assertEquals("1024", SpotlightCalculator.evaluate("2^10")?.copyValue)
        assertEquals("17", SpotlightCalculator.evaluate("20% of 85")?.formatted)
        assertEquals("135", SpotlightCalculator.evaluate("125 * 1.08")?.formatted)
        assertEquals("6", SpotlightCalculator.evaluate("12 ÷ 2")?.formatted)
        assertEquals("14", SpotlightCalculator.evaluate("2 + 3 × 4")?.formatted)
    }

    @Test fun `calculator ignores plain numbers and invalid expressions`() {
        assertNull(SpotlightCalculator.evaluate("2026"))
        assertNull(SpotlightCalculator.evaluate("-42"))
        assertNull(SpotlightCalculator.evaluate("hello"))
        assertNull(SpotlightCalculator.evaluate("10 / 0"))
        assertNull(SpotlightCalculator.evaluate("5 +"))
    }

    @Test fun `settings search ranks prefix matches first and matches keywords`() {
        val wifi = SpotlightSettings.search("wi")
        assertTrue(wifi.isNotEmpty())
        assertEquals("wifi", wifi.first().id)

        val adb = SpotlightSettings.search("adb")
        assertTrue(adb.any { it.id == "developer" })

        val dark = SpotlightSettings.search("dark mode")
        assertTrue(dark.any { it.id == "display" })
    }

    @Test fun `quick actions recognize urls phone numbers and web search`() {
        val urlActions = SpotlightQuickActions.forQuery("grapheneos.org")
        val openUrl = urlActions.filterIsInstance<QuickActionHit.OpenUrl>().singleOrNull()
        assertNotNull(openUrl)
        assertEquals("https://grapheneos.org", openUrl!!.url)

        val phoneActions = SpotlightQuickActions.forQuery("+1 555-234-5678")
        assertTrue(phoneActions.any { it is QuickActionHit.CallOrText })
        assertTrue(phoneActions.any { it is QuickActionHit.WebSearch })
    }

    @Test fun `file formatting and kind badges work cleanly`() {
        assertEquals("512 B", formatFileSize(512))
        assertEquals("2.5 KB", formatFileSize(2560))
        assertEquals("1.5 MB", formatFileSize(1_572_864))
        assertEquals("PDF", fileKindLabel("application/pdf", "invoice.pdf"))
        assertEquals("IMG", fileKindLabel("image/jpeg", "photo.jpg"))
        assertEquals("ZIP", fileKindLabel(null, "backup.zip"))
    }

    @Test fun `dates and phone numbers are not sums`() {
        assertNull(SpotlightCalculator.evaluate("2026-11-28"))
        assertNull(SpotlightCalculator.evaluate("28.11.2026"))
        assertNull(SpotlightCalculator.evaluate("11/28/2026"))
        assertNull(SpotlightCalculator.evaluate("555-1234"))
        assertNull(SpotlightCalculator.evaluate("(555) 123-4567"))
        assertNull(SpotlightCalculator.evaluate("+1 555 123 4567"))
        // Spaced out, or short, it is still a subtraction.
        assertEquals("900", SpotlightCalculator.evaluate("1000 - 100")?.formatted)
        assertEquals("75", SpotlightCalculator.evaluate("100-25")?.formatted)
        assertEquals("0.125", SpotlightCalculator.evaluate("1/2/4")?.formatted)
    }

    @Test fun `commas follow the user's decimal mark`() {
        assertEquals("1,001", SpotlightCalculator.evaluate("1,000+1")?.formatted)
        assertEquals("1001", SpotlightCalculator.evaluate("1,000+1")?.copyValue)
        assertEquals("3", SpotlightCalculator.evaluate("1,5*2", decimal = ',')?.formatted)
        assertEquals("1,001", SpotlightCalculator.evaluate("1.000+1", decimal = ',')?.formatted)
    }

    @Test fun `only the web row is not something found on the phone`() {
        assertEquals(false, SpotlightResults(quickActions = listOf(QuickActionHit.WebSearch("x"))).foundOnPhone)
        assertEquals(true, SpotlightResults(quickActions = listOf(QuickActionHit.CallOrText("5551234"))).foundOnPhone)
    }

    @Test fun `contacts whose name matches come before ones matched on something else, starred breaking ties`() {
        data class C(val name: String, val starred: Boolean)
        val found = listOf(
            C("Alex Brown", starred = true),       // matched on an email, say
            C("Torry Wifi", starred = false),      // a word in the name starts with it
            C("Wifi Guy", starred = false),        // the name starts with it
            C("Kiwifi Shop", starred = false),     // the name holds it
            C("Wifi Desk", starred = true),        // starts with it, and starred
        )
        val ranked = ContactRanking.best("wifi", found, 10, name = { it.name }, starred = { it.starred }).map { it.name }
        assertEquals(listOf("Wifi Desk", "Wifi Guy", "Torry Wifi", "Kiwifi Shop", "Alex Brown"), ranked)
        assertEquals(listOf("Wifi Desk", "Wifi Guy"), ContactRanking.best("wifi", found, 2, name = { it.name }, starred = { it.starred }).map { it.name })
    }

    @Test fun `contact names are compared as Android does, word by word and without accents`() {
        assertEquals(0, ContactRanking.tier("jose", "José Ramírez"))
        assertEquals(1, ContactRanking.tier("brien", "Pat O'Brien"))
        assertEquals(2, ContactRanking.tier("obrien", "Pat O'Brien"))
        assertEquals(0, ContactRanking.tier("john smi", "John A. Smith"))
        assertEquals(1, ContactRanking.tier("smith john", "John Smith"))
        assertEquals(3, ContactRanking.tier("john smi", "Jane Doe"))
        data class C(val name: String, val starred: Boolean = false)
        val found = listOf(C("John A. Smith"), C("John Smithers"), C("Jane Doe", starred = true))
        assertEquals(listOf("John A. Smith", "John Smithers", "Jane Doe"),
            ContactRanking.best("john smith", found, 6, name = { it.name }, starred = { it.starred }).map { it.name })
    }
}
