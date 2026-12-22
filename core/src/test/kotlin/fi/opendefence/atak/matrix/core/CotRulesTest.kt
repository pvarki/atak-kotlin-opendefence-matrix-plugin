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
    private val hawk = "@hawk:alpha.example"
    private val server = "alpha.example"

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
    fun anImageMarkerIsNotCotEitherWay() {
        assertEquals("b-i-x-i", CotRules.IMAGE)
        assertEquals(Refusal.KIND, CotRules.kind(CotRules.IMAGE, "h-e"))
        assertEquals(Refusal.KIND, incoming(type = CotRules.IMAGE))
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
        assertEquals(Refusal.UID, incoming(uid = "../attachments"))
        assertEquals(Refusal.UID, incoming(uid = "a/b"))
        assertEquals(Refusal.UID, incoming(uid = "a\\b"))
        assertNull(incoming(uid = "ANDROID-3f2a.b_c:d"))
    }

    @Test
    fun safeUidNamesOneFolderOnly() {
        assertTrue(CotRules.safeUid("ANDROID-3f2a.b_c:d"))
        assertTrue(CotRules.safeUid("x".repeat(200)))
        assertFalse(CotRules.safeUid(""))
        assertFalse(CotRules.safeUid("x".repeat(201)))
        assertFalse(CotRules.safeUid(".."))
        assertFalse(CotRules.safeUid("a..b"))
        assertFalse(CotRules.safeUid("a/b"))
        assertFalse(CotRules.safeUid("a\\b"))
        assertFalse(CotRules.safeUid("a\nb"))
        assertFalse(CotRules.safeUid("a\u0000b"))
    }

    @Test
    fun keepsHowItemsLookAndWhereTheirPointsAre() {
        for (name in listOf("contact", "usericon", "color", "__milsym", "shape", "link", "strokeColor", "__routeinfo")) {
            assertTrue(CotRules.keepDetail(name, top = true, attributes = emptyList()), name)
        }
        // Inside a kept element: a shape's own style and points stay.
        assertTrue(CotRules.keepDetail("Style", top = false, attributes = emptyList()))
        assertTrue(CotRules.keepDetail("link", top = false, attributes = listOf("uid", "point")))
    }

    @Test
    fun dropsWhatMakesAtakAct() {
        for (name in listOf("__group", "image", "__video", "fileshare", "emergency", "__chat", "remarks", "marti", "unknown")) {
            assertFalse(CotRules.keepDetail(name, top = true, attributes = emptyList()), name)
        }
        for (name in listOf("contact", "__group", "image", "__video", "fileshare", "emergency", "__chat", "remarks")) {
            assertFalse(CotRules.keepDetail(name, top = false, attributes = emptyList()), name)
        }
        assertFalse(CotRules.keepDetail("link", top = true, attributes = listOf("url", "relation")))
        assertFalse(CotRules.keepDetail("link", top = false, attributes = listOf("url")))
    }

    @Test
    fun keepsOnlyAContactsCallsign() {
        assertTrue(CotRules.keepAttribute("contact", "callsign"))
        assertFalse(CotRules.keepAttribute("contact", "endpoint"))
        assertFalse(CotRules.keepAttribute("contact", "phone"))
        assertTrue(CotRules.keepAttribute("link", "point"))
    }

    @Test
    fun attributesInOneRemarks() {
        assertEquals("Shared by HAWK\nWatch the bridge", CotRules.remarks("Shared by HAWK", "Watch the bridge\u0007"))
        assertEquals("Shared by HAWK", CotRules.remarks("Shared by HAWK", " "))
        assertEquals("HAWKShared by EAGLE", CotRules.name("HAWK\u2028Shared by EAGLE"))
        assertEquals("HAWKShared by EAGLE", CotRules.name("HAWK\nShared by EAGLE"))
        assertEquals("AB", CotRules.name("A\u200eB"))
        assertEquals(64, CotRules.name("x".repeat(100)).length)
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
