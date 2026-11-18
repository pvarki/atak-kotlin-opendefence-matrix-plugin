package fi.opendefence.atak.matrix

import android.content.Context
import android.content.Intent
import android.content.SharedPreferences
import com.atakmap.android.navigation.NavButtonManager
import com.atakmap.android.util.NotificationUtil
import fi.opendefence.atak.matrix.ipc.RoomSummary

/**
 * New-message notifications through ATAK and the unread count on the toolbar icon (docs/ux.md, UX-6). The choice
 * is this device's only and lives in ATAK's storage; Element X keeps its own.
 */
internal class Notifier(
    private val context: Context,
    private val counted: (Int) -> Unit, // the count for ODMain's thumb bar too (docs/features.md, ODMain)
) {
    enum class Mode { ALL, DIRECT_AND_MENTIONS, NOTHING }

    private val prefs by lazy { Prefs.get() }
    private var last: Map<String, RoomSummary>? = null
    private val posted = HashMap<String, Int>()
    private var unread = 0

    // ATAK may build its toolbar after the first chat list arrives: the count goes on once the button exists.
    private val toolbar =
        object : NavButtonManager.OnModelListChangedListener {
            override fun onModelListChanged() = badge()
        }

    // Set in ATAK's Settings (MatrixPreferences), read afresh for each chat list.
    val mode: Mode
        get() = modeOf(prefs)

    /**
     * Takes each new chat list: notifies what is new since the last one, except in [reading], and keeps the toolbar
     * count.
     */
    fun update(
        rooms: List<RoomSummary>,
        reading: String?,
    ) {
        val before = last
        last = rooms.associateBy { it.id }
        unread = rooms.sumOf { it.unread }
        badge()
        val util = NotificationUtil.getInstance()
        for (room in rooms) {
            // Read here or in Element X: the notification goes too.
            if (room.unread == 0) posted.remove(room.id)?.let(util::clearNotification)
            if (before == null) continue // the first list after start holds nothing new
            val old = before[room.id]
            if (old == null) {
                // Someone starts a chat: a direct message arrives as an invite, whose messages show once it is joined.
                if (room.invite && mode != Mode.NOTHING) post(util, room, alert = true)
                continue
            }
            if (room.id == reading || room.own) continue
            val mentioned = room.mentions > old.mentions
            val wanted =
                when (mode) {
                    Mode.ALL -> true
                    Mode.DIRECT_AND_MENTIONS -> room.direct || mentioned
                    Mode.NOTHING -> false
                }
            when {
                (room.unread > old.unread || mentioned) && wanted -> post(util, room, alert = true)

                // The SDK can move a room's counts and its latest message in separate updates: keep the text current.
                room.time > old.time && room.id in posted -> post(util, room, alert = false)
            }
        }
    }

    fun start() {
        NavButtonManager.getInstance()?.addModelListChangedListener(toolbar)
    }

    fun stop() {
        NavButtonManager.getInstance()?.removeModelListChangedListener(toolbar)
        clear()
        clearSignIn()
    }

    fun clear() {
        posted.values.forEach(NotificationUtil.getInstance()::clearNotification)
        posted.clear()
        last = null
        unread = 0
        badge()
    }

    // The sign-in offer: shown once until the user is signed in or the plugin stops. A tap opens the pane.
    private var signInId: Int? = null

    fun askSignIn() {
        val util = NotificationUtil.getInstance()
        val id = signInId ?: util.reserveNotifyId().also { signInId = it }
        util.postNotification(
            id,
            NotificationUtil.GeneralIcon.CHAT.id,
            context.getString(R.string.app_name),
            null,
            context.getString(R.string.notify_sign_in),
            Intent(OPEN_ROOM),
            true,
            false,
            false,
            true,
        )
    }

    fun clearSignIn() {
        signInId?.let(NotificationUtil.getInstance()::clearNotification)
        signInId = null
    }

    // ponytail: vibrate only, no chime, for noise discipline; a sound choice when users ask for one
    private fun post(
        util: NotificationUtil,
        room: RoomSummary,
        alert: Boolean,
    ) = util.postNotification(
        posted.getOrPut(room.id, util::reserveNotifyId),
        NotificationUtil.GeneralIcon.CHAT.id,
        room.name,
        null,
        summary(room),
        Intent(OPEN_ROOM).putExtra(EXTRA_ROOM, room.id),
        alert,
        false,
        false,
        true,
    )

    // What a notification says: the chat and how much is new, never the message, which a locked screen would show.
    private fun summary(room: RoomSummary): String {
        val count = room.unread.coerceAtLeast(1)
        return when {
            room.invite -> context.getString(R.string.preview_invite)
            room.mentions > 0 -> context.getString(R.string.notify_mentioned)
            else -> context.resources.getQuantityString(R.plurals.notify_new, count, count)
        }
    }

    private fun badge() {
        counted(unread)
        val buttons = NavButtonManager.getInstance() ?: return
        val model = buttons.getModelByReference(context.packageName) ?: return
        if (model.badgeCount == unread) return
        model.badgeCount = unread
        buttons.notifyModelChanged(model)
    }

    companion object {
        /** ATAK sends this, within its own process, when the user taps a notification. */
        const val OPEN_ROOM = "fi.opendefence.atak.matrix.OPEN_ROOM"
        const val EXTRA_ROOM = "room"
        const val KEY_MODE = "notify"

        // Direct messages and mentions until the user picks, in ATAK's Settings.
        fun modeOf(prefs: SharedPreferences): Mode =
            Mode.entries.firstOrNull { it.name == prefs.getString(KEY_MODE, null) } ?: Mode.DIRECT_AND_MENTIONS
    }
}
