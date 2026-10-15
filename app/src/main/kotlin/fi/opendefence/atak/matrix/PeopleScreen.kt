package fi.opendefence.atak.matrix

import android.content.Context
import android.os.Handler
import android.os.Looper
import android.text.Editable
import android.text.TextWatcher
import android.view.View
import android.view.ViewGroup
import android.widget.AdapterView
import android.widget.BaseAdapter
import android.widget.EditText
import android.widget.ListView
import android.widget.TextView
import com.atak.plugins.impl.PluginLayoutInflater
import fi.opendefence.atak.matrix.ipc.Person
import fi.opendefence.atak.matrix.ipc.RoomSummary

/**
 * New message (docs/ux.md, Chats): find someone in the server's directory by name or callsign and open the direct
 * chat with them. People appear by the name MAS gives them (UX-1).
 */
internal class PeopleScreen(
    private val context: Context,
    private val link: MatrixLink,
    back: () -> Unit,
    private val open: (RoomSummary) -> Unit,
) {
    val view: View = PluginLayoutInflater.inflate(context, R.layout.people, null)
    private val search: EditText = view.findViewById(R.id.search)
    private val status: TextView = view.findViewById(R.id.people_status)
    private val main = Handler(Looper.getMainLooper())
    private var people: List<Person> = emptyList()
    private var asked = 0

    private val adapter =
        object : BaseAdapter() {
            override fun getCount() = people.size

            override fun getItem(position: Int) = people[position]

            override fun getItemId(position: Int) = position.toLong()

            // A person's row is a direct chat's row: their name, and their user id beneath it.
            override fun getView(
                position: Int,
                convertView: View?,
                parent: ViewGroup,
            ): View {
                val person = people[position]
                val row = convertView ?: PluginLayoutInflater.inflate(context, R.layout.room_row, null)
                row.findViewById<TextView>(R.id.avatar).apply {
                    text = initials(person.name)
                    background = avatar(context, person.userId, round = true)
                }
                row.findViewById<TextView>(R.id.name).text = person.name
                row.findViewById<TextView>(R.id.preview).text = person.userId
                return row
            }
        }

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
                    ) = chat(people[position])
                }
        }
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

    fun reset() {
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
        }
    }

    private fun show(
        found: List<Person>,
        whenEmpty: Int,
    ) {
        people = found
        adapter.notifyDataSetChanged()
        status.setText(whenEmpty)
        status.visibility = if (found.isEmpty() || whenEmpty == R.string.people_failed) View.VISIBLE else View.GONE
    }

    private companion object {
        const val PAUSE_MS = 300L
    }
}
