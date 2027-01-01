package fi.opendefence.atak.matrix.service

import android.graphics.Bitmap
import android.net.Uri
import android.os.ParcelFileDescriptor
import android.os.RemoteException
import android.util.Log
import fi.opendefence.atak.matrix.core.Attachments
import fi.opendefence.atak.matrix.core.CotRules
import fi.opendefence.atak.matrix.core.MapLink
import fi.opendefence.atak.matrix.core.Overlays
import fi.opendefence.atak.matrix.core.Polls
import fi.opendefence.atak.matrix.core.Position
import fi.opendefence.atak.matrix.core.PositionRule
import fi.opendefence.atak.matrix.core.Readers
import fi.opendefence.atak.matrix.ipc.IMatrixService
import fi.opendefence.atak.matrix.ipc.ITimelineListener
import fi.opendefence.atak.matrix.ipc.MessageInfo
import fi.opendefence.atak.matrix.ipc.MessageItem
import fi.opendefence.atak.matrix.ipc.Origin
import fi.opendefence.atak.matrix.ipc.OverlayFile
import fi.opendefence.atak.matrix.ipc.RoomSummary
import kotlinx.coroutines.delay
import kotlinx.coroutines.runBlocking
import org.json.JSONArray
import org.json.JSONObject
import org.matrix.rustcomponents.sdk.AssetType
import org.matrix.rustcomponents.sdk.AttachmentKind
import org.matrix.rustcomponents.sdk.AudioInfo
import org.matrix.rustcomponents.sdk.DateDividerMode
import org.matrix.rustcomponents.sdk.EditedContent
import org.matrix.rustcomponents.sdk.EmbeddedEventDetails
import org.matrix.rustcomponents.sdk.EventOrTransactionId
import org.matrix.rustcomponents.sdk.EventSendState
import org.matrix.rustcomponents.sdk.EventTimelineItem
import org.matrix.rustcomponents.sdk.InReplyToDetails
import org.matrix.rustcomponents.sdk.LocationContent
import org.matrix.rustcomponents.sdk.Membership
import org.matrix.rustcomponents.sdk.MembershipState
import org.matrix.rustcomponents.sdk.MessageType
import org.matrix.rustcomponents.sdk.MsgLikeKind
import org.matrix.rustcomponents.sdk.PollKind
import org.matrix.rustcomponents.sdk.Reaction
import org.matrix.rustcomponents.sdk.ReceiptType
import org.matrix.rustcomponents.sdk.Room
import org.matrix.rustcomponents.sdk.RoomInfo
import org.matrix.rustcomponents.sdk.RoomInfoListener
import org.matrix.rustcomponents.sdk.SendTarget
import org.matrix.rustcomponents.sdk.ShieldState
import org.matrix.rustcomponents.sdk.TaskHandle
import org.matrix.rustcomponents.sdk.Timeline
import org.matrix.rustcomponents.sdk.TimelineConfiguration
import org.matrix.rustcomponents.sdk.TimelineDiff
import org.matrix.rustcomponents.sdk.TimelineFilter
import org.matrix.rustcomponents.sdk.TimelineFocus
import org.matrix.rustcomponents.sdk.TimelineItem
import org.matrix.rustcomponents.sdk.TimelineItemContent
import org.matrix.rustcomponents.sdk.TimelineListener
import org.matrix.rustcomponents.sdk.TypingNotificationsListener
import org.matrix.rustcomponents.sdk.UploadParameters
import org.matrix.rustcomponents.sdk.UploadSource
import org.matrix.rustcomponents.sdk.VirtualTimelineItem
import org.matrix.rustcomponents.sdk.messageEventContentFromMarkdown
import org.matrix.rustcomponents.sdk.messageEventContentNew
import uniffi.matrix_sdk_base.EncryptionState
import uniffi.matrix_sdk_ui.TimelineReadReceiptTracking
import java.io.File
import java.time.Duration
import java.util.concurrent.Callable
import java.util.concurrent.CompletableFuture
import java.util.concurrent.Executors
import java.util.concurrent.TimeUnit
import java.util.concurrent.TimeoutException

/**
 * The room open in ATAK's pane (docs/features.md, Rooms and messages): its timeline as [MessageItem] rows, who is
 * typing, and what the user sends. One room at a time, all on one thread.
 */
internal object OpenRoom {
    private const val PAGE: UShort = 30u

    // On every change the newest rows cross the binder, up to this many characters.
    private const val BUDGET = 200_000
    private const val ROW_COST = 200
    private const val MAX_TEXT = 32_000
    private const val MAX_ID = 255
    private const val MAX_KEY = 64
    private const val MAX_POLL_ANSWERS = Polls.MAX_ANSWERS
    private const val MAX_POLL_VOTERS = 500
    private const val OPEN_TRIES = 10
    private const val MEMBER_CHUNK = 200u
    private const val MAX_LABEL = 60
    private const val LOCATION = "fi.opendefence.location"
    private const val OPEN_WAIT_MS = 500L
    private const val MAX_MIME = 255
    private const val COT = "fi.opendefence.cot"
    private const val LINK = "fi.opendefence.link"
    private const val MAX_PIN_NAME = 200
    private const val PHOTO_WAIT_S = 120L // the most a binder call waits for one map item photo to be queued
    private const val OGG = "audio/ogg"
    private val VOICE_TYPES = setOf(OGG, "audio/mp4")
    private const val MAX_VOICE_MS = 15 * 60_000L
    private const val MAX_WAVEFORM = 200

    // The largest picture that crosses the binder (docs/architecture.md).
    private const val MAX_EDGE = 1280

    private val work = Executors.newSingleThreadExecutor { Thread(it, "odmatrix-room") }
    private val uploads = Executors.newSingleThreadExecutor { Thread(it, "odmatrix-upload") }

