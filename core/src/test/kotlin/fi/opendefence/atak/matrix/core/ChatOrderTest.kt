package fi.opendefence.atak.matrix.core

import java.util.Locale
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNull

class ChatOrderTest {
    private fun sorted(
        locale: Locale,
        vararg names: String,
    ) = ChatOrder.byName(names.toList(), locale) { it }

    @Test
    fun sortsByNameWhateverTheCase() =
        assertEquals(
            listOf("97-Offtopic", "98-General", "Alpha", "charlie3", "Charlie4", "Patrol Bravo"),
            sorted(Locale.ENGLISH, "Patrol Bravo", "Charlie4", "97-Offtopic", "charlie3", "Alpha", "98-General"),
        )

    @Test
    fun putsFinnishLettersWhereFinnishDoes() =
        assertEquals(listOf("Aamu", "Zulu", "Äänet", "Öljy"), sorted(Locale.forLanguageTag("fi"), "Öljy", "Äänet", "Zulu", "Aamu"))

    @Test
    fun keepsTheGivenOrderForTheSameName() =
        assertEquals(
            listOf("b" to 1, "B" to 2, "c" to 0),
            ChatOrder.byName(listOf("c" to 0, "b" to 1, "B" to 2), Locale.ENGLISH) { it.first },
        )

    @Test
    fun findsTheNearestUnreadOutOfView() {
        val unread = listOf(false, true, true, false, false, true, false)
        assertEquals(2, ChatOrder.above(unread, 3))
        assertEquals(5, ChatOrder.below(unread, 3))
        assertNull(ChatOrder.above(unread, 1))
        assertNull(ChatOrder.below(unread, 5))
    }

    @Test
    fun copesWithAnyRange() {
        assertNull(ChatOrder.above(emptyList(), 0))
        assertNull(ChatOrder.below(emptyList(), -1))
        assertEquals(1, ChatOrder.above(listOf(false, true), 9))
        assertEquals(0, ChatOrder.below(listOf(true, false), -1))
    }
}
