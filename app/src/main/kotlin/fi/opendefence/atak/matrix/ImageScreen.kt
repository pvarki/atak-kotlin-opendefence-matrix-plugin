package fi.opendefence.atak.matrix

import android.content.Context
import android.graphics.Matrix
import android.os.Handler
import android.os.Looper
import android.text.format.DateFormat
import android.view.GestureDetector
import android.view.MotionEvent
import android.view.ScaleGestureDetector
import android.view.View
import android.widget.FrameLayout
import android.widget.ImageView
import android.widget.TextView
import com.atak.plugins.impl.PluginLayoutInflater
import fi.opendefence.atak.matrix.ipc.MessageItem
import java.util.Date

/**
 * A photo at full height (docs/features.md, Images and files; docs/ux.md, UX-2). The picture arrives decoded from the
 * Matrix process, at most [MAX_EDGE] on its long side (docs/architecture.md). Pinch to zoom, drag to look around,
 * double tap to fit.
 */
internal class ImageScreen(
    private val context: Context,
    private val link: MatrixLink,
    close: () -> Unit,
    reply: (MessageItem) -> Unit,
) {
    // The pane's colour is set here, as on the chat pane: on the layout's root, lint counts it as overdraw.
    val view: View =
        PluginLayoutInflater
            .inflate(
                context,
                R.layout.image,
                null,
            ).apply { setBackgroundColor(context.getColor(R.color.pane)) }
    private val picture = ZoomView(context)
    private val status: TextView = view.findViewById(R.id.image_status)
    private val sender: TextView = view.findViewById(R.id.image_sender)
    private val where: TextView = view.findViewById(R.id.image_where)
    private val caption: TextView = view.findViewById(R.id.image_caption)
    private var shown: MessageItem? = null

    init {
        onClick(view.findViewById(R.id.image_close)) { close() }
        onClick(view.findViewById(R.id.image_reply)) { shown?.let(reply) }
        view.findViewById<FrameLayout>(R.id.image_frame).addView(picture, 0)
    }

    fun show(
        item: MessageItem,
        room: String,
    ) {
        shown = item
        sender.text = item.senderName
        where.text = context.getString(R.string.image_where, room, DateFormat.getTimeFormat(context).format(Date(item.time)))
        caption.text = item.body
        caption.visibility = if (item.body.isNullOrEmpty()) View.GONE else View.VISIBLE
        picture.setImageDrawable(null)
        picture.contentDescription = context.getString(R.string.image_from, item.senderName)
        status.visibility = View.GONE
        link.image(item.id, MAX_EDGE) { bitmap ->
            if (shown !== item) return@image
            if (bitmap == null) {
                status.setText(R.string.image_failed)
                status.visibility = View.VISIBLE
                return@image
            }
            picture.setImageBitmap(bitmap)
            picture.post(
                object : Runnable {
                    override fun run() = picture.fit()
                },
            )
        }
    }

    /** Lets the full-size picture go. */
    fun clear() {
        shown = null
        picture.setImageDrawable(null)
    }

    private fun onClick(
        target: View,
        then: () -> Unit,
    ) = target.setOnClickListener(
        object : View.OnClickListener {
            override fun onClick(v: View) = then()
        },
    )

    // An ImageView that zooms and pans through its matrix, between fitting the view and MAX_ZOOM times that.
    private class ZoomView(
        context: Context,
    ) : ImageView(context) {
        private val transform = Matrix()
        private val values = FloatArray(9)
        private var fitted = 1f

        // ATAK builds plugins at start on its scanner thread, which has no looper: the detectors take the UI thread's.
        private val main = Handler(Looper.getMainLooper())

        private val scaler =
            ScaleGestureDetector(
                context,
                object : ScaleGestureDetector.SimpleOnScaleGestureListener() {
                    override fun onScale(detector: ScaleGestureDetector): Boolean {
                        transform.getValues(values)
                        val now = values[Matrix.MSCALE_X]
                        val factor = detector.scaleFactor.coerceIn(fitted / now, fitted * MAX_ZOOM / now)
                        transform.postScale(factor, factor, detector.focusX, detector.focusY)
                        bound()
                        return true
                    }
                },
                main,
            )

        private val gestures =
            GestureDetector(
                context,
                object : GestureDetector.SimpleOnGestureListener() {
                    override fun onScroll(
                        e1: MotionEvent?,
                        e2: MotionEvent,
                        distanceX: Float,
                        distanceY: Float,
                    ): Boolean {
                        transform.postTranslate(-distanceX, -distanceY)
                        bound()
                        return true
                    }

                    override fun onDoubleTap(e: MotionEvent): Boolean {
                        fit()
                        return true
                    }
                },
                main,
            )

        fun fit() {
            val picture = drawable ?: return
            val across = width.toFloat()
            val down = height.toFloat()
            if (across == 0f || down == 0f || picture.intrinsicWidth <= 0 || picture.intrinsicHeight <= 0) return
            fitted = minOf(across / picture.intrinsicWidth, down / picture.intrinsicHeight)
            transform.setScale(fitted, fitted)
            transform.postTranslate((across - picture.intrinsicWidth * fitted) / 2, (down - picture.intrinsicHeight * fitted) / 2)
            imageMatrix = transform
        }

        // Keeps the picture on screen: centred where it is smaller than the view, its edges held where it is larger.
        private fun bound() {
            val picture = drawable ?: return
            transform.getValues(values)
            val scale = values[Matrix.MSCALE_X]
            transform.postTranslate(
                shift(values[Matrix.MTRANS_X], picture.intrinsicWidth * scale, width.toFloat()),
                shift(values[Matrix.MTRANS_Y], picture.intrinsicHeight * scale, height.toFloat()),
            )
            imageMatrix = transform
        }

        private fun shift(
            at: Float,
            size: Float,
            view: Float,
        ): Float =
            when {
                size <= view -> (view - size) / 2 - at
                at > 0 -> -at
                at + size < view -> view - size - at
                else -> 0f
            }

        init {
            scaleType = ScaleType.MATRIX
        }

        override fun onTouchEvent(event: MotionEvent): Boolean {
            scaler.onTouchEvent(event)
            gestures.onTouchEvent(event)
            if (event.actionMasked == MotionEvent.ACTION_UP) performClick()
            return true
        }

        // Taps do nothing more than any view's; this keeps the click for accessibility services.
        override fun performClick(): Boolean = super.performClick()
    }

    private companion object {
        const val MAX_EDGE = 1280
        const val MAX_ZOOM = 8f
    }
}