    // The network waits of the location rule (the member list), so none of them holds up the room's thread.
    private val checks = Executors.newSingleThreadExecutor { Thread(it, "odmatrix-rule") }
    private val rows = mutableListOf<MessageItem?>()
    private val handles = mutableListOf<TaskHandle>()
    private var room: Room? = null
    private var timeline: Timeline? = null
    private var listener: ITimelineListener? = null
    private var atStart = false
    private var me = ""

    // The rule's verdict for the open room as ATAK was last told, what the SDK has loaded of it (its encryption state, its
    // member list) and whether a load is running: only the room's thread touches them.
    private var rule = PositionRule.Verdict.UNKNOWN to null as String?
    private var encryptionKnown = false
    private var membersLoaded = false
    private var loading = false

    // How many joined and invited members the room counted when its member list was last loaded: a change of the count is
    // the cue to load again.
    private var membersSeen = -1L

    // The id of the open room, readable from the load thread: a load queued for a room that has closed does nothing.
    @Volatile
    private var openId: String? = null

    // The servers whose members may see the position besides the user's own: ATAK sends the setting on connect, before
    // it reopens a room.
    @Volatile
    private var trusted: Set<String>? = emptySet()

    // The thread open in the pane: its root's event id, or null for the room itself.
    private var thread: String? = null

    // Per room, where and when the last Element X location line went: the rule in Position.lineDue.
    private val lastLines = HashMap<String, Pair<Position, Long>>()

    /**
     * Opens a room, or one of its threads when [threadRoot] names the thread's first message (docs/features.md,
     * Threads).
     */
    fun open(
        roomId: String,
        to: ITimelineListener,
        threadRoot: String? = null,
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
        // The room hides what is said in threads: each thread shows as its first message, with a count of replies.
        val focus = threadRoot?.let { TimelineFocus.Thread(checkId(it)) } ?: TimelineFocus.Live(hideThreadedEvents = true)
        val opening =
            opened.timelineWithConfiguration(
                TimelineConfiguration(
                    focus = focus,
                    filter = TimelineFilter.All,
                    internalIdPrefix = null,
                    dateDividerMode = DateDividerMode.DAILY,
                    trackReadReceipts = TimelineReadReceiptTracking.ALL_EVENTS,
                    reportUtds = false,
                ),
            )
        thread = threadRoot
        room = opened
        timeline = opening
        listener = to
        me = opened.ownUserId()
        openId = opened.id()
        handles += opening.addListener(updates(opening))
        handles += opened.subscribeToTypingNotifications(typing(opened))
        atStart = opening.paginateBackwards(PAGE)
        publish()
        rule = PositionRule.Verdict.UNKNOWN to null
        tell { onPositionRule(ITimelineListener.RULE_UNKNOWN, "") }
        handles += opened.subscribeToRoomInfoUpdates(infoUpdates(opened))
        loadMembers(opened)
    }

    // The rule's slow part, on its own thread: the room's encryption state and, while the setting names servers, its whole
    // member list, which the SDK fetches and keeps, so every later look is local. One load runs at a time. What fails is
    // asked again with the next change of the room (infoUpdates); until then the verdict stays UNKNOWN, which carries no
    // position. Called on the room's thread.
    private fun loadMembers(opened: Room) {
        if (loading) return
        loading = true
        val wantMembers = trusted != null
        val id = opened.id()
        checks.execute {
            if (openId != id) return@execute
            val encryption = attempt("the encryption state") { opened.latestEncryptionState() }
            val members =
                wantMembers &&
                    attempt("the members") {
                        val everyone = opened.members()
                        try {
                            var chunk = everyone.nextChunk(MEMBER_CHUNK)
                            while (chunk != null) chunk = everyone.nextChunk(MEMBER_CHUNK)
                        } finally {
                            everyone.close()
                        }
                    }
            background("check the location rule") {
                if (room !== opened) return@background
                loading = false
                if (encryption) encryptionKnown = true
                if (members) {
                    membersLoaded = true
                    membersSeen = runCatching { counted(opened) }.getOrDefault(-1L)
                }
                recheck(opened)
                // The setting may have named servers while the load ran without the members.
                if (!wantMembers && trusted != null) loadMembers(opened)
            }
        }
    }

    // One step of a load; false when it failed, and only the exception's class is logged.
    private fun attempt(
        what: String,
        step: suspend () -> Unit,
    ): Boolean =
        try {
            runBlocking { step() }
            true
        } catch (e: Exception) {
            Log.e(TAG, "could not load $what: ${e.javaClass.simpleName}")
            false
        }

    // Any change to the room may change who is in it or whether it is encrypted.
    private fun infoUpdates(of: Room) =
        object : RoomInfoListener {
            override fun call(roomInfo: RoomInfo) =
                background("check the location rule") {
                    if (room !== of) return@background
                    if (!encryptionKnown || (trusted != null && !membersLoaded)) loadMembers(of)
                    recheck(of)
                }
        }

    // docs/features.md, Location on messages: a position goes only into an encrypted room whose members, those who
    // are in it or invited, are all on the user's own server or one the user listed. From the cache: no waiting.
    private suspend fun verdict(of: Room): Pair<PositionRule.Verdict, String?> =
        try {
            val encrypted =
                when (of.encryptionState()) {
                    EncryptionState.ENCRYPTED -> true
                    EncryptionState.NOT_ENCRYPTED -> false
                    EncryptionState.UNKNOWN -> null
                }
            // With every server listed the members are not read: encryption alone decides.
            val servers = trusted
            PositionRule.of(encrypted, if (servers != null) listed(of) else null, PositionRule.serverOf(me), servers)
        } catch (e: Exception) {
            Log.e(TAG, "could not check the location rule: ${e.javaClass.simpleName}")
            PositionRule.Verdict.UNKNOWN to null
        }

