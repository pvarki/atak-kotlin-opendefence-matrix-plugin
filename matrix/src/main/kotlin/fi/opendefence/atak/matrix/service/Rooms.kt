package fi.opendefence.atak.matrix.service

import android.util.Log
import fi.opendefence.atak.matrix.ipc.RoomSummary
import kotlinx.coroutines.runBlocking
import org.matrix.rustcomponents.sdk.LatestEventValue
import org.matrix.rustcomponents.sdk.Membership
import org.matrix.rustcomponents.sdk.MessageType
import org.matrix.rustcomponents.sdk.MsgLikeKind
import org.matrix.rustcomponents.sdk.ProfileDetails
import org.matrix.rustcomponents.sdk.Room
import org.matrix.rustcomponents.sdk.RoomListEntriesDynamicFilterKind
import org.matrix.rustcomponents.sdk.RoomListEntriesListener
import org.matrix.rustcomponents.sdk.RoomListEntriesUpdate
import org.matrix.rustcomponents.sdk.RoomListEntriesWithDynamicAdaptersResult
import org.matrix.rustcomponents.sdk.SyncService
import org.matrix.rustcomponents.sdk.TaskHandle
import org.matrix.rustcomponents.sdk.TimelineItemContent
import java.util.concurrent.Executors

/**
 * The chat list (PLAN.md §8 S5): the SDK's joined and invited rooms, most recent first, as [RoomSummary] rows. The
 * SDK sends changes; this keeps the rows in step and hands ATAK the whole list after each batch.
 */
internal object Rooms {
    // ponytail: one page of the 200 most recent rooms; add paging when a deployment has more
    private const val PAGE = 200u
    private const val PREVIEW = 140

    private val work = Executors.newSingleThreadExecutor { Thread(it, "odmatrix-rooms") }
    private val rows = mutableListOf<RoomSummary>()
    private var entries: RoomListEntriesWithDynamicAdaptersResult? = null
    private var stream: TaskHandle? = null

    @Volatile var snapshot: List<RoomSummary> = emptyList()
        private set

    fun start(sync: SyncService) =
        work.execute {
            runBlocking {
                try {
                    val result = sync.roomListService().allRooms().entriesWithDynamicAdapters(PAGE, listener)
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

    fun stop() =
        work.execute {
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
    }

    private suspend fun row(room: Room): RoomSummary {
        val info = room.roomInfo()
        return RoomSummary().apply {
            id = info.id
            name = info.displayName ?: info.id
            direct = info.isDirect
            invite = info.membership == Membership.INVITED
            unread = info.numUnreadMessages.toInt()
            mentions = info.numUnreadMentions.toInt()
            sender = ""
            body = ""
            when (val latest = room.latestEvent()) {
                is LatestEventValue.Remote -> latest(latest.timestamp, latest.isOwn, latest.sender, latest.profile, latest.content)
                is LatestEventValue.Local -> latest(latest.timestamp, true, latest.sender, latest.profile, latest.content)
                is LatestEventValue.RemoteInvite -> time = latest.timestamp.toLong()
                is LatestEventValue.None -> Unit
            }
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
        sender = (profile as? ProfileDetails.Ready)?.displayName ?: userId
        kind = kindOf(content)
        body =
            when (kind) {
                RoomSummary.TEXT -> bodyOf(content).take(PREVIEW)
                RoomSummary.FILE -> bodyOf(content)
                else -> ""
            }
    }
}

/** What a message is, as RoomSummary's kinds; NONE for what is not a message, such as a join. */
internal fun kindOf(content: TimelineItemContent): Int {
    val like = (content as? TimelineItemContent.MsgLike)?.content?.kind ?: return RoomSummary.NONE
    return when (like) {
        is MsgLikeKind.Message -> {
            when (val type = like.content.msgType) {
                is MessageType.Text, is MessageType.Notice, is MessageType.Emote -> RoomSummary.TEXT
                is MessageType.Image -> RoomSummary.IMAGE
                is MessageType.Audio -> if (type.content.voice != null) RoomSummary.VOICE else RoomSummary.AUDIO
                is MessageType.Video -> RoomSummary.VIDEO
                is MessageType.File -> RoomSummary.FILE
                is MessageType.Location -> RoomSummary.LOCATION
                else -> RoomSummary.OTHER
            }
        }

        is MsgLikeKind.Redacted -> {
            RoomSummary.DELETED
        }

        is MsgLikeKind.UnableToDecrypt -> {
            RoomSummary.UNDECRYPTABLE
        }

        else -> {
            RoomSummary.OTHER
        }
    }
}

/** A text message's plain body, or a file's name; "" for anything else. */
internal fun bodyOf(content: TimelineItemContent): String {
    val message = ((content as? TimelineItemContent.MsgLike)?.content?.kind as? MsgLikeKind.Message)?.content ?: return ""
    return when (val type = message.msgType) {
        is MessageType.File -> type.content.filename
        is MessageType.Text, is MessageType.Notice, is MessageType.Emote -> message.body
        else -> ""
    }
}
