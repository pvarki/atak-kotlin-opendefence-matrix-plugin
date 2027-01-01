package fi.opendefence.atak.matrix.core

import java.util.UUID

/**
 * Send to Matrix behind ODMain's Send to… (docs/features.md, ODMain), Chat on ODMain's thumb bar, and map links in
 * chats: ODMatrix as a provider of ODMain's in-ATAK API, version 1 (`contract/IN-ATAK.md` in ODMain's repository).
 * Any app on the device can put a message on ATAK's bus, so every message read here is checked, and only the extras
 * the contract lists are read. A token proves only that its sender reads the bus, and is never logged.
 */
object OdMain {
    private const val API = "fi.opendefence.atak.main.api."
    const val DISCOVER = API + "HANDOFF_DISCOVER"
    const val OFFER = API + "HANDOFF_OFFER"
    const val WITHDRAW = API + "HANDOFF_WITHDRAW"
    const val HANDOFF = API + "HANDOFF"
    const val RESULT = "$HANDOFF.result"
    const val PING = API + "PING"
    const val PING_RESULT = "$PING.result"
    const val BAR_OFFER = API + "BAR_OFFER"
    const val BAR_WITHDRAW = API + "BAR_WITHDRAW"
    const val BAR_BADGE = API + "BAR_BADGE"
    const val BAR_TAP = API + "BAR_TAP"
    const val SETTING_OFFER = API + "SETTING_OFFER"
    const val SETTING_WITHDRAW = API + "SETTING_WITHDRAW"
    const val SETTING = API + "SETTING"
    const val SETTING_PICK = API + "SETTING_PICK"
    const val SETTING_PICK_RESULT = "$SETTING_PICK.result"

    private const val V = "1"
    private const val PROVIDER = "fi.opendefence.atak.matrix"

    /** The hand-off topics ODMatrix offers: Chat… (a copy of the item), Link in chat…, and the feed row's link. */
    const val ELEMENT = "element"
    const val LINK = "link"
    const val FEED_LINK = "feedlink"
    private val topics = setOf(ELEMENT, LINK, FEED_LINK)

    /** The setting the admin picks the operation's chat for map links in. */
    const val LINK_CHAT = "linkchat"

    /** What ODMain's PING reply says it takes (`has`): feed rows, and settings picked in the plugin. */
    const val FEED = "feed"
    const val PICK = "pick"
    private const val MAX_HAS = 64
    private const val BAR = "chat"
    private const val MAX_COUNT = 99 // the most ODMain's badge shows
    private const val MAX_LABEL = 24 // ODMain's longest text
    private const val MAX_MARKS = 2 // combining marks in a row that ODMain takes

    // A destination row in ODMain's Send to…, for every item that menu offers: points, drawings, range and bearing
    // lines and routes. Its tap goes on to the room picker, where the user chooses the chat (docs/ux.md, UX-15).
    private val chatRow = row(ELEMENT, "Chat…", "Keskustelu…", "send")

    private val token = Regex("[0-9a-f]{32}")
    private val version = Regex("[1-9][0-9]{0,2}")
    private val uid = Regex("[A-Za-z0-9._:-]{1,64}")

    private fun row(
        topic: String,
        label: String,
        labelFi: String,
        where: String,
    ) = mapOf(
        "topic" to topic,
        "label" to label,
        "label_fi" to labelFi,
        "app" to "ODMatrix",
        "symbol" to "10031000000000000000", // a friendly land unit frame, no type: ODMain requires one
        "ids" to "hunf",
        "where" to where,
        "any" to "1",
    )

    enum class State {
        OPEN,
        CANCEL,
        SENT,
        REFUSED,
    }

