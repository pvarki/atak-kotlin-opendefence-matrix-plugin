package fi.opendefence.atak.matrix

import android.content.Context
import android.os.Handler
import android.os.Looper
import android.text.Editable
import android.text.TextWatcher
import android.view.View
import android.widget.AdapterView
import android.widget.EditText
import android.widget.ListView
import android.widget.TextView
import com.atak.plugins.impl.PluginLayoutInflater
import fi.opendefence.atak.matrix.ipc.Person
import fi.opendefence.atak.matrix.ipc.RoomSummary

/**
 * New message (docs/features.md, Rooms and messages): find someone in the server's directory by name or callsign and
 * open the direct chat with them. People appear by the name MAS gives them (UX-1). Above them, New room in the
 * deployment's space (docs/features.md, Room management). As Call (docs/features.md, Chat list), the direct chat opens
 * and offers its call. The same search picks someone to invite to a room.
 */
internal class PeopleScreen(
    private val context: Context,
    private val link: MatrixLink,
    private val toChats: () -> Unit,
    private val open: (RoomSummary) -> Unit,
    private val call: (roomId: String) -> Unit,
    newRoom: (space: String) -> Unit,
) {
    val view: View = PluginLayoutInflater.inflate(context, R.layout.people, null)
    private val search: EditText = view.findViewById(R.id.search)
    private val status: TextView = view.findViewById(R.id.people_status)
    private val newRoomRow: View = view.findViewById(R.id.new_room)
    private val newRoomLabel: TextView = view.findViewById(R.id.new_room_label)
    private var space = ""
    private val title: TextView = view.findViewById(R.id.people_title)
    private var back = toChats
    private var calling = false

    // Set while picking someone to invite: a tap gives them here, not their direct chat.
    private var pick: ((Person) -> Unit)? = null
    private val main = Handler(Looper.getMainLooper())
    private var people: List<Person> = emptyList()
    private var asked = 0

    private val adapter = PeopleAdapter(context)

    // Searches once typing pauses, and only the newest search's answer shows.
    private val searchNow =
        object : Runnable {
            override fun run() {
                val term = search.text.toString().trim()
                val question = ++asked
                if (term.isEmpty()) return show(emptyList(), R.string.people_empty)
                link.searchPeople(term) { found -> if (question == asked) show(found, R.string.people_none) }
            }
        }

    init {
        view.findViewById<ListView>(R.id.people).apply {
            adapter = this@PeopleScreen.adapter
            onItemClickListener =
                object : AdapterView.OnItemClickListener {
                    override fun onItemClick(
                        parent: AdapterView<*>,
                        row: View,
                        position: Int,
                        id: Long,
                    ) = people[position].let { person -> pick?.invoke(person) ?: chat(person) }
                }
        }
        newRoomRow.setOnClickListener(
            object : View.OnClickListener {
                override fun onClick(v: View) = newRoom(space)
            },
        )
        view.findViewById<View>(R.id.back).setOnClickListener(
            object : View.OnClickListener {
                override fun onClick(v: View) = back()
            },
        )
        search.addTextChangedListener(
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
    }

    /** New message, or with [calling], Call: someone to call, and no New room. */
    fun reset(calling: Boolean = false) {
        title.setText(if (calling) R.string.call_someone else R.string.new_message)
        this.calling = calling
        pick = null
        back = toChats
        search.setText("")
        show(emptyList(), R.string.people_empty)
        if (calling) newRoomRow.visibility = View.GONE
        link.roomSpace { name ->
            if (pick != null || this.calling) return@roomSpace
            space = name
            newRoomLabel.text = context.getString(R.string.new_room_in, name)
            newRoomRow.visibility = if (name.isEmpty()) View.GONE else View.VISIBLE
        }
    }

    /** The search as a picker: [then] gets the person tapped, and back goes to [onBack]. */
    fun pickFor(
        heading: String,
        onBack: () -> Unit,
        then: (Person) -> Unit,
    ) {
        title.text = heading
        pick = then
        back = onBack
        newRoomRow.visibility = View.GONE
        search.setText("")
        show(emptyList(), R.string.people_empty)
    }

    private fun chat(person: Person) {
        status.visibility = View.GONE
        link.directChat(person.userId) { roomId ->
            if (roomId.isEmpty()) return@directChat show(people, R.string.people_failed)
            open(
                RoomSummary().apply {
                    id = roomId
                    name = person.name
                    direct = true
                },
            )
            if (calling) call(roomId)
        }
    }

    private fun show(
        found: List<Person>,
        whenEmpty: Int,
    ) {
        people = found
        adapter.people = found
        status.setText(whenEmpty)
        status.visibility = if (found.isEmpty() || whenEmpty == R.string.people_failed) View.VISIBLE else View.GONE
    }

    private companion object {
        const val PAUSE_MS = 300L
    }
}
