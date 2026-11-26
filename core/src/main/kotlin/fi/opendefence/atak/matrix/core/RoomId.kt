package fi.opendefence.atak.matrix.core

/**
 * A Matrix room id, as the plugin's side of the binder hands it to the Matrix process. Two forms: '!' then an opaque id
 * and the server name, and, from room version 12, '!' then the create event's sha256 in unpadded URL-safe base64 (43
 * characters) and no server name. A deployment can hold rooms of both kinds.
 */
object RoomId {
    private val pattern = Regex("![A-Za-z0-9._=/+-]{1,200}:[a-z0-9.-]{1,253}|![A-Za-z0-9_-]{43}")

    fun isValid(id: String): Boolean = pattern.matches(id)
}
