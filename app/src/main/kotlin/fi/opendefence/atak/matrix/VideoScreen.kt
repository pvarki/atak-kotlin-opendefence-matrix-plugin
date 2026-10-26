package fi.opendefence.atak.matrix

import android.content.Context
import android.graphics.SurfaceTexture
import android.media.AudioAttributes
import android.media.MediaPlayer
import android.os.Handler
import android.os.Looper
import android.text.format.DateFormat
import android.view.Gravity
import android.view.Surface
import android.view.TextureView
import android.view.View
import android.widget.FrameLayout
import android.widget.LinearLayout
import android.widget.SeekBar
import android.widget.TextView
import com.atak.plugins.impl.PluginLayoutInflater
import fi.opendefence.atak.matrix.core.Voice
import fi.opendefence.atak.matrix.ipc.MessageItem
import java.util.Date

/**
 * A received video at full height (docs/features.md, Video, docs/ux.md UX-12), laid out as a photo is. The Matrix
 * process decrypts it and hands over a descriptor; Android's sandboxed media processes parse and decode it, and this
 * process only shows the frames. A tap plays or pauses; it stops when the screen closes or the pane goes away.
 */
internal class VideoScreen(
    private val context: Context,
    private val link: MatrixLink,
    close: () -> Unit,
    reply: (MessageItem) -> Unit,
) {
    val view: View =
        PluginLayoutInflater
            .inflate(context, R.layout.image, null)
            .apply { setBackgroundColor(context.getColor(R.color.pane)) }
    private val frame: FrameLayout = view.findViewById(R.id.image_frame)
    private val status: TextView = view.findViewById(R.id.image_status)
    private val sender: TextView = view.findViewById(R.id.image_sender)
    private val where: TextView = view.findViewById(R.id.image_where)
    private val caption: TextView = view.findViewById(R.id.image_caption)
    private val picture = TextureView(context)
    private val seek = SeekBar(context)
    private val time = TextView(context)
    private val main = Handler(Looper.getMainLooper())
    private var player: MediaPlayer? = null
    private var shown: MessageItem? = null
    private var surface: Surface? = null
    private var videoWidth = 0
    private var videoHeight = 0

    private val tick =
        object : Runnable {
            override fun run() {
                val playing = player ?: return
                seek.progress = playing.currentPosition
                time.text =
                    context.getString(R.string.video_time, Voice.clock(playing.currentPosition.toLong()), Voice.clock(seek.max.toLong()))
                main.postDelayed(this, TICK_MS)
            }
        }

    init {
        view.findViewById<View>(R.id.image_close).setOnClickListener(
            object : View.OnClickListener {
                override fun onClick(v: View) = close()
            },
        )
        view.findViewById<View>(R.id.image_reply).setOnClickListener(
            object : View.OnClickListener {
                override fun onClick(v: View) {
                    shown?.let(reply)
                }
            },
        )
        frame.addView(picture, 0, FrameLayout.LayoutParams(MATCH, MATCH, Gravity.CENTER))
        val bar =
            LinearLayout(context).apply {
                orientation = LinearLayout.HORIZONTAL
                gravity = Gravity.CENTER_VERTICAL
                setBackgroundColor(context.getColor(R.color.pane))
                addView(seek, LinearLayout.LayoutParams(0, WRAP, 1f))
                addView(time.apply { setTextColor(context.getColor(R.color.muted)) }, LinearLayout.LayoutParams(WRAP, WRAP))
                setPadding(0, 0, (16 * context.resources.displayMetrics.density).toInt(), 0)
            }
        frame.addView(bar, FrameLayout.LayoutParams(MATCH, WRAP, Gravity.BOTTOM))
        picture.surfaceTextureListener =
            object : TextureView.SurfaceTextureListener {
                override fun onSurfaceTextureAvailable(
                    texture: SurfaceTexture,
                    width: Int,
                    height: Int,
                ) {
                    surface = Surface(texture).also { player?.setSurface(it) }
                }

                override fun onSurfaceTextureSizeChanged(
                    texture: SurfaceTexture,
                    width: Int,
                    height: Int,
                ) = fit()

                override fun onSurfaceTextureDestroyed(texture: SurfaceTexture): Boolean {
                    player?.setSurface(null)
                    surface?.release()
                    surface = null
                    return true
                }

                override fun onSurfaceTextureUpdated(texture: SurfaceTexture) = Unit
            }
        picture.setOnClickListener(
            object : View.OnClickListener {
                override fun onClick(v: View) = toggle()
            },
        )
        seek.setOnSeekBarChangeListener(
            object : SeekBar.OnSeekBarChangeListener {
                override fun onProgressChanged(
                    bar: SeekBar,
                    progress: Int,
                    fromUser: Boolean,
                ) {
                    if (fromUser) player?.seekTo(progress)
                }

                override fun onStartTrackingTouch(bar: SeekBar) = Unit

                override fun onStopTrackingTouch(bar: SeekBar) = Unit
            },
        )
        // The pane closed or went away by any route: the sound stops with it.
        view.addOnAttachStateChangeListener(
            object : View.OnAttachStateChangeListener {
                override fun onViewAttachedToWindow(v: View) = Unit

                override fun onViewDetachedFromWindow(v: View) = stop()
            },
        )
    }

    fun show(
        item: MessageItem,
        room: String,
    ) {
        stop()
        shown = item
        sender.text = item.senderName
        where.text = context.getString(R.string.image_where, room, DateFormat.getTimeFormat(context).format(Date(item.time)))
        caption.text = item.body
        caption.visibility = if (item.body.isNullOrEmpty()) View.GONE else View.VISIBLE
        picture.contentDescription = context.getString(R.string.video_from, item.senderName)
        seek.progress = 0
        time.text = Voice.clock(item.duration)
        status.setText(R.string.video_loading)
        status.visibility = View.VISIBLE
        link.file(item.id) { content ->
            if (shown !== item) return@file content?.close() ?: Unit
            if (content == null) return@file failed()
            val made = MediaPlayer()
            try {
                made.setAudioAttributes(AudioAttributes.Builder().setUsage(AudioAttributes.USAGE_MEDIA).build())
                made.setDataSource(content.fileDescriptor)
            } catch (_: Exception) {
                made.release()
                return@file failed()
            } finally {
                content.close() // MediaPlayer keeps its own copy of the descriptor
            }
            made.setOnPreparedListener(
                object : MediaPlayer.OnPreparedListener {
                    override fun onPrepared(mp: MediaPlayer) {
                        status.visibility = View.GONE
                        videoWidth = mp.videoWidth
                        videoHeight = mp.videoHeight
                        fit()
                        seek.max = mp.duration.coerceAtLeast(0)
                        mp.start()
                        main.post(tick)
                    }
                },
            )
            made.setOnVideoSizeChangedListener(
                object : MediaPlayer.OnVideoSizeChangedListener {
                    override fun onVideoSizeChanged(
                        mp: MediaPlayer,
                        width: Int,
                        height: Int,
                    ) {
                        videoWidth = width
                        videoHeight = height
                        fit()
                    }
                },
            )
            made.setOnErrorListener(
                object : MediaPlayer.OnErrorListener {
                    override fun onError(
                        mp: MediaPlayer,
                        what: Int,
                        extra: Int,
                    ): Boolean {
                        failed()
                        return true
                    }
                },
            )
            surface?.let(made::setSurface)
            player = made
            made.prepareAsync()
        }
    }

    /** Stops the video and lets it go. */
    fun clear() {
        stop()
        shown = null
    }

    private fun toggle() {
        val playing = player ?: return
        if (playing.isPlaying) {
            playing.pause()
        } else {
            playing.start()
            main.removeCallbacks(tick)
            main.post(tick)
        }
    }

    private fun stop() {
        main.removeCallbacks(tick)
        player?.release()
        player = null
    }

    private fun failed() {
        stop()
        status.setText(R.string.video_failed)
        status.visibility = View.VISIBLE
    }

    // The video's shape, as large as the frame allows.
    private fun fit() {
        val w = frame.width
        val h = frame.height
        if (videoWidth <= 0 || videoHeight <= 0 || w <= 0 || h <= 0) return
        val scale = minOf(w.toFloat() / videoWidth, h.toFloat() / videoHeight)
        picture.layoutParams =
            FrameLayout.LayoutParams((videoWidth * scale).toInt(), (videoHeight * scale).toInt(), Gravity.CENTER)
    }

    private companion object {
        const val MATCH = FrameLayout.LayoutParams.MATCH_PARENT
        const val WRAP = FrameLayout.LayoutParams.WRAP_CONTENT
        const val TICK_MS = 250L
    }
}
