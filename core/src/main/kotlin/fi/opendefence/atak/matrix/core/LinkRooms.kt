package fi.opendefence.atak.matrix.core

import java.security.MessageDigest

/**
 * Which chat a map link opens (docs/features.md, Map links). The admin's chat is one for the whole operation, kept in
 * ODMain's setup as a hash of the room's id, so the setup never holds an id: each phone finds the room among its own.
 */
object LinkRooms {
    private const val HASH_CHARS = 16
    private const val HEX = "0123456789abcdef"

    /** The first 16 hex characters, lower case, of the SHA-256 of [roomId]'s UTF-8 bytes. */
    fun hash(roomId: String): String {
        val digest = MessageDigest.getInstance("SHA-256").digest(roomId.toByteArray(Charsets.UTF_8))
        return buildString {
            for (byte in digest.take(HASH_CHARS / 2)) {
                append(HEX[(byte.toInt() shr 4) and 0xF])
                append(HEX[byte.toInt() and 0xF])
            }
        }
    }

    /** Whether [text] is a [hash]: 16 lower-case hex characters. */
    fun isHash(text: String): Boolean = text.length == HASH_CHARS && text.all { it in HEX }

    /**
     * The room a link opens: the user's own default [own] when they are in it, else the room of [joined] whose [hash]
     * is [admin], else null. An [admin] that is not a hash is ignored.
     */
    fun pick(
        own: String?,
        admin: String?,
        joined: List<String>,
    ): String? {
        if (own != null && own in joined) return own
        if (admin == null || !isHash(admin)) return null
        return joined.firstOrNull { hash(it) == admin }
    }
}