    /**
     * A hand-off ODMatrix acts on: [call] names it in every result, [uid] the map item, [topic] the row it came from,
     * and, for the feed row, [feed] the feed the item went to.
     */
    class Call(
        val call: String,
        val uid: String,
        val topic: String = ELEMENT,
        val feed: String? = null,
    ) {
        private val said = mutableSetOf<State>()

        /** The result for [state]: `open` at most once, then one other state, which ends the call; else null. */
        fun result(
            key: String,
            state: State,
        ): Map<String, String>? {
            if (said.any { it != State.OPEN } || !said.add(state)) return null
            return mapOf("v" to V, "call" to call, "state" to state.name.lowercase(), "key" to key)
        }
    }

    /** A new token: 32 lower-case hex characters, from a cryptographic random source. */
    fun token(): String = UUID.randomUUID().toString().replace("-", "")

    fun ping(id: String) = mapOf("v" to V, "id" to id)

    /**
     * Whether ODMain's Send to… lists this item: a uid it can carry, and a point, drawing, range and bearing line or
     * route. ODMatrix keeps its own button for every other item it shares.
     */
    fun inSendTo(
        uid: String,
        type: String,
    ): Boolean =
        this.uid.matches(uid) &&
            (type.startsWith("a-") || type.startsWith("b-m-p-") || type.startsWith("u-d-") || type == "u-rb-a" || type == "b-m-r")

    /** ODMain's nonce, from its reply to the PING [id] when it speaks this version; else null. */
    fun nonce(
        id: String,
        extra: (String) -> String?,
    ): String? {
        val v = extra("v")?.takeIf(version::matches)?.toInt() ?: return null
        val vmin = extra("vmin")?.takeIf(version::matches)?.toInt() ?: return null
        val nonce = extra("nonce")?.takeIf(token::matches) ?: return null
        return nonce.takeIf { extra("id") == id && V.toInt() in vmin..v }
    }

    /** The words of `has` in ODMain's PING reply, which [nonce] has already checked; empty when absent or malformed. */
    fun has(extra: (String) -> String?): Set<String> {
        val words = extra("has")?.takeIf { it.length in 1..MAX_HAS } ?: return emptySet()
        val each = words.split(',')
        return if (each.all { word -> word.isNotEmpty() && word.all { it in 'a'..'z' } }) each.toSet() else emptySet()
    }

    /** Chat… in Send to…: the item goes to a chat as a copy. */
    fun offer(
        nonce: String,
        key: String,
        ver: String,
    ) = provided(chatRow, ver, nonce, key)

    /** Link in chat… in Send to…, for every item that menu lists: the chat opens with a report that links the item. */
    fun linkOffer(
        nonce: String,
        key: String,
        ver: String,
    ) = provided(row(LINK, "Link in chat…", "Linkki keskusteluun…", "send"), ver, nonce, key)

    /**
     * The check row for a feed send, which ODMain shows when its PING reply says `has` [FEED]. Its `note` is the default
     * chat's name [chat] cut to 24 characters, or a request to pick one.
     */
    fun feedLinkOffer(
        nonce: String,
        key: String,
        ver: String,
        chat: String?,
        finnish: Boolean,
    ): Map<String, String> {
        val pick = if (finnish) "Valitse keskustelu" else "Pick a chat"
        val note = chat?.let { text(it, MAX_LABEL, ellipsis = true) } ?: pick
        return provided(row(FEED_LINK, "Link in chat", "Linkki keskusteluun", "feed") + ("note" to note), ver, nonce, key)
    }

    private fun provided(
        rows: Map<String, String>,
        ver: String,
        nonce: String,
        key: String,
    ) = mapOf("v" to V, "provider" to PROVIDER) + rows + mapOf("ver" to ver, "nonce" to nonce, "key" to key)

    fun withdraw(
        nonce: String,
        topic: String = ELEMENT,
    ) = mapOf("v" to V, "provider" to PROVIDER, "topic" to topic, "nonce" to nonce)

