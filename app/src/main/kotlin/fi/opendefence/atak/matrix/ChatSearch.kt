package fi.opendefence.atak.matrix

import android.content.Context
import android.content.SharedPreferences
import android.os.Handler
import android.os.Looper
import android.text.Editable
import android.text.TextWatcher
import android.view.View
import android.view.ViewGroup
import android.view.inputmethod.InputMethodManager
import android.widget.BaseAdapter
import android.widget.EditText
import android.widget.ListView
import android.widget.TextView
import com.atak.plugins.impl.PluginLayoutInflater
import fi.opendefence.atak.matrix.ipc.Person
import fi.opendefence.atak.matrix.ipc.RoomSummary
import fi.opendefence.atak.matrix.ipc.SearchHit

/**
 * Search from the chat list (docs/features.md, Search). A button in the header names what it searches, Channels at
 * first; tapped, it opens a field with the three scopes. Channels filters the user's rooms and the ones they may join,
 * and offers the chat list's order, A–Z or Recent, kept on this device (docs/features.md, Chat list). People asks the
 * server's directory, and Contents asks the index the Matrix process keeps of the messages it decrypted.
 */
internal class ChatSearch(
    private val context: Context,
    chats: View,
    private val link: MatrixLink,
    private val rooms: RoomAdapter,
    private val list: ListView,
    private val empty: TextView,
    private val openRoom: (RoomSummary) -> Unit,
    private val openPerson: (Person) -> Unit,
) {
    // What a scope is called, what its field asks for, and what shows before anything is typed.
    private enum class Scope(
        val label: Int,
        val hint: Int,
        val prompt: Int,
    ) {
        CHANNELS(R.string.search_channels, R.string.search_hint_channels, R.string.search_none_channels),
        CONTENTS(R.string.search_contents, R.string.search_hint_contents, R.string.search_prompt_contents),
        PEOPLE(R.string.search_people, R.string.people_hint, R.string.people_empty),
    }

    private val header: View = chats.findViewById(R.id.chats_header)
    private val bar: View = chats.findViewById(R.id.search_bar)
    private val open: TextView = chats.findViewById(R.id.search_open)
    private val field: EditText = chats.findViewById(R.id.search_text)
    private val orderRow: View = chats.findViewById(R.id.order_row)
    private val orders =
        mapOf(
            true to chats.findViewById<TextView>(R.id.order_name),
            false to chats.findViewById<TextView>(R.id.order_recent),
        )
    private val prefs by lazy { Prefs.get() }
    private val chips =
        mapOf(
            Scope.CHANNELS to chats.findViewById<TextView>(R.id.scope_channels),
            Scope.CONTENTS to chats.findViewById<TextView>(R.id.scope_contents),
            Scope.PEOPLE to chats.findViewById<TextView>(R.id.scope_people),
        )
    private val people = PeopleAdapter(context)
    private val hits = HitAdapter()
    private val main = Handler(Looper.getMainLooper())
    private var scope = Scope.CHANNELS
    private var asked = 0

    /** Whether the user is searching: the list shows results, not the chats. */
    var active = false
        private set

    // Runs once typing pauses; only the newest question's answer shows.
    private val searchNow =
        object : Runnable {
            override fun run() = search()
        }

    init {
        onClick(open) { start() }
        onClick(chats.findViewById(R.id.search_close)) { stop() }
        chips.forEach { (to, chip) -> onClick(chip) { pick(to) } }
        rooms.byName = byName(prefs)
        orders.forEach { (byName, chip) -> onClick(chip) { order(byName) } }
        field.addTextChangedListener(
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

                override fun afterTextChanged(s: Editable) {
                    main.removeCallbacks(searchNow)
                    main.postDelayed(searchNow, PAUSE_MS)
                }
            },
        )
        label()
    }

    /** A tapped result in a scope this class lists; false for a room, which the chat list opens as ever. */
    fun tapped(position: Int): Boolean {
        if (!active || scope == Scope.CHANNELS) return false
        if (scope == Scope.PEOPLE) people.people.getOrNull(position)?.let(openPerson)
        if (scope == Scope.CONTENTS) hits.hits.getOrNull(position)?.let { openRoom(hits.room(it)) }
        return true
    }

    /** The chats changed: a channel search shows them filtered as they are now. */
    fun roomsChanged() {
        if (active && scope == Scope.CHANNELS) showCount(rooms.shown)
    }

    fun stop() {
        if (!active) return
        active = false
        field.setText("") // before the callbacks go: clearing the field queues a search
        main.removeCallbacks(searchNow)
        asked++
        rooms.filter = ""
        list.adapter = rooms
        bar.visibility = View.GONE
        header.visibility = View.VISIBLE
        empty.setText(R.string.chats_empty)
        showCount(rooms.shown)
        context.getSystemService(InputMethodManager::class.java).hideSoftInputFromWindow(field.windowToken, 0)
    }

    private fun start() {
        active = true
        header.visibility = View.GONE
        bar.visibility = View.VISIBLE
        pick(scope)
        field.requestFocus()
        context.getSystemService(InputMethodManager::class.java).showSoftInput(field, 0)
    }

    private fun pick(to: Scope) {
        scope = to
        label()
        list.adapter =
            when (to) {
                Scope.CHANNELS -> rooms
                Scope.CONTENTS -> hits
                Scope.PEOPLE -> people
            }
        search()
    }

    /** The order as saved now: the search's chips, or ATAK's Settings (MatrixPreferences), may have changed it. */
    fun orderChanged() {
        rooms.byName = byName(prefs)
        label()
    }

    private fun order(byName: Boolean) {
        rooms.byName = byName
        prefs.edit().putString(KEY_ORDER, if (byName) NAME else RECENT).apply()
        label()
    }

    // The header button and the field say what is searched; the chosen scope's chip, and order's, are filled.
    private fun label() {
        open.text = context.getString(scope.label)
        open.contentDescription = context.getString(R.string.search_open, context.getString(scope.label))
        field.setHint(scope.hint)
        chips.forEach { (of, chip) -> fill(chip, of == scope) }
        orders.forEach { (byName, chip) -> fill(chip, byName == rooms.byName) }
        orderRow.visibility = if (scope == Scope.CHANNELS) View.VISIBLE else View.GONE
    }

    private fun fill(
        chip: TextView,
        chosen: Boolean,
    ) {
        chip.setBackgroundResource(if (chosen) R.drawable.scope_chosen else R.drawable.scope_chip)
        chip.setTextColor(context.getColor(if (chosen) R.color.on_accent else R.color.text))
        chip.isSelected = chosen
    }

    private fun search() {
        if (!active) return
        val term = field.text.toString().trim()
        val question = ++asked
        when (scope) {
            Scope.CHANNELS -> {
                rooms.filter = term
                showCount(rooms.shown)
            }

            Scope.PEOPLE -> {
                people.people = emptyList()
                if (term.isEmpty()) return show(true, scope.prompt)
                link.searchPeople(term) { found ->
                    if (question != asked) return@searchPeople
                    people.people = found
                    show(found.isEmpty(), R.string.people_none)
                }
            }

            Scope.CONTENTS -> {
                hits.hits = emptyList()
                if (term.isEmpty()) return show(true, scope.prompt)
                show(true, R.string.search_searching) // the index can take seconds
                link.searchMessages(term) { found ->
                    if (question != asked) return@searchMessages
                    hits.hits = found
                    show(found.isEmpty(), R.string.search_none_contents)
                }
            }
        }
    }

    private fun showCount(any: Boolean) = show(!any, if (active) R.string.search_none_channels else R.string.chats_empty)

    private fun show(
        empty: Boolean,
        why: Int,
    ) {
        this.empty.setText(why)
        this.empty.visibility = if (empty) View.VISIBLE else View.GONE
        list.visibility = if (empty) View.GONE else View.VISIBLE
    }

    private fun onClick(
        view: View,
        then: () -> Unit,
    ) = view.setOnClickListener(
        object : View.OnClickListener {
            override fun onClick(v: View) = then()
        },
    )

    // A message found: its room's name and the time, then who said what.
    private inner class HitAdapter : BaseAdapter() {
        var hits: List<SearchHit> = emptyList()
            set(value) {
                field = value
                notifyDataSetChanged()
            }

        // The chat list knows the room's name; one left since then still opens by its id.
        fun room(hit: SearchHit): RoomSummary =
            rooms.rooms.firstOrNull { it.id == hit.roomId } ?: RoomSummary().apply {
                id = hit.roomId
                name = hit.roomId
            }

        override fun getCount() = hits.size

        override fun getItem(position: Int) = hits[position]

        override fun getItemId(position: Int) = position.toLong()

        override fun getView(
            position: Int,
            convertView: View?,
            parent: ViewGroup,
        ): View {
            val hit = hits[position]
            val room = room(hit)
            val row = convertView ?: PluginLayoutInflater.inflate(context, R.layout.room_row, null)
            row.findViewById<TextView>(R.id.avatar).apply {
                text = initials(room.name.orEmpty())
                background = avatar(context, room.id, round = room.direct)
            }
            row.findViewById<TextView>(R.id.name).text = room.name
            row.findViewById<TextView>(R.id.time).text = shortTime(hit.time, PhoneLanguage.locale(context))
            row.findViewById<TextView>(R.id.preview).text =
                context.getString(R.string.preview_sender, hit.senderName, describe(context, hit.kind, hit.body.orEmpty()))
            row.findViewById<View>(R.id.badge).visibility = View.GONE
            return row
        }
    }

    companion object {
        private const val PAUSE_MS = 300L
        const val KEY_ORDER = "chat_order"
        const val NAME = "name"
        const val RECENT = "recent"

        // By name until the user picks Recent.
        fun byName(prefs: SharedPreferences): Boolean = prefs.getString(KEY_ORDER, null) != RECENT
    }
}
