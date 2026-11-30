package io.github.christiantwu.aevum.share

import android.content.pm.PackageManager

/**
 * Whether the other Aevum app may be handed this app's setup, or hand over its own. Either both
 * apps are signed with the same key (any pair built on one machine), or both are signed with keys
 * of the author's: Aevum and Vitrum as the author publishes them have keys of their own.
 */
internal object SetupTrust {
    /** SHA-256 of the author's signing certificates. */
    val AUTHOR_CERTIFICATES: List<ByteArray> = listOf(
        "CEF6C98B248AD0C165ECBF25FB9B1DF1C9D5532A66FB8DDD9D9B2E60AB200FDC", // Aevum
        "D71C2DFD435C5BD883CF4EA16078A3144F8EF16075E488CACEEFC37116CA8095", // Vitrum
    ).map(::digest)

    /** For the app looking for the other: [own] is this app, [other] the other Aevum app. */
    fun trusts(pm: PackageManager, own: String, other: String): Boolean =
        pm.checkSignatures(own, other) == PackageManager.SIGNATURE_MATCH ||
            (byAuthor { pm.hasSigningCertificate(own, it, PackageManager.CERT_INPUT_SHA256) } &&
                byAuthor { pm.hasSigningCertificate(other, it, PackageManager.CERT_INPUT_SHA256) })

    /** For the app being asked: [ownUid] is this app, [callerUid] the app asking. */
    fun trustsCaller(pm: PackageManager, ownUid: Int, callerUid: Int): Boolean =
        pm.checkSignatures(ownUid, callerUid) == PackageManager.SIGNATURE_MATCH ||
            (byAuthor { pm.hasSigningCertificate(ownUid, it, PackageManager.CERT_INPUT_SHA256) } &&
                byAuthor { pm.hasSigningCertificate(callerUid, it, PackageManager.CERT_INPUT_SHA256) })

    private inline fun byAuthor(signedWith: (ByteArray) -> Boolean) = AUTHOR_CERTIFICATES.any(signedWith)

    /** 64 hex digits as the 32 bytes of a SHA-256 digest. */
    internal fun digest(hex: String): ByteArray {
        require(hex.length == 64 && hex.all { it in '0'..'9' || it in 'A'..'F' }) { "not a SHA-256 digest: $hex" }
        return ByteArray(32) { hex.substring(it * 2, it * 2 + 2).toInt(16).toByte() }
    }
}
