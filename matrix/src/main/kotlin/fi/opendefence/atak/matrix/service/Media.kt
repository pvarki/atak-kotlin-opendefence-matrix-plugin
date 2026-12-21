package fi.opendefence.atak.matrix.service

import android.graphics.Bitmap
import android.graphics.ImageDecoder
import android.os.ParcelFileDescriptor
import fi.opendefence.atak.matrix.core.Attachments
import org.matrix.rustcomponents.sdk.AttachmentKind
import org.matrix.rustcomponents.sdk.FileInfo
import org.matrix.rustcomponents.sdk.ImageInfo
import org.matrix.rustcomponents.sdk.ThumbnailInfo
import org.matrix.rustcomponents.sdk.UploadSource
import java.io.File
import java.nio.ByteBuffer
import java.util.UUID

/**
 * Images and files (docs/features.md, Images and files; docs/architecture.md). Untrusted bytes are parsed only in this
 * process: received images go to ATAK as raw pixels, and a photo going out is decoded, scaled and re-encoded here,
 * which drops its metadata, GPS included (docs/security.md, attack 2). A photo that cannot be re-encoded is refused,
 * never sent as it is. A position goes out only under the location rules.
 */
internal object Media {
    // Larger downloads are not decoded for display; the file view still opens them.
    const val MAX_IMAGE_BYTES = 30L * 1024 * 1024

    // What is copied in to send, at most; the server's own limit applies too (docs/features.md, Video).
    const val MAX_SEND_BYTES = 100L * 1024 * 1024
    private const val SENT_QUALITY = 80
    private const val ORIGINAL_QUALITY = 92
    private const val THUMB_QUALITY = 75
    private const val JPEG = "image/jpeg"
    private const val PNG = "image/png"

    private lateinit var dir: File
    private lateinit var view: File

    /** Clears what an earlier run left: an attachment is copied here only until the SDK has queued it. */
    fun init(cache: File) {
        dir = File(cache, "media").apply { mkdirs() }
        dir.listFiles()?.forEach { it.deleteRecursively() }
        view = viewing(cache).apply { mkdirs() }
        clearViewing()
    }

    /** Where a file the user opened waits for the app that shows it (FilesProvider): private to this process. */
    fun viewing(cache: File): File = File(cache, "view")

    /** A new folder there for one opened file. */
    fun viewingSlot(): Pair<String, File> {
        val token = UUID.randomUUID().toString().replace("-", "")
        return token to File(view, token).apply { mkdirs() }
    }

    /** Forgets every opened file: at start, and at sign-out. */
    fun clearViewing() {
        view.listFiles()?.forEach { it.deleteRecursively() }
    }

    /** Clear Content: every attachment copied in and every opened file. */
    fun clear() {
        dir.listFiles()?.forEach { it.deleteRecursively() }
        clearViewing()
    }

    fun scratch(): File = File(dir, UUID.randomUUID().toString()).apply { mkdirs() }

    /** [bytes] as an upright bitmap of at most [maxEdge] on its long side; null when they are not an image. */
    fun decode(
        bytes: ByteArray,
        maxEdge: Int,
    ): Bitmap? = decode(ImageDecoder.createSource(ByteBuffer.wrap(bytes)), maxEdge)

    /** More than this process or the server takes. */
    class TooLarge : Exception("too large to send")

    /** What [image], [file] or [VideoRemux.prepare] hands the SDK: the file to upload and its kind. */
    class Prepared(
        val upload: File,
        val kind: AttachmentKind,
    )

    /** Copies what ATAK passed in to [into]/[name], refusing more than [MAX_SEND_BYTES]. */
    fun copyIn(
        data: ParcelFileDescriptor,
        into: File,
        name: String,
    ): File {
        val file = File(into, name)
        ParcelFileDescriptor.AutoCloseInputStream(data).use { input ->
            file.outputStream().use { output ->
                val buffer = ByteArray(64 * 1024)
                var total = 0L
                while (true) {
                    val read = input.read(buffer)
                    if (read < 0) break
                    total += read
                    if (total > MAX_SEND_BYTES) throw TooLarge()
                    output.write(buffer, 0, read)
                }
            }
        }
        return file
    }

