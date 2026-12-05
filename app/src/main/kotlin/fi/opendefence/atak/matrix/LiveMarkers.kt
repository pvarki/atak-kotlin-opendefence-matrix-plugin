package fi.opendefence.atak.matrix

import android.content.Context
import android.os.Handler
import android.os.Looper
import com.atakmap.android.contact.Contacts
import com.atakmap.android.contact.IndividualContact
import com.atakmap.android.cot.CotMapComponent
import com.atakmap.android.maps.MapView
import com.atakmap.coremap.cot.event.CotDetail
import com.atakmap.coremap.cot.event.CotEvent
import com.atakmap.coremap.cot.event.CotPoint
import com.atakmap.coremap.maps.time.CoordinatedTime
import fi.opendefence.atak.matrix.core.LiveLocations
import fi.opendefence.atak.matrix.core.MatrixId
import fi.opendefence.atak.matrix.ipc.LiveShare

/**
 * Element X users' live locations as markers on ATAK's map (docs/features.md, Live locations). [LiveLocations] decides
 * which. Each goes to ATAK's internal dispatcher only, never on to TAK Server, carries no contact endpoint (so ATAK
 * offers no GeoChat), and leaves the map when its share ends, goes stale, or the user signs out. All of it runs on the
 * UI thread.
 */
internal class LiveMarkers(
    private val context: Context,
    private val deployment: () -> String?,
) {
    private val main = Handler(Looper.getMainLooper())
    private val shown = mutableSetOf<String>()
    private var shares: List<LiveShare> = emptyList()
    private var me = ""

    // Shares end and fixes age with no news from the Matrix process: look again now and then.
    private val tick =
        object : Runnable {
            override fun run() = place()
        }

    /** Signed in as [userId], or out (""): the user's own share never shows, and nothing shows signed out. */
    fun signedIn(userId: String) {
        me = userId
        place()
    }

    /** The Matrix process's newest shares. */
    fun update(latest: List<LiveShare>) {
        shares = latest
        place()
    }

    fun clear() {
        shares = emptyList()
        place()
    }

    private fun place() {
        main.removeCallbacks(tick)
        val server = me.substringAfter(':', "")
        val markers =
            if (server.isEmpty()) {
                emptyList()
            } else {
                LiveLocations.markers(shares.map(::share), me, server, takUsers(deployment()), System.currentTimeMillis())
            }
        val now = markers.map { it.uid }.toSet()
        (shown - now).forEach {
            MapView
                .getMapView()
                ?.rootGroup
                ?.deepFindUID(it)
                ?.removeFromGroup()
        }
        markers.forEach { CotMapComponent.getInternalDispatcher().dispatch(event(it)) }
        shown.clear()
        shown += now
        if (shown.isNotEmpty()) main.postDelayed(tick, TICK_MS)
    }

    // TAK Server already tracks the user's TAK contacts: their Matrix ids, on the deployment's server name, not the
    // signed-in user's (docs/decisions.md B20); none where no deployment is connected.
    private fun takUsers(server: String?): Set<String> {
        if (server == null) return emptySet()
        return Contacts
            .getInstance()
            .allContacts
            .filterIsInstance<IndividualContact>()
            .mapNotNull { contact -> contact.name?.let { MatrixId.ofCallsign(it, server) } }
            .toSet()
    }

    private fun share(s: LiveShare) = LiveLocations.Share(s.userId.orEmpty(), s.name.orEmpty(), s.startMs, s.timeoutMs, s.geoUri, s.fixMs)

    private fun event(m: LiveLocations.Marker) =
        CotEvent().apply {
            uid = m.uid
            type = TYPE
            how = HOW
            time = CoordinatedTime(m.fixMs)
            start = CoordinatedTime()
            stale = CoordinatedTime(m.staleMs)
            setPoint(CotPoint(m.position.lat, m.position.lon, CotPoint.UNKNOWN, m.position.accuracy, CotPoint.UNKNOWN))
            detail =
                CotDetail("detail").apply {
                    addChild(CotDetail("contact").apply { setAttribute("callsign", m.name) })
                    addChild(CotDetail("remarks").apply { setInnerText(context.getString(R.string.live_from, m.userId)) })
                }
        }

    private companion object {
        // A friendly ground point, from another phone's own fix.
        const val TYPE = "a-f-G"
        const val HOW = "m-g"
        const val TICK_MS = 30_000L
    }
}
