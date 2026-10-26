package fi.opendefence.atak.matrix.service

import android.app.Activity
import android.content.res.ColorStateList
import android.graphics.Color
import android.os.Bundle
import android.view.Gravity
import android.view.View
import android.widget.Button
import android.widget.LinearLayout
import android.widget.TextView

/**
 * The ring on a locked or sleeping phone (docs/features.md, Calls, docs/ux.md UX-10): who calls, Answer and Decline. It
 * runs in the Matrix process, is not exported, and opens only from the ring notification. It never answers by itself,
 * and it closes when the ring stops.
 */
class RingActivity : Activity() {
    private var roomId = ""

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        setShowWhenLocked(true)
        setTurnScreenOn(true)
        Ringer.init(this)
        roomId = intent.getStringExtra(Ringer.ROOM).orEmpty()
        val ring = Ringer.ring(roomId) ?: return finish()
        val pad = (24 * resources.displayMetrics.density).toInt()
        val column =
            LinearLayout(this).apply {
                orientation = LinearLayout.VERTICAL
                gravity = Gravity.CENTER
                setPadding(pad, pad, pad, pad)
            }
        column.addView(label(ring.caller, 28f))
        column.addView(label(getString(if (ring.video) R.string.matrix_ring_video else R.string.matrix_ring_voice), 18f))
        column.addView(
            button(R.string.matrix_ring_answer, ANSWER) {
                startActivity(Ringer.answerIntent(ring))
                Ringer.answered(roomId)
                finish()
            },
        )
        column.addView(
            button(R.string.matrix_ring_decline, DECLINE) {
                Ringer.decline(roomId)
                finish()
            },
        )
        setContentView(column)
    }

    override fun onResume() {
        super.onResume()
        Ringer.onChange = { runOnUiThread { if (Ringer.ring(roomId) == null) finish() } }
        if (Ringer.ring(roomId) == null) finish()
    }

    override fun onPause() {
        Ringer.onChange = null
        super.onPause()
    }

    private fun label(
        value: String,
        size: Float,
    ) = TextView(this).apply {
        text = value
        textSize = size
        gravity = Gravity.CENTER
    }

    private fun button(
        label: Int,
        colour: Int,
        action: () -> Unit,
    ) = Button(this).apply {
        setText(label)
        setTextColor(Color.WHITE)
        backgroundTintList = ColorStateList.valueOf(colour)
        minHeight = (56 * resources.displayMetrics.density).toInt()
        setOnClickListener(
            object : View.OnClickListener {
                override fun onClick(v: View) = action()
            },
        )
    }

    private companion object {
        const val ANSWER = 0xFF2E7D32.toInt()
        const val DECLINE = 0xFFC62828.toInt()
    }
}
