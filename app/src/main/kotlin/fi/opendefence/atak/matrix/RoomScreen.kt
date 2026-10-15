package fi.opendefence.atak.matrix

import android.content.ClipData
import android.content.ClipboardManager
import android.content.Context
import android.text.Editable
import android.text.InputType
import android.text.TextWatcher
import android.view.KeyEvent
import android.view.View
import android.view.inputmethod.EditorInfo
import android.view.inputmethod.InputMethodManager
import android.widget.AbsListView
import android.widget.AdapterView
import android.widget.Button
import android.widget.EditText
import android.widget.LinearLayout
import android.widget.ListView
import android.widget.TextView
import com.atak.plugins.impl.PluginLayoutInflater
import fi.opendefence.atak.matrix.ipc.MessageItem
import fi.opendefence.atak.matrix.ipc.RoomSummary

/**
 * The open room (docs/ux.md, Room and Message actions): its messages, the composer, and what a long press offers. A
 * reply or an edit shows above the composer until it is sent or cancelled.
 */
internal class RoomScreen(
    private val context: Context,
    private val link: MatrixLink,
    private val showing: () -> Boolean,
    back: () -> Unit,
) {
    val view: View = PluginLayoutInflater.inflate(context, R.layout.room, null)
    private val title: TextView = view.findViewById(R.id.title)
    private val list: ListView = view.findViewById(R.id.messages)
    private val typing: TextView = view.findViewById(R.id.typing)
    private val contextBar: View = view.findViewById(R.id.context)
    private val contextText: TextView = view.findViewById(R.id.context_text)
    private val actions: View = view.findViewById(R.id.actions)
    private val reactions: LinearLayout = view.findViewById(R.id.reactions)
    private val reply: Button = view.findViewById(R.id.action_reply)
    private val copy: Button = view.findViewById(R.id.action_copy)
    private val edit: Button = view.findViewById(R.id.action_edit)
    private val delete: Button = view.findViewById(R.id.action_delete)
    private val composer: View = view.findViewById(R.id.composer)
    private val text: EditText = view.findViewById(R.id.text)
    private val adapter = MessageAdapter(context)

    var roomId: String? = null
        private set
    private var atStart = false
    private var loading = false
    private var lastRead: String? = null
    private var replyTo: MessageItem? = null
    private var editing: MessageItem? = null
    private var selected: MessageItem? = null
    private var confirmDelete = false

    init {
        list.adapter = adapter
        onClick(view.findViewById(R.id.back)) { back() }
        onClick(view.findViewById(R.id.send)) { send() }
        onClick(view.findViewById(R.id.context_cancel)) { clearContext() }
        onClick(view.findViewById(R.id.actions_close)) { hideActions() }
        onClick(reply) { act { replyTo = it } }
        onClick(edit) {
            act {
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
        QUICK_REACTIONS.forEach { key ->
            val button = Button(context, null, android.R.attr.borderlessButtonStyle)
            button.text = key
            button.contentDescription = context.getString(R.string.react_with, key)
            onClick(button) { act { link.react(it.id, key) } }
            reactions.addView(button, LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.WRAP_CONTENT, 1f))
        }
        // "Not sent. Tap to retry."
        list.onItemClickListener =
            object : AdapterView.OnItemClickListener {
                override fun onItemClick(
                    parent: AdapterView<*>,
                    row: View,
                    position: Int,
                    id: Long,
                ) {
                    val item = adapter.getItem(position)
                    if (item.sendState == MessageItem.FAILED) link.retry(item.id)
                }
            }
        list.onItemLongClickListener =
            object : AdapterView.OnItemLongClickListener {
                override fun onItemLongClick(
                    parent: AdapterView<*>,
                    row: View,
                    position: Int,
                    id: Long,
                ): Boolean {
                    val item = adapter.getItem(position)
                    if (item.kind == MessageItem.DAY || item.kind == RoomSummary.DELETED) return false
                    showActions(item)
                    return true
                }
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
                    if (!enter || event?.action == KeyEvent.ACTION_DOWN) send()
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
                }
            },
        )
    }

    fun open(room: RoomSummary) {
        title.text = room.name
        if (roomId == room.id) return markRead()
        close()
        val opened = room.id
        roomId = opened
        adapter.direct = room.direct
        text.hint = context.getString(R.string.composer_hint, room.name)
        link.openRoom(
            opened,
            { items, start -> if (roomId == opened) show(items, start) },
            { names -> if (roomId == opened) showTyping(names) },
        )
    }

    fun close() {
        roomId ?: return
        roomId = null
        link.typing(false)
        link.closeRoom()
        adapter.items = emptyList()
        atStart = false
        loading = false
        lastRead = null
        editing = null
        replyTo = null
        text.setText("")
        showContext()
        hideActions()
        showTyping(emptyList())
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

    private fun send() {
        val message = text.text.toString().trim()
        if (message.isEmpty()) return
        val changing = editing
        if (changing != null) link.edit(changing.id, message) else link.send(message, replyTo?.id)
        editing = null
        replyTo = null
        text.setText("")
        link.typing(false)
        showContext()
    }

    private fun showActions(item: MessageItem) {
        selected = item
        confirmDelete = false
        delete.setText(R.string.action_delete)
        val sent = item.id.startsWith("$") // a reply needs the server's event id
        reply.visibility = if (sent) View.VISIBLE else View.GONE
        reactions.visibility = reply.visibility
        copy.visibility = if (item.kind == RoomSummary.TEXT) View.VISIBLE else View.GONE
        edit.visibility = if (item.editable && item.kind == RoomSummary.TEXT) View.VISIBLE else View.GONE
        delete.visibility = if (item.own) View.VISIBLE else View.GONE
        composer.visibility = View.GONE
        actions.visibility = View.VISIBLE
    }

    private fun hideActions() {
        selected = null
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
        showContext()
    }

    private fun showContext() {
        val quoted = replyTo
        contextBar.visibility = if (quoted == null && editing == null) View.GONE else View.VISIBLE
        contextText.text =
            when {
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
        // The four on the wireframe: seen, done, looking, no.
        val QUICK_REACTIONS = listOf("👍", "✅", "👀", "❌")
    }
}
