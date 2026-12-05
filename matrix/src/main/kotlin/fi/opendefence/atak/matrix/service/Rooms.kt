package fi.opendefence.atak.matrix.service

import android.util.Log
import fi.opendefence.atak.matrix.core.DisplayName
import fi.opendefence.atak.matrix.ipc.RoomSummary
import kotlinx.coroutines.runBlocking
import org.matrix.rustcomponents.sdk.LatestEventValue
import org.matrix.rustcomponents.sdk.Membership
import org.matrix.rustcomponents.sdk.ProfileDetails
import org.matrix.rustcomponents.sdk.Room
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
import java.util.concurrent.Executors

/**
 * The chat list (docs/features.md, Rooms and messages): the SDK's joined and invited rooms, most recent first, as
 * [RoomSummary] rows. The SDK sends changes; this keeps the rows in step and hands ATAK the whole list after each
 * batch.
 */
internal object Rooms {
    // ponytail: one page of the 200 most recent rooms; add paging when a deployment has more
    private const val PAGE = 200u
    private const val PREVIEW = 140

    private val work = Executors.newSingleThreadExecutor { Thread(it, "odmatrix-rooms") }
    private val rows = mutableListOf<RoomSummary>()
    private var entries: RoomListEntriesWithDynamicAdaptersResult? = null
    private var stream: TaskHandle? = null

    @Volatile private var service: RoomListService? = null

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
