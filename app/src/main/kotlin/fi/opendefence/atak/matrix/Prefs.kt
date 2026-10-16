package fi.opendefence.atak.matrix

import android.content.Context
import android.content.SharedPreferences
import com.atakmap.android.maps.MapView

/**
 * ODMatrix's settings on this device, in ATAK's own storage. The plugin's code runs as ATAK, which cannot write the
 * plugin APK's data directory, so preferences taken from the plugin's context were never saved.
 */
internal object Prefs {
    private const val FILE = "fi.opendefence.atak.matrix"

    /** ATAK loads plugins once its map exists, so its context is there whenever a setting is read. */
    fun get(): SharedPreferences =
        checkNotNull(MapView.getMapView()) { "no ATAK map view" }.context.getSharedPreferences(FILE, Context.MODE_PRIVATE)
}
