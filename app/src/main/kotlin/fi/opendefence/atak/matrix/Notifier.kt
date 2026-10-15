package fi.opendefence.atak.matrix

import android.content.Context
import android.content.Intent
import com.atakmap.android.navigation.NavButtonManager
import com.atakmap.android.util.NotificationUtil
import fi.opendefence.atak.matrix.ipc.RoomSummary

/**
 * New-message notifications through ATAK and the unread count on the toolbar icon (docs/ux.md, UX-6). The choice
 * is this device's only and lives in ATAK's storage; Element X keeps its own.
 */
internal class Notifier(
    private val context: Context,
) {
    enum class Mode { ALL, DIRECT_AND_MENTIONS, NOTHING }

    private val prefs = context.getSharedPreferences(PREFS, Context.MODE_PRIVATE)
    private var last: Map<String, RoomSummary>? = null
    private val posted = HashMap<String, Int>()

    var mode: Mode
        get() = Mode.entries.firstOrNull { it.name == prefs.getString(KEY_MODE, null) } ?: Mode.DIRECT_AND_MENTIONS
        set(value) = prefs.edit().putString(KEY_MODE, value.name).apply()

    /** Takes each new chat list: notifies what is new since the last one, except in [reading], and keeps the toolbar count. */
    fun update(
        rooms: List<RoomSummary>,
        reading: String?,
    ) {
        val before = last
        last = rooms.associateBy { it.id }
        badge(rooms.sumOf { it.unread })
        val util = NotificationUtil.getInstance()
        for (room in rooms) {
            // Read here or in Element X: the notification goes too.
            if (room.unread == 0) posted.remove(room.id)?.let(util::clearNotification)
            val old = before?.get(room.id) ?: continue // the first list after start holds nothing new
            if (room.id == reading || room.own || room.unread <= old.unread || room.time <= old.time) continue
            val wanted =
                when (mode) {
                    Mode.ALL -> true
                    Mode.DIRECT_AND_MENTIONS -> room.direct || room.mentions > old.mentions
                    Mode.NOTHING -> false
                }
            if (wanted) post(util, room)
        }
    }

    fun clear() {
        posted.values.forEach(NotificationUtil.getInstance()::clearNotification)
        posted.clear()
        last = null
        badge(0)
    }

    // ponytail: vibrate only, no chime, for noise discipline; a sound choice when users ask for one
    private fun post(
        util: NotificationUtil,
        room: RoomSummary,
    ) = util.postNotification(
        posted.getOrPut(room.id, util::reserveNotifyId),
        NotificationUtil.GeneralIcon.CHAT.id,
        room.name,
        null,
        preview(context, room),
        Intent(OPEN_ROOM).putExtra(EXTRA_ROOM, room.id),
        true,
        false,
        false,
        true,
    )

    private fun badge(count: Int) {
        val buttons = NavButtonManager.getInstance() ?: return
        val model = buttons.getModelByReference(context.packageName) ?: return
        if (model.badgeCount == count) return
        model.badgeCount = count
        buttons.notifyModelChanged(model)
    }

    companion object {
        /** ATAK sends this, within its own process, when the user taps a notification. */
        const val OPEN_ROOM = "fi.opendefence.atak.matrix.OPEN_ROOM"
        const val EXTRA_ROOM = "room"
        private const val PREFS = "fi.opendefence.atak.matrix"
        private const val KEY_MODE = "notify"
    }
}
