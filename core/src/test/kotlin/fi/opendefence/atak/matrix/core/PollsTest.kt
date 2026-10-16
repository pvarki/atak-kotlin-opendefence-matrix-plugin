package fi.opendefence.atak.matrix.core

import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNull
import kotlin.test.assertTrue

class PollsTest {
    private val me = "@hawk:example.org"
    private val answers = listOf("a" to "North", "b" to "South", "c" to "Hold")
    private val votes = mapOf("a" to listOf(me, "@eagle:x"), "b" to listOf("@raven:x"))

    private fun lines(
        votes: Map<String, List<String>> = this.votes,
        max: Int = 1,
        disclosed: Boolean = true,
        ended: Boolean = false,
    ) = Polls.lines(answers, votes, me, max, disclosed, ended)

    @Test
    fun countsAndMarksTheUsersChoice() {
        val l = lines()
        assertEquals(listOf(2, 1, 0), l.map { it.count })
        assertEquals(listOf(true, false, false), l.map { it.mine })
        assertTrue(l.none { it.winning })
    }

    @Test
    fun anUndisclosedPollShowsNoCountsUntilItEnds() {
        assertTrue(lines(disclosed = false).all { it.count == null })
        assertEquals(listOf(2, 1, 0), lines(disclosed = false, ended = true).map { it.count })
        assertNull(Polls.voters(votes, setOf("a", "b", "c"), disclosed = false, ended = false))
    }

    @Test
    fun anEndedPollMarksTheWinners() {
        assertEquals(listOf(true, false, false), lines(ended = true).map { it.winning })
        assertTrue(lines(votes = emptyMap(), ended = true).none { it.winning })
    }

    @Test
    fun countsOnlyListedAnswersOncePerPersonWithinTheLimit() {
        val hostile = mapOf("a" to listOf("@x:y", "@x:y"), "b" to listOf("@x:y"), "zz" to listOf("@x:y"))
        assertEquals(listOf(1, 0, 0), lines(votes = hostile).map { it.count })
        assertEquals(listOf(1, 1, 0), lines(votes = hostile, max = 2).map { it.count })
        assertEquals(1, Polls.voters(hostile, setOf("a", "b", "c"), disclosed = true, ended = false))
    }

    @Test
    fun votingWithOneChoice() {
        assertEquals(listOf("b"), Polls.vote(listOf("a"), "b", 1, ended = false))
        assertNull(Polls.vote(listOf("a"), "a", 1, ended = false))
        assertNull(Polls.vote(emptyList(), "a", 1, ended = true))
    }

    @Test
    fun votingWithSeveralChoices() {
        assertEquals(listOf("a", "b"), Polls.vote(listOf("a"), "b", 2, ended = false))
        assertEquals(listOf("b"), Polls.vote(listOf("a", "b"), "a", 2, ended = false))
        assertNull(Polls.vote(listOf("a", "b"), "c", 2, ended = false))
    }

    @Test
    fun aDraftIsAPollElementXWouldMake() {
        assertEquals("Where?" to listOf("North", "South"), Polls.draft(" Where? ", listOf("North", " ", "South ")))
        assertNull(Polls.draft("", listOf("a", "b")))
        assertNull(Polls.draft("Q", listOf("only one")))
        assertNull(Polls.draft("Q", List(21) { "a$it" }))
        assertNull(Polls.draft("x".repeat(341), listOf("a", "b")))
    }

    @Test
    fun answerTextIsCleanedNotCut() {
        assertEquals("North", Polls.lines(listOf("a" to "North\u0000"), emptyMap(), me, 1, true, false).single().text)
        val long = "x".repeat(Polls.MAX_TEXT)
        assertEquals(long, Polls.lines(listOf("a" to long + "y"), emptyMap(), me, 1, true, false).single().text)
    }
}
