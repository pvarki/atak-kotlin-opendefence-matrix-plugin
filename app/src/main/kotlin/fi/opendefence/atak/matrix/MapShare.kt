package fi.opendefence.atak.matrix

import android.content.Context
import android.os.Handler
import android.os.Looper
import android.widget.Toast
import com.atakmap.android.contact.Contacts
import com.atakmap.android.importexport.CotEventFactory
import com.atakmap.android.maps.MapItem
import com.atakmap.android.maps.MapView
import com.atakmap.android.maps.PointMapItem
import com.atakmap.android.maps.Shape
import com.atakmap.android.menu.MapMenuHandler
import com.atakmap.android.menu.MapMenuReceiver
import com.atakmap.android.menu.MapMenuWidget
import com.atakmap.android.util.AttachmentManager
import com.atakmap.android.util.IconUtilities
import fi.opendefence.atak.matrix.core.Attachments
import fi.opendefence.atak.matrix.core.CotRules
import fi.opendefence.atak.matrix.core.OdMain
import fi.opendefence.atak.matrix.core.Position
import fi.opendefence.atak.matrix.ipc.RoomSummary
import gov.tak.api.widgets.IMapMenuButtonWidget
import java.io.File
import java.io.IOException

/**
 * "Send to Matrix" on a map item's radial menu (docs/features.md, Map items; docs/ux.md, principle 3):
 * the user picks a room, and the item goes there as a pin with its CoT. Only points, routes and drawings, as
 * [CotRules.kind] allows, and ATAK's image markers ([CotRules.IMAGE]), which go as a pin and their photos, never as
 * CoT: never the user's own marker, a TAK contact, or a track. While ODMain answers, the same picker opens from ODMain's
 * Send to… instead (docs/features.md, ODMain), and this adds no button of its own to an item that Send to… lists, which
 * is never an image marker.
 */
