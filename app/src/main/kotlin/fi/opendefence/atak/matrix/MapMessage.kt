package fi.opendefence.atak.matrix

import android.content.Context
import com.atakmap.android.contact.Contacts
import com.atakmap.android.contact.IndividualContact
import com.atakmap.android.maps.MapItem
import com.atakmap.android.maps.MapView
import com.atakmap.android.menu.MapMenuButtonWidget
import com.atakmap.android.menu.MapMenuHandler
import com.atakmap.android.menu.MapMenuReceiver
import com.atakmap.android.menu.MapMenuWidget
import com.atakmap.android.util.IconUtilities
import fi.opendefence.atak.matrix.core.MatrixId
import gov.tak.api.widgets.IMapMenuButtonWidget
import gov.tak.platform.commons.graphics.Icon

/**
 * "Message" on a TAK contact's radial menu (docs/ux.md, From the map): opens the direct chat with that person in the
 * pane. One callsign is the identity everywhere, so the callsign names their Matrix account ([MatrixId]). ATAK calls
 * [updateMenu] just before it lays out and shows any radial menu; this adds the button to other users' menus only,
 * while signed in.
 */
internal class MapMessage(
    context: Context,
    private val serverName: () -> String?,
    private val signedIn: () -> Boolean,
    private val message: (matrixId: String, callsign: String) -> Unit,
) : MapMenuHandler {
    private val image = IconUtilities.encodeBitmap(IconUtilities.getBitmap(context.getDrawable(R.drawable.ic_plugin)!!, IMAGE, IMAGE))

    // ATAK hands the click the item whose menu it is.
    private val click =
        object : IMapMenuButtonWidget.OnButtonClickHandler {
            override fun isSupported(opaque: Any?) = opaque is MapItem

            override fun performAction(opaque: Any?) {
                val item = opaque as? MapItem ?: return
                MapMenuReceiver.getInstance()?.hideMenu()
                target(item)?.let { (matrixId, callsign) -> message(matrixId, callsign) }
            }
        }

    override fun updateMenu(
        item: MapItem?,
        itemMenu: MapMenuWidget?,
    ) {
        if (item == null || itemMenu == null || !signedIn() || target(item) == null) return
        val buttons = itemMenu.children.filterIsInstance<MapMenuButtonWidget>()
        if (buttons.any { it.onButtonClickHandler === click }) return
        // ATAK sizes and places a button by its own geometry, which its menu files set: take a neighbour's.
        val like = buttons.firstOrNull() ?: return
        val size = like.widgetIcon
        val button = MapMenuButtonWidget(MapView.getMapView().context)
        button.widgetIcon =
            Icon
                .Builder()
                .setImageUri(0, image)
                .setSize(size?.width ?: IMAGE, size?.height ?: IMAGE)
                .setAnchor(size?.anchorX ?: (IMAGE / 2), size?.anchorY ?: (IMAGE / 2))
                .build()
        button.widgetBackground = like.widgetBackground
        button.setButtonSize(like.buttonSpan, like.buttonWidth)
        button.setOrientation(like.orientationAngle, like.orientationRadius)
        button.layoutWeight = like.layoutWeight
        button.onButtonClickHandler = click
        itemMenu.addChildWidget(button)
    }

    fun register() = MapMenuReceiver.getInstance()?.registerMapMenuHandler(this)

    // ATAK keeps a handler across a plugin reload in the same process unless it is removed.
    fun unregister() = MapMenuReceiver.getInstance()?.unregisterMapMenuHandler(this)

    // Another TAK user and their Matrix id, or null for anything else: a marker, a route, the user themself.
    private fun target(item: MapItem): Pair<String, String>? {
        if (item.uid == MapView.getDeviceUid()) return null
        val contact = Contacts.getInstance().getContactByUuid(item.uid) as? IndividualContact ?: return null
        val callsign = contact.name ?: return null
        val matrixId = MatrixId.ofCallsign(callsign, serverName() ?: return null) ?: return null
        return matrixId to callsign
    }

    private companion object {
        const val IMAGE = 64
    }
}
