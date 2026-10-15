package fi.opendefence.atak.matrix

import android.content.Context
import android.text.Editable
import android.text.InputType
import android.text.TextWatcher
import android.view.KeyEvent
import android.view.View
import android.view.inputmethod.EditorInfo
import android.widget.AbsListView
import android.widget.EditText
import android.widget.ListView
import android.widget.TextView
import com.atak.plugins.impl.PluginLayoutInflater
import fi.opendefence.atak.matrix.ipc.MessageItem
import fi.opendefence.atak.matrix.ipc.RoomSummary

/** The open room (docs/ux.md, Room): its messages, newest last, and the composer. */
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
    private val text: EditText = view.findViewById(R.id.text)
    private val adapter = MessageAdapter(context)

    var roomId: String? = null
        private set
    private var atStart = false
    private var loading = false
    private var lastRead: String? = null

    init {
        list.adapter = adapter
        onClick(view.findViewById(R.id.back)) { back() }
        onClick(view.findViewById(R.id.send)) { send() }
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
                    if (roomId != null) link.typing(s.isNotBlank())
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
        text.setText("")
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
        link.send(message, null)
        text.setText("")
        link.typing(false)
    }

    private fun onClick(
        target: View,
        then: () -> Unit,
    ) = target.setOnClickListener(
        object : View.OnClickListener {
            override fun onClick(v: View) = then()
        },
    )
}