internal class MapShare(
    private val context: Context,
    private val signedIn: () -> Boolean,
    private val picker: RoomPicker,
    private val behindOdMain: () -> Boolean,
    private val share: (roomId: String, cotXml: String, name: String, geoUri: String) -> Unit,
    private val sharePhotos: (roomId: String, files: List<File>, caption: String, then: (sent: Int, failed: Int) -> Unit) -> Unit,
    private val offMain: (work: () -> Unit) -> Unit,
) : MapMenuHandler {
    private val main = Handler(Looper.getMainLooper())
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
        if (OdMain.inSendTo(item.uid, item.type.orEmpty()) && behindOdMain()) return
        addRadialButton(itemMenu, image, click)
    }

    /** ODMain's Send to… handed over the item [uid]: the live item, held to the same rule, opens the same picker. */
    fun handoff(
        uid: String,
        reply: (OdMain.State) -> Unit,
    ) {
        val item = MapView.getMapView()?.rootGroup?.deepFindUID(uid)
        if (!signedIn() || item == null || !shareable(item)) return reply(OdMain.State.REFUSED)
        pickRoom(item, reply)
    }

    fun register() = MapMenuReceiver.getInstance()?.registerMapMenuHandler(this)

    fun unregister() {
        MapMenuReceiver.getInstance()?.unregisterMapMenuHandler(this)
        main.removeCallbacksAndMessages(null) // no question shows once the plugin has stopped
    }

    // ODMain hears open, then sent, refused or cancel; the picker closing after a send says nothing more.
    private fun pickRoom(
        item: MapItem,
        reply: (OdMain.State) -> Unit = {},
    ) {
        val title = context.getString(R.string.share_title, item.title ?: context.getString(R.string.share_item))
        val shown =
            picker.show(
                title,
                picked = { room, _ -> room?.let { reply(if (send(item, it)) OdMain.State.SENT else OdMain.State.REFUSED) } },
                dismissed = { reply(OdMain.State.CANCEL) },
            )
        reply(if (shown) OdMain.State.OPEN else OdMain.State.REFUSED)
    }

    private fun send(
        item: MapItem,
        to: RoomSummary,
    ): Boolean {
        val title = item.title ?: context.getString(R.string.share_item)
        return if (item.type == CotRules.IMAGE) sendImageMarker(item, to, title) else sendItem(item, to, title)
    }

    private fun sendItem(
        item: MapItem,
        to: RoomSummary,
        title: String,
    ): Boolean {
        val event = CotEventFactory.createCotEvent(item)?.takeIf { it.isValid }
        val xml = event?.toString().orEmpty()
        // A route's CoT says 0,0, ATAK's "no point": it then goes at the item's centre, as ODMain hands it over.
        val point =
            listOfNotNull(event?.geoPoint, (item as? Shape)?.center?.get())
                .firstNotNullOfOrNull { Position.of(it.latitude, it.longitude, 0.0) }
        if (event == null || point == null || CotRules.markup(xml) != null) {
            Toast.makeText(context, R.string.share_cannot, Toast.LENGTH_LONG).show()
            return false
        }
        share(to.id, xml, title, point.geoUri())
        Toast.makeText(context, context.getString(R.string.share_sent, to.name), Toast.LENGTH_SHORT).show()
        offerPhotos(item.uid, to, title)
        return true
    }

    // The item has gone, and ODMain's answer with it. If ATAK keeps photos with the item, the user decides whether they go
    // too: Cancel sends nothing more. ATAK's storage is read off the UI thread, and the question is asked on it.
    private fun offerPhotos(
        uid: String,
        to: RoomSummary,
        title: String,
    ) = offMain {
        val photos = photosOf(uid)
        if (photos.isNotEmpty()) {
            main.post(
                object : Runnable {
                    override fun run() =
                        Dialogs.confirm(
                            context,
                            context.getString(R.string.share_photos_question, title, to.name),
                            context.getString(R.string.share_photos_action),
                        ) { sharePhotos(to.id, photos, title, photosDone(to)) }
                },
            )
        }
    }

    // An image marker goes as a pin at its own position, with no CoT (receivers refuse its type), and its photos after
    // it without asking: the user chose the marker, and its photo is what it is. A marker with no photo sends the pin.
    private fun sendImageMarker(
        item: MapItem,
        to: RoomSummary,
        title: String,
    ): Boolean {
        val uid = item.uid
        val point = (item as? PointMapItem)?.point?.let { Position.of(it.latitude, it.longitude, 0.0) }
        if (point == null) {
            Toast.makeText(context, R.string.share_cannot, Toast.LENGTH_LONG).show()
            return false
        }
        share(to.id, "", title, point.geoUri())
        Toast.makeText(context, context.getString(R.string.share_sent, to.name), Toast.LENGTH_SHORT).show()
        // ATAK's storage is read off the UI thread.
        offMain {
            val photos = photosOf(uid)
            if (photos.isNotEmpty()) sharePhotos(to.id, photos, title, photosDone(to))
        }
        return true
    }

    // The photos ATAK keeps with an item, newest first, the most one send takes. A uid that could name another folder
    // gets none. Only regular files named like photos that lie directly in the item's own folder count: a link or a path
    // that leads elsewhere does not. Anything that cannot be read gets none.
    private fun photosOf(uid: String): List<File> {
        if (!CotRules.safeUid(uid)) return emptyList()
        return try {
            val folder = File(AttachmentManager.getFolderPath(uid, false) ?: return emptyList()).canonicalFile
            AttachmentManager
                .getAttachments(uid)
                .orEmpty()
                .filter { Attachments.photoName(it.name) && it.isFile && it.canonicalFile.parentFile == folder }
                .sortedByDescending { it.lastModified() }
                .take(Attachments.MAX_ITEM_PHOTOS)
        } catch (_: IOException) {
            emptyList()
        }
    }

    // What the user is told when the photos have gone, on the UI thread.
    private fun photosDone(to: RoomSummary): (Int, Int) -> Unit =
        { _, failed ->
            val sent = context.getString(R.string.share_photos_sent, to.name)
            val some = context.getString(R.string.share_photos_some)
            Toast.makeText(context, if (failed == 0) sent else some, Toast.LENGTH_LONG).show()
        }
}

/**
 * Whether a map item may go to a chat, as a copy or a link: never the user's own marker, a TAK contact, or a track; only
 * what [CotRules.kind] allows, and ATAK's image markers.
 */
internal fun shareable(item: MapItem): Boolean =
    item.uid != MapView.getDeviceUid() &&
        Contacts.getInstance().getContactByUuid(item.uid) == null &&
        (item.type == CotRules.IMAGE || CotRules.kind(item.type.orEmpty(), item.getMetaString("how", "h-e")) == null)
