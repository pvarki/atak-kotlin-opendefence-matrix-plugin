package fi.opendefence.atak.matrix.core

/**
 * What CoT may cross Matrix (docs/features.md, Map items; docs/decisions.md B7). Out: map items a user chooses to
 * share, never tracks. In: the same kinds only, from senders on the user's homeserver, never touching the user's own
 * marker, a TAK contact, or an item another source placed. Inbound CoT goes to ATAK's internal dispatcher only; these
 * rules decide whether it gets there.
 */
object CotRules {
    /** The largest CoT a message carries. */
    const val MAX_BYTES = 16 * 1024

    /**
     * The type of ATAK's Quick Pic marker. It is sent as a pin and its photo, never as CoT, since receivers refuse it
     * ([kind] and [incoming] do not take it).
     */
    const val IMAGE = "b-i-x-i"
    private const val MAX_UID = 200

    // Points (2525 markers and map points), routes, drawings, and range and bearing lines. Nothing else: tasking, file
    // transfer, chat, missions and packages never cross.
    private val kinds = listOf("a-", "b-m-p-", "u-d-", "u-rb-a")
    private val exactly = setOf("b-m-r")

    // What a shared item's <detail> keeps: how it looks, what it is, and where its points are. Everything that makes
    // ATAK act on its own (a contact's endpoint, a team, images, video, files, emergencies, chat, web links) goes, as
    // do the sender's remarks, which come back once under the attribution.
    private val details =
        setOf(
            "contact",
            "usericon",
            "color",
            "__milsym",
            "__milicon",
            "precisionlocation",
            "status",
            "archive",
            "labels_on",
            "height",
            "height_unit",
            "ce_human_input",
            "strokeColor",
            "strokeWeight",
            "strokeStyle",
            "fillColor",
            "shape",
            "__shapeExtras",
            "link",
            "link_attr",
            "__routeinfo",
            "__navcues",
            "range",
            "bearing",
            "inclination",
            "rangeUnits",
            "bearingUnits",
            "northRef",
        )
    private val neverBelow = setOf("contact", "__group", "image", "__video", "fileshare", "emergency", "__chat", "remarks")
    private const val MAX_NAME = 64

    // Characters that hide text or break a line without being control characters.
    private val breaking =
        setOf(Character.FORMAT.toInt(), Character.LINE_SEPARATOR.toInt(), Character.PARAGRAPH_SEPARATOR.toInt())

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

    /**
     * Whether a map item's UID may name a file or a folder, which ATAK does for an item's attachments: 1 to 200
     * characters, no control character, no `/` or `\`, and no `..`.
     */
    fun safeUid(uid: String): Boolean =
        uid.isNotEmpty() && uid.length <= MAX_UID && uid.none { it.isISOControl() || it == '/' || it == '\\' } && ".." !in uid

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
            !safeUid(uid) -> Refusal.UID
            sender.substringAfter(':', "") != ownServer || ownServer.isEmpty() -> Refusal.OTHER_SERVER
            map.ownMarker -> Refusal.OWN_MARKER
            map.contact -> Refusal.CONTACT
            map.exists && map.placedBy != sender -> Refusal.OTHER_SOURCE
            else -> null
        }
    }

    /**
     * Whether a detail element of a shared item stays; [top] for a direct child of <detail>. An element with a web link
     * never stays, at any depth.
     */
    fun keepDetail(
        name: String,
        top: Boolean,
        attributes: Collection<String>,
    ): Boolean = "url" !in attributes && if (top) name in details else name !in neverBelow

    /** Whether an attribute of a kept element stays: a contact keeps only its callsign, so it never becomes one. */
    fun keepAttribute(
        element: String,
        attribute: String,
    ): Boolean = element != "contact" || attribute == "callsign"

    /** The remarks a placed item carries: who shared it, then what the sender said, without control characters. */
    fun remarks(
        from: String,
        said: String,
    ): String = listOf(from, clean(said, multiline = true)).filter { it.isNotBlank() }.joinToString("\n")

    /** A sender's display name for the attribution: one line, nothing hidden, at most 64 long. */
    fun name(display: String): String = line(display).take(MAX_NAME)

    /** Untrusted text as one line: no control or direction characters, nothing hidden. */
    fun line(text: String): String = clean(text, multiline = false)

    private fun clean(
        text: String,
        multiline: Boolean,
    ): String =
        text
            .filter { c -> (multiline && c == '\n') || !(c.isISOControl() || Character.getType(c) in breaking) }
            .trim()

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
