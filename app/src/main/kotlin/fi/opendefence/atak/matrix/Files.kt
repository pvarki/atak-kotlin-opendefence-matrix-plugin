package fi.opendefence.atak.matrix

import android.content.ComponentName
import android.content.Context
import android.content.Intent
import android.os.Handler
import android.os.Looper
import android.os.ParcelFileDescriptor
import android.widget.Toast
import com.atakmap.android.maps.MapView
import com.atakmap.android.util.FileProviderHelper
import com.atakmap.coremap.filesystem.FileSystemUtils
import fi.opendefence.atak.matrix.core.Attachments
import fi.opendefence.atak.matrix.ipc.MessageItem
import java.io.File
import java.net.URLConnection
import java.util.concurrent.Executors

/**
 * A received file, opened on tap (PLAN.md §4, 6): fetched and decrypted by the Matrix process, saved in ATAK's
 * folder under a safe name, and offered to the other apps that open its type. Never to ATAK itself: its importer can
 * take data packages and settings, and comes in 1.x behind a confirmation (PLAN.md R5).
 */
internal object Files {
    private val work = Executors.newSingleThreadExecutor()
    private val main = Handler(Looper.getMainLooper())

    fun open(
        context: Context,
        link: MatrixLink,
        item: MessageItem,
    ) {
        val name = Attachments.safeName(item.body.orEmpty())
        toast(context, context.getString(R.string.file_fetching, name))
        link.file(item.id) { data ->
            if (data == null) return@file toast(context, context.getString(R.string.file_failed, name))
            work.execute(
                object : Runnable {
                    override fun run() {
                        val saved = runCatching { save(data, name) }.getOrNull()
                        main.post(
                            object : Runnable {
                                override fun run() = offer(context, saved, name)
                            },
                        )
                    }
                },
            )
        }
    }

    private fun save(
        data: ParcelFileDescriptor,
        name: String,
    ): File {
        val folder = FileSystemUtils.getItem(Attach.FOLDER).apply { mkdirs() }
        val stem = name.substringBeforeLast('.')
        val ext = name.substringAfterLast('.', "").let { if (it.isEmpty()) "" else ".$it" }
        var target = File(folder, name)
        var n = 1
        while (target.exists()) target = File(folder, "$stem (${n++})$ext")
        ParcelFileDescriptor.AutoCloseInputStream(data).use { input -> target.outputStream().use { input.copyTo(it) } }
        return target
    }

    private fun offer(
        context: Context,
        saved: File?,
        name: String,
    ) {
        if (saved == null) return toast(context, context.getString(R.string.file_failed, name))
        // As the user finds it on the device: atak/odmatrix/<name>.
        toast(context, context.getString(R.string.file_saved, saved.path.removePrefix(FileSystemUtils.getRoot().parent.orEmpty() + "/")))
        val atak = MapView.getMapView()?.context ?: return
        val mime = URLConnection.guessContentTypeFromName(saved.name) ?: "application/octet-stream"
        val view = Intent(Intent.ACTION_VIEW)
        FileProviderHelper.setDataAndType(atak, view, saved, mime)
        val ownApps =
            atak.packageManager
                .queryIntentActivities(view, 0)
                .map { it.activityInfo }
                .filter { it.packageName == atak.packageName }
                .map { ComponentName(it.packageName, it.name) }
                .toTypedArray()
        runCatching { atak.startActivity(Intent.createChooser(view, null).putExtra(Intent.EXTRA_EXCLUDE_COMPONENTS, ownApps)) }
    }

    private fun toast(
        context: Context,
        text: String,
    ) = Toast.makeText(context, text, Toast.LENGTH_LONG).show()
}
