package fi.opendefence.atak.matrix.service

import fi.opendefence.atak.matrix.ipc.Person
import org.matrix.rustcomponents.sdk.CreateRoomParameters
import org.matrix.rustcomponents.sdk.RoomPreset
import org.matrix.rustcomponents.sdk.RoomVisibility

/** Finding someone and the direct chat with them (docs/features.md, Rooms and messages). */
internal object People {
    private const val LIMIT = 20uL
    private const val MAX_TERM = 100

    // A Matrix user id as Synapse issues them: lowercase localpart, then the server name.
    val userId = Regex("@[a-z0-9._=/+-]{1,200}:[a-z0-9.-]{1,253}")

    fun search(term: String): List<Person> =
        Matrix.signedIn(emptyList()) { client ->
            val trimmed = term.trim()
            if (trimmed.isEmpty() || trimmed.length > MAX_TERM) return@signedIn emptyList()
            val me = client.userId()
            client.searchUsers(trimmed, LIMIT).results.filter { it.userId != me }.map {
                Person().apply {
                    userId = it.userId
                    name = it.displayName?.let { name -> shownName(name, it.userId) } ?: it.userId
                }
            }
        }

    fun directChat(with: String): String =
        Matrix.signedIn("") { client ->
            require(userId.matches(with)) { "not a user id" }
            client.getDmRoom(with)?.id() ?: run {
                // A TAK contact who has never signed in to Matrix has no account yet: no room for an unknown user.
                client.getProfile(with)
                client.createRoom(
                    CreateRoomParameters(
                        name = null,
                        isEncrypted = true,
                        isDirect = true,
                        visibility = RoomVisibility.Private,
                        preset = RoomPreset.TRUSTED_PRIVATE_CHAT,
                        invite = listOf(with),
                    ),
                )
            }
        }
}
