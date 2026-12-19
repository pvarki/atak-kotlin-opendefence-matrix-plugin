package fi.opendefence.atak.matrix.core

import java.util.UUID

/**
 * Send to Matrix behind ODMain's Send to… (docs/features.md, ODMain), and Chat on ODMain's thumb bar: ODMatrix as
 * a provider of ODMain's in-ATAK API, version 1 (`contract/IN-ATAK.md` in ODMain's repository). Any app on the
 * device can put a message on ATAK's bus, so every message read here is checked, and only the extras the contract
 * lists are read. A token proves only that its sender reads the bus, and is never logged.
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

    private const val V = "1"
    private const val PROVIDER = "fi.opendefence.atak.matrix"
    private const val TOPIC = "element"
    private const val BAR = "chat"
    private const val MAX_COUNT = 99 // the most ODMain's badge shows

    // A destination row in ODMain's Send to…, for every item that menu offers: points, drawings, range and bearing
    // lines and routes. Its tap goes on to the room picker, where the user chooses the chat (docs/ux.md, UX-15).
    private val offered =
        mapOf(
            "topic" to TOPIC,
            "label" to "Chat…",
            "label_fi" to "Keskustelu…",
            "app" to "ODMatrix",
            "symbol" to "10031000000000000000", // a friendly land unit frame, no type: ODMain requires one
            "ids" to "hunf",
            "where" to "send",
            "any" to "1",
        )

    private val token = Regex("[0-9a-f]{32}")
    private val version = Regex("[1-9][0-9]{0,2}")
    private val uid = Regex("[A-Za-z0-9._:-]{1,64}")

    enum class State {
        OPEN,
        CANCEL,
        SENT,
        REFUSED,
    }

    /** A hand-off ODMatrix acts on: [call] names it in every result, [uid] the map item. */
    class Call(
        val call: String,
        val uid: String,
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

    fun offer(
        nonce: String,
        key: String,
        ver: String,
    ) = mapOf("v" to V, "provider" to PROVIDER) + offered + mapOf("ver" to ver, "nonce" to nonce, "key" to key)

    fun withdraw(nonce: String) = mapOf("v" to V, "provider" to PROVIDER, "topic" to TOPIC, "nonce" to nonce)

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

    /** A hand-off with ODMatrix's own provider, topic and [key], and a well-formed call and uid; else null. */
    fun handoff(
        key: String,
        extra: (String) -> String?,
    ): Call? {
        if (extra("v") != V || extra("provider") != PROVIDER || extra("topic") != TOPIC || extra("key") != key) return null
        val call = extra("call")?.takeIf(token::matches) ?: return null
        return extra("uid")?.takeIf(uid::matches)?.let { Call(call, it) }
    }
}