    /**
     * A photo re-encoded for sending: at most [Attachments.SENT_EDGE] on its long side, or [Attachments.ORIGINAL_EDGE]
     * for the original, plus a thumbnail. Null when [source] cannot be decoded as one (not an image, hostile, or too
     * many pixels): the caller refuses it, since the file as it is would carry its metadata.
     */
    fun image(
        source: File,
        original: Boolean,
    ): Prepared? {
        val picture =
            decode(ImageDecoder.createSource(source), if (original) Attachments.ORIGINAL_EDGE else Attachments.SENT_EDGE) ?: return null
        val png = picture.hasAlpha()
        val upload = File(source.parentFile, Attachments.withExtension(source.name, if (png) "png" else "jpg"))
        write(picture, upload, png, if (original) ORIGINAL_QUALITY else SENT_QUALITY)
        val (width, height) = Attachments.fit(picture.width, picture.height, Attachments.THUMB_EDGE)
        val thumb = Bitmap.createScaledBitmap(picture, width, height, true)
        val thumbFile = File(source.parentFile, ".thumbnail.jpg") // a sent name is never hidden (Attachments.safeName)
        write(thumb, thumbFile, false, THUMB_QUALITY)
        val info =
            ImageInfo(
                height = picture.height.toULong(),
                width = picture.width.toULong(),
                mimetype = if (png) PNG else JPEG,
                size = upload.length().toULong(),
                thumbnailInfo = ThumbnailInfo(thumb.height.toULong(), thumb.width.toULong(), JPEG, thumbFile.length().toULong()),
                thumbnailSource = null,
                blurhash = null,
                isAnimated = false,
            )
        if (thumb !== picture) thumb.recycle()
        picture.recycle()
        if (upload != source) source.delete()
        return Prepared(upload, AttachmentKind.Image(info, UploadSource.File(thumbFile.path)))
    }

    /** The first [Attachments.HEAD] bytes of [source], or fewer for a shorter file. */
    fun head(source: File): ByteArray =
        source.inputStream().use { input ->
            val head = ByteArray(Attachments.HEAD)
            var read = 0
            while (read < head.size) {
                val more = input.read(head, read, head.size - read)
                if (more < 0) break
                read += more
            }
            head.copyOf(read)
        }

    /** A file sent as it is: ODMatrix reads nothing in it. A photo or a video is never one; see OpenRoom.sendMedia. */
    fun file(
        source: File,
        mime: String,
    ): Prepared =
        Prepared(
            source,
            AttachmentKind.File(FileInfo(mime.ifEmpty { "application/octet-stream" }, source.length().toULong(), null, null)),
        )

    // ImageDecoder reads the size first, so a huge image is refused before any pixel is decoded, and it turns the
    // picture upright as the camera recorded it, so nothing of the metadata is needed afterwards. Software pixels, so
    // they can be encoded here and cross the binder as plain memory.
    private fun decode(
        source: ImageDecoder.Source,
        maxEdge: Int,
    ): Bitmap? =
        try {
            ImageDecoder.decodeBitmap(
                source,
                object : ImageDecoder.OnHeaderDecodedListener {
                    override fun onHeaderDecoded(
                        decoder: ImageDecoder,
                        info: ImageDecoder.ImageInfo,
                        source: ImageDecoder.Source,
                    ) {
                        require(!Attachments.refused(info.size.width, info.size.height)) { "too many pixels" }
                        val (width, height) = Attachments.fit(info.size.width, info.size.height, maxEdge)
                        decoder.setTargetSize(width, height)
                        decoder.allocator = ImageDecoder.ALLOCATOR_SOFTWARE
                    }
                },
            )
        } catch (_: Exception) {
            null // not an image, or a broken or hostile one
        }

    private fun write(
        bitmap: Bitmap,
        to: File,
        png: Boolean,
        quality: Int,
    ) = to.outputStream().use {
        check(bitmap.compress(if (png) Bitmap.CompressFormat.PNG else Bitmap.CompressFormat.JPEG, quality, it)) { "could not encode" }
    }
}
