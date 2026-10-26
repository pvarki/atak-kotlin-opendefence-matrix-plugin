package fi.opendefence.atak.matrix.core

/**
 * Sending a video (docs/features.md, Video): it is remuxed into a new container, which carries none of the original's
 * metadata, where it was recorded included. These rules pick the container from the tracks, and the size it shows at.
 */
object Videos {
    enum class Container(
        val mime: String,
        val extension: String,
    ) {
        MP4("video/mp4", "mp4"),
        WEBM("video/webm", "webm"),
    }

    // What Android's muxer writes into each container, by the tracks' MIME types.
    private val mp4 = setOf("video/avc", "video/hevc", "video/mp4v-es", "video/3gpp", "audio/mp4a-latm", "audio/3gpp", "audio/amr-wb")
    private val webm = setOf("video/x-vnd.on2.vp8", "video/x-vnd.on2.vp9", "audio/opus", "audio/vorbis")

    /**
     * The container for these tracks: exactly one video track, at most one audio track, all of one container's kinds.
     */
    fun container(tracks: List<String>): Container? {
        if (tracks.count { it.startsWith("video/") } != 1 || tracks.count { it.startsWith("audio/") } > 1) return null
        if (tracks.any { !it.startsWith("video/") && !it.startsWith("audio/") }) return null
        return when {
            tracks.all { it in mp4 } -> Container.MP4
            tracks.all { it in webm } -> Container.WEBM
            else -> null
        }
    }

    /** The size a video shows at: its frame turned by its rotation. */
    fun shown(
        width: Int,
        height: Int,
        rotation: Int,
    ): Pair<Int, Int> = if (Math.floorMod(rotation, 180) == 90) height to width else width to height
}
