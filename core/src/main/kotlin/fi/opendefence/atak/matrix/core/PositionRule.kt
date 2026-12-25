package fi.opendefence.atak.matrix.core

/** Where the user's position may go with a message (docs/features.md, Location on messages; docs/decisions.md B21). */
object PositionRule {
    /** Why a room may or may not carry the position. Its ordinal is not used across the binder: see ITimelineListener.RULE_*. */
    enum class Verdict { ALLOWED, NOT_ENCRYPTED, OTHER_SERVER, UNKNOWN }

    /** A room member as the rule sees them: [reads] is false for one who left, was banned or only knocks. */
    class Member(
        val userId: String,
        val reads: Boolean,
    )

    /** The setting that lets every server see the position; the default. */
    const val EVERY = "*"

    // The setting comes from a text field: cap it before any matching, and keep the list short.
    private const val MAX_SETTING = 2000
    private const val MAX_SERVERS = 50
    private val separator = Regex("[,\\s]+")

    private fun isSeparator(char: Char) = char == ',' || char.isWhitespace()

    /**
     * The servers [setting] names, lower case; null when it says every server. Entries that are not server names are
     * left out.
     */
    fun servers(setting: String): Set<String>? {
        var entries = setting.take(MAX_SETTING).split(separator).filter { it.isNotEmpty() }
        // A cap that falls inside an entry leaves a piece of a name, which could be another server's name: drop it.
        if (setting.length > MAX_SETTING && !isSeparator(setting[MAX_SETTING - 1]) && !isSeparator(setting[MAX_SETTING])) {
            entries = entries.dropLast(1)
        }
        if (entries.any { it == EVERY }) return null
        val names = LinkedHashSet<String>()
        for (entry in entries) {
            if (names.size >= MAX_SERVERS) break
            OtherServer.parse(entry)?.let { names += it }
        }
        return names
    }

    /** [setting] as stored and shown: "*", or the valid server names joined by ", ", or "" for the user's own server only. */
    fun normal(setting: String): String = servers(setting)?.joinToString(", ") ?: EVERY

    /**
     * The verdict for a room, and for OTHER_SERVER the first counted member's server that is neither [own] nor in
     * [trusted]. [encrypted] null: not known yet. [members] null: not loaded yet. [trusted] null: every server, so the
     * members are not looked at and encryption alone decides.
     */
    fun of(
        encrypted: Boolean?,
        members: List<Member>?,
        own: String,
        trusted: Set<String>?,
    ): Pair<Verdict, String?> {
        if (encrypted == false) return Verdict.NOT_ENCRYPTED to null
        if (encrypted == null) return Verdict.UNKNOWN to null
        if (trusted == null) return Verdict.ALLOWED to null
        if (own.isBlank() || members == null) return Verdict.UNKNOWN to null
        val ours = own.lowercase()
        val other = members.firstOrNull { it.reads && serverOf(it.userId).let { server -> server != ours && server !in trusted } }
        return if (other == null) Verdict.ALLOWED to null else Verdict.OTHER_SERVER to serverOf(other.userId)
    }

    /** The server of a Matrix user id (`@name:server`), lower case; "" when it has none. */
    fun serverOf(userId: String): String = userId.substringAfter(':', "").lowercase()
}
