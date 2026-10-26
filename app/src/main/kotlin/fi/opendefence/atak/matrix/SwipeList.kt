package fi.opendefence.atak.matrix

import android.content.Context
import android.view.HapticFeedbackConstants
import android.view.MotionEvent
import android.view.View
import android.view.ViewConfiguration
import android.widget.ListView
import kotlin.math.abs

/**
 * The room's messages, with swipe-to-reply (docs/ux.md, principle 4): a message dragged to the right follows the
 * finger, and let go past [REPLY_DP] it becomes the message being answered. Scrolling, taps and long presses stay the
 * list's own; a swipe starts only when the finger moves mostly sideways.
 */
internal class SwipeList(
    context: Context,
) : ListView(context) {
    /** Whether the message at a position can be answered: sent, and not deleted. */
    var canReply: (position: Int) -> Boolean = { false }

    /** Answers the message at a position. */
    var onReply: (position: Int) -> Unit = {}

    private val density = context.resources.displayMetrics.density
    private val slop = ViewConfiguration.get(context).scaledTouchSlop
    private var downX = 0f
    private var downY = 0f
    private var position = INVALID_POSITION
    private var row: View? = null
    private var swiping = false
    private var armed = false

    override fun onInterceptTouchEvent(event: MotionEvent): Boolean {
        when (event.actionMasked) {
            MotionEvent.ACTION_DOWN -> {
                downX = event.x
                downY = event.y
                swiping = false
                position = pointToPosition(event.x.toInt(), event.y.toInt())
            }

            MotionEvent.ACTION_MOVE -> {
                if (startSwipe(event)) return true
            }
        }
        return super.onInterceptTouchEvent(event)
    }

    override fun onTouchEvent(event: MotionEvent): Boolean {
        if (!swiping) {
            if (event.actionMasked != MotionEvent.ACTION_MOVE || !startSwipe(event)) return super.onTouchEvent(event)
            // The list saw the press: let it drop the pressed row and the long press it was timing.
            val cancel = MotionEvent.obtain(event).apply { action = MotionEvent.ACTION_CANCEL }
            super.onTouchEvent(cancel)
            cancel.recycle()
        }
        val dx = (event.x - downX).coerceIn(0f, MAX_DP * density)
        when (event.actionMasked) {
            MotionEvent.ACTION_MOVE -> {
                row?.translationX = dx
                val past = dx >= REPLY_DP * density
                if (past && !armed) row?.performHapticFeedback(HapticFeedbackConstants.CONTEXT_CLICK)
                armed = past
            }

            MotionEvent.ACTION_UP, MotionEvent.ACTION_CANCEL -> {
                if (event.actionMasked == MotionEvent.ACTION_UP) {
                    performClick()
                    if (armed) onReply(position)
                }
                row
                    ?.animate()
                    ?.translationX(0f)
                    ?.setDuration(SETTLE_MS)
                    ?.start()
                row = null
                swiping = false
                armed = false
            }
        }
        return true
    }

    // A swipe for this list: rightwards, mostly sideways, on a message that can be answered.
    private fun startSwipe(event: MotionEvent): Boolean {
        val dx = event.x - downX
        val dy = event.y - downY
        if (dx < slop || abs(dx) < 2 * abs(dy) || position == INVALID_POSITION || !canReply(position)) return false
        swiping = true
        armed = false
        row = getChildAt(position - firstVisiblePosition)
        parent?.requestDisallowInterceptTouchEvent(true)
        return true
    }

    // Swiping is another way to the card's Reply; this keeps the click for accessibility services.
    override fun performClick(): Boolean = super.performClick()

    private companion object {
        const val REPLY_DP = 72
        const val MAX_DP = 96
        const val SETTLE_MS = 150L
    }
}
