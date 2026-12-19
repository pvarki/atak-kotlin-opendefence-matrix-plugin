package fi.opendefence.atak.matrix

import com.atakmap.android.data.ClearContentRegistry
import com.atakmap.android.maps.MapView
import com.atakmap.coremap.filesystem.FileSystemUtils
import fi.opendefence.atak.matrix.core.PluginLog
import java.io.File

/**
 * ATAK's Clear Content (ATAK-NOTES.md; docs/security.md): ATAK calls the listener on its own background thread, clears
 * its data, then quits. The Matrix process wipes the session, the end-to-end keys and the stores first ([MatrixLink.wipe]),
 * then what ODMatrix keeps in ATAK's storage goes: the camera's photos, voice recordings, an overlay waiting to be
 * imported, and the settings. All of it is done before the listener returns.
 */
internal class ClearContent(
    private val link: MatrixLink,
    private val log: PluginLog,
) {
    private val listener =
        ClearContentRegistry.ClearContentListener { _ ->
            if (!link.wipe()) log.audit("Clear Content could not reach the Matrix process; its data stays")
            val atak = MapView.getMapView()?.context
            FileSystemUtils.getItem(Attach.FOLDER).deleteRecursively()
            atak?.cacheDir?.let { cache ->
                File(cache, VoiceRecorder.DIR).deleteRecursively()
                File(cache, OverlayImport.FOLDER).deleteRecursively()
            }
            if (atak != null) {
                Prefs
                    .get()
                    .edit()
                    .clear()
                    .commit()
            }
            log.audit("Clear Content wiped ODMatrix")
        }

    fun start() = ClearContentRegistry.getInstance().registerListener(listener)

    fun stop() = ClearContentRegistry.getInstance().unregisterListener(listener)
}
