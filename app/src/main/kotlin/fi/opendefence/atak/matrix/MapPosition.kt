package fi.opendefence.atak.matrix

import com.atakmap.android.maps.DefaultMapGroup
import com.atakmap.android.maps.MapTouchController
import com.atakmap.android.maps.MapView
import com.atakmap.android.maps.Marker
import com.atakmap.android.preference.AtakPreferences
import com.atakmap.coremap.conversions.CoordinateFormat
import com.atakmap.coremap.conversions.CoordinateFormatUtilities
import com.atakmap.coremap.maps.coords.GeoPoint
import fi.opendefence.atak.matrix.core.Position
import fi.opendefence.atak.matrix.ipc.Origin

/**
 * ATAK's side of positions on messages (docs/features.md, Location on messages): the user's own, in their coordinate
 * format, and showing one.
 */
internal object MapPosition {
    private const val HIDDEN = "dispatchLocationHidden"
    private const val GROUP = "OpenDefence Matrix"
    private const val MARKER = "fi.opendefence.atak.matrix.message-position"

    // ATAK's spot map point: a plain dot with a label.
    private const val SPOT = "b-m-p-s-m"

    private fun prefs() = AtakPreferences.getInstance(MapView.getMapView().context)

    /** Whether the user has set ATAK to hide their position: then no message carries it. */
    fun hidden(): Boolean = prefs().get(HIDDEN, false)

    /** The user's position now, or null when ATAK hides it or has no fix. */
    fun own(): Origin? {
        if (hidden()) return null
        val point = MapView.getMapView()?.selfMarker?.point ?: return null
        val position = Position.of(point.latitude, point.longitude, point.ce) ?: return null
        return Origin().apply {
            lat = position.lat
            lon = position.lon
            accuracy = position.accuracy
            label = label(position.lat, position.lon)
        }
    }

    /** A position in the coordinate format the user chose in ATAK, such as MGRS. */
    fun label(
        lat: Double,
        lon: Double,
    ): String = CoordinateFormatUtilities.formatToString(GeoPoint(lat, lon), CoordinateFormat.find(prefs().sharedPrefs))

    /**
     * Shows where a message was sent: one marker, named for the sender and time, which ATAK goes to as it does from
     * any link. It lives in the plugin's own group, off ATAK's object list and never archived, and goes when the next
     * one comes or the plugin stops. A bare point would open ATAK's target bubble instead.
     */
    fun show(
        lat: Double,
        lon: Double,
        title: String,
    ) {
        val root = MapView.getMapView()?.rootGroup ?: return
        val group =
            root.findMapGroup(GROUP) ?: DefaultMapGroup(GROUP).also {
                it.setMetaBoolean("addToObjList", false)
                root.addGroup(it)
            }
        group.deepFindUID(MARKER)?.let(group::removeItem)
        val marker = Marker(GeoPoint(lat, lon), MARKER)
        marker.type = SPOT
        marker.title = title
        marker.setAlwaysShowText(true)
        marker.movable = false
        marker.setMetaBoolean("editable", false)
        marker.setMetaBoolean("archive", false)
        group.addItem(marker)
        MapTouchController.goTo(marker, false)
    }

    fun clear() {
        val root = MapView.getMapView()?.rootGroup ?: return
        root.findMapGroup(GROUP)?.let(root::removeGroup)
    }
}
