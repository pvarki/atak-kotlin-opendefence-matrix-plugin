package fi.opendefence.atak.matrix

import android.content.ClipData
import android.content.ClipboardManager
import android.content.Context
import android.os.ParcelFileDescriptor
import android.text.Editable
import android.text.InputType
import android.text.TextWatcher
import android.text.format.DateUtils
import android.view.Gravity
import android.view.KeyEvent
import android.view.MotionEvent
import android.view.View
import android.view.inputmethod.EditorInfo
import android.view.inputmethod.InputMethodManager
import android.widget.AbsListView
import android.widget.AdapterView
import android.widget.EditText
import android.widget.FrameLayout
import android.widget.ImageButton
import android.widget.LinearLayout
import android.widget.TextView
import android.widget.Toast
import com.atak.plugins.impl.PluginLayoutInflater
import com.atakmap.android.maps.MapView
import fi.opendefence.atak.matrix.core.Attachments
import fi.opendefence.atak.matrix.core.MapLink
import fi.opendefence.atak.matrix.core.OdMain
import fi.opendefence.atak.matrix.core.Polls
import fi.opendefence.atak.matrix.core.ReportDraft
import fi.opendefence.atak.matrix.core.Voice
import fi.opendefence.atak.matrix.ipc.IMatrixService
import fi.opendefence.atak.matrix.ipc.ITimelineListener
import fi.opendefence.atak.matrix.ipc.MessageInfo
import fi.opendefence.atak.matrix.ipc.MessageItem
import fi.opendefence.atak.matrix.ipc.RoomSummary

/**
 * The open room (docs/features.md, Rooms and messages; docs/ux.md, UX-14): its messages, the composer, and what a tap
 * offers. A reply, an edit, or a picked photo or file shows above the composer until it is sent or cancelled; the
 * composer's text goes with a photo or a file as its caption.
 */