    /**
     * The admin's setting for the chat map links open, which ODMain shows when its PING reply says `has` [PICK]: picked
     * in ODMatrix's own picker. [label] and `note` are in the phone's language; the `note` is the admin chat's name
     * [admin] on this phone, cut to 24 characters, when this phone has the chat.
     */
    fun settingOffer(
        nonce: String,
        key: String,
        admin: String?,
        finnish: Boolean,
    ): Map<String, String> {
        val base =
            mapOf(
                "v" to V,
                "provider" to PROVIDER,
                "setting" to LINK_CHAT,
                "label" to if (finnish) "Linkkien keskustelu" else "Chat for map links",
                "pick" to "1",
                "nonce" to nonce,
                "key" to key,
            )
        val note = admin?.let { text(it, MAX_LABEL, ellipsis = false) } ?: return base
        return base + ("note" to note)
    }

    fun settingWithdraw(nonce: String) = mapOf("v" to V, "provider" to PROVIDER, "nonce" to nonce)

    /** The admin's chat as ODMain's SETTING says it: [hash] is [LinkRooms.hash] of the room, or null when the setup names none. */
    class AdminChat(
        val hash: String?,
    )

    /** ODMain's SETTING for the chat map links open, with ODMatrix's own provider and [key]; else null. */
    fun adminChat(
        key: String,
        extra: (String) -> String?,
    ): AdminChat? {
        if (extra("v") != V || extra("provider") != PROVIDER || extra("key") != key || extra("setting") != LINK_CHAT) return null
        val value = extra("value") ?: return AdminChat(null)
        return if (LinkRooms.isHash(value)) AdminChat(value) else null
    }

    /** The call of ODMain's request to pick the admin's chat, with ODMatrix's own provider and [key], and the setting; else null. */
    fun pick(
        key: String,
        extra: (String) -> String?,
    ): String? {
        if (extra("v") != V || extra("provider") != PROVIDER || extra("key") != key || extra("setting") != LINK_CHAT) return null
        return extra("call")?.takeIf(token::matches)
    }

    /**
     * The answer to a pick that chose the room [roomId], called [name]. [name] is cut to what ODMain takes as a caption;
     * when nothing is left, the caption is "Chat" ("Keskustelu" in Finnish).
     */
    fun picked(
        key: String,
        call: String,
        roomId: String,
        name: String?,
        finnish: Boolean,
    ) = mapOf(
        "v" to V,
        "call" to call,
        "key" to key,
        "state" to "picked",
        "value" to LinkRooms.hash(roomId),
        "caption" to (name?.let { text(it, MAX_LABEL, ellipsis = false) } ?: if (finnish) "Keskustelu" else "Chat"),
    )

    /** The answer to a pick the user left. */
    fun pickCancelled(
        key: String,
        call: String,
    ) = mapOf("v" to V, "call" to call, "key" to key, "state" to "cancel")

    // ODMain's text rule (`contract/IN-ATAK.md`): the Basic Multilingual Plane only, and no `|`, control, format, line,
    // paragraph, private-use, unassigned or noncharacter code point, nothing that draws nothing, at most 2 combining
    // marks in a row and none first, and something that is neither a space nor a mark. [raw] is made to fit rather than
    // refused: a chat's name is the user's, and one with an emoji must not drop the offer. Cut to [max], with an
    // ellipsis for the part left out when [ellipsis]. Null when nothing is left.
    private fun text(
        raw: String,
        max: Int,
        ellipsis: Boolean,
    ): String? {
        val line = StringBuilder()
        var marks = 0
        for (c in raw) {
            val type = Character.getType(c)
            when {
                Character.isISOControl(c) || type == Character.LINE_SEPARATOR.toInt() || type == Character.PARAGRAPH_SEPARATOR.toInt() -> {
                    // A line break is a space: the text is one line.
                    if (line.isNotEmpty() && line.last() != ' ') line.append(' ')
                    marks = 0
                }

                c == '|' || hidden(c) || refused(type) -> {
                    // dropped
                }

                isMark(type) -> {
                    if (line.isNotEmpty() && ++marks <= MAX_MARKS) line.append(c)
                }

                else -> {
                    marks = 0
                    line.append(c)
                }
            }
        }
        val whole = line.toString().trim().dropWhile { isMark(Character.getType(it)) }
        if (!drawn(whole)) return null
        if (whole.length <= max) return whole
        val cut = if (ellipsis) whole.take(max - 1).trimEnd() + "…" else whole.take(max).trimEnd()
        return cut.takeIf(::drawn)
    }

