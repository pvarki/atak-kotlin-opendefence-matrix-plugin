package fi.opendefence.atak.matrix.core

import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNull

class ReportDraftTest {
    @Test
    fun writesWhoItIsForWhoWritesAndTheLink() =
        assertEquals("KIRVES1, this is Alpha 2, Bravo 3, ", ReportDraft.text("KIRVES1", "Alpha 2", "Bravo 3", finnish = false))

    @Test
    fun writesItInFinnish() =
        assertEquals("KIRVES1, tässä Alpha 2, Bravo 3, ", ReportDraft.text("KIRVES1", "Alpha 2", "Bravo 3", finnish = true))

    @Test
    fun aBlankRecipientIsHey() {
        assertEquals("Hey, this is A, L, ", ReportDraft.text("", "A", "L", finnish = false))
        assertEquals("Hey, this is A, L, ", ReportDraft.text("   ", "A", "L", finnish = false))
        assertEquals("Hei, tässä A, L, ", ReportDraft.text("", "A", "L", finnish = true))
    }

    @Test
    fun aRecipientThatIsNotOneIsHeyToo() {
        assertEquals("Hey, this is A, L, ", ReportDraft.text("a\nb", "A", "L", finnish = false))
        assertEquals("Hey, this is A, L, ", ReportDraft.text("x".repeat(25), "A", "L", finnish = false))
    }

    @Test
    fun aBlankCallsignLeavesOutThisIs() {
        assertEquals("KIRVES1, L, ", ReportDraft.text("KIRVES1", "", "L", finnish = false))
        assertEquals("KIRVES1, L, ", ReportDraft.text("KIRVES1", "  \n ", "L", finnish = true))
        assertEquals("Hey, L, ", ReportDraft.text("", "", "L", finnish = false))
    }

    @Test
    fun aCallsignIsOneLine() {
        assertEquals("K, this is A B, L, ", ReportDraft.text("K", "A\nB", "L", finnish = false))
        assertEquals("K, this is A B, L, ", ReportDraft.text("K", "A\u202EB", "L", finnish = false))
        assertEquals("K, this is " + "x".repeat(32) + ", L, ", ReportDraft.text("K", "x".repeat(50), "L", finnish = false))
    }

    @Test
    fun theWordsAfterTheDraftAreTheUsers() {
        val draft = ReportDraft.text("KIRVES1", "Alpha 2", "Bravo 3", finnish = false)
        assertEquals("two vehicles", ReportDraft.written(draft + "two vehicles", draft))
        assertEquals("two vehicles", ReportDraft.written(draft + "  two vehicles \n", draft))
        assertEquals("", ReportDraft.written(draft, draft))
    }

    @Test
    fun aNewReportOpensWithItsDraftThenTheUsersWords() {
        val old = ReportDraft.text("KIRVES1", "Alpha 2", "Bravo 3", finnish = false)
        val next = ReportDraft.text("KIRVES1", "Alpha 2", "Charlie 4", finnish = false)
        assertEquals(next + "two vehicles", ReportDraft.opening(next, ReportDraft.written(old + "two vehicles", old)))
        assertEquals(next, ReportDraft.opening(next, ReportDraft.written(old, old)))
    }

    @Test
    fun allTheTextIsTheUsersWhenItDoesNotBeginWithTheDraft() {
        val draft = ReportDraft.text("KIRVES1", "Alpha 2", "Bravo 3", finnish = false)
        assertEquals("two vehicles", ReportDraft.written(" two vehicles ", draft))
        assertEquals("two vehicles", ReportDraft.written("two vehicles", null))
        assertEquals("Hey, this is A, Bravo 3, on my way", ReportDraft.written("Hey, this is A, Bravo 3, on my way", draft))
        assertEquals("", ReportDraft.written("  ", draft))
        assertEquals("", ReportDraft.written("", null))
    }

    @Test
    fun aDraftNobodyWroteAfterHoldsNoWordsOfTheUsers() {
        val draft = ReportDraft.text("KIRVES1", "Alpha 2", "Bravo 3", finnish = false)
        assertEquals("", ReportDraft.written("$draft \n", draft))
        // Any word after it, or a change inside it, and the text is the user's to keep.
        assertEquals("x", ReportDraft.written(draft + "x", draft))
        assertEquals(draft.dropLast(2), ReportDraft.written(draft.dropLast(2), draft))
        assertEquals("So $draft".trim(), ReportDraft.written("So $draft", draft))
    }

    @Test
    fun cleansARecipient() {
        assertEquals("KIRVES1", ReportDraft.recipient("  KIRVES1 "))
        assertEquals("x".repeat(24), ReportDraft.recipient("x".repeat(24)))
        assertEquals("Ä Ö", ReportDraft.recipient("Ä Ö"))
    }

    @Test
    fun refusesWhatIsNotARecipient() {
        for (text in listOf("", "  ", "x".repeat(25), "a\nb", "a\u0000b", "a\u200Eb", "a\u202Eb", "a\u2028b", "a\uD83E")) {
            assertNull(ReportDraft.recipient(text), text)
        }
    }
}
