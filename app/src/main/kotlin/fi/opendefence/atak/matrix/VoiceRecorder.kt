package fi.opendefence.atak.matrix

import android.media.MediaRecorder
import android.os.Build
import android.os.Handler
import android.os.Looper
import android.os.SystemClock
import com.atakmap.android.maps.MapView
import fi.opendefence.atak.matrix.core.Voice
import java.io.File

/**
 * Records a voice message while the button is held (docs/ux.md, UX-4; docs/architecture.md). It runs in ATAK's process
 * with ATAK's microphone permission, so there is no new prompt, and Android shows its microphone indicator meanwhile
 * (docs/security.md, attack 6). The take stays in ATAK's private cache until it is sent or dropped.
 */
internal class VoiceRecorder(
    private val tick: (elapsedMs: Long) -> Unit,
) {
    /** A finished recording: its file, type, length, and loudness bars for the waveform. */
    class Take(
        val file: File,
        val mime: String,
        val durationMs: Long,
        val waveform: FloatArray,
    )

    private val main = Handler(Looper.getMainLooper())
    private val levels = ArrayList<Float>()
    private var recorder: MediaRecorder? = null
    private var file: File? = null
    private var started = 0L

    private val sample =
        object : Runnable {
            override fun run() {
                val running = recorder ?: return
                levels += running.maxAmplitude / LOUDEST
                tick(SystemClock.elapsedRealtime() - started)
                main.postDelayed(this, SAMPLE_MS)
            }
        }

    /** Starts recording; false when the microphone cannot be had, as when ATAK lacks the permission. */
    fun start(): Boolean {
        cancel()
        val atak = MapView.getMapView()?.context ?: return false
        val dir = File(atak.cacheDir, DIR).apply { mkdirs() }
        dir.listFiles()?.forEach { it.delete() } // a take left by a crash
        val target = File(dir, "voice-${System.currentTimeMillis()}.$EXT")
        val made = if (Build.VERSION.SDK_INT >= 31) MediaRecorder(atak) else legacyRecorder()
        try {
            made.setAudioSource(MediaRecorder.AudioSource.MIC)
            // Opus in Ogg as Element X records; Android 9 has no Opus encoder, so AAC there.
            if (OPUS) {
                made.setOutputFormat(MediaRecorder.OutputFormat.OGG)
                made.setAudioEncoder(MediaRecorder.AudioEncoder.OPUS)
            } else {
                made.setOutputFormat(MediaRecorder.OutputFormat.MPEG_4)
                made.setAudioEncoder(MediaRecorder.AudioEncoder.AAC)
            }
            made.setAudioChannels(1)
            made.setAudioSamplingRate(SAMPLE_RATE)
            made.setAudioEncodingBitRate(BIT_RATE)
            made.setOutputFile(target.path)
            made.prepare()
            made.start()
        } catch (_: Exception) {
            made.release()
            target.delete()
            return false
        }
        recorder = made
        file = target
        levels.clear()
        started = SystemClock.elapsedRealtime()
        main.post(sample)
        return true
    }

    /** Stops; the take, or null when the press was too short to be a message or nothing was recorded. */
    fun stop(): Take? {
        val running = recorder ?: return null
        val target = file ?: return null
        val length = SystemClock.elapsedRealtime() - started
        val stopped = finish(running)
        if (!stopped || length < Voice.MIN_MS || target.length() == 0L) {
            target.delete()
            return null
        }
        return Take(target, if (OPUS) "audio/ogg" else "audio/mp4", length, Voice.waveform(levels, BARS).toFloatArray())
    }

    fun cancel() {
        val running = recorder ?: return
        finish(running)
        file?.delete()
    }

    // MediaRecorder throws on stop when it has recorded nothing yet.
    private fun finish(running: MediaRecorder): Boolean {
        main.removeCallbacks(sample)
        recorder = null
        val stopped = runCatching { running.stop() }.isSuccess
        running.release()
        return stopped
    }

    @Suppress("DEPRECATION") // the Android 9 to 11 constructor
    private fun legacyRecorder() = MediaRecorder()

    private companion object {
        const val DIR = "odmatrix-voice"
        val OPUS = Build.VERSION.SDK_INT >= 29
        val EXT = if (OPUS) "ogg" else "m4a"
        const val SAMPLE_RATE = 48_000
        const val BIT_RATE = 24_000
        const val SAMPLE_MS = 100L
        const val LOUDEST = 32_767f
        const val BARS = 100
    }
}
