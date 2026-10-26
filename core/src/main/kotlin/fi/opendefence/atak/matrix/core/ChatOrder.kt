package fi.opendefence.atak.matrix.core

import java.text.Collator
import java.util.Locale

/**
 * The chat list (docs/features.md, Chat list): chats by name unless the user chooses recent activity, and where the
 * nearest unread chat lies while it is scrolled out of view, for the pill that leads to it.
 */
object ChatOrder {
    /**
     * [items] by name as [locale] sorts words: case aside, and letters such as ä and ö where that language puts them.
     */
    fun <T> byName(
        items: List<T>,
        locale: Locale = Locale.getDefault(),
        name: (T) -> String,
    ): List<T> {
        val words = Collator.getInstance(locale).apply { strength = Collator.SECONDARY }
        return items.sortedWith(compareBy(words, name))
    }

    /** The nearest unread row above [first], the first row wholly in view; null when there is none. */
    fun above(
        unread: List<Boolean>,
        first: Int,
    ): Int? = (minOf(first, unread.size) - 1 downTo 0).firstOrNull { unread[it] }

    /** The nearest unread row below [last], the last row wholly in view; null when there is none. */
    fun below(
        unread: List<Boolean>,
        last: Int,
    ): Int? = (maxOf(last + 1, 0) until unread.size).firstOrNull { unread[it] }
}
