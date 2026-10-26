package fi.opendefence.atak.matrix

import android.content.Context
import android.net.Uri
import android.provider.OpenableColumns
import androidx.activity.ComponentActivity
import androidx.activity.result.ActivityResultCallback
import androidx.activity.result.ActivityResultLauncher
import androidx.activity.result.PickVisualMediaRequest
import androidx.activity.result.contract.ActivityResultContracts
import com.atakmap.android.maps.MapView
import com.atakmap.android.util.FileProviderHelper
import com.atakmap.coremap.filesystem.FileSystemUtils
import java.io.File

/**
 * The camera and the photo and file pickers (docs/ux.md, UX-14; docs/features.md, Images and files). They run from
 * ATAK's own activity through AndroidX's result registry, which ATAK's activity has, so they use ATAK's permissions and
 * ask nothing new (docs/ux.md, principle 9). ATAK's process only opens what was picked: the Matrix process reads it.
 */
internal class Attach(
    private val context: Context,
    private val picked: (Picked) -> Unit,
) {
    /**
     * What the user picked: a URI ATAK may read, and what to call it. [shot] is a camera photo or recording to delete
     * once sent. A video is remuxed in the Matrix process without its metadata (docs/features.md, Video).
     */
    class Picked(
        val uri: Uri,
        val name: String,
        val mime: String,
        val image: Boolean,
        val shot: File?,
        val video: Boolean = false,
    )

    private var photo: ActivityResultLauncher<PickVisualMediaRequest>? = null
    private var file: ActivityResultLauncher<Array<String>>? = null
    private var camera: ActivityResultLauncher<Uri>? = null
    private var recorder: ActivityResultLauncher<Uri>? = null
    private var shot: File? = null

    // Registered while the plugin runs; ATAK keeps its activity across a plugin reload, so stop must unregister.
    fun start() {
        sweep()
        val registry = (MapView.getMapView()?.context as? ComponentActivity)?.activityResultRegistry ?: return
        photo =
            registry.register(
                KEY + "photo",
                ActivityResultContracts.PickVisualMedia(),
                object : ActivityResultCallback<Uri?> {
                    override fun onActivityResult(result: Uri?) {
                        result?.let { picked(describe(it, true)) }
                    }
                },
            )
        recorder =
            registry.register(
                KEY + "video",
                ActivityResultContracts.CaptureVideo(),
                object : ActivityResultCallback<Boolean> {
                    override fun onActivityResult(result: Boolean) {
                        val taken = shot ?: return
                        shot = null
                        if (result && taken.length() > 0) {
                            picked(Picked(Uri.fromFile(taken), taken.name, MP4, false, taken, video = true))
                        } else {
                            taken.delete()
                        }
                    }
                },
            )
        file =
            registry.register(
                KEY + "file",
                ActivityResultContracts.OpenDocument(),
                object : ActivityResultCallback<Uri?> {
                    override fun onActivityResult(result: Uri?) {
                        result?.let { picked(describe(it, false)) }
                    }
                },
            )
        camera =
            registry.register(
                KEY + "camera",
                ActivityResultContracts.TakePicture(),
                object : ActivityResultCallback<Boolean> {
                    override fun onActivityResult(result: Boolean) {
                        val taken = shot ?: return
                        shot = null
                        if (result && taken.length() > 0) {
                            picked(Picked(Uri.fromFile(taken), taken.name, JPEG, true, taken))
                        } else {
                            taken.delete()
                        }
                    }
                },
            )
    }

    fun stop() {
        photo?.unregister()
        file?.unregister()
        camera?.unregister()
        recorder?.unregister()
        recorder = null
        photo = null
        file = null
        camera = null
        shot?.delete()
        shot = null
    }

    // Photos and videos (docs/features.md, Video).
    fun gallery() =
        photo?.launch(PickVisualMediaRequest.Builder().setMediaType(ActivityResultContracts.PickVisualMedia.ImageAndVideo).build())

    fun file() = file?.launch(arrayOf("*/*"))

    // The camera app writes the photo into ATAK's folder through ATAK's file provider; it is deleted once sent.
    fun camera() {
        val atak = MapView.getMapView()?.context ?: return
        val folder = FileSystemUtils.getItem(FOLDER).apply { mkdirs() }
        val target = File(folder, "photo-${System.currentTimeMillis()}.jpg")
        shot = target
        camera?.launch(FileProviderHelper.fromFile(atak, target))
    }

    // The camera app records into ATAK's folder the same way; the recording is deleted once sent (docs/features.md,
    // Video).
    fun video() {
        val atak = MapView.getMapView()?.context ?: return
        val folder = FileSystemUtils.getItem(FOLDER).apply { mkdirs() }
        val target = File(folder, "video-${System.currentTimeMillis()}.mp4")
        shot = target
        recorder?.launch(FileProviderHelper.fromFile(atak, target))
    }

    // Camera photos wait in shared storage, where the camera app can write them: hidden from the media index, and swept
    // here, since ATAK can die before one is sent or dropped. Earlier builds left opened files
    // there.
    private fun sweep() {
        runCatching {
            val folder = FileSystemUtils.getItem(FOLDER).apply { mkdirs() }
            folder.listFiles()?.filter { it.name != NOMEDIA }?.forEach { it.deleteRecursively() }
            File(folder, NOMEDIA).createNewFile()
        }
    }

    private fun describe(
        uri: Uri,
        image: Boolean,
    ): Picked {
        val resolver = context.contentResolver
        val name =
            resolver.query(uri, arrayOf(OpenableColumns.DISPLAY_NAME), null, null, null)?.use {
                if (it.moveToFirst()) it.getString(0) else null
            }
        val mime = resolver.getType(uri).orEmpty()
        // A photo is re-encoded and a video remuxed; a file, even an image or a video picked as one, goes as it is.
        val video = image && mime.startsWith("video/")
        val photo = image && !video
        return Picked(
            uri,
            name ?: if (video) {
                "video.mp4"
            } else if (photo) {
                "photo.jpg"
            } else {
                "file"
            },
            mime,
            photo,
            null,
            video,
        )
    }

    companion object {
        /** ATAK's folder for camera photos, from the shot until they are sent or dropped. */
        const val FOLDER = "odmatrix"
        private const val NOMEDIA = ".nomedia"
        private const val KEY = "fi.opendefence.atak.matrix."
        private const val JPEG = "image/jpeg"
        private const val MP4 = "video/mp4"
    }
}
