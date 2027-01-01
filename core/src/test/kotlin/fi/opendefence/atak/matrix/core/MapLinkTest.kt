package fi.opendefence.atak.matrix.core

import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNotNull
import kotlin.test.assertNull

class MapLinkTest {
    private fun link(
        uid: String = "ODMAIN.4f2a-11:x.y",
        type: String = "a-f-G-U-C",
        name: String = "Alpha 1",
        feed: String? = null,
    ) = MapLink.of(uid, type, name, feed)

    @Test
    fun takesAWellFormedLink() {
        val taken = assertNotNull(link(feed = "Fires"))
        assertEquals("ODMAIN.4f2a-11:x.y", taken.uid)
        assertEquals("a-f-G-U-C", taken.type)
        assertEquals("Alpha 1", taken.name)
        assertEquals("Fires", taken.feed)
    }

    @Test
    fun aFeedIsOptionalAndLinkWithoutOneSaysNone() = assertNull(assertNotNull(link()).feed)

    @Test
    fun trimsTheNameAndTheFeed() {
        val taken = assertNotNull(link(name = "  Alpha 1 \n", feed = " Fires "))
        assertEquals("Alpha 1", taken.name)
        assertEquals("Fires", taken.feed)
    }

    @Test
    fun theUidIsCotsGrammar() {
        assertNotNull(link(uid = "x".repeat(64)))
        assertNotNull(link(uid = "A.b:c-d"))
        for (uid in listOf("", "x".repeat(65), "a b", "a/b", "a|b", "ä", "a\n", "a\u200E")) assertNull(link(uid = uid), uid)
    }

    @Test
    fun theTypeIsACotType() {
        for (type in listOf("a", "a-f-G", "b-m-p-w-GOTO", "u-d-f", "b-m-r")) assertNotNull(link(type = type), type)
        for (type in listOf(
            "",
            "A-f",
            "-a",
            "a-",
            "a--f",
            "a-f-",
            "1-a",
            "a_f",
            "a f",
            "a-f-ä",
            "a".repeat(65),
        )) {
            assertNull(link(type = type), type)
        }
        assertNotNull(link(type = "a" + "-b".repeat(31)))
    }

    @Test
    fun theNameIsOneLineOfOneTo64Characters() {
        assertNotNull(link(name = "A"))
        assertNotNull(link(name = "x".repeat(64)))
        for (name in listOf("", "   ", "x".repeat(65), "a\nb", "a\rb", "a\tb", "a\u2028b", "a\u2029b")) assertNull(link(name = name), name)
    }

    @Test
    fun noControlOrFormatCharacterGetsIn() {
        for (bad in listOf("a\u0000b", "a\u0007b", "a\u200Eb", "a\u202Eb", "a\u2066b", "a\u200Db", "a\uFEFFb")) {
            assertNull(link(name = bad), bad)
            assertNull(link(feed = bad), bad)
        }
    }

    @Test
    fun aPairOfSurrogatesIsACharacterAndHalfOfOneIsNot() {
        assertNotNull(link(name = "Fox \uD83E\uDD8A"))
        assertNull(link(name = "Fox \uD83E"))
        assertNull(link(name = "\uDD8A Fox"))
        assertNull(link(feed = "Fires \uD83E"))
    }

    @Test
    fun aFeedIsOneToSixtyFourCharactersWithoutABar() {
        assertNotNull(link(feed = "x".repeat(64)))
        for (feed in listOf("", "  ", "x".repeat(65), "a|b", "|")) assertNull(link(feed = feed), feed)
    }

    @Test
    fun saysTheNameAlone() = assertEquals("Alpha 1", link()?.text(finnish = false))

    @Test
    fun saysTheFeedAfterTheName() {
        assertEquals("Alpha 1 (feed Fires)", link(feed = "Fires")?.text(finnish = false))
        assertEquals("Alpha 1 (syöte Fires)", link(feed = "Fires")?.text(finnish = true))
        assertEquals("Alpha 1", link()?.text(finnish = true))
    }

    @Test
    fun anItemsTitleBecomesAName() {
        assertEquals("Alpha 1", MapLink.nameOf("  Alpha 1 "))
        assertEquals("Alpha 1 b", MapLink.nameOf("Alpha 1\nb"))
        assertEquals("a b", MapLink.nameOf("a\u202Eb"))
        assertEquals("x".repeat(64), MapLink.nameOf("x".repeat(100)))
        assertEquals("", MapLink.nameOf(null))
        assertEquals("", MapLink.nameOf(" \n "))
    }

    @Test
    fun aTitleIsNeverCutInsideAPair() {
        val title = "x".repeat(63) + "\uD83E\uDD8A"
        assertEquals("x".repeat(63), MapLink.nameOf(title))
        assertNotNull(link(name = MapLink.nameOf(title)))
        assertEquals("", MapLink.nameOf("\uD83E"))
    }
}
