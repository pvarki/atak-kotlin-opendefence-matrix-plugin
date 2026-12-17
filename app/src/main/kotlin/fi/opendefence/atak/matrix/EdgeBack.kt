package fi.opendefence.atak.matrix

import android.content.Context
import android.view.MotionEvent
import android.view.View
import android.view.ViewConfiguration
import android.widget.FrameLayout
import kotlin.math.abs

/**
 * Holds a screen, its one child, that goes back with a swipe from its left edge, as on iOS (docs/ux.md, UX-2): the
 * screen follows the finger, and let go past a quarter of its width it slides out and [onBack] runs; short of that it
 * slides home. Only a press that starts within [EDGE_DP] of the left edge and moves mostly rightwards is taken, so a
 * swipe on a message still answers it and the list still scrolls.
 */
internal class EdgeBack(
    context: Context,
) : FrameLayout(context) {
    var onBack: () -> Unit = {}
    private val screen: View get() = getChildAt(0)
    private val density = context.resources.displayMetrics.density
    private val slop = ViewConfiguration.get(context).scaledTouchSlop
    private var downX = 0f
    private var downY = 0f
    private var fromEdge = false
    private var dragging = false

    override fun onInterceptTouchEvent(event: MotionEvent): Boolean {
        when (event.actionMasked) {
            MotionEvent.ACTION_DOWN -> {
                downX = event.x
                downY = event.y
                fromEdge = event.x <= EDGE_DP * density
                dragging = false
            }

            MotionEvent.ACTION_MOVE -> {
                if (starts(event)) dragging = true
            }
        }
        return dragging
    }

    override fun onTouchEvent(event: MotionEvent): Boolean {
        if (!dragging) {
            if (event.actionMasked == MotionEvent.ACTION_DOWN) return fromEdge
            if (event.actionMasked != MotionEvent.ACTION_MOVE || !starts(event)) return false
            dragging = true
        }
        val dx = (event.x - downX).coerceAtLeast(0f)
        when (event.actionMasked) {
            MotionEvent.ACTION_MOVE -> {
                screen.translationX = dx
            }

            MotionEvent.ACTION_UP -> {
                performClick()
                if (dx >= width / 4f) leave() else settle()
                dragging = false
            }

            MotionEvent.ACTION_CANCEL -> {
                settle()
                dragging = false
            }
        }
        return true
    }

    // The swipe for this screen: from the left edge, rightwards past the touch slop, mostly sideways.
    private fun starts(event: MotionEvent): Boolean {
        val dx = event.x - downX
        val dy = event.y - downY
        if (!fromEdge || dx < slop || dx < 2 * abs(dy)) return false
        parent?.requestDisallowInterceptTouchEvent(true)
        return true
    }

    private fun leave() {
        screen
            .animate()
            .translationX(width.toFloat())
            .setDuration(SETTLE_MS)
            .withEndAction(
                object : Runnable {
                    override fun run() {
                        screen.translationX = 0f
                        onBack()
                    }
                },
            ).start()
    }

    private fun settle() {
        screen
            .animate()
            .translationX(0f)
            .setDuration(SETTLE_MS)
            .start()
    }

    // The swipe is another way to the screen's back button, which accessibility services use.
    override fun performClick(): Boolean = super.performClick()

    private companion object {
        const val EDGE_DP = 32
        const val SETTLE_MS = 150L
    }
}