    // The member list the SDK holds, or null while it is not loaded, or while fewer joined and invited people are in it
    // than the room counts: someone is missing, so the rule cannot be applied yet. That loads the list again, once for
    // each change of the count, so a count the list never matches does not load it over and over.
    private suspend fun listed(of: Room): List<PositionRule.Member>? {
        if (!membersLoaded) return null
        val found = mutableListOf<PositionRule.Member>()
        var inside = 0L
        val everyone = of.membersNoSync()
        try {
            while (true) {
                val chunk = everyone.nextChunk(MEMBER_CHUNK) ?: break
                for (member in chunk) {
                    found += PositionRule.Member(member.userId, reads = reads(member.membership))
                    if (member.membership is MembershipState.Join || member.membership is MembershipState.Invite) inside++
                }
            }
        } finally {
            everyone.close()
        }
        val total = counted(of)
        if (inside >= total) return found
        if (total != membersSeen) loadMembers(of)
        return null
    }

    // Joined and invited members as the room's info counts them.
    private suspend fun counted(of: Room): Long {
        val info = of.roomInfo()
        return info.joinedMembersCount.toLong() + info.invitedMembersCount.toLong()
    }

    // The verdict as it is now; ATAK is told when it differs from the last one it was told.
    private suspend fun recheck(of: Room): Pair<PositionRule.Verdict, String?> {
        val now = verdict(of)
        if (now != rule) {
            rule = now
            // ITimelineListener.RULE_*: the verdict's ordinal is not part of the binder contract.
            val code =
                when (now.first) {
                    PositionRule.Verdict.ALLOWED -> ITimelineListener.RULE_ALLOWED
                    PositionRule.Verdict.NOT_ENCRYPTED -> ITimelineListener.RULE_NOT_ENCRYPTED
                    PositionRule.Verdict.OTHER_SERVER -> ITimelineListener.RULE_OTHER_SERVER
                    PositionRule.Verdict.UNKNOWN -> ITimelineListener.RULE_UNKNOWN
                }
            tell { onPositionRule(code, now.second.orEmpty()) }
        }
        return now
    }

    /**
     * The servers whose members may see the user's position (docs/features.md, Location on messages): [setting] as
     * [PositionRule.servers] reads it. The open room is checked again at once.
     */
    fun positionServers(setting: String) {
        trusted = PositionRule.servers(setting)
        background("check the location rule") {
            val open = room ?: return@background
            if (trusted != null && !membersLoaded) loadMembers(open)
            recheck(open)
        }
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
        from: Origin?,
    ) = background("send") {
        val open = timeline ?: return@background
        val current = room ?: return@background
        val (markdown, extra) = located(checkText(text), from, current)
        answer(extra, replyTo, open)
        open.sendWithExtraContent(messageEventContentFromMarkdown(markdown), extra.takeIf { it.length() > 0 }?.toString())
    }

    /**
     * A new message in the open room itself that links a map item (docs/features.md, Map links): sent exactly as [send]
     * sends one, the position rule and [located] included and nothing more, with [uid], [type], [name] and [feed] ("" for
     * none) beside its text as `fi.opendefence.link`. The link is a pointer: no position of the item, no CoT. A link that
     * is not one, a pane in a thread, or no open room sends nothing and says so.
     */
    fun sendLinked(
        text: String,
        from: Origin?,
        uid: String,
        type: String,
        name: String,
        feed: String,
    ) = background("send a map link") {
        val open = timeline
        val current = room
        val link = MapLink.of(uid, type, name, feed.ifEmpty { null })
        if (open == null || current == null || link == null || thread != null) {
            tell { onNotSent("", ITimelineListener.NOT_SENT_LINK) }
            return@background
        }
        val (markdown, extra) = located(checkText(text), from, current)
        extra.put(LINK, linkJson(link))
        open.sendWithExtraContent(messageEventContentFromMarkdown(markdown), extra.toString())
    }

    private fun linkJson(link: MapLink): JSONObject {
        val json = JSONObject().put("uid", link.uid).put("type", link.type).put("name", link.name)
        link.feed?.let { json.put("feed", it) }
        return json
    }

    // What a message answers, as its extra content: the relation, and, as a reply in Element X does, a mention of the
    // person answered, so they are told.
    private suspend fun answer(
        extra: JSONObject,
        replyTo: String?,
        open: Timeline,
    ) {
        relation(replyTo)?.let { extra.put("m.relates_to", it) }
        val id = replyTo ?: return
        runCatching { open.getEventTimelineItemByEventId(id).sender }.getOrNull()?.takeIf { it != me }?.let {
            extra.put("m.mentions", JSONObject().put("user_ids", JSONArray().put(it)))
        }
    }

    // What a message relates to: in a thread, the thread, answering [replyTo] or else following its newest message as
    // Element X does; in the room, [replyTo] if any.
    private fun relation(replyTo: String?): JSONObject? {
        val answers = replyTo?.let { JSONObject().put("event_id", checkId(it)) }
        val root = thread ?: return answers?.let { JSONObject().put("m.in_reply_to", it) }
        val latest = rows.lastOrNull { it != null && it.id.startsWith("$") }?.id ?: root
        return JSONObject()
            .put("rel_type", "m.thread")
            .put("event_id", root)
            .put("is_falling_back", answers == null)
            .put("m.in_reply_to", answers ?: JSONObject().put("event_id", latest))
    }

