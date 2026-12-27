package fi.opendefence.atak.matrix.service

import android.util.Log
import fi.opendefence.atak.matrix.core.DisplayName
import fi.opendefence.atak.matrix.core.PositionRule
import fi.opendefence.atak.matrix.ipc.RoomSummary
import kotlinx.coroutines.runBlocking
import org.matrix.rustcomponents.sdk.LatestEventValue
import org.matrix.rustcomponents.sdk.Membership
import org.matrix.rustcomponents.sdk.ProfileDetails
import org.matrix.rustcomponents.sdk.Room
import org.matrix.rustcomponents.sdk.RoomInfo
import org.matrix.rustcomponents.sdk.RoomListEntriesDynamicFilterKind
import org.matrix.rustcomponents.sdk.RoomListEntriesListener
import org.matrix.rustcomponents.sdk.RoomListEntriesUpdate
import org.matrix.rustcomponents.sdk.RoomListEntriesWithDynamicAdaptersResult
import org.matrix.rustcomponents.sdk.RoomListService
import org.matrix.rustcomponents.sdk.RtcCallIntent
import org.matrix.rustcomponents.sdk.RtcCallIntentConsensus
import org.matrix.rustcomponents.sdk.SyncService
import org.matrix.rustcomponents.sdk.TaskHandle
import org.matrix.rustcomponents.sdk.TimelineItemContent
import uniffi.matrix_sdk_base.EncryptionState
import java.util.concurrent.ConcurrentHashMap
import java.util.concurrent.Executors
import java.util.concurrent.TimeUnit
import java.util.concurrent.atomic.AtomicBoolean

/**
 * The chat list (docs/features.md, Rooms and messages): the SDK's joined and invited rooms, most recent first, as
 * [RoomSummary] rows. The SDK sends changes; this keeps the rows in step and hands ATAK the whole list after each
 * batch.
 */
internal object Rooms {
    // One page: the 200 most recent rooms.
    private const val PAGE = 200u
    private const val PREVIEW = 140
    private const val MEMBER_CHUNK = 200u

    // After a member walk the list is published once, this long after the first walk that finished, whatever the others.
    private const val WALK_PUBLISH_MS = 1_000L

    private val work = Executors.newSingleThreadScheduledExecutor { Thread(it, "odmatrix-rooms") }

    // A room's member list is fetched from the server, so it is read on its own thread, once per change of the counts.
    private val walks = Executors.newSingleThreadExecutor { Thread(it, "odmatrix-members") }
    private val rows = mutableListOf<RoomSummary>()
    private var entries: RoomListEntriesWithDynamicAdaptersResult? = null
    private var stream: TaskHandle? = null

    @Volatile private var service: RoomListService? = null

    /**
     * What the last member walk of a room found, for the joined and invited counts the room had before it started:
     * [RoomSummary.otherServer]. [other] is null when the walk failed; it is not tried again until the counts change.
     */
    private class Mark(
        val joined: Long,
        val invited: Long,
        val other: String?,
    )

    private val marks = ConcurrentHashMap<String, Mark>()
    private val pending = ConcurrentHashMap.newKeySet<String>()
    private val publishDue = AtomicBoolean(false)

    // Counts the sign-outs: a walk that started before one must not store its answer after it.
    @Volatile private var epoch = 0

    @Volatile var snapshot: List<RoomSummary> = emptyList()
        private set

    fun start(sync: SyncService) =
        work.execute {
            runBlocking {
                try {
                    val rooms = sync.roomListService().also { service = it }
                    val result = rooms.allRooms().entriesWithDynamicAdapters(PAGE, listener)
                    entries = result
                    stream = result.entriesStream()
                    // The SDK sends nothing until a filter is set.
                    result.controller().setFilter(
                        RoomListEntriesDynamicFilterKind.All(
                            listOf(RoomListEntriesDynamicFilterKind.NonLeft, RoomListEntriesDynamicFilterKind.NonSpace),
                        ),
                    )
                } catch (e: Exception) {
                    Log.e(TAG, "the room list did not start", e)
                }
            }
        }

    /** A room the user is in or invited to; throws when the SDK does not know it. */
    fun room(roomId: String): Room = checkNotNull(service) { "not signed in" }.room(roomId)

    fun stop() =
        work.execute {
            service = null
            epoch++
            marks.clear()
            pending.clear()
            stream?.cancel()
            stream = null
            entries = null
            rows.clear()
            publish()
        }

    private val listener =
        object : RoomListEntriesListener {
            override fun onUpdate(roomEntriesUpdate: List<RoomListEntriesUpdate>) =
                work.execute {
                    runBlocking {
                        try {
                            roomEntriesUpdate.forEach { apply(it) }
                        } catch (e: Exception) {
                            Log.e(TAG, "a room list update failed", e)
                        }
                        publish()
                    }
                }
        }

    private suspend fun apply(update: RoomListEntriesUpdate) {
        when (update) {
            is RoomListEntriesUpdate.Append -> {
                update.values.forEach { rows += row(it) }
            }

            is RoomListEntriesUpdate.Clear -> {
                rows.clear()
            }

            is RoomListEntriesUpdate.PushFront -> {
                rows.add(0, row(update.value))
            }

            is RoomListEntriesUpdate.PushBack -> {
                rows += row(update.value)
            }

            is RoomListEntriesUpdate.PopFront -> {
                rows.removeAt(0)
            }

            is RoomListEntriesUpdate.PopBack -> {
                rows.removeAt(rows.lastIndex)
            }

            is RoomListEntriesUpdate.Insert -> {
                rows.add(update.index.toInt(), row(update.value))
            }

            is RoomListEntriesUpdate.Set -> {
                rows[update.index.toInt()] = row(update.value)
            }

            is RoomListEntriesUpdate.Remove -> {
                rows.removeAt(update.index.toInt())
            }

            is RoomListEntriesUpdate.Truncate -> {
                rows.subList(update.length.toInt(), rows.size).clear()
            }

            is RoomListEntriesUpdate.Reset -> {
                rows.clear()
                update.values.forEach { rows += row(it) }
            }
        }
    }

