package fi.opendefence.atak.matrix

import android.content.Context
import android.text.Editable
import android.text.TextWatcher
import android.view.View
import android.widget.Button
import android.widget.EditText
import android.widget.TextView
import com.atak.plugins.impl.PluginLayoutInflater
import fi.opendefence.atak.matrix.core.Rooms
import fi.opendefence.atak.matrix.ipc.RoomSummary

/**
 * New room (docs/features.md, Room management): a name and an optional topic, and the room is made in the deployment's
 * space, encrypted and open to everyone there. It opens once made.
 */
internal class NewRoomScreen(
    private val context: Context,
    private val link: MatrixLink,
    back: () -> Unit,
    private val open: (RoomSummary) -> Unit,
) {
    val view: View = PluginLayoutInflater.inflate(context, R.layout.new_room, null)
    private val where: TextView = view.findViewById(R.id.new_room_where)
    private val name: EditText = view.findViewById(R.id.room_name)
    private val topic: EditText = view.findViewById(R.id.room_topic)
    private val status: TextView = view.findViewById(R.id.new_room_status)
    private val create: Button = view.findViewById(R.id.create)

    init {
        view.findViewById<View>(R.id.back).setOnClickListener(
            object : View.OnClickListener {
                override fun onClick(v: View) = back()
            },
        )
        create.setOnClickListener(
            object : View.OnClickListener {
                override fun onClick(v: View) = make()
            },
        )
        name.addTextChangedListener(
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

                override fun afterTextChanged(s: Editable) = ready(Rooms.name(s.toString()) != null)
            },
        )
    }

    /** Clears the form for a room in [space]. */
    fun show(space: String) {
        where.text = context.getString(R.string.new_room_where, space)
        name.setText("")
        topic.setText("")
        status.visibility = View.GONE
        ready(false)
        name.requestFocus()
    }

    private fun ready(on: Boolean) {
        create.isEnabled = on
        create.alpha = if (on) 1f else DIMMED
    }

    private fun make() {
        val title = Rooms.name(name.text.toString()) ?: return
        ready(false)
        status.visibility = View.GONE
        link.createRoom(title, topic.text.toString()) { roomId ->
            if (roomId.isEmpty()) {
                status.visibility = View.VISIBLE
                ready(true)
                return@createRoom
            }
            open(
                RoomSummary().apply {
                    id = roomId
                    this.name = title
                },
            )
        }
    }

    private companion object {
        const val DIMMED = 0.4f
    }
}
