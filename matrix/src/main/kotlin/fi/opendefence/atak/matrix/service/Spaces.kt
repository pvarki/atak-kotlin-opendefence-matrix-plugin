package fi.opendefence.atak.matrix.service

import fi.opendefence.atak.matrix.ipc.RoomSummary
import org.matrix.rustcomponents.sdk.JoinRule
import org.matrix.rustcomponents.sdk.Membership
import org.matrix.rustcomponents.sdk.RoomType

/**
 * The rooms the user's spaces offer and they have not joined (PLAN.md R5: ODMatrix uses rooms, Element X manages
 * them). Only rooms anyone, or any member of the space, may join: the rest need an invite.
 */
internal object Spaces {
    // A Matrix room id: '!' then an opaque id and the server name.
    private val roomId = Regex("![A-Za-z0-9._=/+-]{1,200}:[a-z0-9.-]{1,253}")

    // ponytail: the first page of each space's rooms; paginate further when a space holds more than a page
    fun joinable(): List<RoomSummary> =
        Matrix.signedIn(emptyList()) { client ->
            val spaces = client.spaceService()
            spaces
                .topLevelJoinedSpaces()
                .flatMap { space ->
                    val children = spaces.spaceRoomList(space.roomId)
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
                }.distinctBy { it.id }
        }

    fun join(id: String): Boolean =
        Matrix.signedIn(false) { client ->
            require(roomId.matches(id)) { "not a room id" }
            client.joinRoomById(id)
            true
        }
}
