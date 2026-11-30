package io.github.christiantwu.aevum.share

import org.junit.Assert.assertEquals
import org.junit.Assert.assertThrows
import org.junit.Test

class SetupTrustTest {
    @Test fun `the author's certificates are two distinct SHA-256 digests`() {
        assertEquals(2, SetupTrust.AUTHOR_CERTIFICATES.size)
        SetupTrust.AUTHOR_CERTIFICATES.forEach { assertEquals(32, it.size) }
        assertEquals(2, SetupTrust.AUTHOR_CERTIFICATES.map { it.toList() }.toSet().size)
    }

    @Test fun `a digest is read byte by byte`() {
        val digest = SetupTrust.digest("CE" + "00".repeat(30) + "0F")
        assertEquals(0xCE.toByte(), digest.first())
        assertEquals(0x0F.toByte(), digest.last())
    }

    @Test fun `anything but 64 upper-case hex digits is refused`() {
        assertThrows(IllegalArgumentException::class.java) { SetupTrust.digest("CE:F6") }
        assertThrows(IllegalArgumentException::class.java) { SetupTrust.digest("ce" + "00".repeat(31)) }
    }
}
