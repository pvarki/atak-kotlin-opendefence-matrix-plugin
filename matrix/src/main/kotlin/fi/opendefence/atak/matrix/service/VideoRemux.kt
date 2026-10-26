package fi.opendefence.atak.matrix.service

import android.graphics.Bitmap
import android.media.MediaCodec
import android.media.MediaExtractor
import android.media.MediaFormat
import android.media.MediaMetadataRetriever
import android.media.MediaMuxer
import android.util.Log
import fi.opendefence.atak.matrix.core.Attachments
import fi.opendefence.atak.matrix.core.Videos
import org.matrix.rustcomponents.sdk.AttachmentKind
import org.matrix.rustcomponents.sdk.ThumbnailInfo
import org.matrix.rustcomponents.sdk.UploadSource
import org.matrix.rustcomponents.sdk.VideoInfo
import java.io.File
import java.nio.ByteBuffer
import java.time.Duration

/**
 * A video the user sends (docs/features.md, Video), remuxed: its video track and at most one audio track copied, sample
 * by sample, into a new container that carries none of the original's metadata, where it was recorded included. Nothing
 * is re-encoded. A video that cannot be remuxed is refused, never sent as it is.
 */
internal object VideoRemux {
    private const val MIN_BUFFER = 8 * 1024 * 1024
    private const val THUMB_QUALITY = 75
    private const val JPEG = "image/jpeg"

    /** The remuxed video and its thumbnail, ready to upload; null when it cannot be remuxed. */
    fun prepare(source: File): Media.Prepared? {
        val out = File(source.parentFile, "out").apply { mkdirs() } // the remuxed copy may keep the source's name
        val extractor = MediaExtractor()
        try {
            extractor.setDataSource(source.path)
            val formats = (0 until extractor.trackCount).map { extractor.getTrackFormat(it) }
            val mimes = formats.map { it.getString(MediaFormat.KEY_MIME).orEmpty() }
            val container = Videos.container(mimes) ?: return null
            val upload = File(out, Attachments.withExtension(source.name, container.extension))
            val muxer =
                MediaMuxer(
                    upload.path,
                    if (container == Videos.Container.MP4) {
                        MediaMuxer.OutputFormat.MUXER_OUTPUT_MPEG_4
                    } else {
                        MediaMuxer.OutputFormat.MUXER_OUTPUT_WEBM
                    },
                )
            try {
                val video = mimes.indexOfFirst { it.startsWith("video/") }
                val rotation = formats[video].takeIf { it.containsKey(MediaFormat.KEY_ROTATION) }?.getInteger(MediaFormat.KEY_ROTATION) ?: 0
                muxer.setOrientationHint(Math.floorMod(rotation, 360))
                val tracks = formats.indices.associateWith { muxer.addTrack(formats[it]) }
                tracks.keys.forEach(extractor::selectTrack)
                muxer.start()
                copy(extractor, muxer, tracks, formats)
                muxer.stop()
            } finally {
                muxer.release()
            }
            source.delete()
            return describe(upload, container)
        } catch (e: Exception) {
            Log.w(TAG, "a video could not be remuxed", e)
            return null
        } finally {
            extractor.release()
        }
    }

    private fun copy(
        extractor: MediaExtractor,
        muxer: MediaMuxer,
        tracks: Map<Int, Int>,
        formats: List<MediaFormat>,
    ) {
        val largest =
            formats.maxOf {
                if (it.containsKey(
                        MediaFormat.KEY_MAX_INPUT_SIZE,
                    )
                ) {
                    it.getInteger(MediaFormat.KEY_MAX_INPUT_SIZE)
                } else {
                    0
                }
            }
        val buffer = ByteBuffer.allocate(maxOf(largest, MIN_BUFFER))
        val info = MediaCodec.BufferInfo()
        while (true) {
            val size = extractor.readSampleData(buffer, 0)
            if (size < 0) return
            val key = extractor.sampleFlags and MediaExtractor.SAMPLE_FLAG_SYNC != 0
            info.set(0, size, extractor.sampleTime, if (key) MediaCodec.BUFFER_FLAG_KEY_FRAME else 0)
            muxer.writeSampleData(tracks.getValue(extractor.sampleTrackIndex), buffer, info)
            extractor.advance()
        }
    }

    // The remuxed file read back: its length, its shown size, and a frame for the thumbnail.
    private fun describe(
        upload: File,
        container: Videos.Container,
    ): Media.Prepared {
        val retriever = MediaMetadataRetriever()
        try {
            retriever.setDataSource(upload.path)
            val number = { key: Int -> retriever.extractMetadata(key)?.toIntOrNull() ?: 0 }
            val (width, height) =
                Videos.shown(
                    number(MediaMetadataRetriever.METADATA_KEY_VIDEO_WIDTH),
                    number(MediaMetadataRetriever.METADATA_KEY_VIDEO_HEIGHT),
                    number(MediaMetadataRetriever.METADATA_KEY_VIDEO_ROTATION),
                )
            val (thumbWidth, thumbHeight) = Attachments.fit(width.coerceAtLeast(1), height.coerceAtLeast(1), Attachments.THUMB_EDGE)
            val frame = retriever.getScaledFrameAtTime(0, MediaMetadataRetriever.OPTION_CLOSEST_SYNC, thumbWidth, thumbHeight)
            val thumbFile = File(upload.parentFile, ".thumbnail.jpg")
            val thumbnail =
                frame?.let {
                    thumbFile.outputStream().use { out -> it.compress(Bitmap.CompressFormat.JPEG, THUMB_QUALITY, out) }
                    ThumbnailInfo(it.height.toULong(), it.width.toULong(), JPEG, thumbFile.length().toULong()).also { _ -> it.recycle() }
                }
            val info =
                VideoInfo(
                    duration =
                        Duration.ofMillis(retriever.extractMetadata(MediaMetadataRetriever.METADATA_KEY_DURATION)?.toLongOrNull() ?: 0),
                    height = height.toULong(),
                    width = width.toULong(),
                    mimetype = container.mime,
                    size = upload.length().toULong(),
                    thumbnailInfo = thumbnail,
                    thumbnailSource = null,
                    blurhash = null,
                )
            return Media.Prepared(upload, AttachmentKind.Video(info, thumbnail?.let { UploadSource.File(thumbFile.path) }))
        } finally {
            retriever.release()
        }
    }
}
