package fi.opendefence.atak.matrix.core

import fi.opendefence.atak.matrix.core.PositionRule.Member
import fi.opendefence.atak.matrix.core.PositionRule.Verdict
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNull

class PositionRuleTest {
    private val own = "alpha.example"
    private val hawk = Member("@hawk:alpha.example", reads = true)
    private val owl = Member("@owl:beta.example", reads = true)

    private fun of(
        encrypted: Boolean? = true,
        members: List<Member>? = listOf(hawk),
        ownServer: String = own,
        trusted: Set<String>? = emptySet(),
    ) = PositionRule.of(encrypted, members, ownServer, trusted)

    @Test
    fun everyServerIsTheDefault() = assertEquals("*", PositionRule.EVERY)

    @Test
    fun aStarMeansEveryServer() = assertNull(PositionRule.servers("*"))

    @Test
    fun aStarAmongOthersStillMeansEveryServer() {
        assertNull(PositionRule.servers("beta.example, *"))
        assertNull(PositionRule.servers("* beta.example"))
    }

    @Test
    fun nothingMeansOnlyTheOwnServer() {
        assertEquals(emptySet(), PositionRule.servers(""))
        assertEquals(emptySet(), PositionRule.servers("  , ,"))
    }

    @Test
    fun namesAreSplitOnCommasAndSpaces() =
        assertEquals(listOf("a.example", "b.example", "c.example"), PositionRule.servers("a.example,b.example  c.example")?.toList())

    @Test
    fun namesAreLowerCasedAndHttpsIsDropped() =
        assertEquals(listOf("a.example", "b.example"), PositionRule.servers("A.Example, https://B.example/")?.toList())

    @Test
    fun junkEntriesAreLeftOut() =
        assertEquals(
            listOf("a.example"),
            PositionRule.servers("localhost, http://x.example, 10.0.0.1, a.example, x.example:8448, *.example")?.toList(),
        )

    @Test
    fun duplicatesAreKeptOnce() =
        assertEquals(listOf("a.example"), PositionRule.servers("a.example, A.example, https://a.example")?.toList())

    @Test
    fun theOrderIsKept() =
        assertEquals(listOf("c.example", "a.example", "b.example"), PositionRule.servers("c.example a.example b.example")?.toList())

    @Test
    fun atMostFiftyServersAreKept() {
        val names = List(60) { "s$it.example" }
        assertEquals(names.take(50), PositionRule.servers(names.joinToString(", "))?.toList())
    }

    @Test
    fun aStarAfterFiftyServersStillMeansEveryServer() =
        assertNull(PositionRule.servers(List(60) { "s$it.example" }.joinToString(", ") + ", *"))

    @Test
    fun anEntryAfterTheCapIsNotRead() {
        assertEquals(listOf("a.example"), PositionRule.servers("a.example" + " ".repeat(2000) + "b.example")?.toList())
        assertEquals(listOf("a.example"), PositionRule.servers("a.example" + " ".repeat(2000) + "*")?.toList())
    }

    @Test
    fun anEntryTheCapCutsIsDropped() {
        // The cap falls inside "b.example": its first part "b.exa" is a valid name, but not what was typed.
        val cut = "a.example" + " ".repeat(1995 - "a.example".length) + "b.example"
        assertEquals(listOf("a.example"), PositionRule.servers(cut)?.toList())
    }

    @Test
    fun aStarThatStartsACutEntryIsNotEveryServer() {
        val cut = "a.example" + " ".repeat(1999 - "a.example".length) + "*bad.example"
        assertEquals(listOf("a.example"), PositionRule.servers(cut)?.toList())
    }

    @Test
    fun anEntryThatEndsAtTheCapIsKept() {
        val exact = "a.example" + " ".repeat(1991 - "a.example".length) + "b.example"
        assertEquals(2000, exact.length)
        assertEquals(listOf("a.example", "b.example"), PositionRule.servers(exact + " c.example")?.toList())
    }

    @Test
    fun normalShowsTheStarForEveryServer() {
        assertEquals("*", PositionRule.normal("*"))
        assertEquals("*", PositionRule.normal("a.example, *"))
    }

    @Test
    fun normalJoinsTheValidNames() =
        assertEquals("a.example, b.example", PositionRule.normal("A.example junk  https://b.example/ a.example"))

