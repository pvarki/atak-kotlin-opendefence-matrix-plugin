package fi.opendefence.atak.matrix

import android.content.Context
import fi.opendefence.atak.matrix.core.LinkRooms
import fi.opendefence.atak.matrix.core.ReportDraft
import fi.opendefence.atak.matrix.ipc.RoomSummary

/**
 * What a map link does without asking (docs/features.md, Map links): the chat it opens, and how its report begins. The
 * user's own chat wins over the admin's, which is one for the whole operation. Main thread only.
 */
internal class LinkDefaults(
    private val context: Context,
    private val picker: RoomPicker,
) {
    /** The admin's chat as ODMain last said it, a [LinkRooms.hash] of the room's id. Memory only: ODMain says it again. */
    var admin: String? = null

    /** The id of the chat the user chose to always use, or null. */
    fun own(): String? = Prefs.get().getString(KEY_ROOM, null)?.takeIf { it.isNotEmpty() }

    fun chooseOwn(roomId: String?) = store(KEY_ROOM, roomId)

    /** How a report begins, as the user wrote it; null when they set none, or what is stored is not a recipient. */
    fun recipient(): String? = Prefs.get().getString(KEY_RECIPIENT, null)?.let(ReportDraft::recipient)

    /** Stores [text] as the recipient, or the default again when it is empty. False when it is not a recipient. */
    fun setRecipient(text: String): Boolean {
        val clean = if (text.isBlank()) null else ReportDraft.recipient(text) ?: return false
        store(KEY_RECIPIENT, clean)
        return true
    }

    private fun store(
        key: String,
        value: String?,
    ) {
        val edit = Prefs.get().edit()
        if (value == null) edit.remove(key) else edit.putString(key, value)
        edit.apply()
    }

    /** The chat a link opens without asking: the user's own, else the admin's one this phone has joined; null asks. */
    fun room(): RoomSummary? {
        val joined = picker.chats()
        val id = LinkRooms.pick(own(), admin, joined.map { it.id }) ?: return null
        return joined.firstOrNull { it.id == id }
    }

    /** The admin's chat, when this phone has joined it. */
    fun adminRoom(): RoomSummary? {
        val hash = admin ?: return null
        return picker.chats().firstOrNull { LinkRooms.hash(it.id) == hash }
    }

    /** What Settings says links open: the chat's name, with "(admin)" for the admin's, or that it asks. */
    fun summary(): String {
        val chat = room() ?: return context.getString(R.string.link_ask)
        return if (chat.id == own()) chat.name.orEmpty() else context.getString(R.string.link_admin_chat, chat.name.orEmpty())
    }

    private companion object {
        const val KEY_ROOM = "link_room"
        const val KEY_RECIPIENT = "link_recipient"
    }
}
