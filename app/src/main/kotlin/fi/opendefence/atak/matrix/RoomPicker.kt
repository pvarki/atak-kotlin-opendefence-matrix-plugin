package fi.opendefence.atak.matrix

import android.app.AlertDialog
import android.content.Context
import android.content.DialogInterface
import android.widget.CheckBox
import android.widget.Toast
import com.atakmap.android.maps.MapView
import fi.opendefence.atak.matrix.Dialogs.dress
import fi.opendefence.atak.matrix.core.ChatOrder
import fi.opendefence.atak.matrix.ipc.RoomSummary

/**
 * The list of chats the user picks one from, over ATAK's map: the one dialog behind Send to Matrix, a map link and the
 * admin's chat (docs/features.md, Map items and Map links). One list at a time: a second [show] closes the first.
 */
internal class RoomPicker(
    private val context: Context,
    private val rooms: () -> List<RoomSummary>,
) {
    private var picker: AlertDialog? = null

    /**
     * The chats the user has joined, by name, as the chat list sorts them by default: the server's order moves with every
     * new message, so the same chat would not stay in the same row between two opens.
     */
    fun joined(): List<RoomSummary> = ChatOrder.byName(chats(), PhoneLanguage.locale(context)) { it.name.orEmpty() }

    /** The same chats, in no order: for a look that need not sort them. */
    fun chats(): List<RoomSummary> = rooms().filter { !it.joinable && !it.invite }

    /**
     * Lists the joined chats under [title], with [askEach] as one more row on top when given. A tap calls [picked] with
     * the chat, or null for that row, and whether [always] was ticked: its check row at the foot, off at first, shows only
     * when [always] names it. [dismissed] follows every close, a tap included. False, and nothing shown, when the user has
     * joined no chat.
     */
    fun show(
        title: String,
        askEach: String? = null,
        always: String? = null,
        picked: (room: RoomSummary?, always: Boolean) -> Unit,
        dismissed: () -> Unit,
    ): Boolean {
        val atak = MapView.getMapView()?.context ?: return false
        val choices = joined()
        if (choices.isEmpty()) {
            Toast.makeText(context, R.string.share_no_rooms, Toast.LENGTH_LONG).show()
            return false
        }
        picker?.dismiss() // one picker: a second one closes the first
        val check = always?.let { text -> CheckBox(Dialogs.themed(atak)).apply { this.text = text } }
        val rows = listOfNotNull(askEach) + choices.map(::label)
        val builder =
            Dialogs
                .builder(atak)
                .setTitle(title)
                .setItems(
                    rows.toTypedArray(),
                    object : DialogInterface.OnClickListener {
                        override fun onClick(
                            dialog: DialogInterface,
                            which: Int,
                        ) {
                            val at = which - (if (askEach == null) 0 else 1)
                            picked(choices.getOrNull(at), check?.isChecked == true)
                        }
                    },
                ).setNegativeButton(context.getString(R.string.action_cancel), null) // text, not an id: the dialog resolves ids in ATAK
                .setOnDismissListener(
                    object : DialogInterface.OnDismissListener {
                        override fun onDismiss(dialog: DialogInterface) {
                            if (picker === dialog) picker = null
                            dismissed()
                        }
                    },
                )
        check?.let { builder.setView(it) }
        picker = builder.show().dress(context)
        // A double tap on the button or row that opened it never picks a chat: the list takes taps after 500 ms.
        picker?.listView?.let { list ->
            list.isEnabled = false
            list.postDelayed(
                object : Runnable {
                    override fun run() {
                        list.isEnabled = true
                    }
                },
                TAP_GUARD_MS,
            )
        }
        return true
    }

    fun close() {
        picker?.dismiss()
        picker = null
    }

    // The row's text: the chat's name, and what the user should know before sending a map item there (docs/features.md,
    // Map items). The Matrix process already compared the members' servers with the user's own. Text, never an id: the
    // dialog resolves ids in ATAK. Sending works from every row.
    private fun label(room: RoomSummary): String {
        val name = room.name.orEmpty()
        val other: String? = room.otherServer
        val elsewhere = !other.isNullOrEmpty()
        return when {
            !room.encrypted && elsewhere -> context.getString(R.string.share_mark_both, name, other)
            !room.encrypted -> context.getString(R.string.share_mark_open, name)
            elsewhere -> context.getString(R.string.share_mark_other, name, other)
            other == null -> context.getString(R.string.share_mark_unchecked, name)
            else -> name
        }
    }

    private companion object {
        const val TAP_GUARD_MS = 500L // ODMain's contract, for a where=send picker
    }
}