    // The position a message carries (docs/features.md, Location on messages), and its text with the line Element X
    // users see, only when the sender has moved or it has been a while. A photo's caption can be that line alone; a
    // voice message has no text.
    private suspend fun located(
        text: String,
        from: Origin?,
        of: Room,
        line: Boolean = true,
    ): Pair<String, JSONObject> {
        val now = System.currentTimeMillis()
        val extra = JSONObject()
        // The rule is looked at again here, so each message goes by the rule as it is at that moment. A message written
        // offline goes later, maybe after the room changed: with a narrowed list it goes without the position.
        val position =
            from
                ?.takeIf { recheck(of).first == PositionRule.Verdict.ALLOWED && (trusted == null || Matrix.online) }
                ?.let { Position.of(it.lat, it.lon, it.accuracy) }
                ?: return text to extra
        extra.put(LOCATION, JSONObject().put("geo_uri", position.geoUri()).put("ts", now))
        val label =
            from.label
                .orEmpty()
                .replace('\n', ' ')
                .take(MAX_LABEL)
                .trim()
        val roomId = of.id()
        val last = lastLines[roomId]
        if (!line || label.isEmpty() || !Position.lineDue(last?.first, last?.second ?: 0, position, now)) return text to extra
        lastLines[roomId] = position to now
        val line = Position.LINE_MARK + label
        return (if (text.isBlank()) line else "$text\n\n$line") to extra
    }

    /**
     * Sends a photo or a file (docs/features.md, Images and files). The copy, decoding and re-encoding run on their own
     * thread, so the room keeps updating; the SDK queues the upload, and the scratch copy goes once it has.
     */
    fun sendMedia(
        data: ParcelFileDescriptor,
        name: String,
        mime: String,
        kind: Int,
        original: Boolean,
        caption: String?,
        replyTo: String?,
        from: Origin?,
    ) = background("send an attachment") {
        val open = timeline ?: return@background data.close()
        val current = room ?: return@background data.close()
        val (text, extra) = located(caption.orEmpty().take(MAX_TEXT), from, current)
        answer(extra, replyTo, open)
        val safe = Attachments.safeName(name)
        // The refusal goes to the listener of the room this send began in, not whichever is open when the upload thread
        // gets there, so no toast lands in a room opened later. That thread leaves the room's state alone: a listener
        // that is gone is skipped.
        val to = listener

        fun notSent(why: Int) {
            try {
                to?.onNotSent(safe, why)
            } catch (_: RemoteException) {
                // ATAK went away
            }
        }
        uploads.execute {
            val into = Media.scratch()
            try {
                val copied = Media.copyIn(data, into, safe)
                // A photo or a video never leaves with its metadata, picked as media or as a file: one that cannot be
                // cleaned is refused, not sent as it is. Any kind but image or video is a file, looked at the same way.
                val head = Media.head(copied)
                val way =
                    when {
                        kind == IMatrixService.SEND_VIDEO || kind == IMatrixService.SEND_IMAGE -> kind
                        Attachments.video(mime, head) -> IMatrixService.SEND_VIDEO
                        Attachments.photo(mime, head) -> IMatrixService.SEND_IMAGE
                        else -> IMatrixService.SEND_FILE
                    }
                val prepared =
                    when (way) {
                        IMatrixService.SEND_VIDEO -> {
                            VideoRemux.prepare(copied) ?: return@execute notSent(ITimelineListener.NOT_SENT_VIDEO)
                        }

                        IMatrixService.SEND_IMAGE -> {
                            Media.image(copied, original && kind == IMatrixService.SEND_IMAGE)
                                ?: return@execute notSent(ITimelineListener.NOT_SENT_PHOTO)
                        }

                        else -> {
                            Media.file(copied, mime.take(MAX_MIME))
                        }
                    }
                if (tooLarge(prepared.upload)) return@execute notSent(ITimelineListener.NOT_SENT_TOO_LARGE)
                val params =
                    UploadParameters(
                        source = UploadSource.File(prepared.upload.path),
                        caption = text.ifBlank { null },
                        formattedCaption = null,
                        mentions = null,
                        inReplyTo = null,
                        extraContentJson = extra.takeIf { it.length() > 0 }?.toString(),
                    )
                runBlocking { open.sendAttachment(params, prepared.kind).join() }
            } catch (_: Media.TooLarge) {
                notSent(ITimelineListener.NOT_SENT_TOO_LARGE)
            } catch (e: Exception) {
                Log.e(TAG, "could not send an attachment", e)
                notSent(ITimelineListener.NOT_SENT_FAILED)
            } finally {
                into.deleteRecursively()
            }
        }
    }

    /**
     * Sends a voice message ATAK recorded (docs/features.md, Voice messages): Ogg/Opus, or AAC where Android has no
     * Opus encoder, with its length and loudness for the waveform Element X draws. It carries the sender's position
     * like any message.
     */
    fun sendVoice(
        data: ParcelFileDescriptor,
        mime: String,
        durationMs: Long,
        waveform: FloatArray,
        replyTo: String?,
        from: Origin?,
    ) = background("send a voice message") {
        val open = timeline ?: return@background data.close()
        val current = room ?: return@background data.close()
        if (mime !in VOICE_TYPES || durationMs !in 1..MAX_VOICE_MS) return@background data.close()
        val (_, extra) = located("", from, current, line = false)
        answer(extra, replyTo, open)
        val loudness = waveform.take(MAX_WAVEFORM).map { if (it.isFinite()) it.coerceIn(0f, 1f) else 0f }
        uploads.execute {
            val into = Media.scratch()
            try {
                val copied = Media.copyIn(data, into, if (mime == OGG) "voice.ogg" else "voice.m4a")
                val params =
                    UploadParameters(
                        source = UploadSource.File(copied.path),
                        caption = null,
                        formattedCaption = null,
                        mentions = null,
                        inReplyTo = null,
                        extraContentJson = extra.takeIf { it.length() > 0 }?.toString(),
                    )
                val info = AudioInfo(Duration.ofMillis(durationMs), copied.length().toULong(), mime)
                runBlocking { open.sendAttachment(params, AttachmentKind.Voice(info, loudness)).join() }
            } catch (e: Exception) {
                Log.e(TAG, "could not send a voice message", e)
            } finally {
                into.deleteRecursively()
            }
        }
    }

