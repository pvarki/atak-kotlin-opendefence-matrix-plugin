package fi.opendefence.atak.matrix.service

import fi.opendefence.atak.matrix.core.RoomId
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
        // Only on the deployment's server is the bot's name the platform's own; on another server anyone could register it
        // (docs/decisions.md B20).
        val id = Rooms.deploymentSpace(creators, Matrix.deploymentServer() ?: return null)
        return spaces.firstOrNull { it.roomId == id }
    }

    fun join(id: String): Boolean =
        Matrix.signedIn(false) { client ->
            require(RoomId.isValid(id)) { "not a room id" }
            client.joinRoomById(id)
            true
        }
}
