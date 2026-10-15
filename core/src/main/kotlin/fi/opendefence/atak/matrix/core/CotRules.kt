package fi.opendefence.atak.matrix.core

/**
 * What CoT may cross Matrix (PLAN.md R7, B7). Out: map items a user chooses to share, never tracks. In: the same kinds
 * only, from senders on our homeserver, never touching the user's own marker, a TAK contact, or an item another
 * source placed. Inbound CoT goes to ATAK's internal dispatcher only; these rules decide whether it gets there.
 */
object CotRules {
    /** The largest CoT a message carries. */
    const val MAX_BYTES = 16 * 1024
    private const val MAX_UID = 200

    // Points (2525 markers and map points), routes, drawings, and range and bearing lines. Nothing else: tasking, file
    // transfer, chat, missions and packages never cross.
    private val kinds = listOf("a-", "b-m-p-", "u-d-", "u-rb-a")
    private val exactly = setOf("b-m-r")

    /** Why a CoT item is refused; each has its own words in the pane. */
    enum class Refusal { SIZE, MARKUP, KIND, TRACK, UID, OWN_MARKER, CONTACT, OTHER_SOURCE, OTHER_SERVER, RATE }

    /** What ATAK's map says about an item's UID now. [placedBy] is the Matrix sender of an item ODMatrix placed. */
    class OnMap(
        val ownMarker: Boolean,
        val contact: Boolean,
        val exists: Boolean,
        val placedBy: String?,
    )

    /** Whether text may be handed to a CoT parser at all: small, and with no document type or entities. */
    fun markup(xml: String): Refusal? =
        when {
            xml.isEmpty() || xml.toByteArray(Charsets.UTF_8).size > MAX_BYTES -> Refusal.SIZE
            xml.contains("<!DOCTYPE", ignoreCase = true) || xml.contains("<!ENTITY", ignoreCase = true) -> Refusal.MARKUP
            else -> null
        }

    /** Whether a map item of this type, placed this way, may be shared. A machine-placed marker is a track. */
    fun kind(
        type: String,
        how: String,
    ): Refusal? =
        when {
            type !in exactly && kinds.none(type::startsWith) -> Refusal.KIND
            type.startsWith("a-") && how.startsWith("m-") -> Refusal.TRACK
            else -> null
        }

    /** Whether CoT a room member sent may go on the map; null when it may. */
    fun incoming(
        type: String,
        how: String,
        uid: String,
        sender: String,
        ownServer: String,
        map: OnMap,
    ): Refusal? {
        kind(type, how)?.let { return it }
        return when {
            uid.isEmpty() || uid.length > MAX_UID || uid.any { it.isISOControl() } -> Refusal.UID
            sender.substringAfter(':', "") != ownServer || ownServer.isEmpty() -> Refusal.OTHER_SERVER
            map.ownMarker -> Refusal.OWN_MARKER
            map.contact -> Refusal.CONTACT
            map.exists && map.placedBy != sender -> Refusal.OTHER_SOURCE
            else -> null
        }
    }

    /** At most [perMinute] items a minute from each sender. */
    class Rate(
        private val perMinute: Int,
    ) {
        private val recent = HashMap<String, ArrayDeque<Long>>()

        fun allow(
            sender: String,
            now: Long,
        ): Boolean {
            val times = recent.getOrPut(sender) { ArrayDeque() }
            while (times.isNotEmpty() && now - times.first() >= MINUTE_MS) times.removeFirst()
            if (times.size >= perMinute) return false
            times.addLast(now)
            return true
        }

        private companion object {
            const val MINUTE_MS = 60_000L
        }
    }
}
