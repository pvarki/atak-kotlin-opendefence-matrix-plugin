package fi.opendefence.atak.matrix.core

import kotlin.math.roundToInt

/** The arithmetic and naming behind images and files (PLAN.md §5, S6), kept here so the media code stays thin. */
object Attachments {
    /** The long side of a photo sent as is; "Send original" keeps up to [ORIGINAL_EDGE]. */
    const val SENT_EDGE = 1600
    const val ORIGINAL_EDGE = 4096
    const val THUMB_EDGE = 320

    // A hostile image can claim any size; this many pixels decode in about 200 MB at most, before sampling.
    private const val MAX_PIXELS = 50_000_000L
    private const val MAX_NAME = 100
    private const val MAX_EXT = 10
    private const val FALLBACK = "file"
    private const val FORBIDDEN = "/\\<>:\"|?*"

    /** Whether an image claiming [width]×[height] is refused before decoding. */
    fun refused(
        width: Int,
        height: Int,
    ): Boolean = width <= 0 || height <= 0 || width.toLong() * height > MAX_PIXELS

    /** The largest power-of-two sample size that still decodes the long side to at least [maxEdge]. */
    fun sampleSize(
        width: Int,
        height: Int,
        maxEdge: Int,
    ): Int {
        val long = maxOf(width, height)
        var sample = 1
        while (long / (sample * 2) >= maxEdge) sample *= 2
        return sample
    }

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
}
