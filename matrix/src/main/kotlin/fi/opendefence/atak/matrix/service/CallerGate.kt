package fi.opendefence.atak.matrix.service

import android.content.pm.PackageManager
import android.util.Log

// The plugin's one logcat tag, on both sides of the binder.
internal const val TAG = "OdMatrix"

/**
 * Lets only ATAK onto the Matrix process's binder (docs/security.md, attack 3): the calling UID must belong to exactly
 * ATAK's package, signed by a pinned certificate. Checked on every transaction; a passing UID is remembered.
 */
internal class CallerGate(
    private val packages: PackageManager,
    private val signers: List<ByteArray>,
) {
    @Volatile private var admitted = NONE

    fun check(uid: Int) {
        if (uid == admitted) return
        val names = packages.getPackagesForUid(uid)?.toList().orEmpty()
        if (!permits(names) { signers.any { sha256 -> packages.hasSigningCertificate(ATAK, sha256, PackageManager.CERT_INPUT_SHA256) } }) {
            Log.e(TAG, "AUDIT refused binder caller uid=$uid packages=$names")
            throw SecurityException("caller refused")
        }
        admitted = uid
    }

    companion object {
        const val ATAK = "com.atakmap.app.civ"
        private const val NONE = -1

        /** Only a UID that is ATAK alone (no shared user ID) and signed by a pinned key. */
        fun permits(
            packages: List<String>,
            signedByPin: () -> Boolean,
        ) = packages == listOf(ATAK) && signedByPin()

        /** The pins from BuildConfig: comma-separated SHA-256 digests, colons allowed. Empty means refuse everyone. */
        fun pins(config: String): List<ByteArray> =
            config.split(',').map { it.replace(":", "").trim() }.filter(String::isNotEmpty).map { hex ->
                require(hex.length == 64 && hex.all { it in "0123456789abcdefABCDEF" }) { "not a SHA-256 digest: $hex" }
                ByteArray(32) { hex.substring(it * 2, it * 2 + 2).toInt(16).toByte() }
            }
    }
}
