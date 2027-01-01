package fi.opendefence.atak.matrix.service

import android.util.Log
import fi.opendefence.atak.matrix.core.RoomId
import fi.opendefence.atak.matrix.core.Rooms
import fi.opendefence.atak.matrix.ipc.Member
import fi.opendefence.atak.matrix.ipc.RoomDetails
import kotlinx.coroutines.withTimeout
import org.json.JSONArray
import org.json.JSONObject
import org.matrix.rustcomponents.sdk.AllowRule
import org.matrix.rustcomponents.sdk.Client
import org.matrix.rustcomponents.sdk.CreateRoomParameters
import org.matrix.rustcomponents.sdk.JoinRule
import org.matrix.rustcomponents.sdk.MembershipState
import org.matrix.rustcomponents.sdk.PowerLevel
import org.matrix.rustcomponents.sdk.PowerLevels
import org.matrix.rustcomponents.sdk.Room
import org.matrix.rustcomponents.sdk.RoomHistoryVisibility
import org.matrix.rustcomponents.sdk.RoomMember
import org.matrix.rustcomponents.sdk.RoomPreset
import org.matrix.rustcomponents.sdk.RoomVisibility
import org.matrix.rustcomponents.sdk.SpaceRoom
import org.matrix.rustcomponents.sdk.UserPowerLevelUpdate
import uniffi.ruma_events.StateEventType

/**
 * Making and running rooms in the deployment's space (docs/features.md, Room management). The server enforces every
 * power level; what [details] reports only decides what the pane offers. Ids and text from ATAK are checked before they
 * reach the SDK.
 */
internal object RoomAdmin {
    private const val TAG = "OdMatrixRooms"
    private const val MAX_MEMBERS = 500
    private const val CHUNK = 100u
    private const val ECHO_MS = 15_000L

    fun space(): String = Matrix.signedIn("") { client -> deploymentSpace(client)?.displayName.orEmpty() }

    fun create(
        name: String,
        topic: String,
    ): String =
        Matrix.signedIn("") { client ->
            val title = requireNotNull(Rooms.name(name)) { "not a room name" }
            val about = requireNotNull(Rooms.topic(topic)) { "not a topic" }
            val space = checkNotNull(deploymentSpace(client)) { "no space to add rooms to" }
            val id =
                client.createRoom(
                    CreateRoomParameters(
                        name = title,
                        topic = about.ifEmpty { null },
                        isEncrypted = true,
                        isDirect = false,
                        visibility = RoomVisibility.Private,
                        preset = RoomPreset.PRIVATE_CHAT,
                        powerLevelContentOverride =
                            PowerLevels(
                                null,
                                null,
                                null,
                                null,
                                null,
                                null,
                                null,
                                null,
                                Rooms.NEW_ROOM_USERS,
                                Rooms.EVENTS,
                            ),
                        joinRuleOverride = JoinRule.Restricted(listOf(AllowRule.RoomMembership(space.roomId))),
                        historyVisibilityOverride = RoomHistoryVisibility.Joined,
                    ),
                )
            // A room that could not be added still opens; its info shows it is in no space.
            try {
                link(client, withTimeout(ECHO_MS) { client.awaitRoomRemoteEcho(id) }, space.roomId, true)
            } catch (e: Exception) {
                Log.w(TAG, "the new room is not in the space", e)
            }
            id
        }

    fun details(roomId: String): RoomDetails? =
        Matrix.signedIn(null) { client ->
            val room = room(client, roomId)
            val levels = room.getPowerLevels()
            val info = room.roomInfo()
            val me = client.userId()
            val own =
                Rooms.levelOf(
                    levels.userPowerLevels()[me],
                    levels.values().usersDefault,
                    me,
                    info.creators.orEmpty(),
                    info.privilegedCreatorsRole,
                )
            val spaces = client.spaceService()
            val parents = spaces.joinedParentsOfChild(roomId)
            val editable = spaces.editableSpaces().map { it.roomId }.toSet()
            RoomDetails().apply {
                name = info.displayName ?: info.rawName.orEmpty()
                topic = info.topic.orEmpty()
                direct = info.isDirect
                space = parents.firstOrNull()?.displayName.orEmpty()
                ownLevel = own
                canRename = levels.canOwnUserSendState(StateEventType.RoomName)
                canSetTopic = levels.canOwnUserSendState(StateEventType.RoomTopic)
                canInvite = levels.canOwnUserInvite()
                canRemove = levels.canOwnUserKick()
                canBan = levels.canOwnUserBan()
                canChangeRoles = levels.canOwnUserSendState(StateEventType.RoomPowerLevels)
                canUnlink = own >= Rooms.ADMIN && parents.any { it.roomId in editable }
                members = members(room)
            }
        }

