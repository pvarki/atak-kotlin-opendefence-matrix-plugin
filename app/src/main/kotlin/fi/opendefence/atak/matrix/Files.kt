package fi.opendefence.atak.matrix

import android.content.Context
import android.widget.Toast
import fi.opendefence.atak.matrix.core.Attachments
import fi.opendefence.atak.matrix.ipc.MessageItem

/**
 * A received file, opened on tap (PLAN.md §4, 6): the Matrix process decrypts it into its own private storage and
 * offers it to the apps that open its type, never to ATAK itself, whose importer can take data packages and settings
 * (PLAN.md R5). No decrypted copy lands in shared storage (crown jewels, PD).
 */
internal object Files {
    fun open(
        context: Context,
        link: MatrixLink,
        item: MessageItem,
    ) {
        val name = Attachments.safeName(item.body.orEmpty())
        toast(context, context.getString(R.string.file_fetching, name))
        link.viewFile(item.id) { toast(context, context.getString(R.string.file_failed, name)) }
    }

    private fun toast(
        context: Context,
        text: String,
    ) = Toast.makeText(context, text, Toast.LENGTH_LONG).show()
}
