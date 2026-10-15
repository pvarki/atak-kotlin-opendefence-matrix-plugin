package fi.opendefence.atak.matrix

import android.content.Context
import android.graphics.drawable.GradientDrawable
import android.text.format.DateUtils
import android.view.View
import android.view.ViewGroup
import android.widget.BaseAdapter
import android.widget.TextView
import com.atak.plugins.impl.PluginLayoutInflater
import fi.opendefence.atak.matrix.ipc.RoomSummary
import java.text.DateFormat

/** The chat list's rows (docs/ux.md, Chats): avatar, name, time, the latest message and the unread count. */
internal class RoomAdapter(
    private val context: Context,
) : BaseAdapter() {
    var rooms: List<RoomSummary> = emptyList()
        set(value) {
            field = value
            notifyDataSetChanged()
        }

    override fun getCount() = rooms.size

    override fun getItem(position: Int) = rooms[position]

    override fun getItemId(position: Int) = rooms[position].id.hashCode().toLong()

    override fun getView(
        position: Int,
        convertView: View?,
        parent: ViewGroup,
    ): View {
        val row = convertView ?: PluginLayoutInflater.inflate(context, R.layout.room_row, null)
        val room = rooms[position]
        row.findViewById<TextView>(R.id.avatar).apply {
            text = initials(room.name)
            background = avatar(context, room.id, round = room.direct)
        }
        row.findViewById<TextView>(R.id.name).text = room.name
        row.findViewById<TextView>(R.id.time).text = timeOf(room.time)
        row.findViewById<TextView>(R.id.preview).text = preview(context, room)
        row.findViewById<TextView>(R.id.badge).apply {
            val count = room.unread
            visibility = if (count > 0 || room.invite) View.VISIBLE else View.GONE
            text = if (room.invite) "!" else count.toString()
            background = pill(if (room.mentions > 0 || room.invite) R.color.warn_button else R.color.accent)
        }
        return row
    }

    // Today's messages show their time, older ones their date.
    private fun timeOf(ms: Long) =
        if (ms == 0L) "" else DateUtils.formatSameDayTime(ms, System.currentTimeMillis(), DateFormat.SHORT, DateFormat.SHORT)

    private fun pill(color: Int) =
        GradientDrawable().apply {
            setColor(context.getColor(color))
            cornerRadius = context.resources.displayMetrics.density * 10
        }
}

// Muted fills that keep white initials readable on the dark pane.
private val AVATARS = longArrayOf(0xFF2C4D55, 0xFF3C4130, 0xFF3A2D4A, 0xFF4A3A2A, 0xFF2D3F5C, 0xFF4A2D36)

internal fun initials(name: String) = name.filter(Char::isLetterOrDigit).take(2).uppercase()

/** An avatar's fill, steady for [key]: people are circles and rooms rounded squares, as in Element X. */
internal fun avatar(
    context: Context,
    key: String,
    round: Boolean,
) = GradientDrawable().apply {
    setColor(AVATARS[Math.floorMod(key.hashCode(), AVATARS.size)].toInt())
    if (round) shape = GradientDrawable.OVAL else cornerRadius = context.resources.displayMetrics.density * 8
}

/** One line for the latest message: "You: …" for the user's own, the sender's name in rooms, the text alone in DMs. */
internal fun preview(
    context: Context,
    room: RoomSummary,
): String {
    if (room.invite) return context.getString(R.string.preview_invite)
    if (room.kind == RoomSummary.NONE) return ""
    val what = describe(context, room.kind, room.body.orEmpty())
    return when {
        room.own -> context.getString(R.string.preview_own, what)
        room.direct -> what
        else -> context.getString(R.string.preview_sender, room.sender, what)
    }
}
