package fi.opendefence.atak.matrix

import android.content.Context
import com.atakmap.android.chat.ChatManagerMapComponent
import com.atakmap.android.contact.Connector
import com.atakmap.android.contact.ContactConnectorManager
import com.atakmap.android.contact.Contacts
import com.atakmap.android.contact.IndividualContact
import com.atakmap.android.cot.CotMapComponent
import com.atakmap.android.maps.MapView
import com.atakmap.android.util.IconUtilities
import fi.opendefence.atak.matrix.core.MatrixId

/**
 * Matrix as the way to reach a TAK contact (docs/features.md, Messaging from the map). While signed in, every other TAK
 * user whose callsign names a Matrix account ([MatrixId]) gets a Matrix connector ranked above GeoChat's, so tapping
 * them in ATAK's contacts opens their direct chat in the pane. A default the user picked for a contact in ATAK still
 * wins, and a contact with no Matrix account goes to GeoChat as before.
 */
internal class MatrixContacts(
    context: Context,
    private val serverName: () -> String?,
    private val message: (matrixId: String, callsign: String, otherwise: () -> Unit) -> Unit,
) {
    private val icon =
        IconUtilities
            .encodeBitmap(
                IconUtilities.getBitmap(context.getDrawable(R.drawable.ic_plugin)!!, IMAGE, IMAGE),
            ).orEmpty()
    private val title: String = context.getString(R.string.app_name)

    // ATAK tells contact changes from its CoT threads.
    @Volatile private var on = false

    private val handler =
        object : ContactConnectorManager.ContactConnectorHandler() {
            override fun isSupported(type: String?) = type == TYPE

            override fun hasFeature(feature: ContactConnectorManager.ConnectorFeature?) = false

            override fun getName() = title

            override fun getDescription() = title

            override fun handleContact(
                type: String?,
                uid: String?,
                address: String?,
            ): Boolean {
                val contact = Contacts.getInstance().getContactByUuid(uid) as? IndividualContact ?: return false
                if (address.isNullOrEmpty()) return false
                message(address, contact.name ?: address) { geoChat(contact) }
                return true
            }

            override fun getFeature(
                type: String?,
                feature: ContactConnectorManager.ConnectorFeature?,
                uid: String?,
                address: String?,
            ): Any? = null
        }

    private val changes =
        object : Contacts.OnContactsChangedListener {
            override fun onContactsSizeChange(contacts: Contacts) = attachAll()

            override fun onContactChanged(uid: String?) {
                uid?.let(::attach)
            }
        }

    fun start() {
        connectors()?.addContactHandler(handler)
        Contacts.getInstance().addListener(changes)
    }

    fun stop() {
        signedIn(false)
        Contacts.getInstance().removeListener(changes)
        connectors()?.removeContactHandler(handler)
    }

    /** The connectors go on when the user signs in, and come off when they sign out or the plugin stops. */
    fun signedIn(now: Boolean) {
        if (now == on) return
        on = now
        if (on) return attachAll()
        Contacts
            .getInstance()
            .allContacts
            .filterIsInstance<IndividualContact>()
            .forEach { it.removeConnector(TYPE) }
    }

    private fun attachAll() {
        if (on) Contacts.getInstance().allContactUuids.forEach(::attach)
    }

    private fun attach(uid: String) {
        if (!on || uid == MapView.getDeviceUid()) return
        val contact = Contacts.getInstance().getContactByUuid(uid) as? IndividualContact ?: return
        val matrixId = MatrixId.ofCallsign(contact.name ?: return, serverName() ?: return) ?: return
        // Adding tells the listeners again, this one too: only a new or renamed contact gets a connector.
        if (contact.getConnector(TYPE)?.connectionString == matrixId) return
        contact.addConnector(MatrixConnector(matrixId, icon))
    }

    // As ATAK would have done without this plugin.
    private fun geoChat(contact: IndividualContact) {
        ChatManagerMapComponent.getInstance()?.openConversation(contact, true)
    }

    private fun connectors() = CotMapComponent.getInstance()?.contactConnectorMgr

    private class MatrixConnector(
        private val matrixId: String,
        private val icon: String,
    ) : Connector() {
        override fun getConnectionString() = matrixId

        override fun getConnectionType() = TYPE

        override fun getConnectionLabel() = LABEL

        override fun getIconUri() = icon

        override fun getPriority() = PRIORITY
    }

    private companion object {
        const val TYPE = "connector.opendefence.matrix"
        const val LABEL = "Matrix"

        // ATAK picks a contact's highest: GeoChat's has 0, XMPP's 2.
        const val PRIORITY = 10
        const val IMAGE = 64
    }
}
