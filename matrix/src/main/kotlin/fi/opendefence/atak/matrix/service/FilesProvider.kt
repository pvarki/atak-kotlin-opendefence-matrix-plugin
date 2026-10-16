package fi.opendefence.atak.matrix.service

import android.app.PendingIntent
import android.content.ComponentName
import android.content.ContentProvider
import android.content.ContentValues
import android.content.Context
import android.content.Intent
import android.database.Cursor
import android.database.MatrixCursor
import android.net.Uri
import android.os.ParcelFileDescriptor
import android.provider.OpenableColumns
import java.io.File
import java.io.FileNotFoundException
import java.net.URLConnection

/**
 * Files the user opens, served from this process's private storage to the app that shows them (crown jewels, PD): a
 * decrypted file never lands in shared storage. Not exported; the plugin grants one file at a time, read only, through
 * the PendingIntent [viewer] makes. Media sweeps the files at start and at sign-out.
 */
class FilesProvider : ContentProvider() {
    override fun onCreate() = true

    override fun getType(uri: Uri): String? = fileOf(uri)?.let { mimeOf(it.name) }

    override fun openFile(
        uri: Uri,
        mode: String,
    ): ParcelFileDescriptor {
        if (mode != "r") throw SecurityException("read only")
        val file = fileOf(uri) ?: throw FileNotFoundException()
        return ParcelFileDescriptor.open(file, ParcelFileDescriptor.MODE_READ_ONLY)
    }

    override fun query(
        uri: Uri,
        projection: Array<out String>?,
        selection: String?,
        selectionArgs: Array<out String>?,
        sortOrder: String?,
    ): Cursor? {
        val file = fileOf(uri) ?: return null
        return MatrixCursor(arrayOf(OpenableColumns.DISPLAY_NAME, OpenableColumns.SIZE)).apply { addRow(arrayOf(file.name, file.length())) }
    }

    override fun insert(
        uri: Uri,
        values: ContentValues?,
    ): Uri? = null

    override fun delete(
        uri: Uri,
        selection: String?,
        selectionArgs: Array<out String>?,
    ) = 0

    override fun update(
        uri: Uri,
        values: ContentValues?,
        selection: String?,
        selectionArgs: Array<out String>?,
    ) = 0

    // Only <token>/<name> under the viewing folder, where the name is a plain file name: nothing else resolves.
    private fun fileOf(uri: Uri): File? {
        val cache = context?.cacheDir ?: return null
        val parts = uri.pathSegments
        if (uri.authority != AUTHORITY || parts.size != 2) return null
        val (token, name) = parts
        if (!TOKEN.matches(token) || name != File(name).name || name.startsWith(".")) return null
        return File(File(Media.viewing(cache), token), name).takeIf { it.isFile }
    }

    companion object {
        const val AUTHORITY = "fi.opendefence.atak.matrix.files"
        private val TOKEN = Regex("[0-9a-f]{32}")

        fun uri(
            token: String,
            name: String,
        ): Uri =
            Uri
                .Builder()
                .scheme("content")
                .authority(AUTHORITY)
                .appendPath(token)
                .appendPath(name)
                .build()

        fun mimeOf(name: String): String = URLConnection.guessContentTypeFromName(name) ?: "application/octet-stream"

        /** Offers [uri] to the apps that show [mime], with a read grant for that file only; never to ATAK itself. */
        fun viewer(
            context: Context,
            uri: Uri,
            mime: String,
        ): PendingIntent {
            val view = Intent(Intent.ACTION_VIEW).setDataAndType(uri, mime).addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
            // ATAK's importer can take data packages and settings; it comes in 1.x behind a confirmation (PLAN.md R5).
            val atak =
                context.packageManager
                    .queryIntentActivities(view, 0)
                    .map { it.activityInfo }
                    .filter { it.packageName == CallerGate.ATAK }
                    .map { ComponentName(it.packageName, it.name) }
                    .toTypedArray()
            val chooser =
                Intent
                    .createChooser(view, null)
                    .putExtra(Intent.EXTRA_EXCLUDE_COMPONENTS, atak)
                    .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
            return PendingIntent.getActivity(
                context,
                uri.hashCode(),
                chooser,
                PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT,
            )
        }
    }
}
