package fi.opendefence.atak.matrix.core

/**
 * Polls (docs/features.md, Polls; MSC3381): what a poll shows, and what a tap on an answer sends. Votes arrive
 * untrusted: only a listed answer counts, and each person's choices count once, up to the poll's limit.
 */
object Polls {
    const val MAX_TEXT = 340
    const val MIN_ANSWERS = 2
    const val MAX_ANSWERS = 20

    /** One answer as the pane shows it. [count] is null while an undisclosed poll is still open. */
    data class Line(
        val id: String,
        val text: String,
        val count: Int?,
        val mine: Boolean,
        val winning: Boolean,
    )

    /**
     * The answers of a poll: [votes] maps answer ids to the people who chose them; [maxSelections] is the poll's
     * limit; [disclosed] whether results show before the end.
     */
    fun lines(
        answers: List<Pair<String, String>>,
        votes: Map<String, List<String>>,
        me: String,
        maxSelections: Int,
        disclosed: Boolean,
        ended: Boolean,
    ): List<Line> {
        val ids = answers.map { it.first }.toSet()
        val limit = maxSelections.coerceAtLeast(1)
        // Each person's first `limit` choices among the listed answers.
        val chosen =
            votes
                .flatMap { (answer, people) -> people.distinct().map { it to answer } }
                .filter { it.second in ids }
                .groupBy({ it.first }, { it.second })
                .mapValues { (_, theirs) -> theirs.distinct().take(limit) }
        val counts =
            chosen.values
                .flatten()
                .groupingBy { it }
                .eachCount()
        val shown = disclosed || ended
        val top = counts.values.maxOrNull() ?: 0
        return answers.map { (id, text) ->
            val count = counts[id] ?: 0
            Line(
                id = id,
                text = CotRules.line(text).take(MAX_TEXT),
                count = if (shown) count else null,
                mine = id in chosen[me].orEmpty(),
                winning = ended && top > 0 && count == top,
            )
        }
    }

    /** How many people voted; null while an undisclosed poll is still open. */
    fun voters(
        votes: Map<String, List<String>>,
        answerIds: Set<String>,
        disclosed: Boolean,
        ended: Boolean,
    ): Int? =
        if (!disclosed && !ended) {
            null
        } else {
            votes
                .filterKeys { it in answerIds }
                .values
                .flatten()
                .toSet()
                .size
        }

    /** The user's choices after tapping [tapped]; null when the poll takes no vote now. */
    fun vote(
        mine: List<String>,
        tapped: String,
        maxSelections: Int,
        ended: Boolean,
    ): List<String>? {
        if (ended) return null
        val limit = maxSelections.coerceAtLeast(1)
        return when {
            limit == 1 -> if (mine == listOf(tapped)) null else listOf(tapped)
            tapped in mine -> mine - tapped
            mine.size >= limit -> null
            else -> mine + tapped
        }
    }

    /** A poll the user makes: the question and answers trimmed, or null when it is not a poll Element X would make. */
    fun draft(
        question: String,
        answers: List<String>,
    ): Pair<String, List<String>>? {
        val q = question.trim()
        val a = answers.map { it.trim() }.filter { it.isNotEmpty() }
        val fits = q.isNotEmpty() && q.length <= MAX_TEXT && a.all { it.length <= MAX_TEXT }
        return if (fits && a.size in MIN_ANSWERS..MAX_ANSWERS) q to a else null
    }
}
