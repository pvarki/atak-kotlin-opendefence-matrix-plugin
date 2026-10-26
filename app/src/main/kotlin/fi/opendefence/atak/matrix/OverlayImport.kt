package fi.opendefence.atak.matrix

import android.content.Context
import android.os.Handler
import android.os.Looper
import android.widget.Toast
import com.atakmap.android.importexport.ImportExportMapComponent
import com.atakmap.android.importfiles.callbacks.ImportResolverCallbackRegistry
import com.atakmap.android.importfiles.sort.ImportKMZResolver
import com.atakmap.android.maps.MapView
import com.atakmap.coremap.filesystem.FileSystemUtils
import fi.opendefence.atak.matrix.core.Attachments
import fi.opendefence.atak.matrix.ipc.MessageItem
import fi.opendefence.atak.matrix.ipc.OverlayFile
import gov.tak.api.importfiles.ImportGPXResolver
import gov.tak.api.importfiles.ImportKMLResolver
import gov.tak.api.importfiles.ImportResolver
import java.io.File
import java.io.FileInputStream
import java.util.EnumSet

/**
 * A received KML, KMZ or GPX file onto ATAK's map as an overlay (docs/features.md, Map overlays; docs/decisions.md
 * B19). The Matrix process checks it and hands over only what passed; the user confirms; then ATAK's own overlay
 * importer for that one kind reads it, never ATAK's generic importer, which also takes settings, certificates and apps.
 * Nothing is sent on to TAK Server.
 */
internal object OverlayImport {
    private const val FOLDER = "odmatrix-overlays"
    private const val OVERLAYS = "overlays" // ATAK's own folder of imported overlays
    private val main = Handler(Looper.getMainLooper())

    private val why =
        mapOf(
            OverlayFile.NOT_AN_OVERLAY to R.string.overlay_not,
            OverlayFile.TOO_LARGE to R.string.overlay_too_large,
            OverlayFile.DECLARATIONS to R.string.overlay_declarations,
            OverlayFile.FETCHES to R.string.overlay_fetches,
            OverlayFile.BAD_ENTRY to R.string.overlay_bad_entry,
            OverlayFile.NO_KML to R.string.overlay_no_kml,
        )

    /** Offers [item]'s file as an overlay; [otherwise] opens it in another app instead, when the user asks. */
    fun offer(
        context: Context,
        link: MatrixLink,
        item: MessageItem,
        otherwise: () -> Unit,
    ) {
        val atak = MapView.getMapView()?.context ?: return
        val name = Attachments.safeName(item.body.orEmpty())
        val folder = File(atak.cacheDir, FOLDER).apply { deleteRecursively() } // an earlier, unconfirmed one goes
        Toast.makeText(context, context.getString(R.string.file_fetching, name), Toast.LENGTH_SHORT).show()
        link.overlay(item.id) { checked ->
            if (checked.result != OverlayFile.PASSED) {
                checked.data?.close()
                val reason = context.getString(why[checked.result] ?: R.string.overlay_failed, name)
                return@overlay Dialogs.confirm(context, reason, context.getString(R.string.overlay_open_other), otherwise)
            }
            val ext = checked.kind.lowercase()
            val file = File(folder.apply { mkdirs() }, name.substringBeforeLast('.') + "." + ext)
            checked.data.use { fd -> FileInputStream(fd.fileDescriptor).use { input -> file.outputStream().use { input.copyTo(it) } } }
            val question =
                context.resources.getQuantityString(
                    R.plurals.overlay_confirm,
                    checked.items,
                    name,
                    item.senderName.orEmpty(),
                    checked.kind,
                    checked.items,
                )
            Dialogs.confirm(context, question, context.getString(R.string.overlay_add)) { add(context, atak, file, checked.kind) }
        }
    }

    // ATAK's resolver for this kind alone; it copies the file into ATAK's overlays and loads it, off the UI thread.
    private fun add(
        context: Context,
        atak: Context,
        file: File,
        kind: String,
    ) {
        val overlays = FileSystemUtils.getItem(OVERLAYS)
        val resolver: ImportResolver =
            when (kind) {
                "KML" -> ImportKMLResolver(kind, overlays, null)

                "KMZ" -> ImportKMZResolver(atak, true)

                // strict: only a KMZ that holds KML
                "GPX" -> ImportGPXResolver(kind, overlays, null)

                else -> return
            }
        val flags = EnumSet.of(ImportResolver.SortFlags.IMPORT_COPY, ImportResolver.SortFlags.ZOOM_TO_FILE)
        // ATAK's own receiver loads what the resolver files, wired as ATAK wires its own resolvers; for this import
        // only.
        val callbacks = ImportResolverCallbackRegistry.getInstance()
        Thread {
            ImportExportMapComponent.getInstance().initImportResolver(resolver)
            val added =
                try {
                    runCatching { resolver.match(file) && resolver.beginImport(file, flags) }.getOrDefault(false)
                } finally {
                    callbacks.unregisterResolver(resolver)
                }
            file.delete()
            main.post {
                val text = context.getString(if (added) R.string.overlay_added else R.string.overlay_failed, file.name)
                Toast.makeText(context, text, Toast.LENGTH_LONG).show()
            }
        }.start()
    }
}