    @Test
    fun normalOfNothingIsEmpty() {
        assertEquals("", PositionRule.normal(""))
        assertEquals("", PositionRule.normal("junk"))
    }

    @Test
    fun serverOfTakesWhatFollowsTheColon() {
        assertEquals("alpha.example", PositionRule.serverOf("@hawk:Alpha.Example"))
        assertEquals("", PositionRule.serverOf("@hawk"))
        assertEquals("beta.example:8448", PositionRule.serverOf("@owl:beta.example:8448"))
    }

    @Test
    fun anOpenRoomIsRefusedWhateverElseIsKnown() {
        assertEquals(Verdict.NOT_ENCRYPTED to null, of(encrypted = false))
        assertEquals(Verdict.NOT_ENCRYPTED to null, of(encrypted = false, members = null, ownServer = "", trusted = null))
    }

    @Test
    fun unknownEncryptionIsUnknown() = assertEquals(Verdict.UNKNOWN to null, of(encrypted = null))

    @Test
    fun membersNotLoadedIsUnknown() = assertEquals(Verdict.UNKNOWN to null, of(members = null))

    @Test
    fun noOwnServerIsUnknown() {
        assertEquals(Verdict.UNKNOWN to null, of(ownServer = ""))
        assertEquals(Verdict.UNKNOWN to null, of(ownServer = "  "))
    }

    @Test
    fun everyServerAllowsAnEncryptedRoom() = assertEquals(Verdict.ALLOWED to null, of(members = listOf(hawk, owl), trusted = null))

    @Test
    fun everyServerNeedsNoMembers() {
        assertEquals(Verdict.ALLOWED to null, of(members = null, trusted = null))
        assertEquals(Verdict.ALLOWED to null, of(members = null, ownServer = "", trusted = null))
    }

    @Test
    fun everyServerStillWaitsForTheEncryptionState() =
        assertEquals(Verdict.UNKNOWN to null, of(encrypted = null, members = null, trusted = null))

    @Test
    fun aNarrowedListStillWaitsForTheMembersToLoad() =
        assertEquals(Verdict.UNKNOWN to null, of(members = null, trusted = setOf("beta.example")))

    @Test
    fun ownServerPeopleAreAllowed() = assertEquals(Verdict.ALLOWED to null, of(members = listOf(hawk, Member("@kite:alpha.example", true))))

    @Test
    fun anEmptyRoomIsAllowed() = assertEquals(Verdict.ALLOWED to null, of(members = emptyList()))

    @Test
    fun anotherServerIsNamed() = assertEquals(Verdict.OTHER_SERVER to "beta.example", of(members = listOf(hawk, owl)))

    @Test
    fun theFirstOtherServerIsNamed() =
        assertEquals(Verdict.OTHER_SERVER to "gamma.example", of(members = listOf(hawk, Member("@kite:gamma.example", true), owl)))

    @Test
    fun aTrustedServerIsAllowed() = assertEquals(Verdict.ALLOWED to null, of(members = listOf(hawk, owl), trusted = setOf("beta.example")))

    @Test
    fun aServerBesideTheTrustedOneIsNamed() =
        assertEquals(
            Verdict.OTHER_SERVER to "gamma.example",
            of(members = listOf(owl, Member("@kite:gamma.example", true)), trusted = setOf("beta.example")),
        )

    @Test
    fun anInvitedRemoteMemberCounts() =
        assertEquals(Verdict.OTHER_SERVER to "beta.example", of(members = listOf(hawk, Member(owl.userId, true))))

    @Test
    fun aLeftBannedOrKnockingRemoteMemberDoesNotCount() =
        assertEquals(Verdict.ALLOWED to null, of(members = listOf(hawk, Member(owl.userId, reads = false))))

    @Test
    fun theOwnServerMatchesInAnyCase() {
        assertEquals(Verdict.ALLOWED to null, of(members = listOf(Member("@hawk:ALPHA.example", true)), ownServer = "Alpha.Example"))
        assertEquals(Verdict.ALLOWED to null, of(members = listOf(hawk), ownServer = "ALPHA.EXAMPLE"))
    }

    @Test
    fun aMemberWithoutAServerCountsAsAnotherServer() = assertEquals(Verdict.OTHER_SERVER to "", of(members = listOf(Member("@odd", true))))
}
