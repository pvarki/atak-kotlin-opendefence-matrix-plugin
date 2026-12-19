package fi.opendefence.atak.matrix.core

import java.security.MessageDigest

/**
 * Element X users' live locations on ATAK's map (docs/features.md, Live locations), held to the rules for map items for
 * what comes in: a person on the user's homeserver who is neither the user nor a TAK contact, sharing now, from a fix
 * at most [FRESH_MS] old, at a valid position. One marker per person, at their newest fix, under a UID that cannot
 * name a TAK contact or the user.
 */
object LiveLocations {
    const val FRESH_MS = 10 * 60_000L
    const val MAX = 100
    private const val SKEW_MS = 60_000L
    private const val UID_PREFIX = "odmatrix-live."
    private const val UID_HEX = 32

    /** A share as the Matrix process reports it; [geoUri] and [fixMs] are its last location, if it has one. */
    data class Share(
        val userId: String,
        val name: String,
        val startMs: Long,
        val timeoutMs: Long,
        val geoUri: String?,
        val fixMs: Long,
    )

    /** A marker to show: whose, where, from when, and when it goes stale. */
    data class Marker(
        val userId: String,
        val name: String,
        val uid: String,
        val position: Position,
        val fixMs: Long,
        val staleMs: Long,
    )

    /** The markers to show now, newest first. [me] is the user's Matrix id, [tak] the TAK contacts' Matrix ids. */
    fun markers(
        shares: List<Share>,
        me: String,
        server: String,
        tak: Set<String>,
        nowMs: Long,
    ): List<Marker> =
        shares
            .asSequence()
            .filter { it.userId != me && it.userId.substringAfter(':', "") == server && it.userId !in tak }
            .filter { nowMs < it.startMs + it.timeoutMs && nowMs - it.fixMs in -SKEW_MS..FRESH_MS }
            .mapNotNull { share -> share.geoUri?.let(Position::parse)?.let { share to it } }
            .groupBy { it.first.userId }
            .values
            .map { fixes -> fixes.maxBy { it.first.fixMs } }
            .sortedByDescending { it.first.fixMs }
            .take(MAX)
            .map { (s, at) -> Marker(s.userId, CotRules.name(s.name), uid(s.userId), at, s.fixMs, staleAt(s)) }
            .toList()

    // The share's end, or FRESH_MS after its fix, whichever comes first.
    private fun staleAt(s: Share) = minOf(s.startMs + s.timeoutMs, s.fixMs + FRESH_MS)

    /** The marker's UID: a hash of the Matrix id, which may hold characters a UID must not. */
    fun uid(userId: String): String =
        UID_PREFIX +
            MessageDigest
                .getInstance("SHA-256")
                .digest(userId.toByteArray())
                .joinToString("") { "%02x".format(it) }
                .take(UID_HEX)
}
