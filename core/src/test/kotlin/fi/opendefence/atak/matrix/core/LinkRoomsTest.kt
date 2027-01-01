package fi.opendefence.atak.matrix.core

import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertNull
import kotlin.test.assertTrue

class LinkRoomsTest {
    private val alpha = "!abc:alpha.example"
    private val bravo = "!room:alpha.example"
    private val charlie = "!zzz:beta.example"
    private val joined = listOf(alpha, bravo, charlie)

    // Each vector on a line of its own, for detect-secrets.
    private val alphaHash =
        "5fe2699884f2b4ac" // pragma: allowlist secret
    private val bravoHash =
        "e41c09023a9ca282" // pragma: allowlist secret
    private val charlieHash =
        "507bf1cd31e48d5c" // pragma: allowlist secret
    private val emptyHash =
        "e3b0c44298fc1c14" // pragma: allowlist secret
    private val utf8Hash =
        "5a748645e5f56081" // pragma: allowlist secret

    @Test
    fun hashesTheFirst16HexCharactersOfSha256() {
        assertEquals(alphaHash, LinkRooms.hash(alpha))
        assertEquals(bravoHash, LinkRooms.hash(bravo))
        assertEquals(charlieHash, LinkRooms.hash(charlie))
        assertEquals(emptyHash, LinkRooms.hash(""))
    }

    @Test
    fun hashesTheUtf8Bytes() = assertEquals(utf8Hash, LinkRooms.hash("!ääö:alpha.example"))

    @Test
    fun aHashIs16LowerCaseHexCharacters() {
        assertTrue(LinkRooms.isHash(alphaHash))
        val short = alphaHash.dropLast(1)
        for (text in listOf("", short, alphaHash + "d", alphaHash.uppercase(), short + "g", "$short ")) {
            assertFalse(LinkRooms.isHash(text), text)
        }
    }

    @Test
    fun theUsersOwnChatWinsWhenTheyAreInIt() =
        assertEquals(bravo, LinkRooms.pick(own = bravo, admin = LinkRooms.hash(alpha), joined = joined))

    @Test
    fun theUsersOwnChatCountsOnlyWhileTheyAreInIt() =
        assertEquals(alpha, LinkRooms.pick(own = "!gone:alpha.example", admin = LinkRooms.hash(alpha), joined = joined))

    @Test
    fun theAdminsChatIsTheJoinedRoomWithItsHash() {
        assertEquals(charlie, LinkRooms.pick(own = null, admin = LinkRooms.hash(charlie), joined = joined))
        assertEquals(alpha, LinkRooms.pick(own = null, admin = LinkRooms.hash(alpha), joined = joined))
    }

    @Test
    fun noChatWhenTheUserIsNotInTheAdminsRoom() = assertNull(LinkRooms.pick(null, LinkRooms.hash("!other:alpha.example"), joined))

    @Test
    fun anAdminValueThatIsNotAHashIsIgnored() {
        for (admin in listOf("", "x", LinkRooms.hash(alpha).uppercase(), LinkRooms.hash(alpha) + "0", alpha)) {
            assertNull(LinkRooms.pick(null, admin, joined), admin)
        }
        assertEquals(bravo, LinkRooms.pick(bravo, "junk", joined))
    }

    @Test
    fun noChatWithoutOwnOrAdmin() {
        assertNull(LinkRooms.pick(null, null, joined))
        assertNull(LinkRooms.pick(null, LinkRooms.hash(alpha), emptyList()))
    }
}
