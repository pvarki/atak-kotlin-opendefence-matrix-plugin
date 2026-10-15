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
            background = avatar(room)
        }
        row.findViewById<TextView>(R.id.name).text = room.name
        row.findViewById<TextView>(R.id.time).text =
            if (room.time ==
                0L
            ) {
                ""
            } else {
                DateUtils.formatSameDayTime(room.time, System.currentTimeMillis(), DateFormat.SHORT, DateFormat.SHORT)
            }
        row.findViewById<TextView>(R.id.preview).text = preview(context, room)
        row.findViewById<TextView>(R.id.badge).apply {
            val count = room.unread
            visibility = if (count > 0 || room.invite) View.VISIBLE else View.GONE
            text = if (room.invite) "!" else count.toString()
            background = pill(if (room.mentions > 0 || room.invite) R.color.warn_button else R.color.accent)
        }
        return row
    }

    // Rooms are rounded squares and people are circles, as in Element X.
    private fun avatar(room: RoomSummary) =
        GradientDrawable().apply {
            setColor(AVATARS[Math.floorMod(room.id.hashCode(), AVATARS.size)].toInt())
            if (room.direct) shape = GradientDrawable.OVAL else cornerRadius = context.resources.displayMetrics.density * 8
        }

    private fun pill(color: Int) =
        GradientDrawable().apply {
            setColor(context.getColor(color))
            cornerRadius = context.resources.displayMetrics.density * 10
        }

    private companion object {
        // Muted fills that keep white initials readable on the dark pane.
        val AVATARS = longArrayOf(0xFF2C4D55, 0xFF3C4130, 0xFF3A2D4A, 0xFF4A3A2A, 0xFF2D3F5C, 0xFF4A2D36)

        fun initials(name: String) = name.filter(Char::isLetterOrDigit).take(2).uppercase()
    }
}

/** One line for the latest message: "You: …" for the user's own, the sender's name in rooms, the text alone in DMs. */
internal fun preview(
    context: Context,
    room: RoomSummary,
): String {
    if (room.invite) return context.getString(R.string.preview_invite)
    val what =
        when (room.kind) {
            RoomSummary.NONE -> return ""
            RoomSummary.TEXT, RoomSummary.FILE -> room.body.orEmpty()
            RoomSummary.IMAGE -> context.getString(R.string.kind_image)
            RoomSummary.VOICE -> context.getString(R.string.kind_voice)
            RoomSummary.AUDIO -> context.getString(R.string.kind_audio)
            RoomSummary.VIDEO -> context.getString(R.string.kind_video)
            RoomSummary.LOCATION -> context.getString(R.string.kind_location)
            RoomSummary.DELETED -> context.getString(R.string.kind_deleted)
            RoomSummary.UNDECRYPTABLE -> context.getString(R.string.kind_undecryptable)
            else -> context.getString(R.string.kind_other)
        }
    return when {
        room.own -> context.getString(R.string.preview_own, what)
        room.direct -> what
        else -> context.getString(R.string.preview_sender, room.sender, what)
    }
}