    /**
     * Shares a map item ATAK made into CoT (docs/features.md, Map items) to any of the user's rooms, open or not: an
     * `m.location` pin for Element X, with the CoT beside it for ODMatrix. An empty [cotXml] sends the pin alone: an
     * image marker goes as a pin and its photos ([sharePhoto]), since receivers refuse its CoT. Tracks never come here;
     * ATAK's side offers only map items.
     */
    fun shareCot(
        roomId: String,
        cotXml: String,
        name: String,
        geoUri: String,
    ) = background("share a map item") {
        require(cotXml.isEmpty() || CotRules.markup(cotXml) == null) { "not shareable CoT" }
        val at = requireNotNull(Position.parse(geoUri)) { "not a position" }
        val label =
            name
                .replace('\n', ' ')
                .trim()
                .take(MAX_PIN_NAME)
                .ifEmpty { "Map item" }
        val target = Rooms.room(checkId(roomId))
        // The open room's own timeline, but not a thread's: a pin sent through that would belong to the thread.
        val open = timeline?.takeIf { target.id() == room?.id() && thread == null }
        val into = open ?: target.timeline()
        try {
            val pin = LocationContent(label, at.geoUri(), null, null, AssetType.PIN)
            val extra = cotXml.takeIf { it.isNotEmpty() }?.let { JSONObject().put(COT, it).toString() }
            into.sendWithExtraContent(messageEventContentNew(MessageType.Location(pin)), extra)
        } finally {
            if (open == null) into.close() // the one made here; the open room's stays
        }
    }

    /**
     * Sends one photo of a map item into [roomId], any of the user's rooms, open or not (docs/features.md, Map items). It
     * is re-encoded here like every photo, without its metadata, and one that cannot be is refused, never sent as it is.
     * It carries no position of the user's: it belongs to a map item. Runs on the upload thread, not the room's, and the
     * caller waits only for the preparation: 0 once the SDK has queued the upload, else the NOT_SENT_* code. The upload
     * itself goes on after the answer.
     */
    fun sharePhoto(
        roomId: String,
        data: ParcelFileDescriptor,
        name: String,
        caption: String,
    ): Int {
        if (roomId.isEmpty() || roomId.length > MAX_ID) {
            data.close()
            return ITimelineListener.NOT_SENT_FAILED
        }
        val safe = Attachments.safeName(name)
        val text =
            caption
                .replace('\n', ' ')
                .trim()
                .take(MAX_PIN_NAME)
                .ifEmpty { null }
        val prepared = CompletableFuture<Int>()

        fun reply(code: Int) {
            prepared.complete(code) // the first answer stands
        }
        uploads.execute {
            var into: File? = null
            try {
                into = Media.scratch()
                val photo = Media.image(Media.copyIn(data, into, safe), false) ?: return@execute reply(ITimelineListener.NOT_SENT_PHOTO)
                if (tooLarge(photo.upload)) return@execute reply(ITimelineListener.NOT_SENT_TOO_LARGE)
                // The open room's own timeline when the pane is in that room itself, as shareCot picks; in a thread, or in
                // another room, one made for this photo and closed after.
                val open = answer("find the open room's timeline") { timeline?.takeIf { room?.id() == roomId && thread == null } }
                val sender = open ?: runBlocking { Rooms.room(roomId).timeline() }
                try {
                    if (prepared.isDone) return@execute // the caller gave up waiting: nothing is sent behind its back
                    val params =
                        UploadParameters(
                            source = UploadSource.File(photo.upload.path),
                            caption = text,
                            formattedCaption = null,
                            mentions = null,
                            inReplyTo = null,
                            extraContentJson = null,
                        )
                    // Returns once the SDK has queued the upload, which then goes on by itself.
                    runBlocking { sender.sendAttachment(params, photo.kind).join() }
                    reply(0)
                } finally {
                    if (open == null) sender.close()
                }
            } catch (_: Media.TooLarge) {
                reply(ITimelineListener.NOT_SENT_TOO_LARGE)
            } catch (e: Exception) {
                Log.e(TAG, "could not share a photo", e)
                reply(ITimelineListener.NOT_SENT_FAILED)
            } finally {
                data.close()
                into?.deleteRecursively()
                reply(ITimelineListener.NOT_SENT_FAILED) // no-op after an answer, so the caller never waits for ever
            }
        }
        return try {
            prepared.get(PHOTO_WAIT_S, TimeUnit.SECONDS)
        } catch (e: TimeoutException) {
            Log.e(TAG, "a map item's photo was not ready in time: ${e.javaClass.simpleName}")
            reply(ITimelineListener.NOT_SENT_FAILED) // final unless the upload thread just answered: then that stands
            prepared.getNow(ITimelineListener.NOT_SENT_FAILED)
        }
    }

    // More than the server takes: the limit is unknown while it cannot be asked, and then the server decides.
    private fun tooLarge(upload: File): Boolean {
        val limit = runCatching { runBlocking { Matrix.client()?.getMaxMediaUploadSize()?.toLong() } }.getOrNull()
        return limit != null && limit > 0 && upload.length() > limit
    }

    /**
     * An image message's picture as raw pixels of at most [maxPx] (docs/architecture.md); its thumbnail when [maxPx] is
     * small.
     */
    fun image(
        itemId: String,
        maxPx: Int,
    ): Bitmap? {
        val edge = maxPx.coerceIn(1, MAX_EDGE)
        val attached = answer("read an image") { attachedOf(eventOf(itemId)?.content ?: return@answer null) }
        if (attached == null || !(attached.image || attached.video)) return null
        // A video shows its thumbnail only: this process never decodes a frame of the video itself.
        val source =
            if (attached.video) {
                attached.thumbnail ?: return null
            } else {
                attached.thumbnail?.takeIf { edge <= Attachments.THUMB_EDGE }
                    ?: attached.source.takeIf { attached.size <= Media.MAX_IMAGE_BYTES }
                    ?: return null
            }
        val client = Matrix.client() ?: return null
        // The whole image is held in memory to decode it: a sender who understates its size can make this process
        // run out of memory, and Android restarts it.
        return runBlocking {
            runCatching { Media.decode(client.getMediaContent(source), edge) }
                .onFailure { Log.e(TAG, "could not show an image", it) }
                .getOrNull()
        }
    }

