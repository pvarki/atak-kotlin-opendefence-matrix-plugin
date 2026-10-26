package fi.opendefence.atak.matrix

import android.content.Context
import android.os.Handler
import android.os.Looper
import android.widget.Toast
import com.atakmap.android.contact.Contacts
import com.atakmap.android.cot.CotMapComponent
import com.atakmap.android.maps.MapItem
import com.atakmap.android.maps.MapTouchController
import com.atakmap.android.maps.MapView
import com.atakmap.coremap.cot.event.CotDetail
import com.atakmap.coremap.cot.event.CotEvent
import fi.opendefence.atak.matrix.core.CotRules
import fi.opendefence.atak.matrix.core.CotRules.Refusal
import fi.opendefence.atak.matrix.ipc.MessageItem

/**
 * "On map" for a map item someone shared to a room (docs/features.md, Map items). ATAK's own CoT parser reads it,
 * [CotRules] decides, and only then does it go to ATAK's internal dispatcher: onto this map, never on to TAK Server.
 * The item says who shared it, and ODMatrix remembers the sender so only they can move it later.
 */
internal object CotImport {
    private const val SENDER = "fi.opendefence.matrix.sender"
    private const val PER_MINUTE = 20
    private const val FIND_MS = 300L
    private const val FIND_TRIES = 10
    private val rate = CotRules.Rate(PER_MINUTE)
    private val main = Handler(Looper.getMainLooper())

    private val why =
        mapOf(
            Refusal.SIZE to R.string.cot_invalid,
            Refusal.MARKUP to R.string.cot_invalid,
            Refusal.UID to R.string.cot_invalid,
            Refusal.KIND to R.string.cot_kind,
            Refusal.TRACK to R.string.cot_track,
            Refusal.OWN_MARKER to R.string.cot_own,
            Refusal.CONTACT to R.string.cot_contact,
            Refusal.OTHER_SOURCE to R.string.cot_other_source,
            Refusal.OTHER_SERVER to R.string.cot_other_server,
            Refusal.RATE to R.string.cot_rate,
        )

    /** Puts [item]'s map item on the map, or shows the user's own where it is; [me] is the user's Matrix id. */
    fun place(
        context: Context,
        item: MessageItem,
        me: String,
    ) {
        val xml = item.cot.orEmpty()
        CotRules.markup(xml)?.let { return refuse(context, it) }
        val event = runCatching { CotEvent.parse(xml) }.getOrNull()?.takeIf { it.isValid } ?: return refuse(context, Refusal.MARKUP)
        val uid = event.uid.orEmpty()
        val existing = MapView.getMapView()?.rootGroup?.deepFindUID(uid)
        // The user shared it: show it where it is, or where it was.
        if (item.own) {
            if (existing != null) show(existing) else MapPosition.show(item.lat, item.lon, item.body.orEmpty())
            return
        }
        val onMap =
            CotRules.OnMap(
                ownMarker = uid == MapView.getDeviceUid(),
                contact = Contacts.getInstance().getContactByUuid(uid) != null,
                exists = existing != null,
                placedBy = existing?.getMetaString(SENDER, null),
            )
        val refusal =
            CotRules.incoming(event.type.orEmpty(), event.how.orEmpty(), uid, item.sender, me.substringAfter(':', ""), onMap)
                ?: if (rate.allow(item.sender, System.currentTimeMillis())) null else Refusal.RATE
        if (refusal != null) return refuse(context, refusal)
        attribute(event, context.getString(R.string.cot_from, CotRules.name(item.senderName.orEmpty()), item.sender))
        CotMapComponent.getInternalDispatcher().dispatch(event)
        settle(uid, item.sender, FIND_TRIES)
    }

    // Only what CotRules keeps reaches ATAK, and one remarks says who shared it, ahead of what they said.
    private fun attribute(
        event: CotEvent,
        from: String,
    ) {
        val detail = event.detail ?: CotDetail("detail").also(event::setDetail)
        val said = detail.getChild("remarks")?.innerText.orEmpty()
        prune(detail, top = true)
        detail.addChild(CotDetail("remarks").apply { setInnerText(CotRules.remarks(from, said)) })
    }

    // Drops, at every depth, each element and attribute CotRules does not keep.
    private fun prune(
        parent: CotDetail,
        top: Boolean,
    ) {
        for (child in parent.children.toList()) {
            val names = child.attributes.orEmpty().map { it.name }
            if (!CotRules.keepDetail(child.elementName.orEmpty(), top, names)) {
                parent.removeChild(child)
                continue
            }
            names.filterNot { CotRules.keepAttribute(child.elementName.orEmpty(), it) }.forEach { child.removeAttribute(it) }
            prune(child, top = false)
        }
    }

    // ATAK places dispatched CoT on its own thread: once the item is there, mark whose it is and go to it.
    private fun settle(
        uid: String,
        sender: String,
        tries: Int,
    ) {
        main.postDelayed(
            object : Runnable {
                override fun run() {
                    val placed = MapView.getMapView()?.rootGroup?.deepFindUID(uid)
                    if (placed == null) {
                        if (tries > 1) settle(uid, sender, tries - 1)
                        return
                    }
                    // ponytail: kept in memory only; after ATAK restarts, the sender cannot move their item again
                    placed.setMetaString(SENDER, sender)
                    show(placed)
                }
            },
            FIND_MS,
        )
    }

    private fun show(item: MapItem) {
        MapTouchController.goTo(item, true)
    }

    private fun refuse(
        context: Context,
        refusal: Refusal,
    ) = Toast.makeText(context, why.getValue(refusal), Toast.LENGTH_LONG).show()
}
