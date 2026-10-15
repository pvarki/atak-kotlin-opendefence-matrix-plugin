package fi.opendefence.atak.matrix.service

import android.os.RemoteException
import android.util.Log
import fi.opendefence.atak.matrix.ipc.ITimelineListener
import fi.opendefence.atak.matrix.ipc.MessageInfo
import fi.opendefence.atak.matrix.ipc.MessageItem
import kotlinx.coroutines.delay
import kotlinx.coroutines.runBlocking
import org.matrix.rustcomponents.sdk.EditedContent
import org.matrix.rustcomponents.sdk.EmbeddedEventDetails
import org.matrix.rustcomponents.sdk.EventOrTransactionId
import org.matrix.rustcomponents.sdk.EventSendState
import org.matrix.rustcomponents.sdk.InReplyToDetails
import org.matrix.rustcomponents.sdk.Membership
import org.matrix.rustcomponents.sdk.MsgLikeKind
import org.matrix.rustcomponents.sdk.Reaction
import org.matrix.rustcomponents.sdk.ReceiptType
import org.matrix.rustcomponents.sdk.Room
import org.matrix.rustcomponents.sdk.SendTarget
import org.matrix.rustcomponents.sdk.ShieldState
import org.matrix.rustcomponents.sdk.TaskHandle
import org.matrix.rustcomponents.sdk.Timeline
import org.matrix.rustcomponents.sdk.TimelineDiff
import org.matrix.rustcomponents.sdk.TimelineItem
import org.matrix.rustcomponents.sdk.TimelineItemContent
import org.matrix.rustcomponents.sdk.TimelineListener
import org.matrix.rustcomponents.sdk.TypingNotificationsListener
import org.matrix.rustcomponents.sdk.VirtualTimelineItem
import org.matrix.rustcomponents.sdk.messageEventContentFromMarkdown
import java.util.concurrent.Callable
import java.util.concurrent.Executors

/**
 * The room open in ATAK's pane (PLAN.md §8 S5): its timeline as [MessageItem] rows, who is typing, and what the
 * user sends. One room at a time, all on one thread.
 */
internal object OpenRoom {
    private const val PAGE: UShort = 30u

    // ponytail: the newest rows up to this many characters cross the binder on every change; send diffs if busy
    // rooms make that slow
    private const val BUDGET = 200_000
    private const val ROW_COST = 200
    private const val MAX_TEXT = 32_000
    private const val MAX_ID = 255
    private const val MAX_KEY = 64
    private const val OPEN_TRIES = 10
    private const val OPEN_WAIT_MS = 500L

    private val work = Executors.newSingleThreadExecutor { Thread(it, "odmatrix-room") }
    private val rows = mutableListOf<MessageItem?>()
    private val handles = mutableListOf<TaskHandle>()
    private var room: Room? = null
    private var timeline: Timeline? = null
    private var listener: ITimelineListener? = null
    private var atStart = false
    private var me = ""

    fun open(
        roomId: String,
        to: ITimelineListener,
    ) = background("open the room") {
        shut()
        // A chat created a moment ago reaches the room list with the next sync.
        val opened =
            (1..OPEN_TRIES).firstNotNullOfOrNull {
                runCatching { Rooms.room(roomId) }.getOrNull() ?: run {
                    delay(OPEN_WAIT_MS)
                    null
                }
            } ?: Rooms.room(roomId)
        if (opened.membership() == Membership.INVITED) opened.join()
        val opening = opened.timeline()
        room = opened
        timeline = opening
        listener = to
        me = opened.ownUserId()
        handles += opening.addListener(updates(opening))
        handles += opened.subscribeToTypingNotifications(typing(opened))
        atStart = opening.paginateBackwards(PAGE)
        publish()
    }

    fun close() = background("close the room") { shut() }

    fun loadOlder() =
        background("load older messages") {
            val open = timeline ?: return@background
            if (!atStart) atStart = open.paginateBackwards(PAGE)
            publish()
        }

    fun markRead() = background("mark the room read") { timeline?.markAsRead(ReceiptType.READ) }

    fun typing(on: Boolean) = background("send typing") { room?.typingNotice(on) }

    fun send(
        text: String,
        replyTo: String?,
    ) = background("send") {
        val open = timeline ?: return@background
        val content = messageEventContentFromMarkdown(checkText(text))
        if (replyTo == null) open.send(content) else open.sendReply(content, checkId(replyTo))
    }

    fun edit(
        itemId: String,
        text: String,
    ) = background("edit") {
        timeline?.edit(target(itemId), EditedContent.RoomMessage(messageEventContentFromMarkdown(checkText(text))))
    }