    /**
     * An image's, a video's or a file's content, decrypted into this process's cache and handed over read only.
     * A video is fetched whole before it plays; the server's upload limit bounds its size.
     */
    fun file(itemId: String): ParcelFileDescriptor? {
        val attached = answer("read a file") { attachedOf(eventOf(itemId)?.content ?: return@answer null) } ?: return null
        val client = Matrix.client() ?: return null
        val into = Media.scratch()
        return runBlocking {
            try {
                client
                    .getMediaFile(
                        attached.source,
                        Attachments.safeName(attached.name),
                        attached.mime.ifEmpty { "application/octet-stream" },
                        true,
                        into.path,
                    ).use { ParcelFileDescriptor.open(File(it.path()), ParcelFileDescriptor.MODE_READ_ONLY) }
            } catch (e: Exception) {
                Log.e(TAG, "could not fetch a file", e)
                null
            } finally {
                into.deleteRecursively() // an open descriptor keeps the bytes until ATAK closes it
            }
        }
    }

    /**
     * A KML, KMZ or GPX file message, checked by [Overlays] before ATAK sees a byte (docs/features.md, Map overlays;
     * docs/decisions.md B19). Only the checked bytes are handed over, read only.
     */
    fun overlay(itemId: String): OverlayFile {
        val result =
            OverlayFile().apply {
                result = OverlayFile.FAILED
                kind = ""
            }
        val attached = answer("check an overlay") { attachedOf(eventOf(itemId)?.content ?: return@answer null) } ?: return result
        if (Overlays.kindOf(attached.name) == null) return result.apply { this.result = OverlayFile.NOT_AN_OVERLAY }
        if (attached.size > Overlays.MAX_BYTES) return result.apply { this.result = OverlayFile.TOO_LARGE }
        val client = Matrix.client() ?: return result
        val into = Media.scratch()
        return runBlocking {
            try {
                val bytes =
                    client.getMediaFile(attached.source, Attachments.safeName(attached.name), attached.mime, true, into.path).use {
                        val file = File(it.path())
                        if (file.length() > Overlays.MAX_BYTES) null else file.readBytes()
                    } ?: return@runBlocking result.apply { this.result = OverlayFile.TOO_LARGE }
                val checked = Overlays.check(attached.name, bytes)
                val passed = checked.bytes
                if (checked.refusal != null || passed == null) return@runBlocking result.apply { this.result = codeOf(checked.refusal) }
                val out = File(into, "checked").apply { writeBytes(passed) }
                result.apply {
                    this.result = OverlayFile.PASSED
                    kind = checked.kind?.name.orEmpty()
                    items = checked.items
                    data = ParcelFileDescriptor.open(out, ParcelFileDescriptor.MODE_READ_ONLY)
                }
            } catch (e: Exception) {
                Log.e(TAG, "could not check an overlay", e)
                result
            } finally {
                into.deleteRecursively() // an open descriptor keeps the bytes until ATAK closes it
            }
        }
    }

    private fun codeOf(refusal: Overlays.Refusal?) =
        when (refusal) {
            Overlays.Refusal.NOT_AN_OVERLAY -> OverlayFile.NOT_AN_OVERLAY
            Overlays.Refusal.TOO_LARGE -> OverlayFile.TOO_LARGE
            Overlays.Refusal.DECLARATIONS -> OverlayFile.DECLARATIONS
            Overlays.Refusal.FETCHES -> OverlayFile.FETCHES
            Overlays.Refusal.BAD_ENTRY -> OverlayFile.BAD_ENTRY
            Overlays.Refusal.NO_KML -> OverlayFile.NO_KML
            null -> OverlayFile.FAILED
        }

    /**
     * A file or image message's content, decrypted into this process's private storage for another app to show
     * (FilesProvider): its content URI and type, or null on failure.
     */
    fun viewable(itemId: String): Pair<Uri, String>? {
        val attached = answer("open a file") { attachedOf(eventOf(itemId)?.content ?: return@answer null) } ?: return null
        val client = Matrix.client() ?: return null
        val name = Attachments.safeName(attached.name)
        val mime = attached.mime.ifEmpty { FilesProvider.mimeOf(name) }
        val (token, slot) = Media.viewingSlot()
        val into = Media.scratch()
        return runBlocking {
            try {
                client.getMediaFile(attached.source, name, mime, true, into.path).use { File(it.path()).copyTo(File(slot, name)) }
                FilesProvider.uri(token, name) to mime
            } catch (e: Exception) {
                Log.e(TAG, "could not open a file", e)
                slot.deleteRecursively()
                null
            } finally {
                into.deleteRecursively()
            }
        }
    }

    // A sent message's event in the open room; null for one the server does not have yet.
    private suspend fun eventOf(itemId: String): EventTimelineItem? =
        if (checkId(itemId).startsWith("$")) timeline?.getEventTimelineItemByEventId(itemId) else null

    fun edit(
        itemId: String,
        text: String,
    ) = background("edit") {
        val open = timeline ?: return@background
        val current = room ?: return@background
        val markdown = checkText(text)
        // The location line Element X users saw stays (docs/features.md, Location on messages), but only where the rule
        // allows the position now: otherwise the edit goes without it, whatever the composer still holds.
        val edited =
            if (recheck(current).first == PositionRule.Verdict.ALLOWED) {
                // A message the server has not echoed yet has no event to read the line from, so its edit goes without it.
                val original = sentBody(open, itemId)
                Position.keepLine(original.orEmpty(), markdown)
            } else {
                Position.withoutLine(markdown)
            }
        if (edited.isBlank()) return@background
        open.edit(target(itemId), EditedContent.RoomMessage(messageEventContentFromMarkdown(edited)))
    }

