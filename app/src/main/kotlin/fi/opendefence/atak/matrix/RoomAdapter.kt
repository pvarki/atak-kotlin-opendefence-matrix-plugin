package fi.opendefence.atak.matrix

import android.content.Context
import android.graphics.drawable.GradientDrawable
import android.text.format.DateUtils
import android.view.View
import android.view.ViewGroup
import android.widget.BaseAdapter
import android.widget.TextView
import com.atak.plugins.impl.PluginLayoutInflater
import fi.opendefence.atak.matrix.core.ChatOrder
import fi.opendefence.atak.matrix.ipc.RoomSummary
import java.text.DateFormat
import java.util.Date
import java.util.Locale

/**
 * The chat list's rows (docs/features.md, Chat list): avatar, name, time, the latest message and the unread count, by
 * name or, as the user chooses, as the server orders them by recent activity (docs/features.md, Chat list). Below them,
 * under a heading, the rooms the user's space offers to join, by name.
 */
internal class RoomAdapter(
    private val context: Context,
) : BaseAdapter() {
    var rooms: List<RoomSummary> = emptyList()
        set(value) {
            field = value
            rebuild()
        }

    var joinable: List<RoomSummary> = emptyList()
        set(value) {
            field = value
            rebuild()
        }

    /** By name, the default; else by recent activity, as the server orders them. */
    var byName: Boolean = true
        set(value) {
            field = value
            rebuild()
        }

    /** Only rooms whose name has this in it: searching channels (docs/features.md, Search). */
    var filter: String = ""
        set(value) {
            field = value
            rebuild()
        }

    // null is the heading above the joinable rooms.
    private var rows: List<RoomSummary?> = emptyList()

    /** Whether any room shows: none may match the filter. */
    val shown: Boolean get() = rows.isNotEmpty()

    /** Each row's: whether it holds something the user has not seen, unread messages or an invite. */
    val unread: List<Boolean> get() = rows.map { it != null && !it.joinable && (it.unread > 0 || it.invite) }

    private fun rebuild() {
        val mine = rooms.filter(::matches).let { if (byName) ChatOrder.byName(it, PhoneLanguage.locale(context), ::nameOf) else it }
        val offered = ChatOrder.byName(joinable.filter(::matches), PhoneLanguage.locale(context), ::nameOf)
        rows = if (offered.isEmpty()) mine else mine + null + offered
        notifyDataSetChanged()
    }

    private fun nameOf(room: RoomSummary) = room.name.orEmpty()

    private fun matches(room: RoomSummary) = filter.isEmpty() || room.name.orEmpty().contains(filter, ignoreCase = true)

    override fun getCount() = rows.size

    override fun getItem(position: Int) = rows[position]

    override fun getItemId(position: Int) = rows[position]?.id.hashCode().toLong()

    override fun getViewTypeCount() = 2

    override fun getItemViewType(position: Int) = if (rows[position] == null) HEADING else ROOM

    override fun isEnabled(position: Int) = rows[position] != null

    override fun getView(
        position: Int,
        convertView: View?,
        parent: ViewGroup,
    ): View {
        val room = rows[position] ?: return heading(convertView)
        val row = convertView ?: PluginLayoutInflater.inflate(context, R.layout.room_row, null)
        row.findViewById<TextView>(R.id.avatar).apply {
            text = initials(room.name)
            background = avatar(context, room.id, round = room.direct)
        }
        row.findViewById<TextView>(R.id.name).text = room.name
        row.findViewById<TextView>(R.id.time).text = shortTime(room.time, PhoneLanguage.locale(context))
        // A room with a call says so, in the accent colour (docs/ux.md UX-10).
        row.findViewById<TextView>(R.id.preview).apply {
            text =
                when {
                    room.joinable -> context.resources.getQuantityString(R.plurals.members, room.members, room.members)
                    room.call -> context.resources.getQuantityString(R.plurals.in_call, room.inCall, room.inCall)
                    else -> preview(context, room)
                }
            setTextColor(context.getColor(if (room.call) R.color.accent else R.color.muted))
        }
        row.findViewById<TextView>(R.id.badge).apply {
            val count = room.unread
            visibility = if (count > 0 || room.invite || room.joinable) View.VISIBLE else View.GONE
            text =
                when {
                    room.joinable -> context.getString(R.string.action_join)
                    room.invite -> "!"
                    else -> count.toString()
                }
            background = pill(if (room.mentions > 0 || room.invite) R.color.warn_button else R.color.accent)
        }
        return row
    }

    private fun heading(reuse: View?) =
        ((reuse as? TextView) ?: TextView(context)).apply {
            text = context.getString(R.string.chats_more, joinable.firstOrNull()?.space.orEmpty())
            setTextColor(context.getColor(R.color.muted))
            textSize = 12f
            isAllCaps = true
            letterSpacing = 0.08f
            val density = context.resources.displayMetrics.density
            setPadding((18 * density).toInt(), (16 * density).toInt(), (18 * density).toInt(), (6 * density).toInt())
        }

    private fun pill(color: Int) =
        GradientDrawable().apply {
            setColor(context.getColor(color))
            cornerRadius = context.resources.displayMetrics.density * 10
        }

    private companion object {
        const val ROOM = 0
        const val HEADING = 1
    }
}

// Muted fills that keep white initials readable on the dark pane.
private val AVATARS = longArrayOf(0xFF2C4D55, 0xFF3C4130, 0xFF3A2D4A, 0xFF4A3A2A, 0xFF2D3F5C, 0xFF4A2D36)

/** A list row's time in [locale]: today's messages show their time, older ones their date. */
internal fun shortTime(
    ms: Long,
    locale: Locale,
): CharSequence {
    if (ms == 0L) return ""
    val sameDay = DateUtils.isToday(ms)
    val format = if (sameDay) DateFormat.getTimeInstance(DateFormat.SHORT, locale) else DateFormat.getDateInstance(DateFormat.SHORT, locale)
    return format.format(Date(ms))
}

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
