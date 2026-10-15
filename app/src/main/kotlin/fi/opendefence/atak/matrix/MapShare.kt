package fi.opendefence.atak.matrix

import android.app.AlertDialog
import android.content.Context
import android.content.DialogInterface
import android.widget.Toast
import com.atakmap.android.contact.Contacts
import com.atakmap.android.importexport.CotEventFactory
import com.atakmap.android.maps.MapItem
import com.atakmap.android.maps.MapView
import com.atakmap.android.menu.MapMenuHandler
import com.atakmap.android.menu.MapMenuReceiver
import com.atakmap.android.menu.MapMenuWidget
import com.atakmap.android.util.IconUtilities
import fi.opendefence.atak.matrix.core.CotRules
import fi.opendefence.atak.matrix.core.Position
import fi.opendefence.atak.matrix.ipc.RoomSummary
import gov.tak.api.widgets.IMapMenuButtonWidget

/**
 * "Send to Matrix" on a map item's radial menu (PLAN.md R7; docs/ux.md: a map item offers "Send to…"): the user picks
 * a room, and the item goes there as a pin with its CoT. Only points, routes and drawings, as [CotRules.kind] allows:
 * never the user's own marker, a TAK contact, or a track.
 */
internal class MapShare(
    private val context: Context,
    private val signedIn: () -> Boolean,
    private val rooms: () -> List<RoomSummary>,
    private val share: (roomId: String, cotXml: String, name: String, geoUri: String) -> Unit,
) : MapMenuHandler {
    private val image =
        IconUtilities.encodeBitmap(IconUtilities.getBitmap(context.getDrawable(R.drawable.ic_share)!!, RADIAL_IMAGE, RADIAL_IMAGE))

    private val click =
        object : IMapMenuButtonWidget.OnButtonClickHandler {
            override fun isSupported(opaque: Any?) = opaque is MapItem

            override fun performAction(opaque: Any?) {
                val item = opaque as? MapItem ?: return
                MapMenuReceiver.getInstance()?.hideMenu()
                pickRoom(item)
            }
        }

    override fun updateMenu(
        item: MapItem?,
        itemMenu: MapMenuWidget?,
    ) {
        if (item == null || itemMenu == null || !signedIn() || !shareable(item)) return
        addRadialButton(itemMenu, image, click)
    }

    fun register() = MapMenuReceiver.getInstance()?.registerMapMenuHandler(this)

    fun unregister() = MapMenuReceiver.getInstance()?.unregisterMapMenuHandler(this)

    private fun shareable(item: MapItem): Boolean =
        item.uid != MapView.getDeviceUid() &&
            Contacts.getInstance().getContactByUuid(item.uid) == null &&
            CotRules.kind(item.type.orEmpty(), item.getMetaString("how", "h-e")) == null

    private fun pickRoom(item: MapItem) {
        val atak = MapView.getMapView()?.context ?: return
        val choices = rooms().filter { !it.joinable && !it.invite }
        if (choices.isEmpty()) return Toast.makeText(context, R.string.share_no_rooms, Toast.LENGTH_LONG).show()
        AlertDialog
            .Builder(atak)
            .setTitle(context.getString(R.string.share_title, item.title ?: context.getString(R.string.share_item)))
            .setItems(
                choices.map { it.name }.toTypedArray(),
                object : DialogInterface.OnClickListener {
                    override fun onClick(
                        dialog: DialogInterface,
                        which: Int,
                    ) = send(item, choices[which])
                },
            ).setNegativeButton(context.getString(R.string.action_cancel), null) // text, not an id: the dialog resolves ids in ATAK
            .show()
    }

    private fun send(
        item: MapItem,
        to: RoomSummary,
    ) {
        val event = CotEventFactory.createCotEvent(item)?.takeIf { it.isValid }
        val xml = event?.toString().orEmpty()
        val point = event?.geoPoint?.let { Position.of(it.latitude, it.longitude, 0.0) }
        if (event == null || point == null || CotRules.markup(xml) != null) {
            return Toast.makeText(context, R.string.share_cannot, Toast.LENGTH_LONG).show()
        }
        share(to.id, xml, item.title ?: context.getString(R.string.share_item), point.geoUri())
        Toast.makeText(context, context.getString(R.string.share_sent, to.name), Toast.LENGTH_SHORT).show()
    }
}