internal class RoomScreen(
    private val context: Context,
    private val link: MatrixLink,
    private val showing: () -> Boolean,
    private val attach: Attach,
    onImage: (MessageItem) -> Unit,
    onVideo: (MessageItem) -> Unit,
    onFile: (MessageItem) -> Unit,
    onCot: (MessageItem) -> Unit,
    me: () -> String,
    private val recipient: () -> String?,
    back: () -> Unit,
) {
    // A swipe from the left edge does what the back button does (EdgeBack).
    val view: View =
        EdgeBack(context).apply {
            addView(PluginLayoutInflater.inflate(context, R.layout.room, null), MATCH, MATCH)
            onBack = { if (threadRoot != null) leaveThread() else back() }
        }
    private val title: TextView = view.findViewById(R.id.title)
    private val callBar: View = view.findViewById(R.id.call_bar)
    private val callBarText: TextView = view.findViewById(R.id.call_bar_text)
    private val callButton: View = view.findViewById(R.id.room_call)
    private val callJoin: View = view.findViewById(R.id.call_join)
    private val list = SwipeList(context)
    private val typing: TextView = view.findViewById(R.id.typing)
    private val contextBar: View = view.findViewById(R.id.context)
    private val contextText: TextView = view.findViewById(R.id.context_text)
    private val linkChip: View = view.findViewById(R.id.link_chip)
    private val linkChipText: TextView = view.findViewById(R.id.link_chip_text)
    private val actions: View = view.findViewById(R.id.actions)
    private val reactions: LinearLayout = view.findViewById(R.id.reactions)
    private val preview: TextView = view.findViewById(R.id.actions_preview)
    private val reply: TextView = view.findViewById(R.id.action_reply)
    private val copy: TextView = view.findViewById(R.id.action_copy)
    private val edit: TextView = view.findViewById(R.id.action_edit)
    private val delete: TextView = view.findViewById(R.id.action_delete)
    private val info: TextView = view.findViewById(R.id.action_info)
    private val retry: TextView = view.findViewById(R.id.action_retry)
    private val endPoll: TextView = view.findViewById(R.id.action_end_poll)
    private val map: TextView = view.findViewById(R.id.action_map)
    private val inThread: TextView = view.findViewById(R.id.action_thread)
    private val pin: ImageButton = view.findViewById(R.id.position)
    private val prefs by lazy { Prefs.get() }
    private var positionRule = ITimelineListener.RULE_UNKNOWN
    private var positionServer = ""
    private val infoPanel: View = view.findViewById(R.id.info)
    private val infoText: TextView = view.findViewById(R.id.info_text)

    // MessageInfo.trustReason, the SDK's code, in words.
    private val trustReasons =
        mapOf(
            "AUTHENTICITY_NOT_GUARANTEED" to R.string.trust_AUTHENTICITY_NOT_GUARANTEED,
            "UNKNOWN_DEVICE" to R.string.trust_UNKNOWN_DEVICE,
            "UNSIGNED_DEVICE" to R.string.trust_UNSIGNED_DEVICE,
            "UNVERIFIED_IDENTITY" to R.string.trust_UNVERIFIED_IDENTITY,
            "VERIFICATION_VIOLATION" to R.string.trust_VERIFICATION_VIOLATION,
            "MISMATCHED_SENDER" to R.string.trust_MISMATCHED_SENDER,
            "SENT_IN_CLEAR" to R.string.trust_SENT_IN_CLEAR,
        )
    private val composer: LinearLayout = view.findViewById(R.id.composer)
    private val attachPanel: View = view.findViewById(R.id.attach)
    private val text: EditText = view.findViewById(R.id.text)
    private val recording: TextView = view.findViewById(R.id.recording)
    private val player = VoicePlayer(context, link) { adapter.notifyDataSetChanged() }
    private val adapter: MessageAdapter =
        MessageAdapter(
            context,
            { id, then -> link.image(id, Attachments.THUMB_EDGE, then) },
            onImage,
            onVideo,
            onFile,
            player,
            ::openThread,
            onCot,
            me,
            link::vote,
        )
    private val recorder =
        VoiceRecorder { elapsed -> recording.text = context.getString(R.string.voice_recording, Voice.clock(elapsed)) }
    private val sendButton =
        HoldButton(context).apply {
            armed = ::micArmed
            start = ::startVoice
            finish = ::finishVoice
            cancel = ::cancelVoice
        }

    var roomId: String? = null
        private set

    /** Opens the info of the room open here. */
    var onInfo: (roomId: String) -> Unit = {}
    private var atStart = false
    var roomName = ""
        private set
    private var direct = false
    private var videoCall = true

    // The thread open here, by its first message's event id; null for the room itself.
    private var threadRoot: String? = null

    // Answers from a room or thread opened before the one now open are dropped.
    private var generation = 0

    /** Whether the room or thread just opened is still waiting for its first messages (the pane's fit reads it). */
    var waiting = false
        private set

    /** Whether the room or thread shows any message: upright, the pane then takes its most (docs/ux.md, UX-2). */
    val hasMessages: Boolean get() = adapter.items.isNotEmpty()
    private var loading = false
    private var lastRead: String? = null
    private var replyTo: MessageItem? = null
    private var editing: MessageItem? = null
    private var pending: Attach.Picked? = null
    private var selected: MessageItem? = null
    private var confirmDelete = false

    // A map item linked in the report being written, the draft its text started with, and where to tell ODMain how it
    // ended.
    private class Report(
        val link: MapLink,
        val draft: String,
        val then: (OdMain.State) -> Unit,
    )

    private var report: Report? = null

    // The last message sent with a link, until the Matrix process refuses it (NOT_SENT_LINK) and it goes back.
    private class SentLink(
        val roomId: String,
        val text: String,
        val report: Report,
    )

    private var sentLink: SentLink? = null

    init {
        list.adapter = adapter
        val gap = (LIST_GAP_DP * context.resources.displayMetrics.density).toInt()
        list.divider = null
        list.setPadding(0, gap, 0, gap)
        list.clipToPadding = false
        list.isStackFromBottom = true
        list.transcriptMode = AbsListView.TRANSCRIPT_MODE_NORMAL
        view.findViewById<FrameLayout>(R.id.messages_frame).addView(list, 0, FrameLayout.LayoutParams(MATCH, MATCH))
        // Swipe a message right to answer it, as the card's Reply does.
        list.canReply = { position ->
            val item = adapter.getItem(position)
            item.id.startsWith("$") && !item.isNotice() && item.kind != RoomSummary.DELETED
        }
        list.onReply = { position ->
            hideActions()
            replyTo = adapter.getItem(position)
            showContext()
        }
        onClick(view.findViewById(R.id.back)) { if (threadRoot != null) leaveThread() else back() }
        // The room's info, from its name or the button beside it (docs/features.md, Room management).
        onClick(title) { roomId?.let(onInfo) }
        onClick(view.findViewById(R.id.room_info)) { roomId?.let(onInfo) }
        onClick(callButton) { roomId?.let(::call) }
        onClick(callJoin) { roomId?.let { link.openCall(it, videoCall) } }
        onClick(inThread) { act { openThread(it) } }
        val size = (BUTTON_DP * context.resources.displayMetrics.density).toInt()
        sendButton.background = null
        composer.addView(sendButton, LinearLayout.LayoutParams(size, size))
        onClick(sendButton) { send(false) }
        // Hold Send: a photo at its original size, still re-encoded without its metadata (docs/ux.md, UX-14).
        sendButton.setOnLongClickListener(
            object : View.OnLongClickListener {
                override fun onLongClick(v: View): Boolean {
                    if (pending?.image != true) return false
                    Toast.makeText(context, R.string.sending_original, Toast.LENGTH_SHORT).show()
                    send(true)
                    return true
                }
            },
        )
        onClick(view.findViewById(R.id.attach_open)) { showAttach(true) }
        onClick(view.findViewById(R.id.attach_close)) { showAttach(false) }
        onClick(view.findViewById(R.id.attach_camera)) { attachWith { attach.camera() } }
        onClick(view.findViewById(R.id.attach_photo)) { attachWith { attach.gallery() } }
        onClick(view.findViewById(R.id.attach_video)) { attachWith { attach.video() } }
        onClick(view.findViewById(R.id.attach_file)) { attachWith { attach.file() } }
        onClick(view.findViewById(R.id.context_cancel)) { clearContext() }
        onClick(view.findViewById(R.id.link_chip_remove)) { removeLink() }
        onClick(view.findViewById(R.id.info_close)) { hideInfo() }
        onClick(info) { act { showInfo(it) } }
        onClick(retry) { act { link.retry(it.id) } }
        onClick(endPoll) {
            act { poll ->
                Dialogs.confirm(context, context.getString(R.string.poll_end_question), context.getString(R.string.action_end_poll)) {
                    link.endPoll(poll.id)
                }
            }
        }
        onClick(view.findViewById(R.id.attach_poll)) {
            showAttach(false)
            Dialogs.poll(context) { question, answers, disclosed ->
                val draft = Polls.draft(question, answers)
                if (draft == null) {
                    Toast.makeText(context, R.string.poll_invalid, Toast.LENGTH_LONG).show()
                } else {
                    link.createPoll(draft.first, draft.second, disclosed)
                }
            }
        }
        onClick(map) { act { MapPosition.show(it.lat, it.lon, it.senderName) } }
        onClick(pin) { togglePosition() }
        onClick(reply) { act { replyTo = it } }
        onClick(edit) {
            act {
                drop()
                editing = it
                text.setText(it.body)
                text.setSelection(text.length())
            }
        }
        onClick(
            copy,
        ) { act { context.getSystemService(ClipboardManager::class.java).setPrimaryClip(ClipData.newPlainText(null, it.body)) } }
        // Two taps: the first asks, the second deletes.
        onClick(delete) {
            if (confirmDelete) {
                act { link.delete(it.id) }
            } else {
                confirmDelete = true
                delete.setText(R.string.action_delete_confirm)
            }
        }
        // Round chips spread across the card: the quick reactions, then close.
        val chip = (CHIP_DP * context.resources.displayMetrics.density).toInt()
        QUICK_REACTIONS.forEach { key ->
            val button = TextView(context)
            button.text = key
            button.textSize = REACTION_SP
            button.gravity = Gravity.CENTER
            button.setBackgroundResource(R.drawable.reaction_chip)
            button.contentDescription = context.getString(R.string.react_with, key)
            onClick(button) { act { link.react(it.id, key) } }
            reactions.addView(button, LinearLayout.LayoutParams(chip, chip))
            reactions.addView(View(context), LinearLayout.LayoutParams(0, 0, 1f))
        }
        val close = ImageButton(context)
        close.setImageResource(R.drawable.ic_close)
        close.setBackgroundResource(R.drawable.reaction_chip)
        close.contentDescription = context.getString(R.string.action_cancel)
        onClick(close) { hideActions() }
        reactions.addView(close, LinearLayout.LayoutParams(chip, chip))
        // A tap, or a long press as in Element X, opens what can be done with the message.
        list.onItemClickListener =
            object : AdapterView.OnItemClickListener {
                override fun onItemClick(
                    parent: AdapterView<*>,
                    row: View,
                    position: Int,
                    id: Long,
                ) {
                    pick(position)
                }
            }
        list.onItemLongClickListener =
            object : AdapterView.OnItemLongClickListener {
                override fun onItemLongClick(
                    parent: AdapterView<*>,
                    row: View,
                    position: Int,
                    id: Long,
                ): Boolean = pick(position)
            }
        list.setOnScrollListener(
            object : AbsListView.OnScrollListener {
                override fun onScrollStateChanged(
                    view: AbsListView,
                    scrollState: Int,
                ) = Unit

                override fun onScroll(
                    view: AbsListView,
                    firstVisibleItem: Int,
                    visibleItemCount: Int,
                    totalItemCount: Int,
                ) {
                    if (firstVisibleItem > 0 || totalItemCount == 0 || atStart || loading || roomId == null) return
                    loading = true
                    link.loadOlder()
                }
            },
        )
        // The keyboard's action key sends: ATAK pans its window for the keyboard, which can hide the send button.
        text.setRawInputType(InputType.TYPE_CLASS_TEXT or InputType.TYPE_TEXT_FLAG_CAP_SENTENCES)
        text.setOnEditorActionListener(
            object : TextView.OnEditorActionListener {
                override fun onEditorAction(
                    v: TextView,
                    actionId: Int,
                    event: KeyEvent?,
                ): Boolean {
                    // A hardware keyboard's Enter arrives as a key event, twice: down and up.
                    val enter = event?.keyCode == KeyEvent.KEYCODE_ENTER
                    if (actionId != EditorInfo.IME_ACTION_SEND && !enter) return false
                    if (!enter || event?.action == KeyEvent.ACTION_DOWN) send(false)
                    return true
                }
            },
        )
        text.addTextChangedListener(
            object : TextWatcher {
                override fun beforeTextChanged(
                    s: CharSequence,
                    start: Int,
                    count: Int,
                    after: Int,
                ) = Unit

                override fun onTextChanged(
                    s: CharSequence,
                    start: Int,
                    before: Int,
                    count: Int,
                ) = Unit

                // The SDK keeps the notice alive while calls keep coming and drops repeats.
                override fun afterTextChanged(s: Editable) {
                    if (roomId != null && editing == null) link.typing(s.isNotBlank())
                    refreshSend()
                }
            },
        )
    }

    /**
     * The Call button, and Call in the chat list's header once the direct chat is open (docs/features.md, Chat list): a
     * direct message offers voice or video; a room's call starts or joins with Element Call's own lobby (docs/ux.md
     * UX-10).
     */
    fun call(id: String) {
        if (!direct) return link.openCall(id, true)
        Dialogs.choose(
            context,
            context.getString(R.string.call_title),
            listOf(
                context.getString(R.string.call_voice) to { link.openCall(id, false) },
                context.getString(R.string.call_video) to { link.openCall(id, true) },
            ),
        )
    }

    /** The chat list changed: the open room's call may have started or ended. */
    fun update(rooms: List<RoomSummary>) {
        rooms.firstOrNull { it.id == roomId }?.let(::showCall)
    }

    /** Whether this session offers calls (IMatrixService.callsOffered): none on another server, so no call buttons. */
    var callsOffered = true
        set(value) {
            field = value
            showCallButtons()
        }

    private fun showCallButtons() {
        val shown = if (callsOffered) View.VISIBLE else View.GONE
        callButton.visibility = shown
        callJoin.visibility = shown
    }

    private fun showCall(room: RoomSummary) {
        callBar.visibility = if (room.call) View.VISIBLE else View.GONE
        showCallButtons()
        callBarText.text = context.resources.getQuantityString(R.plurals.in_call, room.inCall, room.inCall)
        videoCall = room.videoCall
    }

    fun open(room: RoomSummary) {
        if (roomId == room.id) return markRead()
        close()
        val opened = room.id
        roomId = opened
        roomName = room.name.orEmpty()
        adapter.direct = room.direct
        direct = room.direct
        showCall(room)
        showWhere()
        positionRule = ITimelineListener.RULE_UNKNOWN
        positionServer = ""
        refreshPin()
        refreshSend()
        listen(opened)
    }

    // A thread of the room, in the same pane: its first message, then its replies (docs/features.md, Threads).
    private fun openThread(root: MessageItem) {
        val id = roomId ?: return
        if (!root.id.startsWith("$")) return
        reset()
        threadRoot = root.id
        showWhere()
        listen(id)
    }

    private fun leaveThread() {
        val id = roomId ?: return
        reset()
        threadRoot = null
        showWhere()
        listen(id)
    }

    // What the title and the field say: the room, or a thread of it.

    /** The open room's name, as its info last read it. */
    fun renamed(name: String) {
        if (name.isEmpty() || name == roomName) return
        roomName = name
        showWhere()
    }

    private fun showWhere() {
        adapter.inThread = threadRoot != null
        title.text = if (threadRoot != null) context.getString(R.string.thread_title, roomName) else roomName
        text.hint = if (threadRoot != null) context.getString(R.string.thread_hint) else context.getString(R.string.composer_hint, roomName)
    }

    // Between the room and a thread: nothing half done carries over.
    private fun reset() {
        endReport(OdMain.State.CANCEL)
        cancelVoice()
        player.stop()
        link.typing(false)
        adapter.items = emptyList()
        atStart = false
        loading = false
        lastRead = null
        editing = null
        replyTo = null
        drop()
        text.setText("")
        hideActions()
        hideInfo()
        showContext()
    }

    private fun listen(id: String) {
        val token = ++generation
        waiting = true
        link.openRoom(
            id,
            threadRoot,
            { items, start -> if (generation == token) show(items, start) },
            { names -> if (generation == token) showTyping(names) },
            { rule, server ->
                if (generation == token) {
                    positionRule = rule
                    positionServer = server
                    refreshPin()
                }
            },
            { name, why -> notSent(name, why) },
        )
    }

    // An attachment the Matrix process did not send says so here (docs/features.md, Video).
    private fun notSent(
        name: String,
        why: Int,
    ) {
        if (why == ITimelineListener.NOT_SENT_LINK) restoreLinked()
        val reason =
            when (why) {
                ITimelineListener.NOT_SENT_TOO_LARGE -> R.string.not_sent_too_large
                ITimelineListener.NOT_SENT_VIDEO -> R.string.not_sent_video
                ITimelineListener.NOT_SENT_PHOTO -> R.string.not_sent_photo
                ITimelineListener.NOT_SENT_POSITION -> R.string.not_sent_position
                ITimelineListener.NOT_SENT_LINK -> R.string.not_sent_link
                else -> R.string.not_sent_failed
            }
        Toast.makeText(context, context.getString(reason, name), Toast.LENGTH_LONG).show()
    }

    // A message with a link that was not sent: its text goes back in the composer with the chip, as it was, unless the
    // user has gone elsewhere or started something else. ODMain already heard sent: the chip ends without telling it again.
    private fun restoreLinked() {
        val back = sentLink ?: return
        sentLink = null
        val free = report == null && editing == null && replyTo == null && pending == null && threadRoot == null
        if (roomId != back.roomId || !free || text.text.isNotBlank()) return
        report = Report(back.report.link, back.report.draft) {}
        text.setText(back.text)
        text.setSelection(text.length())
        showReport()
    }

    fun close() {
        roomId ?: return
        sentLink = null
        endReport(OdMain.State.CANCEL)
        roomId = null
        threadRoot = null
        adapter.inThread = false
        generation++
        waiting = false
        cancelVoice()
        player.stop()
        link.typing(false)
        link.closeRoom()
        adapter.items = emptyList()
        adapter.clear()
        atStart = false
        loading = false
        lastRead = null
        editing = null
        replyTo = null
        drop()
        text.setText("")
        showContext()
        hideActions()
        hideInfo()
        showAttach(false)
        showTyping(emptyList())
    }

    /**
     * A map item linked in this chat from ODMain (docs/features.md, Map links): the composer opens with the start of a
     * report and the cursor after it, and [link] goes with the user's own Send, once. [then] hears open, and then sent, or
     * cancel when the user drops the link, leaves or changes the chat, or another report replaces this one. A closed pane
     * does not end it: ATAK's close says nothing of whether the user or another pane did it.
     */
    fun startReport(
        link: MapLink,
        then: (OdMain.State) -> Unit,
    ) {
        if (roomId == null) return then(OdMain.State.REFUSED)
        if (attachmentBlocksReport()) return then(OdMain.State.CANCEL)
        // What the user typed stays, after the draft. An edit's text is the old message, so it goes; so does the draft of
        // a report this one replaces.
        val typed = if (editing != null) "" else ReportDraft.written(text.text.toString(), report?.draft)
        endReport(OdMain.State.CANCEL)
        if (threadRoot != null) leaveThread() // a link goes in the chat's own timeline
        clearContext()
        val finnish = PhoneLanguage.finnish(context)
        val callsign = MapView.getMapView()?.deviceCallsign.orEmpty()
        val draft = ReportDraft.text(recipient().orEmpty(), callsign, link.text(finnish), finnish)
        report = Report(link, draft, then)
        text.setText(ReportDraft.opening(draft, typed))
        text.setSelection(text.length())
        showReport()
        text.requestFocus()
        context.getSystemService(InputMethodManager::class.java).showSoftInput(text, 0)
        then(OdMain.State.OPEN)
    }

    /**
     * Whether a photo or file waits above the composer, which a report does not start over: the user's attachment is
     * never dropped for it. Says so when it does, and the caller answers cancel, so ODMain adds no message of its own.
     */
    fun attachmentBlocksReport(): Boolean {
        if (pending == null) return false
        Toast.makeText(context, R.string.link_attachment_first, Toast.LENGTH_LONG).show()
        return true
    }

    // The chip's X: the link goes, and with it a composer that holds nothing but the report's start.
    private fun removeLink() {
        val draft = report?.draft
        endReport(OdMain.State.CANCEL)
        if (ReportDraft.written(text.text.toString(), draft).isEmpty()) text.setText("")
    }

    // The report ends once: ODMain hears [state] and nothing after it.
    private fun endReport(state: OdMain.State) {
        val ended = report ?: return
        report = null
        showReport()
        ended.then(state)
    }

    private fun showReport() {
        val shown = report
        linkChip.visibility = if (shown == null) View.GONE else View.VISIBLE
        if (shown != null) linkChipText.text = context.getString(R.string.link_chip, shown.link.name)
    }

    /** What the user picked to send here; it waits above the composer for Send. */
    fun stage(picked: Attach.Picked) {
        if (roomId == null) {
            picked.shot?.delete()
            return
        }
        drop()
        editing = null
        pending = picked
        showContext()
    }

    /** Answers [item] from elsewhere, such as the photo view. */
    fun answer(item: MessageItem) {
        replyTo = item
        showContext()
    }

    /** The room's name as its title shows it. */
    val name: String get() = title.text.toString()

    // A camera photo not sent is deleted: it may carry where it was taken.
    private fun drop() {
        pending?.shot?.delete()
        pending = null
    }

    private fun showAttach(on: Boolean) {
        attachPanel.visibility = if (on) View.VISIBLE else View.GONE
        composer.visibility = if (on) View.GONE else View.VISIBLE
    }

    private fun attachWith(pick: () -> Unit) {
        showAttach(false)
        pick()
    }

    /** Sends a read receipt for the newest message from someone else, once, while the user can see it. */
    fun markRead() {
        val newest = adapter.items.lastOrNull { !it.own && it.id.startsWith("$") } ?: return
        if (!showing() || newest.id == lastRead) return
        lastRead = newest.id
        link.markRead()
    }

    private fun show(
        items: List<MessageItem>,
        start: Boolean,
    ) {
        // Older messages arrived above: keep the one the user was reading where it was.
        val anchor =
            adapter.items
                .getOrNull(list.firstVisiblePosition)
                ?.id
                ?.takeIf { it.isNotEmpty() }
        val offset = list.getChildAt(0)?.top ?: 0
        val older = loading && items.size > adapter.items.size
        waiting = false
        loading = false
        atStart = start
        adapter.items = items
        if (older && anchor != null) {
            val at = items.indexOfFirst { it.id == anchor }
            if (at >= 0) list.setSelectionFromTop(at, offset)
        }
        markRead()
    }

    private fun showTyping(names: List<String>) {
        typing.visibility = if (names.isEmpty()) View.GONE else View.VISIBLE
        typing.text =
            when (names.size) {
                0 -> ""
                1 -> context.getString(R.string.typing_one, names[0])
                2 -> context.getString(R.string.typing_two, names[0], names[1])
                else -> context.getString(R.string.typing_many)
            }
    }

    private fun send(original: Boolean) {
        val message = text.text.toString().trim()
        pending?.let { return sendPicked(it, message, original) }
        if (message.isEmpty()) return
        val changing = editing
        val linked = report
        when {
            changing != null -> link.edit(changing.id, message)
            linked != null -> sendWithLink(message, linked)
            else -> link.send(message, replyTo?.id, origin())
        }
        editing = null
        replyTo = null
        text.setText("")
        link.typing(false)
        showContext()
        endReport(OdMain.State.SENT)
    }

    // The text stays on record until the Matrix process has taken the message: it may refuse it (restoreLinked).
    private fun sendWithLink(
        message: String,
        linked: Report,
    ) {
        sentLink = roomId?.let { SentLink(it, text.text.toString(), linked) }
        link.sendLinked(message, origin(), linked.link)
    }

    private fun sendPicked(
        picked: Attach.Picked,
        caption: String,
        original: Boolean,
    ) {
        val data = runCatching { context.contentResolver.openFileDescriptor(picked.uri, "r") }.getOrNull()
        drop() // an open descriptor keeps a camera photo's bytes after its file is gone
        if (data == null) {
            Toast.makeText(context, R.string.attach_unreadable, Toast.LENGTH_LONG).show()
        } else {
            val kind =
                when {
                    picked.video -> IMatrixService.SEND_VIDEO
                    picked.image -> IMatrixService.SEND_IMAGE
                    else -> IMatrixService.SEND_FILE
                }
            link.sendMedia(data, picked.name, picked.mime, kind, original, caption.ifEmpty { null }, replyTo?.id, origin())
            text.setText("")
            link.typing(false)
        }
        replyTo = null
        showContext()
    }

    // The user's position for a message here, or null: the pin is off, the room may not carry it, or ATAK hides it.
    private fun origin() = if (positionRule == ITimelineListener.RULE_ALLOWED && positionOn()) MapPosition.own() else null

    private fun positionOn() = roomId?.let { prefs.getBoolean(POSITION + it, true) } ?: false

    // On: accent. Off: muted. Not possible here: faint.
    private fun refreshPin() {
        val possible = positionRule == ITimelineListener.RULE_ALLOWED && !MapPosition.hidden()
        val on = possible && positionOn()
        pin.setColorFilter(context.getColor(if (on) R.color.accent else R.color.muted))
        pin.alpha = if (possible) 1f else FAINT
        pin.contentDescription = context.getString(if (on) R.string.position_on else R.string.position_off)
    }

    private fun togglePosition() {
        val id = roomId ?: return
        // Each refusal says its own reason; a rule this build does not know is read as still checking.
        val why =
            when {
                MapPosition.hidden() -> {
                    context.getString(R.string.position_hidden)
                }

                positionRule == ITimelineListener.RULE_NOT_ENCRYPTED -> {
                    context.getString(R.string.position_not_encrypted)
                }

                positionRule == ITimelineListener.RULE_OTHER_SERVER -> {
                    context.getString(R.string.position_other_server, positionServer)
                }

                positionRule != ITimelineListener.RULE_ALLOWED -> {
                    context.getString(R.string.position_unknown)
                }

                else -> {
                    val on = !positionOn()
                    prefs.edit().putBoolean(POSITION + id, on).apply()
                    context.getString(if (on) R.string.position_now_on else R.string.position_now_off)
                }
            }
        refreshPin()
        Toast.makeText(context, why, Toast.LENGTH_SHORT).show()
    }

    private fun pick(position: Int): Boolean {
        val item = adapter.getItem(position)
        if (item.isNotice()) return false
        showActions(item)
        return true
    }

    private fun showActions(item: MessageItem) {
        selected = item
        adapter.selected = item.id
        preview.text = context.getString(R.string.preview_sender, item.senderName, describe(context, item.kind, item.body.orEmpty()))
        confirmDelete = false
        delete.setText(R.string.action_delete)
        hideInfo()
        val sent = item.id.startsWith("$") // a reply, a reaction and the details need the server's event id
        val gone = item.kind == RoomSummary.DELETED
        reply.visibility = if (sent && !gone) View.VISIBLE else View.GONE
        reactions.visibility = reply.visibility
        info.visibility = if (sent) View.VISIBLE else View.GONE
        copy.visibility = if (item.kind == RoomSummary.TEXT) View.VISIBLE else View.GONE
        edit.visibility = if (item.editable && item.kind == RoomSummary.TEXT) View.VISIBLE else View.GONE
        delete.visibility = if (item.own && !gone) View.VISIBLE else View.GONE
        retry.visibility = if (item.sendState == MessageItem.FAILED) View.VISIBLE else View.GONE
        endPoll.visibility = if (item.own && sent && item.kind == RoomSummary.POLL && !item.pollEnded) View.VISIBLE else View.GONE
        map.visibility = if (item.located) View.VISIBLE else View.GONE
        inThread.visibility = if (sent && !gone && threadRoot == null) View.VISIBLE else View.GONE
        composer.visibility = View.GONE
        actions.visibility = View.VISIBLE
    }

    private fun showInfo(item: MessageItem) =
        link.messageInfo(item.id) { details ->
            if (details == null) return@messageInfo
            infoText.text = describeInfo(details)
            infoPanel.visibility = View.VISIBLE
        }

    private fun hideInfo() {
        infoPanel.visibility = View.GONE
    }

    private fun describeInfo(details: MessageInfo): String {
        val time = { ms: Long -> DateUtils.formatDateTime(context, ms, DateUtils.FORMAT_SHOW_DATE or DateUtils.FORMAT_SHOW_TIME) }
        val trust =
            when (details.trust) {
                MessageInfo.TRUSTED -> context.getString(R.string.trust_ok)
                else -> trustReasons[details.trustReason]?.let(context::getString) ?: context.getString(R.string.trust_unknown)
            }
        val readers = details.readers.orEmpty()
        return buildList {
            add(context.getString(R.string.info_from, details.senderName, details.senderId))
            add(context.getString(R.string.info_sent, time(details.time)))
            if (details.edited) add(context.getString(R.string.info_edited))
            add(trust)
            if (readers.isEmpty()) {
                add(context.getString(R.string.info_read_by_none))
            } else {
                add(context.getString(R.string.info_read_by))
                readers.indices.forEach { add(context.getString(R.string.info_reader, readers[it], time(details.readTimes[it]))) }
            }
        }.joinToString("\n")
    }

    private fun hideActions() {
        selected = null
        adapter.selected = null
        actions.visibility = View.GONE
        composer.visibility = View.VISIBLE
    }

    // Runs an action on the long-pressed message, then puts the composer back.
    private fun act(action: (MessageItem) -> Unit) {
        selected?.let(action)
        hideActions()
        showContext()
    }

    private fun clearContext() {
        if (editing != null) text.setText("")
        editing = null
        replyTo = null
        drop()
        showContext()
    }

    // Nothing to send here: the button is the microphone (UX-4).
    private fun micArmed() = roomId != null && pending == null && editing == null && text.text.isBlank()

    private fun refreshSend() {
        val mic = micArmed()
        sendButton.setImageResource(if (mic) R.drawable.ic_mic else R.drawable.ic_send)
        sendButton.contentDescription = context.getString(if (mic) R.string.voice_record else R.string.action_send)
    }

    private fun startVoice(): Boolean {
        player.stop()
        if (!recorder.start()) {
            Toast.makeText(context, R.string.voice_no_mic, Toast.LENGTH_LONG).show()
            return false
        }
        recording.text = context.getString(R.string.voice_recording, Voice.clock(0))
        showRecording(true)
        return true
    }

    private fun finishVoice() {
        showRecording(false)
        val take = recorder.stop() ?: return Toast.makeText(context, R.string.voice_hint, Toast.LENGTH_SHORT).show()
        val data = runCatching { ParcelFileDescriptor.open(take.file, ParcelFileDescriptor.MODE_READ_ONLY) }.getOrNull()
        take.file.delete() // the open descriptor keeps the bytes until the Matrix process has them
        data?.let { link.sendVoice(it, take.mime, take.durationMs, take.waveform, replyTo?.id, origin()) }
        replyTo = null
        showContext()
    }

    private fun cancelVoice() {
        recorder.cancel()
        showRecording(false)
    }

    private fun showRecording(on: Boolean) {
        recording.visibility = if (on) View.VISIBLE else View.GONE
        text.visibility = if (on) View.GONE else View.VISIBLE
    }

    private fun showContext() {
        // A reply, an edit or an attachment is the user's own message now: the link no longer goes with it.
        if (report != null && (replyTo != null || editing != null || pending != null)) endReport(OdMain.State.CANCEL)
        refreshSend()
        val quoted = replyTo
        val staged = pending
        contextBar.visibility = if (quoted == null && editing == null && staged == null) View.GONE else View.VISIBLE
        contextText.text =
            when {
                staged != null -> {
                    val what =
                        when {
                            staged.video -> R.string.attaching_video
                            staged.image -> R.string.attaching_photo
                            else -> R.string.attaching_file
                        }
                    val attaching = context.getString(what, staged.name)
                    if (quoted == null) attaching else context.getString(R.string.attaching_reply, attaching, quoted.senderName)
                }

                editing != null -> {
                    context.getString(R.string.editing)
                }

                quoted != null -> {
                    context.getString(
                        R.string.replying_to,
                        quoted.senderName,
                        describe(context, quoted.kind, quoted.body.orEmpty()),
                    )
                }

                else -> {
                    ""
                }
            }
        if (contextBar.visibility == View.GONE) return
        text.requestFocus()
        context.getSystemService(InputMethodManager::class.java).showSoftInput(text, 0)
    }

    private fun onClick(
        target: View,
        then: () -> Unit,
    ) = target.setOnClickListener(
        object : View.OnClickListener {
            override fun onClick(v: View) = then()
        },
    )

    private companion object {
        const val POSITION = "position."
        const val FAINT = 0.4f
        const val LIST_GAP_DP = 6
        const val MATCH = FrameLayout.LayoutParams.MATCH_PARENT
        const val BUTTON_DP = 40
        const val CHIP_DP = 48
        const val REACTION_SP = 22f

        // The four quick reactions: seen, done, looking, no.
        val QUICK_REACTIONS = listOf("👍", "✅", "👀", "❌")
    }
}

