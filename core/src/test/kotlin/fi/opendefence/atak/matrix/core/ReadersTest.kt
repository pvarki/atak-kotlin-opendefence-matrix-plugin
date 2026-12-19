package fi.opendefence.atak.matrix.core

import fi.opendefence.atak.matrix.core.Readers.Later
import kotlin.test.Test
import kotlin.test.assertEquals

class ReadersTest {
    private val me = "@me:example.org"
    private val bob = "@bob:example.org"
    private val eve = "@eve:example.org"

    @Test
    fun aReceiptOnTheMessageCounts() {
        assertEquals(listOf(bob to 5L), Readers.of(me, mapOf(bob to 5L, me to 4L), emptyList()))
    }

    @Test
    fun whoRepliedReadIt() {
        assertEquals(listOf(bob to 9L), Readers.of(me, emptyMap(), listOf(Later(bob, 9L, emptyMap()))))
    }

    @Test
    fun aReceiptOnALaterMessageCounts() {
        val later = listOf(Later(me, 6L, mapOf(eve to 8L)), Later(me, 7L, emptyMap()))
        assertEquals(listOf(eve to 8L), Readers.of(me, emptyMap(), later))
    }

    @Test
    fun eachReaderOnceAtTheEarliestTimeNewestFirst() {
        val later = listOf(Later(bob, 6L, emptyMap()), Later(eve, 7L, mapOf(bob to 9L)), Later("", 8L, emptyMap()))
        assertEquals(listOf(eve to 7L, bob to 6L), Readers.of(me, emptyMap(), later))
    }

    @Test
    fun neverTheSender() {
        assertEquals(emptyList(), Readers.of(bob, mapOf(bob to 3L), listOf(Later(bob, 4L, emptyMap()))))
    }
}