    // At least one character that is neither a space nor a mark.
    private fun drawn(text: String) = text.any { !it.isWhitespace() && !isMark(Character.getType(it)) }

    private fun isMark(type: Int) =
        type == Character.NON_SPACING_MARK.toInt() || type == Character.ENCLOSING_MARK.toInt() ||
            type == Character.COMBINING_SPACING_MARK.toInt()

    private fun refused(type: Int) =
        when (type) {
            Character.FORMAT.toInt(),
            Character.SURROGATE.toInt(),
            Character.PRIVATE_USE.toInt(),
            Character.UNASSIGNED.toInt(),
            -> true

            else -> false
        }

    // What draws nothing and is no format character: the grapheme joiner, the Hangul fillers, the Khmer inherent vowels,
    // the variation selectors, the blank Braille pattern, the object replacement, and the noncharacters of the plane.
    private fun hidden(c: Char) =
        c == '\u034F' ||
            c in '\u115F'..'\u1160' ||
            c in '\u17B4'..'\u17B5' ||
            c in '\u180B'..'\u180F' ||
            c == '\u2800' ||
            c == '\u3164' ||
            c in '\uFE00'..'\uFE0F' ||
            c == '\uFFA0' ||
            c == '\uFFFC' ||
            c in '\uFDD0'..'\uFDEF' ||
            c == '\uFFFE' ||
            c == '\uFFFF'

    /** Chat on ODMain's thumb bar, under the picture of ODMatrix's own toolbar item, which [icon] names. */
    fun barOffer(
        nonce: String,
        key: String,
        ver: String,
        icon: String,
    ) = mapOf(
        "v" to V,
        "provider" to PROVIDER,
        "topic" to BAR,
        "label" to "Chat",
        "label_fi" to "Keskustelu",
        "app" to "ODMatrix",
        "icon" to icon,
        "ver" to ver,
        "nonce" to nonce,
        "key" to key,
    )

    fun barWithdraw(nonce: String) = mapOf("v" to V, "provider" to PROVIDER, "topic" to BAR, "nonce" to nonce)

    /** The unread count on the Chat button: 0 shows none, and more than 99 shows 99. */
    fun badge(
        nonce: String,
        unread: Int,
    ) = mapOf("v" to V, "provider" to PROVIDER, "topic" to BAR, "count" to "${unread.coerceIn(0, MAX_COUNT)}", "nonce" to nonce)

    /** Whether a BAR_TAP is a tap on ODMatrix's own Chat button, with its [key] and a well-formed call. */
    fun tap(
        key: String,
        extra: (String) -> String?,
    ): Boolean =
        extra("v") == V && extra("provider") == PROVIDER && extra("topic") == BAR && extra("key") == key &&
            extra("call")?.let(token::matches) == true

    /**
     * A hand-off with ODMatrix's own provider and [key], for a topic of [offered], and a well-formed call and uid; else
     * null. A feed row's hand-off also names the feed, when its name is one a link may carry; else the link has none.
     */
    fun handoff(
        key: String,
        extra: (String) -> String?,
        offered: Set<String> = topics,
    ): Call? {
        if (extra("v") != V || extra("provider") != PROVIDER || extra("key") != key) return null
        val topic = extra("topic")?.takeIf { it in topics && it in offered } ?: return null
        val call = extra("call")?.takeIf(token::matches) ?: return null
        val item = extra("uid")?.takeIf(uid::matches) ?: return null
        val feed = if (topic == FEED_LINK) extra("feed")?.let { Lines.clean(it, MapLink.MAX) }?.takeIf { '|' !in it } else null
        return Call(call, item, topic, feed)
    }
}