    fun rename(
        roomId: String,
        name: String,
    ) = change { client -> room(client, roomId).setName(requireNotNull(Rooms.name(name)) { "not a room name" }) }

    fun setTopic(
        roomId: String,
        topic: String,
    ) = change { client -> room(client, roomId).setTopic(requireNotNull(Rooms.topic(topic)) { "not a topic" }) }

    fun invite(
        roomId: String,
        userId: String,
    ) = change { client -> room(client, roomId).inviteUserById(user(userId)) }

    fun remove(
        roomId: String,
        userId: String,
        ban: Boolean,
    ) = change { client ->
        val room = room(client, roomId)
        if (ban) room.banUser(user(userId), null) else room.kickUser(user(userId), null)
    }

    fun setRole(
        roomId: String,
        userId: String,
        level: Int,
    ) = change { client ->
        require(level == Rooms.MEMBER || level == Rooms.MODERATOR || level == Rooms.ADMIN) { "not a role" }
        room(client, roomId).updatePowerLevelsForUsers(listOf(UserPowerLevelUpdate(user(userId), level.toLong())))
    }

    fun removeFromSpace(roomId: String) =
        change { client ->
            val room = room(client, roomId)
            val spaces = client.spaceService()
            val editable = spaces.editableSpaces().map { it.roomId }.toSet()
            spaces.joinedParentIdsOfChild(roomId).filter { it in editable }.forEach { link(client, room, it, false) }
        }

    fun leave(roomId: String) = change { client -> room(client, roomId).leave() }

    // A change the server either makes or refuses; false for both a refusal and a failure.
    private fun change(step: suspend (Client) -> Unit): Boolean =
        Matrix.signedIn(false) { client ->
            step(client)
            true
        }

    private fun room(
        client: Client,
        roomId: String,
    ): Room {
        require(RoomId.isValid(roomId)) { "not a room id" }
        return checkNotNull(client.getRoom(roomId)) { "not a room of this user" }
    }

    private fun user(userId: String): String = userId.also { require(People.userId.matches(it)) { "not a user id" } }

    // The space's child and the room's parent, as matrixrmapi links the standard rooms, or empty to unlink. The SDK's
    // own helper reads both rooms' state from its cache, which a room made a moment ago does not have yet.
    private suspend fun link(
        client: Client,
        room: Room,
        spaceId: String,
        on: Boolean,
    ) {
        val space = checkNotNull(client.getRoom(spaceId)) { "not a space of this user" }
        val via = JSONArray().put(client.userId().substringAfter(':'))
        space.sendStateEventRaw("m.space.child", room.id(), (if (on) JSONObject().put("via", via) else JSONObject()).toString())
        room.sendStateEventRaw(
            "m.space.parent",
            spaceId,
            (if (on) JSONObject().put("via", via).put("canonical", true) else JSONObject()).toString(),
        )
    }

    // The space new rooms go into: the deployment's, when the user may add rooms to it (docs/features.md, Room
    // management).
    private suspend fun deploymentSpace(client: Client): SpaceRoom? =
        Spaces.deployment(client)?.takeIf { space -> client.spaceService().editableSpaces().any { it.roomId == space.roomId } }

    // Joined members, then invited ones; within each, by rank, then by name.
    private suspend fun members(room: Room): List<Member> {
        val all = room.members()
        val found = mutableListOf<RoomMember>()
        while (found.size < MAX_MEMBERS) found += all.nextChunk(CHUNK) ?: break
        return found
            .filter { it.membership is MembershipState.Join || it.membership is MembershipState.Invite }
            .sortedWith(
                compareBy({
                    it.membership is MembershipState.Invite
                }, { -level(it.powerLevel) }, { (it.displayName ?: it.userId).lowercase() }),
            ).map {
                Member().apply {
                    userId = it.userId
                    name = it.displayName?.let { name -> shownName(name, it.userId) } ?: it.userId
                    level = level(it.powerLevel)
                    invited = it.membership is MembershipState.Invite
                }
            }
    }

    // Room version 12 gives its creators unlimited power.
    private fun level(power: PowerLevel): Long = if (power is PowerLevel.Value) power.value else Rooms.UNLIMITED
}
