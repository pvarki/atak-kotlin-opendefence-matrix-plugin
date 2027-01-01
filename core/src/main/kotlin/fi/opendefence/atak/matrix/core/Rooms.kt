package fi.opendefence.atak.matrix.core

/**
 * Rooms of the deployment's space (docs/features.md, Room management): the space a new room goes into, its power
 * levels, and what one member may do to another. The server enforces the levels; these decide only what the pane
 * offers.
 */
object Rooms {
    const val MEMBER = 0
    const val MODERATOR = 50
    const val ADMIN = 100

    const val MAX_NAME = 100
    const val MAX_TOPIC = 1000

    /**
     * A new room's levels by event type, in full, since an override replaces Synapse's own map: Synapse's defaults, and
     * the call events at 0 as matrixrmapi sets them in the standard rooms, so that Element X calls work.
     */
    val EVENTS: Map<String, Int> =
        mapOf(
            "m.room.name" to MODERATOR,
            "m.room.avatar" to MODERATOR,
            "m.room.canonical_alias" to MODERATOR,
            "m.room.topic" to MODERATOR,
            "m.room.power_levels" to ADMIN,
            "m.room.history_visibility" to ADMIN,
            "m.room.encryption" to ADMIN,
            "m.room.tombstone" to ADMIN,
            "m.room.server_acl" to ADMIN,
            "m.call.invite" to MEMBER,
            "m.call.answer" to MEMBER,
            "m.call.hangup" to MEMBER,
            "m.call.candidates" to MEMBER,
            "m.call.negotiate" to MEMBER,
            "m.call.reject" to MEMBER,
            "m.call.select_answer" to MEMBER,
            "org.matrix.msc3401.call" to MEMBER,
            "org.matrix.msc3401.call.member" to MEMBER,
        )

    /** The platform's bot (matrixrmapi's `SYNAPSE_BOT_USERNAME`), which makes the deployment's space. */
    const val BOT = "matrixrmapi-bot"

    /**
     * The deployment's space among the user's spaces, given each one's creators: the one the platform's bot made on
     * the user's server. Only the deployment's server is asked: there no user can make a room whose creator is the bot,
     * so a lookalike name or alias cannot stand in.
     */
    fun deploymentSpace(
        creators: Map<String, List<String>>,
        server: String,
    ): String? = creators.entries.firstOrNull { (_, made) -> "@$BOT:$server" in made }?.key

    /**
     * The users a new room's request names: nobody (docs/decisions.md B14). The server gives the creator the room's top
     * level itself: in its `users` map up to room version 11, and by the creation alone in version 12, where a `users`
     * entry for the creator is refused. An override replaces that map whole, so the request leaves it out, which the
     * SDK does for an empty map. Copying the space's admins would leave a demoted admin with power nobody could take
     * back.
     */
    val NEW_ROOM_USERS: Map<String, Int> = emptyMap()

    /** The level the pane gives a user whose power has no limit: a creator of a room whose version says so. */
    const val UNLIMITED = Long.MAX_VALUE

    /**
     * The level [user] holds in a room. Where the room's version gives its creators unlimited power (version 12,
     * [privilegedCreators]), they are not in the power levels' `users` map, so [listed] is null for them: reading that
     * as the default would show a creator as an ordinary member. Otherwise [listed], or [default] for a user the map
     * does not name.
     */
    fun levelOf(
        listed: Long?,
        default: Long,
        user: String,
        creators: List<String>,
        privilegedCreators: Boolean,
    ): Long = if (privilegedCreators && user in creators) UNLIMITED else listed ?: default

    /** The role a level shows as: admin, moderator or member. */
    fun role(level: Long): Int =
        when {
            level >= ADMIN -> ADMIN
            level >= MODERATOR -> MODERATOR
            else -> MEMBER
        }

    /** Whether a member at [own] may remove, ban or change a member at [target]: only one who ranks lower. */
    fun outranks(
        own: Long,
        target: Long,
    ): Boolean = own > target

    /** The roles a member at [own] may give one at [target]: up to their own level, and not the one already held. */
    fun rolesFor(
        own: Long,
        target: Long,
    ): List<Int> =
        if (outranks(own, target)) listOf(MEMBER, MODERATOR, ADMIN).filter { it <= own && it.toLong() != target } else emptyList()

    /** A room name as typed, trimmed; null when empty, too long, or holding control characters. */
    fun name(text: String): String? = text.trim().takeIf { it.isNotEmpty() && it.length <= MAX_NAME && it.none(Char::isISOControl) }

    /**
     * A topic as typed, trimmed; empty clears it. Null when too long, or holding control characters other than new
     * lines.
     */
    fun topic(text: String): String? = text.trim().takeIf { it.length <= MAX_TOPIC && it.none { c -> c.isISOControl() && c != '\n' } }
}
