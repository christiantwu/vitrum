package io.github.christiantwu.aevum.data

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assume.assumeTrue
import org.junit.Test
import java.io.File

class AppClassifierTest {
    private fun kind(pkg: String, label: String = "", declared: Int = -1, roles: Set<AppRole> = emptySet(), system: Boolean = false) =
        AppClassifier.classify(AppFacts(pkg, label, declared, roles, system))

    @Test fun `well-known apps come from the list, makers by prefix`() {
        assertEquals(AppKind.Social, kind("com.whatsapp", "WhatsApp"))
        assertEquals(AppKind.Finance, kind("com.revolut.revolut", "Revolut"))
        assertEquals(AppKind.Ai, kind("com.mistral.chat", "Le Chat"))
        assertEquals(AppKind.Games, kind("com.supercell.clashofclans", "Clash of Clans"))
        assertEquals(AppKind.Productivity, kind("com.google.android.apps.docs.editors.sheets", "Sheets"))
    }

    @Test fun `the list wins over what an app handles`() {
        // Zoom answers texting, maps and dialling, but it is a meetings app.
        assertEquals(AppKind.Productivity, kind("us.zoom.videomeetings", "Zoom", roles = setOf(AppRole.Texting, AppRole.Maps, AppRole.Dialer)))
    }

    @Test fun `an app's own declared category comes next`() {
        assertEquals(AppKind.Games, kind("org.example.thing", "Thing", declared = 0))
        assertEquals(AppKind.Travel, kind("org.example.thing", "Thing", declared = 6))
    }

    @Test fun `then what it handles, the most telling job first`() {
        assertEquals(AppKind.Social, kind("org.example.sms", "Talk", roles = setOf(AppRole.Browser, AppRole.Texting)))
        assertEquals(AppKind.Utilities, kind("org.example.vpn", "Tunnel", roles = setOf(AppRole.Vpn)))
    }

    @Test fun `then the words in its name, whole words only`() {
        assertEquals(AppKind.Finance, kind("com.example.mobilebanking", "My Credit Union"))
        assertEquals(AppKind.Finance, kind("com.firstbank.app", "First"))
        assertEquals(AppKind.Travel, kind("com.example.app", "Northern Airlines"))
        assertEquals(AppKind.Ai, kind("ai.example.assistant", "Helper"))
        assertEquals(AppKind.Shopping, kind("com.example.groceries", "Fresh Groceries"))
        // "display" holds "pay", and "air.com.vudu" an "air", but neither is a word of its own.
        assertNull(kind("com.example.display", "Display Tuner"))
        assertNull(kind("air.com.example", "Thing"))
    }

    @Test fun `system apps with nothing else to go on are utilities, other apps are left out`() {
        assertEquals(AppKind.Utilities, kind("com.vendor.mystery", "Mystery", system = true))
        assertNull(kind("com.vendor.mystery", "Mystery"))
    }

    @Test fun `words split on dots, separators and camel case`() {
        assertEquals(listOf("com", "my", "bank", "mobile", "banking", "my", "bank"), AppClassifier.words("com.myBank.MobileBanking", "My Bank"))
    }

    /**
     * Not a test: prints how a list of apps would be sorted. Each line of the file named by
     * AEVUM_APP_LIST is "package [role,role] [system]"; nothing is printed or read otherwise.
     */
    @Test fun `sort a list of apps`() {
        val path = System.getenv("AEVUM_APP_LIST")
        assumeTrue(path != null)
        val apps = File(path!!).readLines().filter { it.isNotBlank() }.map { line ->
            val parts = line.trim().split(Regex("\\s+"))
            val roles = parts.getOrNull(1)?.takeIf { it != "-" }?.split(',')?.map { AppRole.valueOf(it) }?.toSet().orEmpty()
            AppFacts(parts[0], "", roles = roles, system = parts.getOrNull(2) == "system")
        }
        val sorted = apps.groupBy { AppClassifier.classify(it)?.label ?: "Other" }
        sorted.entries.sortedByDescending { it.value.size }.forEach { (name, list) ->
            println("$name (${list.size}): ${list.joinToString(" ") { it.packageName }}")
        }
    }
}
