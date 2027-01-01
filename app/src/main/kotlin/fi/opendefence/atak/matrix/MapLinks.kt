package fi.opendefence.atak.matrix

import android.content.Context
import com.atakmap.android.maps.MapView
import fi.opendefence.atak.matrix.core.MapLink
import fi.opendefence.atak.matrix.core.OdMain
import fi.opendefence.atak.matrix.ipc.RoomSummary

/**
 * "Link in chat…" in ODMain's Send to…, and the link its feed row sends (docs/features.md, Map links): a map item goes
 * into a chat as a pointer, with the report's words to write around it. The chat is the user's own default, else the
 * admin's, else the user picks one; "Always use this chat" makes it the user's own, and [defaultChanged] hears of it.
 * [open] opens that chat with the report; ODMain hears open, then sent or cancel.
 */
internal class MapLinks(
    private val context: Context,
    private val signedIn: () -> Boolean,
    private val picker: RoomPicker,
    private val defaults: LinkDefaults,
    private val defaultChanged: () -> Unit,
    private val open: (chat: RoomSummary, link: MapLink, reply: (OdMain.State) -> Unit) -> Unit,
) {
    /** ODMain handed over the item [call] names: the live item, held to the rule Send to Matrix uses. */
    fun handoff(
        call: OdMain.Call,
        reply: (OdMain.State) -> Unit,
    ) {
        val item = MapView.getMapView()?.rootGroup?.deepFindUID(call.uid)
        if (!signedIn() || item == null || !shareable(item)) return reply(OdMain.State.REFUSED)
        val name = MapLink.nameOf(item.title).ifEmpty { context.getString(R.string.share_item) }
        val link = MapLink.of(item.uid, item.type.orEmpty(), name, call.feed) ?: return reply(OdMain.State.REFUSED)
        defaults.room()?.let { return open(it, link, reply) }
        var chosen = false
        val shown =
            picker.show(
                context.getString(R.string.link_title, link.name),
                always = context.getString(R.string.link_always),
                picked = { chat, always ->
                    chat?.let {
                        chosen = true
                        if (always) {
                            defaults.chooseOwn(it.id)
                            defaultChanged()
                        }
                        open(it, link, reply)
                    }
                },
                dismissed = { if (!chosen) reply(OdMain.State.CANCEL) },
            )
        // A picker not shown has already said why (no chat joined): cancel, so ODMain adds no message of its own.
        reply(if (shown) OdMain.State.OPEN else OdMain.State.CANCEL)
    }
}
