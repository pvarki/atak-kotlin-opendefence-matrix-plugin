package fi.opendefence.atak.matrix.core

import fi.opendefence.atak.matrix.core.OdMain.State
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertNotEquals
import kotlin.test.assertNotNull
import kotlin.test.assertNull
import kotlin.test.assertTrue

class OdMainTest {
    private val id = "1".repeat(32)
    private val nonce = "a".repeat(32)
    private val key = "b".repeat(32)
    private val call = "2".repeat(32)

    private val reply = mapOf("v" to "1", "vmin" to "1", "id" to id, "ver" to "1.0.0+261018", "nonce" to nonce)
    private val handoff =
        mapOf(
            "v" to "1",
            "call" to call,
            "provider" to "fi.opendefence.atak.matrix",
            "topic" to "element",
            "key" to key,
            "uid" to "ODMAIN.4f2a-11:x_y",
            "type" to "a-h-G-U-C-I",
        )

    @Test
    fun tokensAreFreshLowerCaseHex() {
        val a = OdMain.token()
        assertTrue(Regex("[0-9a-f]{32}").matches(a))
        assertNotEquals(a, OdMain.token())
    }

    @Test
    fun takesTheNonceOnlyFromTheReplyToItsOwnPing() {
        assertEquals(nonce, OdMain.nonce(id, reply::get))
        assertNull(OdMain.nonce(id, (reply + ("id" to "ping")).let { it::get }))
        assertNull(OdMain.nonce(id, (reply - "id").let { it::get }))
    }

    @Test
    fun refusesAMalformedReply() {
        assertNull(OdMain.nonce(id, (reply + ("nonce" to nonce.uppercase())).let { it::get }))
        assertNull(OdMain.nonce(id, (reply + ("nonce" to "$nonce‎")).let { it::get }))
        assertNull(OdMain.nonce(id, (reply - "nonce").let { it::get }))
        assertNull(OdMain.nonce(id, (reply + ("v" to "01")).let { it::get }))
        assertNull(OdMain.nonce(id, (reply - "vmin").let { it::get }))
    }

    @Test
    fun takesOnlyAnOdMainThatSpeaksVersionOne() {
        assertEquals(nonce, OdMain.nonce(id, (reply + ("v" to "3")).let { it::get }))
        assertNull(OdMain.nonce(id, (reply + ("v" to "2") + ("vmin" to "2")).let { it::get }))
    }

    @Test
    fun knowsWhichItemsSendToLists() {
        val uid = "ODMATRIX-S19-2"
        for (type in listOf("a-h-G", "b-m-p-s-m", "b-m-p-w", "u-d-f", "u-rb-a", "b-m-r")) assertTrue(OdMain.inSendTo(uid, type), type)
        for (type in listOf("u-r-b-c-c", "b-i-x-i", "u-rb", "b-m-r-x")) assertFalse(OdMain.inSendTo(uid, type), type)
        assertFalse(OdMain.inSendTo("x".repeat(65), "a-h-G"))
        assertFalse(OdMain.inSendTo("a b", "a-h-G"))
    }

    @Test
    fun offersARowInSendToForAnyItem() {
        val offer = OdMain.offer(nonce, key, "1.0.0+261015")
        assertEquals("Chat…", offer["label"])
        assertEquals("hunf", offer["ids"])
        assertEquals("send", offer["where"])
        assertEquals("1", offer["any"])
        assertEquals(nonce, offer["nonce"])
        assertEquals(key, offer["key"])
        assertTrue(offer.size <= 16 && offer.values.all { it.length <= 64 })
        assertEquals(
            mapOf("v" to "1", "provider" to "fi.opendefence.atak.matrix", "topic" to "element", "nonce" to nonce),
            OdMain.withdraw(nonce),
        )
    }

    @Test
    fun offersChatOnTheThumbBar() {
        val offer = OdMain.barOffer(nonce, key, "1.0.0+261015", "fi.opendefence.atak.matrix")
        assertEquals("chat", offer["topic"])
        assertEquals("Chat", offer["label"])
        assertEquals("fi.opendefence.atak.matrix", offer["icon"])
        assertEquals(nonce, offer["nonce"])
        assertEquals(key, offer["key"])
        assertTrue(offer.size <= 16 && offer.values.all { it.length <= 64 })
        assertTrue(listOf("label", "label_fi").all { offer.getValue(it).length <= 12 })
        assertEquals(
            mapOf("v" to "1", "provider" to "fi.opendefence.atak.matrix", "topic" to "chat", "nonce" to nonce),
            OdMain.barWithdraw(nonce),
        )
    }

    @Test
    fun countsUnreadUpTo99() {
        assertEquals("0", OdMain.badge(nonce, 0)["count"])
        assertEquals("7", OdMain.badge(nonce, 7)["count"])
        assertEquals("99", OdMain.badge(nonce, 1234)["count"])
        assertEquals("0", OdMain.badge(nonce, -1)["count"])
        assertEquals(setOf("v", "provider", "topic", "count", "nonce"), OdMain.badge(nonce, 1).keys)
    }

    @Test
    fun opensChatsOnlyForItsOwnTap() {
        val tap = mapOf("v" to "1", "provider" to "fi.opendefence.atak.matrix", "topic" to "chat", "key" to key, "call" to call)
        assertTrue(OdMain.tap(key, tap::get))
        for ((name, value) in listOf(
            "key" to nonce,
            "provider" to "fi.opendefence.atak.main",
            "topic" to "element",
            "v" to "2",
            "call" to "c",
        )) {
            assertFalse(OdMain.tap(key, (tap + (name to value)).let { it::get }), "$name=$value")
        }
        for (name in tap.keys) assertFalse(OdMain.tap(key, (tap - name).let { it::get }), "without $name")
    }

    @Test
    fun actsOnAHandOffWithItsOwnProviderAndKey() {
        val taken = assertNotNull(OdMain.handoff(key, handoff::get))
        assertEquals(call, taken.call)
        assertEquals("ODMAIN.4f2a-11:x_y", taken.uid)
        assertEquals(mapOf("v" to "1", "call" to call, "state" to "refused", "key" to key), taken.result(key, State.REFUSED))
    }

    @Test
    fun reportsOpenOnceThenOneEnd() {
        val taken = assertNotNull(OdMain.handoff(key, handoff::get))
        assertEquals("open", taken.result(key, State.OPEN)?.get("state"))
        assertNull(taken.result(key, State.OPEN))
        assertEquals("sent", taken.result(key, State.SENT)?.get("state"))
        assertNull(taken.result(key, State.CANCEL)) // the picker closing after a send
        assertNull(taken.result(key, State.OPEN))
    }

    @Test
    fun dropsAnyOtherHandOff() {
        for ((name, value) in listOf(
            "key" to nonce,
            "provider" to "fi.opendefence.atak.main",
            "topic" to "drone",
            "v" to "2",
            "call" to "call",
            "uid" to "a/b",
            "uid" to "x".repeat(65),
            "uid" to "",
        )) {
            assertNull(OdMain.handoff(key, (handoff + (name to value)).let { it::get }), "$name=$value")
        }
        for (name in listOf("v", "call", "provider", "topic", "key", "uid")) {
            assertNull(OdMain.handoff(key, (handoff - name).let { it::get }), "without $name")
        }
    }
}
