package io.github.christiantwu.aevum.ui

import java.io.File
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * Shared screens take their icon styles from the skin. One that made its own would draw its icons
 * outside the icon theme: folder minis did, and stayed in full colour while every icon around
 * them was themed. Read as source, since nothing at run time can tell a made style from the skin's.
 */
class IconStyleSourceTest {
    private val screens = File("src/main/kotlin/io/github/christiantwu/aevum/ui")

    @Test fun `no shared screen makes an icon style of its own`() {
        val files = screens.walkTopDown().filter { it.extension == "kt" }.toList()
        assertTrue("no screens found under $screens", files.size > 5)
        val made = Regex("""\bIconStyle\s*\(""")
        val offenders = files.filter { made.containsMatchIn(code(it.readText())) }.map { it.name }
        assertTrue("these make an IconStyle instead of using the skin's: $offenders", offenders.isEmpty())
    }

    /** [source] without its comments, which may name a style without making one. */
    private fun code(source: String): String =
        source.replace(Regex("""/\*[\s\S]*?\*/"""), "").replace(Regex("""//[^\n]*"""), "")
}
