package fi.opendefence.atak.matrix

import android.content.Context
import android.view.View
import android.view.ViewGroup
import android.widget.AdapterView
import android.widget.BaseAdapter
import android.widget.ListView
import android.widget.TextView
import android.widget.Toast
import com.atak.plugins.impl.PluginLayoutInflater
import fi.opendefence.atak.matrix.core.Rooms
import fi.opendefence.atak.matrix.ipc.Member
import fi.opendefence.atak.matrix.ipc.Person
import fi.opendefence.atak.matrix.ipc.RoomDetails

/**
 * A room's info (docs/features.md, Room management): its name, topic and space, its members and their roles, and what
 * the user may do there, as its power levels allow. The server enforces the levels; this offers only what it would
 * accept.
 */
internal class RoomInfoScreen(
    private val context: Context,
    private val link: MatrixLink,
    private val me: () -> String,
    back: () -> Unit,
    private val invite: (roomId: String, roomName: String) -> Unit,
    private val message: (Person) -> Unit,
    private val left: () -> Unit,
    private val renamed: (String) -> Unit,
) {
    val view: View = PluginLayoutInflater.inflate(context, R.layout.room_info, null)
    private val head: View = PluginLayoutInflater.inflate(context, R.layout.room_info_head, null)
    private val name: TextView = head.findViewById(R.id.info_name)
    private val topic: TextView = head.findViewById(R.id.info_topic)
    private val space: TextView = head.findViewById(R.id.info_space)
    private val rename: View = head.findViewById(R.id.info_rename)
    private val topicEdit: TextView = head.findViewById(R.id.info_topic_edit)
    private val inviteRow: View = head.findViewById(R.id.info_invite)
    private val unlink: TextView = head.findViewById(R.id.info_unlink)
    private val count: TextView = head.findViewById(R.id.info_members)
    private val list: ListView = view.findViewById(R.id.members)
    private val adapter = MemberAdapter()
    private var roomId = ""
    private var details: RoomDetails? = null

    // A name the server took that the room's state may not show yet: sync brings it a moment later.
    private var pendingName: String? = null

    init {
        list.addHeaderView(head, null, false)
        list.adapter = adapter
        list.onItemClickListener =
            object : AdapterView.OnItemClickListener {
                override fun onItemClick(
                    parent: AdapterView<*>,
                    row: View,
                    position: Int,
                    id: Long,
                ) {
                    adapter.members.getOrNull(position - list.headerViewsCount)?.let(::act)
                }
            }
        onClick(view.findViewById(R.id.back), back)
        onClick(rename) { editName() }
        onClick(topicEdit) { editTopic() }
        onClick(inviteRow) { details?.let { invite(roomId, it.name) } }
        onClick(unlink) { details?.let(::confirmUnlink) }
        onClick(head.findViewById(R.id.info_leave)) { confirmLeave() }
    }

    /** Shows the room at once by [title], then its details as the Matrix process reports them. */
    fun show(
        roomId: String,
        title: String,
    ) {
        this.roomId = roomId
        details = null
        pendingName = null
        name.text = title
        for (row in listOf(topic, space, rename, topicEdit, inviteRow, unlink, count)) row.visibility = View.GONE
        adapter.members = emptyList()
        refresh()
    }

    fun refresh() {
        val asked = roomId
        link.roomDetails(asked) { found -> if (asked == roomId) found?.let(::fill) ?: say(R.string.info_failed) }
    }

    private fun fill(found: RoomDetails) {
        details = found
        if (pendingName == found.name) pendingName = null
        val shown = pendingName ?: found.name
        name.text = shown
        topic.text = found.topic
        topic.visibility = if (found.topic.isNullOrEmpty()) View.GONE else View.VISIBLE
        space.text = context.getString(R.string.info_in_space, found.space)
        space.visibility = if (found.space.isNullOrEmpty()) View.GONE else View.VISIBLE
        rename.visibility = if (found.canRename) View.VISIBLE else View.GONE
        topicEdit.setText(if (found.topic.isNullOrEmpty()) R.string.info_topic_add else R.string.info_topic_change)
        topicEdit.visibility = if (found.canSetTopic) View.VISIBLE else View.GONE
        inviteRow.visibility = if (found.canInvite && !found.direct) View.VISIBLE else View.GONE
        unlink.text = context.getString(R.string.info_unlink, found.space)
        unlink.visibility = if (found.canUnlink) View.VISIBLE else View.GONE
        val members = found.members.orEmpty()
        count.text = context.getString(R.string.info_members, members.size)
        count.visibility = View.VISIBLE
        adapter.members = members
        renamed(shown)
    }

    // What the user may do to another member: message them, and, ranking above them, change their role or remove them.
    private fun act(member: Member) {
        val room = details ?: return
        if (member.userId == me()) return
        val choices = mutableListOf<Pair<String, () -> Unit>>()
        choices += text(R.string.member_message) to {
            message(
                Person().apply {
                    userId = member.userId
                    name = member.name
                },
            )
        }
        if (room.canChangeRoles) {
            for (level in Rooms.rolesFor(room.ownLevel, member.level).reversed()) {
                choices += text(roleAction(level)) to { link.setRole(roomId, member.userId, level, ::done) }
            }
        }
        if (Rooms.outranks(room.ownLevel, member.level)) {
            if (room.canRemove) {
                choices += text(R.string.member_remove) to {
                    Dialogs.confirm(
                        context,
                        context.getString(R.string.confirm_remove, member.name, room.name),
                        text(R.string.action_remove),
                    ) {
                        link.removeMember(roomId, member.userId, false, ::done)
                    }
                }
            }
            if (room.canBan) {
                choices += text(R.string.member_ban) to {
                    Dialogs.confirm(context, context.getString(R.string.confirm_ban, member.name, room.name), text(R.string.action_ban)) {
                        link.removeMember(roomId, member.userId, true, ::done)
                    }
                }
            }
        }
        Dialogs.choose(context, member.name, choices)
    }

    private fun roleAction(level: Int) =
        when (level) {
            Rooms.ADMIN -> R.string.member_make_admin
            Rooms.MODERATOR -> R.string.member_make_moderator
            else -> R.string.member_make_member
        }

    private fun editName() {
        val room = details ?: return
        Dialogs.ask(context, text(R.string.info_rename), room.name, Rooms.MAX_NAME, false) { typed ->
            val title = Rooms.name(typed) ?: return@ask say(R.string.info_bad_name)
            link.renameRoom(roomId, title) { ok ->
                if (ok) pendingName = title
                done(ok)
            }
        }
    }

    private fun editTopic() {
        val room = details ?: return
        Dialogs.ask(context, text(R.string.info_topic), room.topic.orEmpty(), Rooms.MAX_TOPIC, true) { typed ->
            val about = Rooms.topic(typed) ?: return@ask say(R.string.info_failed)
            link.setTopic(roomId, about, ::done)
        }
    }

    private fun confirmUnlink(room: RoomDetails) =
        Dialogs.confirm(context, context.getString(R.string.confirm_unlink, room.name, room.space), text(R.string.action_remove)) {
            link.removeFromSpace(roomId, ::done)
        }

    // Uses the shown name, so a room whose details never load can still be left.
    private fun confirmLeave() =
        Dialogs.confirm(context, context.getString(R.string.confirm_leave, name.text), text(R.string.action_leave)) {
            link.leaveRoom(roomId) { ok -> if (ok) left() else say(R.string.info_failed) }
        }

    private fun done(ok: Boolean) {
        if (!ok) say(R.string.info_failed)
        refresh()
    }

    private fun say(message: Int) = Toast.makeText(context, message, Toast.LENGTH_LONG).show()

    private fun text(id: Int) = context.getString(id)

    private fun onClick(
        view: View,
        then: () -> Unit,
    ) = view.setOnClickListener(
        object : View.OnClickListener {
            override fun onClick(v: View) = then()
        },
    )

    /** Members as rows like the people search's: their name, and their role or user id beneath it. */
    private inner class MemberAdapter : BaseAdapter() {
        var members: List<Member> = emptyList()
            set(value) {
                field = value
                notifyDataSetChanged()
            }

        override fun getCount() = members.size

        override fun getItem(position: Int) = members[position]

        override fun getItemId(position: Int) = position.toLong()

        override fun getView(
            position: Int,
            convertView: View?,
            parent: ViewGroup,
        ): View {
            val member = members[position]
            val row = convertView ?: PluginLayoutInflater.inflate(context, R.layout.room_row, null)
            row.findViewById<TextView>(R.id.avatar).apply {
                text = initials(member.name)
                background = avatar(context, member.userId, round = true)
            }
            row.findViewById<TextView>(R.id.name).text = member.name
            row.findViewById<TextView>(R.id.preview).text = standing(member)
            return row
        }

        private fun standing(member: Member): String {
            val role =
                when (Rooms.role(member.level)) {
                    Rooms.ADMIN -> text(R.string.role_admin)
                    Rooms.MODERATOR -> text(R.string.role_moderator)
                    else -> null
                }
            val invited = if (member.invited) text(R.string.role_invited) else null
            return listOfNotNull(role, invited).joinToString(", ").ifEmpty { member.userId }
        }
    }
}
