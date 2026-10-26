package fi.opendefence.atak.matrix

import android.content.Context
import android.widget.Toast
import fi.opendefence.atak.matrix.core.Attachments
import fi.opendefence.atak.matrix.core.Overlays
import fi.opendefence.atak.matrix.ipc.MessageItem

/**
 * A received file, opened on tap (docs/ux.md, principle 6): the Matrix process decrypts it into its own private storage
 * and offers it to the apps that open its type, never to ATAK itself, whose importer can take data packages and
 * settings; map files reach ATAK only as checked overlays (docs/features.md, Map overlays). No decrypted copy lands in
 * shared storage.
 */
internal object Files {
    fun open(
        context: Context,
        link: MatrixLink,
        item: MessageItem,
    ) {
        val name = Attachments.safeName(item.body.orEmpty())
        val view = {
            toast(context, context.getString(R.string.file_fetching, name))
            link.viewFile(item.id) { toast(context, context.getString(R.string.file_failed, name)) }
        }
        // A KML, KMZ or GPX file is offered as an overlay on this map first (docs/features.md, Map overlays).
        if (Overlays.kindOf(name) != null) OverlayImport.offer(context, link, item, view) else view()
    }

    private fun toast(
        context: Context,
        text: String,
    ) = Toast.makeText(context, text, Toast.LENGTH_LONG).show()
}
