package fi.opendefence.atak.matrix.service

import fi.opendefence.atak.matrix.core.Rooms
import fi.opendefence.atak.matrix.ipc.RoomSummary
import org.matrix.rustcomponents.sdk.Client
import org.matrix.rustcomponents.sdk.JoinRule
import org.matrix.rustcomponents.sdk.Membership
import org.matrix.rustcomponents.sdk.RoomType
import org.matrix.rustcomponents.sdk.SpaceRoom

/**
 * The deployment's space and the rooms it offers that the user has not joined (docs/features.md, Room management). Only
 * rooms anyone, or any member of the space, may join: the rest need an invite. Other spaces stay in Element X.
 */
internal object Spaces {
    // A Matrix room id: '!' then an opaque id and the server name.
    val roomId = Regex("![A-Za-z0-9._=/+-]{1,200}:[a-z0-9.-]{1,253}")

    // ponytail: the first page of the space's rooms; paginate further when it holds more than a page
    fun joinable(): List<RoomSummary> =
        Matrix.signedIn(emptyList()) { client ->
            val space = deployment(client) ?: return@signedIn emptyList()
            val children = client.spaceService().spaceRoomList(space.roomId)
            children.paginate()
            children
                .rooms()
                .filter {
                    it.state != Membership.JOINED &&
                        it.roomType != RoomType.Space &&
                        (it.joinRule is JoinRule.Public || it.joinRule is JoinRule.Restricted)
                }.map {
                    RoomSummary().apply {
                        id = it.roomId
                        name = it.displayName
                        joinable = true
                        this.space = space.displayName
                        members = it.numJoinedMembers.toInt()
                        sender = ""
                        body = ""
                    }
                }
        }

    /** The deployment's space: the joined space the platform's bot made (core Rooms.deploymentSpace), or null. */
    suspend fun deployment(client: Client): SpaceRoom? {
        val spaces = client.spaceService().topLevelJoinedSpaces()
        val creators =
            spaces.associate {
                it.roomId to
                    client
                        .getRoom(it.roomId)
                        ?.roomInfo()
                        ?.creators
                        .orEmpty()
            }
        val id = Rooms.deploymentSpace(creators, client.userId().substringAfter(':'))
        return spaces.firstOrNull { it.roomId == id }
    }

    fun join(id: String): Boolean =
        Matrix.signedIn(false) { client ->
            require(roomId.matches(id)) { "not a room id" }
            client.joinRoomById(id)
            true
        }
}