    private fun publish() {
        snapshot = rows.toList()
        Matrix.publishRooms(snapshot)
        LiveShares.track(snapshot.filter { !it.invite }.map { it.id }.toSet())
    }

    private suspend fun row(room: Room): RoomSummary {
        val info = room.roomInfo()
        val newest = room.latestEvent()
        Ringer.consider(room, info, newest)
        return RoomSummary().apply {
            id = info.id
            name =
                info.displayName?.let { if (info.isDirect) DisplayName.withoutDeployment(it, Matrix.deploymentServer()) else it } ?: info.id
            direct = info.isDirect
            invite = info.membership == Membership.INVITED
            unread = info.numUnreadMessages.toInt()
            mentions = info.numUnreadMentions.toInt()
            encrypted = info.encryptionState == EncryptionState.ENCRYPTED
            otherServer = otherServerOf(room, info)
            call = info.hasRoomCall
            inCall = info.activeRoomCallParticipants.size
            videoCall =
                when (val agreed = info.activeRoomCallConsensusIntent) {
                    is RtcCallIntentConsensus.Full -> agreed.v1 == RtcCallIntent.VIDEO
                    is RtcCallIntentConsensus.Partial -> agreed.intent == RtcCallIntent.VIDEO
                    is RtcCallIntentConsensus.None -> true
                }
            sender = ""
            body = ""
            when (val latest = newest) {
                is LatestEventValue.Remote -> latest(latest.timestamp, latest.isOwn, latest.sender, latest.profile, latest.content)
                is LatestEventValue.Local -> latest(latest.timestamp, true, latest.sender, latest.profile, latest.content)
                is LatestEventValue.RemoteInvite -> time = latest.timestamp.toLong()
                is LatestEventValue.None -> Unit
            }
            if (kind == RoomSummary.TEXT) body = readable(body, room::memberDisplayName)
        }
    }

    // The first other server among a joined room's members, from the last walk when the counts still match it (null when
    // that walk failed); else null, and the walk is queued with the counts read now. Invitations are not walked: their
    // members are not ours to read.
    private fun otherServerOf(
        room: Room,
        info: RoomInfo,
    ): String? {
        if (info.membership != Membership.JOINED) return null
        val joined = info.joinedMembersCount.toLong()
        val invited = info.invitedMembersCount.toLong()
        marks[info.id]?.takeIf { it.joined == joined && it.invited == invited }?.let { return it.other }
        if (pending.add(info.id)) walk(room, info.id, epoch, joined, invited)
        return null
    }

    // [joined] and [invited] were read before the walk: a member who comes during it makes the mark stale, so the next
    // row walks again, where counts read after it would hide that.
    private fun walk(
        room: Room,
        id: String,
        started: Int,
        joined: Long,
        invited: Long,
    ) = walks.execute {
        val other =
            try {
                val own = PositionRule.serverOf(room.ownUserId())
                require(own.isNotEmpty()) { "no own server" }
                runBlocking { firstOther(room, own) }
            } catch (e: Exception) {
                Log.e(TAG, "could not check a room's members: ${e.javaClass.simpleName}")
                null
            }
        val current = epoch == started
        if (current) marks[id] = Mark(joined, invited, other)
        pending.remove(id)
        if (current) refresh(room, id)
    }

    private suspend fun firstOther(
        room: Room,
        own: String,
    ): String {
        val everyone = room.members()
        try {
            while (true) {
                val chunk = everyone.nextChunk(MEMBER_CHUNK) ?: return ""
                val other = chunk.firstOrNull { reads(it.membership) && PositionRule.serverOf(it.userId) != own }
                if (other != null) return PositionRule.serverOf(other.userId)
            }
        } finally {
            everyone.close()
        }
    }

    // The room's row again, now with what the walk found, if the room is still listed. The list goes out a moment later,
    // once for every walk that finishes meanwhile: a first look at many rooms would otherwise send it once per room.
    private fun refresh(
        room: Room,
        id: String,
    ) = work.execute {
        runBlocking {
            try {
                val at = rows.indexOfFirst { it.id == id }
                if (at >= 0) {
                    rows[at] = row(room)
                    publishSoon()
                }
            } catch (e: Exception) {
                Log.e(TAG, "could not update a room's row", e)
            }
        }
    }

    private fun publishSoon() {
        if (!publishDue.compareAndSet(false, true)) return
        work.schedule(
            object : Runnable {
                override fun run() {
                    publishDue.set(false)
                    try {
                        publish()
                    } catch (e: Exception) {
                        Log.e(TAG, "could not publish the rooms", e)
                    }
                }
            },
            WALK_PUBLISH_MS,
            TimeUnit.MILLISECONDS,
        )
    }

    private fun RoomSummary.latest(
        at: ULong,
        mine: Boolean,
        userId: String,
        profile: ProfileDetails,
        content: TimelineItemContent,
    ) {
        time = at.toLong()
        own = mine
        sender = nameOf(profile, userId)
        kind = kindOf(content)
        body =
            when (kind) {
                RoomSummary.TEXT -> bodyOf(content).take(PREVIEW)
                RoomSummary.FILE -> bodyOf(content)
                RoomSummary.POLL -> questionOf(content).take(PREVIEW)
                RoomSummary.LIVE -> liveOf(content)
                else -> ""
            }
    }
}