    /** A sent message's details, or null for one the server has not yet, or one that is gone. */
    fun info(itemId: String): MessageInfo? =
        work
            .submit(
                Callable {
                    runBlocking {
                        try {
                            details(checkId(itemId))
                        } catch (e: Exception) {
                            Log.e(TAG, "could not read a message's details", e)
                            null
                        }
                    }
                },
            ).get()

    private suspend fun details(itemId: String): MessageInfo? {
        if (!itemId.startsWith("$")) return null
        val open = timeline ?: return null
        val of = room ?: return null
        val event = open.getEventTimelineItemByEventId(itemId)
        val readers =
            event.readReceipts
                .filterKeys { it != event.sender }
                .entries
                .sortedByDescending { it.value.timestamp ?: 0uL }
        val shield = event.lazyProvider.getShields(false)
        return MessageInfo().apply {
            senderId = event.sender
            senderName = nameOf(event.senderProfile, event.sender)
            time = event.timestamp.toLong()
            edited = ((event.content as? TimelineItemContent.MsgLike)?.content?.kind as? MsgLikeKind.Message)?.content?.isEdited == true
            trust =
                when (shield) {
                    is ShieldState.Red -> MessageInfo.WARNING
                    is ShieldState.Grey -> MessageInfo.NOTICE
                    else -> MessageInfo.TRUSTED
                }
            trustReason =
                when (shield) {
                    is ShieldState.Red -> shield.code.name
                    is ShieldState.Grey -> shield.code.name
                    else -> ""
                }
            this.readers = readers.map { of.memberDisplayName(it.key) ?: it.key }.toTypedArray()
            readTimes = readers.map { (it.value.timestamp ?: 0uL).toLong() }.toLongArray()
        }
    }

    /** Sends again whatever the server refused on this message: the message itself, an edit, or its deletion. */
    fun retry(itemId: String) =
        background("retry") {
            val open = timeline ?: return@background
            val item = target(itemId)
            listOf(SendTarget.Event, SendTarget.Edit, SendTarget.Redaction).firstOrNull { open.retrySend(item, it) }
        }

    fun delete(itemId: String) = background("delete") { timeline?.redactEvent(target(itemId), null) }

    fun react(
        itemId: String,
        key: String,
    ) = background("react") {
        require(key.isNotEmpty() && key.length <= MAX_KEY) { "not a reaction" }
        timeline?.toggleReaction(target(itemId), key)
    }

    // ATAK is the only caller (CallerGate); these bounds keep a confused caller from queueing absurd events.
    private fun checkText(text: String) = text.also { require(it.isNotBlank() && it.length <= MAX_TEXT) { "not a message" } }

    private fun checkId(id: String) = id.also { require(it.isNotEmpty() && it.length <= MAX_ID) { "not an item" } }

    // MessageItem.id: event ids start with '$'; anything else is a local transaction id.
    private fun target(itemId: String) =
        if (checkId(itemId).startsWith("$")) EventOrTransactionId.EventId(itemId) else EventOrTransactionId.TransactionId(itemId)

    private fun background(
        what: String,
        step: suspend () -> Unit,
    ) = work.execute {
        runBlocking {
            try {
                step()
            } catch (e: Exception) {
                Log.e(TAG, "could not $what", e)
            }
        }
    }

    private fun shut() {
        handles.forEach { it.cancel() }
        handles.clear()
        rows.clear()
        room = null
        timeline = null
        listener = null
        atStart = false
    }

    // Changes queued before a room closed must not land in the next one.
    private fun updates(of: Timeline) =
        object : TimelineListener {
            override fun onUpdate(diff: List<TimelineDiff>) =
                background("update the room") {
                    if (timeline !== of) return@background
                    diff.forEach { apply(it) }
                    publish()
                }
        }

    private fun typing(of: Room) =
        object : TypingNotificationsListener {
            override fun call(typingUserIds: List<String>) =
                background("show who is typing") {
                    if (room !== of) return@background
                    val names = typingUserIds.filter { it != me }.map { of.memberDisplayName(it) ?: it }
                    tell { onTyping(names.toTypedArray()) }
                }
        }

    private suspend fun apply(diff: TimelineDiff) {
        when (diff) {
            is TimelineDiff.Append -> {
                diff.values.forEach { rows += row(it) }
            }

            is TimelineDiff.Clear -> {
                rows.clear()
            }

            is TimelineDiff.PushFront -> {
                rows.add(0, row(diff.value))
            }

            is TimelineDiff.PushBack -> {
                rows += row(diff.value)
            }

            is TimelineDiff.PopFront -> {
                rows.removeAt(0)
            }

            is TimelineDiff.PopBack -> {
                rows.removeAt(rows.lastIndex)
            }

            is TimelineDiff.Insert -> {
                rows.add(diff.index.toInt(), row(diff.value))
            }

            is TimelineDiff.Set -> {
                rows[diff.index.toInt()] = row(diff.value)
            }

            is TimelineDiff.Remove -> {
                rows.removeAt(diff.index.toInt())
            }

            is TimelineDiff.Truncate -> {
                rows.subList(diff.length.toInt(), rows.size).clear()
            }

            is TimelineDiff.Reset -> {
                rows.clear()
                diff.values.forEach { rows += row(it) }
            }
        }
    }