/**
 * The send button, which is the microphone while there is nothing to send (docs/ux.md, UX-4): hold to record, let go
 * to send, slide left to cancel. Otherwise a plain button: tap to send, hold to send a photo at its original size.
 */
private class HoldButton(
    context: Context,
) : ImageButton(context) {
    var armed: () -> Boolean = { false }
    var start: () -> Boolean = { false }
    var finish: () -> Unit = {}
    var cancel: () -> Unit = {}

    private val cancelDistance = CANCEL_DP * context.resources.displayMetrics.density
    private var holding = false
    private var recording = false
    private var downX = 0f

    override fun onTouchEvent(event: MotionEvent): Boolean {
        if (!holding && (event.actionMasked != MotionEvent.ACTION_DOWN || !armed())) return super.onTouchEvent(event)
        when (event.actionMasked) {
            MotionEvent.ACTION_DOWN -> {
                holding = true
                downX = event.rawX
                recording = start() // at once, not after a long press
            }

            MotionEvent.ACTION_MOVE -> {
                if (recording && downX - event.rawX > cancelDistance) {
                    recording = false
                    cancel()
                }
            }

            MotionEvent.ACTION_UP -> {
                holding = false
                performClick()
                if (recording) finish()
                recording = false
            }

            MotionEvent.ACTION_CANCEL -> {
                holding = false
                if (recording) cancel()
                recording = false
            }
        }
        return true
    }

    // The click itself does nothing with an empty composer; it is here for accessibility services.
    override fun performClick(): Boolean = super.performClick()

    private companion object {
        const val CANCEL_DP = 100
    }
}
