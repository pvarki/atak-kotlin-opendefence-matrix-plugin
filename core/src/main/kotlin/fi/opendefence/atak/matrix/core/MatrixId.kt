package fi.opendefence.atak.matrix.core

/**
 * A TAK contact's Matrix user id. On the platform one callsign is the identity everywhere: MAS creates
 * `@<callsign, lowercased>:<server name>` at the user's first sign-in (docs/architecture.md). A callsign that cannot be
 * a Matrix localpart yields null, never a guess.
 */
object MatrixId {
    // Synapse's historical localpart characters, after lowercasing.
    private val localpart = Regex("[a-z0-9._=/+-]{1,64}")

    fun ofCallsign(
        callsign: String,
        serverName: String,
    ): String? {
        val part = callsign.trim().lowercase()
        return if (localpart.matches(part) && serverName.isNotEmpty()) "@$part:$serverName" else null
    }
}
