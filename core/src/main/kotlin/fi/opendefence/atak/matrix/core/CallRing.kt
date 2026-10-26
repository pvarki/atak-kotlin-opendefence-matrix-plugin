package fi.opendefence.atak.matrix.core

/**
 * When an incoming call rings (docs/features.md, Calls, docs/ux.md UX-10): a direct message's call notice from the
 * other person, for a call still going that this user is not in, has not declined, and that was announced less than
 * [RING_MS] ago. A group call only notifies, and a ring never answers itself.
 */
object CallRing {
    /** How long a ring lasts: Element Call gives up calling about then. */
    const val RING_MS = 60_000L

    /** Element Call's notice of a call, as the room's latest event: who sent it, when, and who has answered it. */
    data class Notice(
        val sender: String,
        val sentAtMs: Long,
        val joined: Boolean,
        val declinedBy: List<String>,
    )

    fun rings(
        direct: Boolean,
        me: String,
        notice: Notice,
        inCall: List<String>,
        nowMs: Long,
    ): Boolean =
        direct && notice.sender != me && inCall.isNotEmpty() && me !in inCall && !notice.joined &&
            me !in notice.declinedBy && nowMs - notice.sentAtMs < RING_MS
}
