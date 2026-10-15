package fi.opendefence.atak.matrix.core

import fi.opendefence.atak.matrix.core.CotRules.OnMap
import fi.opendefence.atak.matrix.core.CotRules.Refusal
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertNull
import kotlin.test.assertTrue

class CotRulesTest {
    private val nothing = OnMap(ownMarker = false, contact = false, exists = false, placedBy = null)
    private val hawk = "@hawk:whole-quail.example"
    private val server = "whole-quail.example"

    private fun incoming(
        type: String = "a-h-G",
        how: String = "h-g-i-g-o",
        uid: String = "f3b0c2",
        sender: String = hawk,
        map: OnMap = nothing,
    ) = CotRules.incoming(type, how, uid, sender, server, map)

    @Test
    fun takesPointsRoutesAndDrawings() {
        assertNull(incoming())
        assertNull(incoming(type = "b-m-p-s-m"))
        assertNull(incoming(type = "b-m-r"))
        assertNull(incoming(type = "u-d-f"))
        assertNull(incoming(type = "u-rb-a"))
    }

    @Test
    fun refusesEverythingElse() {
        assertEquals(Refusal.KIND, incoming(type = "b-t-f")) // chat
        assertEquals(Refusal.KIND, incoming(type = "t-x-d-d")) // tasking
        assertEquals(Refusal.KIND, incoming(type = "b-f-t-r")) // file transfer
        assertEquals(Refusal.KIND, incoming(type = "b-m-r-x"))
    }

    @Test
    fun refusesTracks() = assertEquals(Refusal.TRACK, incoming(type = "a-f-G-U-C", how = "m-g"))

    @Test
    fun refusesOtherServersAndOddUids() {
        assertEquals(Refusal.OTHER_SERVER, incoming(sender = "@hawk:elsewhere.example"))
        assertEquals(Refusal.OTHER_SERVER, incoming(sender = "@hawk"))
        assertEquals(Refusal.UID, incoming(uid = ""))
        assertEquals(Refusal.UID, incoming(uid = "a\nb"))
        assertEquals(Refusal.UID, incoming(uid = "x".repeat(201)))
    }

    @Test
    fun leavesTheUserAndContactsAlone() {
        assertEquals(Refusal.OWN_MARKER, incoming(map = OnMap(true, false, true, null)))
        assertEquals(Refusal.CONTACT, incoming(map = OnMap(false, true, true, null)))
    }

    @Test
    fun replacesOnlyWhatTheSameSenderPlaced() {
        assertEquals(Refusal.OTHER_SOURCE, incoming(map = OnMap(false, false, true, null)))
        assertEquals(Refusal.OTHER_SOURCE, incoming(map = OnMap(false, false, true, "@raven:$server")))
        assertNull(incoming(map = OnMap(false, false, true, hawk)))
    }

    @Test
    fun parsesOnlySmallPlainMarkup() {
        assertNull(CotRules.markup("<event uid='x'/>"))
        assertEquals(Refusal.SIZE, CotRules.markup(""))
        assertEquals(Refusal.SIZE, CotRules.markup("x".repeat(CotRules.MAX_BYTES + 1)))
        assertEquals(Refusal.MARKUP, CotRules.markup("<!doctype x [<!ENTITY e SYSTEM 'file:///'>]><event/>"))
    }

    @Test
    fun capsEachSenderAMinute() {
        val rate = CotRules.Rate(2)
        assertTrue(rate.allow(hawk, 0))
        assertTrue(rate.allow(hawk, 1_000))
        assertFalse(rate.allow(hawk, 2_000))
        assertTrue(rate.allow("@raven:$server", 2_000))
        assertTrue(rate.allow(hawk, 60_001))
    }
}