    private fun publish() {
        val newest = ArrayDeque<MessageItem>()
        var budget = BUDGET
        for (row in rows.asReversed()) {
            if (row == null) continue
            budget -= ROW_COST + row.body.length + row.replyBody.length
            if (budget < 0) break
            newest.addFirst(row)
        }
        val everything = newest.size == rows.count { it != null }
        // A day with nothing shown in it (only joins, say) keeps no divider.
        val shown =
            newest.filterIndexed { i, row ->
                row.kind != MessageItem.DAY ||
                    newest.getOrNull(i + 1)?.kind.let { it != null && it != MessageItem.DAY }
            }
        tell { onItems(shown, atStart && everything) }
    }

    private fun tell(event: ITimelineListener.() -> Unit) {
        try {
            listener?.event()
        } catch (_: RemoteException) {
            shut() // ATAK went away
        }
    }

    // ponytail: joins, leaves and room changes stay out of the pane; Element X shows them
    private suspend fun row(item: TimelineItem): MessageItem? {
        item.asVirtual()?.let { virtual ->
            val day = virtual as? VirtualTimelineItem.DateDivider ?: return null
            return blank().apply {
                kind = MessageItem.DAY
                time = day.ts.toLong()
            }
        }
        val event = item.asEvent() ?: return null
        val content = (event.content as? TimelineItemContent.MsgLike)?.content ?: return null
        return blank().apply {
            id =
                when (val target = event.eventOrTransactionId) {
                    is EventOrTransactionId.EventId -> target.eventId
                    is EventOrTransactionId.TransactionId -> target.transactionId
                }
            sender = event.sender
            senderName = nameOf(event.senderProfile, event.sender)
            own = event.isOwn
            time = event.timestamp.toLong()
            kind = kindOf(event.content)
            body = bodyOf(event.content)
            edited = (content.kind as? MsgLikeKind.Message)?.content?.isEdited == true
            editable = event.isEditable
            // The message, an edit of it, or its deletion: whichever is still on its way, or was refused.
            sendState =
                listOf(event.localSendState, event.editSendState, event.redactionSendState)
                    .map(::stateOf)
                    .maxOrNull() ?: MessageItem.SENT
            content.inReplyTo?.let { reply(it) }
            reactions(event.reactions)
            readBy = event.readReceipts.keys.count { it != me }
            room?.let {
                body = readable(body, it::memberDisplayName)
                replyBody = readable(replyBody, it::memberDisplayName)
            }
        }
    }

    // MessageItem's SENT < SENDING < FAILED, so the worst of several wins.
    private fun stateOf(state: EventSendState?) =
        when (state) {
            is EventSendState.NotSentYet -> MessageItem.SENDING

            // Recoverable: the network went; it goes again when the connection is back. Unrecoverable: the server refused.
            is EventSendState.SendingFailed -> if (state.isRecoverable) MessageItem.SENDING else MessageItem.FAILED

            else -> MessageItem.SENT
        }

    private fun MessageItem.reply(details: InReplyToDetails) {
        replyTo = details.eventId()
        when (val quoted = details.event()) {
            is EmbeddedEventDetails.Ready -> {
                replyName = nameOf(quoted.senderProfile, quoted.sender)
                replyKind = kindOf(quoted.content)
                replyBody = bodyOf(quoted.content)
            }

            // The SDK fetches it, then sends this row again.
            is EmbeddedEventDetails.Unavailable -> {
                val missing = replyTo
                background("load a quoted message") { timeline?.fetchDetailsForEvent(missing) }
            }

            // Pending or failed: the row shows without the quote.
            else -> {}
        }
    }

    private fun MessageItem.reactions(all: List<Reaction>) {
        reactionKeys = all.map { it.key }.toTypedArray()
        reactionCounts = all.map { it.senders.size }.toIntArray()
        reactionMine = all.map { reaction -> reaction.senders.any { it.senderId == me } }.toBooleanArray()
    }

    private fun blank() =
        MessageItem().apply {
            id = ""
            sender = ""
            senderName = ""
            body = ""
            replyTo = ""
            replyName = ""
            replyBody = ""
            reactionKeys = emptyArray()
            reactionCounts = IntArray(0)
            reactionMine = BooleanArray(0)
        }
}
