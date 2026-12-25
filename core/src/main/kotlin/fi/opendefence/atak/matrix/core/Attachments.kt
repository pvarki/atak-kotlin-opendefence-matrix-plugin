package fi.opendefence.atak.matrix.core

import kotlin.math.roundToInt

/**
 * The arithmetic and naming behind images and files (docs/features.md, Images and files; docs/architecture.md), kept
 * here so the media code stays thin.
 */
object Attachments {
    /** The long side of a photo sent as is; "Send original" keeps up to [ORIGINAL_EDGE]. */
    const val SENT_EDGE = 1600
    const val ORIGINAL_EDGE = 4096
    const val THUMB_EDGE = 320

    /** The most photos of one map item that go in one send (docs/features.md, Map items). */
    const val MAX_ITEM_PHOTOS = 10

    /** How many first bytes [photo] and [video] look at. */
    const val HEAD = 16

    // A hostile image can claim any size; this many pixels decode in about 200 MB at most, before sampling.
    private const val MAX_PIXELS = 50_000_000L
    private const val MAX_NAME = 100
    private const val MAX_EXT = 10
    private const val FALLBACK = "file"
    private const val FORBIDDEN = "/\\<>:\"|?*"

    // No GIF (re-encoding flattens the animation) and no TIFF (a GeoTIFF map must go as it is).
    private val photoTypes = setOf("image/jpeg", "image/png", "image/webp", "image/heic", "image/heif", "image/avif")
    private val photoExtensions = setOf("jpg", "jpeg", "png", "webp", "heic", "heif", "avif")
    private val jpeg = byteArrayOf(0xFF.toByte(), 0xD8.toByte(), 0xFF.toByte())
    private val png = byteArrayOf(0x89.toByte(), 0x50, 0x4E, 0x47, 0x0D, 0x0A, 0x1A, 0x0A)
    private val riff = "RIFF".encodeToByteArray()
    private val webp = "WEBP".encodeToByteArray()
    private val ftyp = "ftyp".encodeToByteArray()
    private val matroska = byteArrayOf(0x1A, 0x45, 0xDF.toByte(), 0xA3.toByte())
    private val audioBrands = listOf("M4A ", "M4B ", "M4P ").map { it.encodeToByteArray() }
    private val brands =
        listOf(
            "heic",
            "heix",
            "hevc",
            "hevx",
            "heim",
            "heis",
            "mif1",
            "msf1",
            "avif",
            "avis",
        ).map { it.encodeToByteArray() }

    /** Whether an image claiming [width]×[height] is refused before decoding. */
    fun refused(
        width: Int,
        height: Int,
    ): Boolean = width <= 0 || height <= 0 || width.toLong() * height > MAX_PIXELS

    /** [width]×[height] scaled down to fit [maxEdge] on its long side; never scaled up. */
    fun fit(
        width: Int,
        height: Int,
        maxEdge: Int,
    ): Pair<Int, Int> {
        val long = maxOf(width, height)
        if (long <= maxEdge) return width to height
        val scale = maxEdge.toDouble() / long
        return maxOf(1, (width * scale).roundToInt()) to maxOf(1, (height * scale).roundToInt())
    }

    /**
     * A received file's name, safe to save in ATAK's folder: no folders, no control or direction-changing characters
     * (which can disguise "gpj.exe" as "exe.jpg"), not hidden, and at most [MAX_NAME] characters with its extension.
     */
    fun safeName(name: String): String {
        val clean =
            name
                .substringAfterLast('/')
                .substringAfterLast('\\')
                .filter { !it.isISOControl() && Character.getType(it) != Character.FORMAT.toInt() && it !in FORBIDDEN }
                .trim()
                .trimStart('.')
                .trim()
        if (clean.isEmpty()) return FALLBACK
        if (clean.length <= MAX_NAME) return clean
        val dot = clean.lastIndexOf('.')
        val ext = if (dot > 0 && clean.length - dot - 1 in 1..MAX_EXT) clean.substring(dot) else ""
        return clean.take(MAX_NAME - ext.length).trimEnd() + ext
    }

    /** [name] with its extension replaced by [ext], as a re-encoded image gets. */
    fun withExtension(
        name: String,
        ext: String,
    ): String {
        val dot = name.lastIndexOf('.')
        return (if (dot > 0) name.substring(0, dot) else name.ifEmpty { "image" }) + "." + ext
    }

    /** Whether a file is a photo the Matrix process re-encodes before it goes: by its MIME type, or else by its first bytes. */
    fun photo(
        mime: String,
        head: ByteArray,
    ): Boolean = mime.substringBefore(';').trim().lowercase() in photoTypes || hasPhotoMagic(head)

    /**
     * Whether a file name says photo, for the files ATAK keeps with a map item: its extension, any case. The Matrix
     * process still decides by decoding, and refuses what it cannot re-encode.
     */
    fun photoName(name: String): Boolean {
        val dot = name.lastIndexOf('.')
        return dot > 0 && name.substring(dot + 1).lowercase() in photoExtensions
    }

    /**
     * Whether a file is a video the Matrix process remuxes before it goes: by its MIME type, or else by its first bytes,
     * an ISO media file whose brand is not a photo's or an audio file's (MP4, QuickTime, 3GP) or a Matroska or WebM
     * file. A file that says it is audio goes as a file: the remux takes only files with a video track.
     */
    fun video(
        mime: String,
        head: ByteArray,
    ): Boolean {
        val type = mime.trim().lowercase()
        if (type.startsWith("audio/")) return false
        return type.startsWith("video/") ||
            startsAt(head, 0, matroska) ||
            // A brand the head is too short to hold counts as not a photo's: the remux refuses what is not a video.
            (startsAt(head, 4, ftyp) && (brands + audioBrands).none { startsAt(head, 8, it) })
    }

    private fun hasPhotoMagic(head: ByteArray): Boolean =
        startsAt(head, 0, jpeg) ||
            startsAt(head, 0, png) ||
            (startsAt(head, 0, riff) && startsAt(head, 8, webp)) ||
            (startsAt(head, 4, ftyp) && brands.any { startsAt(head, 8, it) })

    private fun startsAt(
        bytes: ByteArray,
        offset: Int,
        prefix: ByteArray,
    ): Boolean = bytes.size >= offset + prefix.size && prefix.indices.all { bytes[offset + it] == prefix[it] }
}