    // What the server has of a sent message's text, or null.
    private suspend fun sentBody(
        open: Timeline,
        itemId: String,
    ): String? =
        if (itemId.startsWith("$")) runCatching { sentBodyOf(open.getEventTimelineItemByEventId(itemId).content) }.getOrNull() else null

    /** A sent message's details, or null for one the server has not yet, or one that is gone. */
    fun info(itemId: String): MessageInfo? = answer("read a message's details") { details(checkId(itemId)) }

    // Runs [step] on the room's thread and waits for its answer; null when it fails.
    private fun <T> answer(
        what: String,
        step: suspend () -> T?,
    ): T? =
        work
            .submit(
                Callable {
                    runBlocking {
                        try {
                            step()
                        } catch (e: Exception) {
                            Log.e(TAG, "could not $what", e)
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
        val readers = Readers.of(event.sender, times(event), later(open, itemId))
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
            this.readers = readers.map { of.memberDisplayName(it.first) ?: it.first }.toTypedArray()
            readTimes = readers.map { it.second }.toLongArray()
        }
    }

    private fun times(event: EventTimelineItem): Map<String, Long> = event.readReceipts.mapValues { (it.value.timestamp ?: 0uL).toLong() }

    // The messages after [itemId] in this room's rows, oldest first; the receipts read only where a row counts any.
    private suspend fun later(
        open: Timeline,
        itemId: String,
    ): List<Readers.Later> {
        val at = rows.indexOfFirst { it?.id == itemId }
        if (at < 0) return emptyList()
        return rows.subList(at + 1, rows.size).filterNotNull().map { row ->
            val receipts =
                if (row.readBy > 0 && row.id.orEmpty().startsWith("$")) {
                    runCatching { times(open.getEventTimelineItemByEventId(row.id)) }.getOrNull().orEmpty()
                } else {
                    emptyMap()
                }
            Readers.Later(row.sender.orEmpty(), row.time, receipts)
        }
    }

    /**
     * Sends again whatever the server refused on this message: the message itself, an edit, or its deletion. A message or
     * an edit that may carry the user's position goes again only where the rule allows it now; a deletion always goes.
     */
    fun retry(itemId: String) =
        background("retry") {
            val open = timeline ?: return@background
            val current = room ?: return@background
            val item = target(itemId)
            val allowed = recheck(current).first == PositionRule.Verdict.ALLOWED
            // A message the server has not echoed is a local echo, and the SDK gives no JSON for it: its row never says it
            // carries a position, so it is taken to. One the server has says so in its row.
            val carries = !itemId.startsWith("$") || rows.any { it != null && it.id == itemId && it.located }
            var refused = false
            val again =
                listOf(SendTarget.Event, SendTarget.Edit, SendTarget.Redaction).any { what ->
                    if (what != SendTarget.Redaction && carries && !allowed) {
                        refused = true
                        false
                    } else {
                        open.retrySend(item, what)
                    }
                }
            if (refused && !again) tell { onNotSent("", ITimelineListener.NOT_SENT_POSITION) }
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
        rule = PositionRule.Verdict.UNKNOWN to null
        encryptionKnown = false
        membersLoaded = false
        loading = false
        membersSeen = -1L
        openId = null
        thread = null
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
            budget -= ROW_COST + row.body.length + row.replyBody.length + row.cot.length + linkSize(row) + pollSize(row)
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

    // Element Call's notice of a call (docs/features.md, Calls): who started it, and whether it was voice, video, or
    // declined.
    private fun call(
        event: EventTimelineItem,
        notice: TimelineItemContent.RtcNotification,
    ) = blank().apply {
        id = idOf(event)
        sender = event.sender
        senderName = nameOf(event.senderProfile, event.sender)
        own = event.isOwn
        time = event.timestamp.toLong()
        kind = RoomSummary.CALL
        body =
            when {
                notice.declinedBy.isNotEmpty() -> MessageItem.CALL_DECLINED
                notice.callIntent == "audio" -> MessageItem.CALL_VOICE
                else -> MessageItem.CALL_VIDEO
            }
    }

    private fun idOf(event: EventTimelineItem) =
        when (val target = event.eventOrTransactionId) {
            is EventOrTransactionId.EventId -> target.eventId
            is EventOrTransactionId.TransactionId -> target.transactionId
        }

    // Joins, leaves and room changes stay out of the pane; Element X shows them.
    private suspend fun row(item: TimelineItem): MessageItem? {
        item.asVirtual()?.let { virtual ->
            val day = virtual as? VirtualTimelineItem.DateDivider ?: return null
            return blank().apply {
                kind = MessageItem.DAY
                time = day.ts.toLong()
            }
        }
        val event = item.asEvent() ?: return null
        (event.content as? TimelineItemContent.RtcNotification)?.let { return call(event, it) }
        val content = (event.content as? TimelineItemContent.MsgLike)?.content ?: return null
        return blank().apply {
            id = idOf(event)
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
            attachedOf(event.content)?.let {
                size = it.size
                width = it.width
                height = it.height
                duration = it.duration
            }
            threadReplies = content.threadSummary
                ?.numReplies()
                ?.coerceAtMost(Int.MAX_VALUE.toULong())
                ?.toInt() ?: 0
            if (kind == RoomSummary.LOCATION) cot = cotOf(event)
            if (kind == RoomSummary.TEXT) {
                linkOf(event)?.let {
                    linkUid = it.uid
                    linkType = it.type
                    linkName = it.name
                    linkFeed = it.feed.orEmpty()
                }
            }
            (content.kind as? MsgLikeKind.Poll)?.let { poll(it) }
            if (kind == RoomSummary.LIVE) body = liveOf(event.content)
            (locationOf(event) ?: pinOf(event.content))?.let {
                located = true
                lat = it.lat
                lon = it.lon
                accuracy = it.accuracy
            }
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

            // Recoverable: the network went; it goes again when the connection is back. Unrecoverable: the server
            // refused.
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

    // The sender's position, if their message carries a valid one (docs/features.md, Location on messages). An edit's
    // JSON does not repeat it, so an edited message is read from its original.
    private fun locationOf(event: EventTimelineItem): Position? {
        val json = event.lazyProvider.latestJson() ?: return null
        return parseLocation(json) ?: event.lazyProvider
            .debugInfo()
            .originalJson
            ?.let(::parseLocation)
    }

    // A location message's own position: Element X's pins, and shared map items.
    private fun pinOf(content: TimelineItemContent): Position? {
        val message = ((content as? TimelineItemContent.MsgLike)?.content?.kind as? MsgLikeKind.Message)?.content ?: return null
        return (message.msgType as? MessageType.Location)?.content?.geoUri?.let(Position::parse)
    }

    // The CoT a shared map item carries; "" for none, or for more than the map-item rules allow.
    private fun cotOf(event: EventTimelineItem): String =
        runCatching {
            val json = event.lazyProvider.latestJson() ?: return ""
            JSONObject(json)
                .optJSONObject("content")
                ?.optString(COT)
                .orEmpty()
                .takeIf { it.length <= CotRules.MAX_BYTES }
                .orEmpty()
        }.getOrDefault("")

    // The map item a text message links, from any sender on any server: it only points. An edit's JSON does not repeat it
    // (the SDK has no extra content for an edit), so an edited message is read from its original, as its position is.
    private fun linkOf(event: EventTimelineItem): MapLink? {
        val json = event.lazyProvider.latestJson() ?: return null
        return parseLink(json) ?: event.lazyProvider
            .debugInfo()
            .originalJson
            ?.let(::parseLink)
    }

    // Each field a string, then checked: the link is whatever the sender wrote, and malformed means no link.
    private fun parseLink(json: String): MapLink? =
        runCatching {
            val link = JSONObject(json).optJSONObject("content")?.optJSONObject(LINK) ?: return null
            val feed = link.opt("feed")
            MapLink.of(
                link.opt("uid") as? String ?: return null,
                link.opt("type") as? String ?: return null,
                link.opt("name") as? String ?: return null,
                if (feed == null || feed == JSONObject.NULL) null else feed as? String ?: return null,
            )
        }.getOrNull()

    private fun parseLocation(json: String): Position? =
        runCatching {
            val content = JSONObject(json).optJSONObject("content") ?: return null
            Position.parse(content.optJSONObject(LOCATION)?.optString("geo_uri").orEmpty())
        }.getOrNull()

    private fun MessageItem.reactions(all: List<Reaction>) {
        reactionKeys = all.map { it.key }.toTypedArray()
        reactionCounts = all.map { it.senders.size }.toIntArray()
        reactionMine = all.map { reaction -> reaction.senders.any { it.senderId == me } }.toBooleanArray()
    }

    private fun linkSize(row: MessageItem) = row.linkUid.length + row.linkType.length + row.linkName.length + row.linkFeed.length

    // A poll's answers and voters cross the binder with its row.
    private fun pollSize(row: MessageItem) =
        sequenceOf(row.pollAnswerIds, row.pollAnswers, row.pollVoters, row.pollChoices).sumOf { strings -> strings.sumOf { it.length } }

    // At most MAX_POLL_VOTERS people's choices cross the binder; a larger poll's counts stop there.
    private fun MessageItem.poll(poll: MsgLikeKind.Poll) {
        body = poll.question
        pollAnswerIds = poll.answers.map { it.id }.toTypedArray()
        pollAnswers = poll.answers.map { it.text }.toTypedArray()
        val byVoter = poll.votes.flatMap { (answer, people) -> people.map { it to answer } }.groupBy({ it.first }, { it.second })
        val voters = byVoter.keys.take(MAX_POLL_VOTERS)
        pollVoters = voters.toTypedArray()
        pollChoices = voters.map { byVoter.getValue(it).joinToString(" ") }.toTypedArray()
        pollMax = poll.maxSelections.coerceAtMost(Int.MAX_VALUE.toULong()).toInt()
        pollDisclosed = poll.kind == PollKind.DISCLOSED
        pollEnded = poll.endTime != null
    }

    fun vote(
        itemId: String,
        answers: List<String>,
    ) = background("vote") {
        require(checkId(itemId).startsWith("$") && answers.size <= MAX_POLL_ANSWERS) { "not a vote" }
        timeline?.sendPollResponse(itemId, answers)
    }

    fun createPoll(
        question: String,
        answers: List<String>,
        disclosed: Boolean,
    ) = background("create a poll") {
        val draft = requireNotNull(Polls.draft(question, answers)) { "not a poll" }
        timeline?.createPoll(draft.first, draft.second, 1u, if (disclosed) PollKind.DISCLOSED else PollKind.UNDISCLOSED)
    }

    fun endPoll(itemId: String) =
        background("end a poll") {
            require(checkId(itemId).startsWith("$")) { "not a poll" }
            timeline?.endPoll(itemId, "The poll has ended")
        }

    private fun blank() =
        MessageItem().apply {
            id = ""
            cot = ""
            linkUid = ""
            linkType = ""
            linkName = ""
            linkFeed = ""
            sender = ""
            senderName = ""
            body = ""
            replyTo = ""
            replyName = ""
            replyBody = ""
            reactionKeys = emptyArray()
            reactionCounts = IntArray(0)
            reactionMine = BooleanArray(0)
            pollAnswerIds = emptyArray()
            pollAnswers = emptyArray()
            pollVoters = emptyArray()
            pollChoices = emptyArray()
        }
}
