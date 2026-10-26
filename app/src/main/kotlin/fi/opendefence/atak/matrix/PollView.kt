package fi.opendefence.atak.matrix

import android.content.Context
import android.graphics.Typeface
import android.graphics.drawable.ClipDrawable
import android.graphics.drawable.ColorDrawable
import android.graphics.drawable.LayerDrawable
import android.view.Gravity
import android.view.View
import android.widget.LinearLayout
import android.widget.TextView
import fi.opendefence.atak.matrix.core.Polls
import fi.opendefence.atak.matrix.ipc.MessageItem

/**
 * A poll in its message bubble (docs/features.md, Polls, docs/ux.md UX-11): the question, each answer with its share of
 * the votes as a bar behind it and its count, the user's choice marked, and the total. [Polls] counts; a tap on an
 * answer votes.
 */
internal object PollView {
    private const val LEVELS = 10_000

    fun fill(
        context: Context,
        into: LinearLayout,
        item: MessageItem,
        me: String,
        width: Int,
        vote: (answerIds: List<String>) -> Unit,
    ) {
        into.removeAllViews()
        val dp = context.resources.displayMetrics.density
        val voters = item.pollVoters.orEmpty()
        val choices = item.pollChoices.orEmpty()
        val votes =
            voters.indices
                .flatMap { i ->
                    choices
                        .getOrNull(i)
                        .orEmpty()
                        .split(' ')
                        .filter { it.isNotEmpty() }
                        .map { it to voters[i] }
                }.groupBy({ it.first }, { it.second })
        val ids = item.pollAnswerIds.orEmpty()
        val answers =
            ids.mapIndexed { i, id ->
                id to
                    item.pollAnswers
                        .orEmpty()
                        .getOrNull(i)
                        .orEmpty()
            }
        val lines = Polls.lines(answers, votes, me, item.pollMax, item.pollDisclosed, item.pollEnded)
        val total = Polls.voters(votes, ids.toSet(), item.pollDisclosed, item.pollEnded)
        val mine = lines.filter { it.mine }.map { it.id }
        into.addView(text(context, item.body.orEmpty(), 15f, bold = true))
        lines.forEach { line ->
            val count = line.count
            val share = if (total == null || total == 0 || count == null) 0 else count * LEVELS / total
            val bar =
                LayerDrawable(
                    arrayOf(
                        ColorDrawable(context.getColor(R.color.field)),
                        ClipDrawable(
                            ColorDrawable(context.getColor(if (line.mine || line.winning) R.color.accent_dim else R.color.chip)),
                            Gravity.START,
                            ClipDrawable.HORIZONTAL,
                        ).apply { level = share },
                    ),
                )
            val label = (if (line.mine) "✓ " else "") + line.text + (count?.let { "  ·  $it" } ?: "")
            into.addView(
                text(context, label, 14f, bold = line.winning).apply {
                    background = bar
                    minWidth = width
                    minHeight = (40 * dp).toInt()
                    gravity = Gravity.CENTER_VERTICAL
                    setPadding((10 * dp).toInt(), (6 * dp).toInt(), (10 * dp).toInt(), (6 * dp).toInt())
                    layoutParams =
                        LinearLayout.LayoutParams(LinearLayout.LayoutParams.MATCH_PARENT, LinearLayout.LayoutParams.WRAP_CONTENT).apply {
                            topMargin = (6 * dp).toInt()
                        }
                    val next = Polls.vote(mine, line.id, item.pollMax, item.pollEnded)
                    if (next != null) {
                        setOnClickListener(
                            object : View.OnClickListener {
                                override fun onClick(v: View) = vote(next)
                            },
                        )
                    } else {
                        setOnClickListener(null)
                        isClickable = false
                    }
                },
            )
        }
        val summary =
            when {
                item.pollEnded -> context.resources.getQuantityString(R.plurals.poll_final, total ?: 0, total ?: 0)
                total == null -> context.getString(R.string.poll_undisclosed)
                else -> context.resources.getQuantityString(R.plurals.poll_votes, total, total)
            }
        into.addView(text(context, summary, 12f, bold = false, muted = true).apply { setPadding(0, (6 * dp).toInt(), 0, 0) })
    }

    private fun text(
        context: Context,
        value: String,
        size: Float,
        bold: Boolean,
        muted: Boolean = false,
    ) = TextView(context).apply {
        text = value
        textSize = size
        setTextColor(context.getColor(if (muted) R.color.muted else R.color.text))
        if (bold) setTypeface(null, Typeface.BOLD)
    }
}
