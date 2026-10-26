package fi.opendefence.atak.matrix

import android.content.Context
import android.media.MediaPlayer
import android.os.Handler
import android.os.Looper
import android.widget.Toast
import fi.opendefence.atak.matrix.ipc.MessageItem

/**
 * Plays one voice message at a time (docs/architecture.md): the Matrix process decrypts it and hands over a descriptor,
 * and Android's sandboxed media service parses it, not ATAK. [changed] redraws the rows while it plays.
 */
internal class VoicePlayer(
    private val context: Context,
    private val link: MatrixLink,
    private val changed: () -> Unit,
) {
    private val main = Handler(Looper.getMainLooper())
    private var player: MediaPlayer? = null

    /** The message playing, or being fetched to play. */
    var playing: String? = null
        private set

    // ponytail: every visible row redraws four times a second while a message plays; redraw one row if that shows
    private val tick =
        object : Runnable {
            override fun run() {
                changed()
                if (player != null) main.postDelayed(this, TICK_MS)
            }
        }

    fun toggle(item: MessageItem) {
        val wanted = item.id
        if (playing == wanted) return stop()
        stop()
        playing = wanted
        changed()
        link.file(wanted) { content ->
            if (playing != wanted) return@file content?.close() ?: Unit
            if (content == null) return@file failed()
            val made = MediaPlayer()
            try {
                made.setDataSource(content.fileDescriptor)
                made.prepare()
            } catch (_: Exception) {
                made.release()
                return@file failed()
            } finally {
                content.close() // MediaPlayer keeps its own copy of the descriptor
            }
            made.setOnCompletionListener(
                object : MediaPlayer.OnCompletionListener {
                    override fun onCompletion(mp: MediaPlayer) = stop()
                },
            )
            made.start()
            player = made
            main.post(tick)
        }
    }

    /** How far [itemId] has played, from 0 to 1. */
    fun progress(itemId: String): Float {
        val running = player?.takeIf { playing == itemId } ?: return 0f
        return if (running.duration > 0) running.currentPosition.toFloat() / running.duration else 0f
    }

    /** Where [itemId] is, in milliseconds, or -1 when it is not playing. */
    fun position(itemId: String): Long = player?.takeIf { playing == itemId }?.currentPosition?.toLong() ?: -1

    fun stop() {
        main.removeCallbacks(tick)
        player?.release()
        player = null
        if (playing == null) return
        playing = null
        changed()
    }

    private fun failed() {
        stop()
        Toast.makeText(context, R.string.voice_failed, Toast.LENGTH_LONG).show()
    }

    private companion object {
        const val TICK_MS = 250L
    }
}
