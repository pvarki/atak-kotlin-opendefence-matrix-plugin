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

    @Test
    fun readsWhatOdMainTakesFromItsReply() {
        assertEquals(setOf("feed", "pick"), OdMain.has((reply + ("has" to "feed,pick")).let { it::get }))
        assertEquals(setOf("feed"), OdMain.has((reply + ("has" to "feed")).let { it::get }))
        assertEquals(setOf("feed", "pick", "more"), OdMain.has((reply + ("has" to "feed,pick,more")).let { it::get }))
    }

    @Test
    fun takesNothingFromAReplyWithoutOrWithABadHas() {
        assertEquals(emptySet(), OdMain.has(reply::get))
        for (has in listOf("", ",", "feed,", ",feed", "feed,,pick", "Feed", "feed pick", "feed;pick", "fe3d", "x".repeat(65))) {
            assertEquals(emptySet(), OdMain.has((reply + ("has" to has)).let { it::get }), has)
        }
        assertEquals(setOf("x".repeat(64)), OdMain.has((reply + ("has" to "x".repeat(64))).let { it::get }))
    }

    @Test
    fun offersLinkInChatInSendToForAnyItem() {
        val offer = OdMain.linkOffer(nonce, key, "1.0.0+261015")
        assertEquals("link", offer["topic"])
        assertEquals("Link in chat…", offer["label"])
        assertEquals("Linkki keskusteluun…", offer["label_fi"])
        assertEquals("send", offer["where"])
        assertEquals("1", offer["any"])
        assertNull(offer["note"])
        assertSameRowAsChat(offer)
    }

    @Test
    fun offersALinkRowForAFeedSend() {
        val offer = OdMain.feedLinkOffer(nonce, key, "1.0.0+261015", "Alpha chat", finnish = false)
        assertEquals("feedlink", offer["topic"])
        assertEquals("Link in chat", offer["label"])
        assertEquals("Linkki keskusteluun", offer["label_fi"])
        assertEquals("feed", offer["where"])
        assertEquals("1", offer["any"])
        assertEquals("Alpha chat", offer["note"])
        assertSameRowAsChat(offer)
    }

    private fun assertSameRowAsChat(offer: Map<String, String>) {
        val chat = OdMain.offer(nonce, key, "1.0.0+261015")
        for (name in listOf("v", "provider", "app", "symbol", "ids", "ver", "nonce", "key")) assertEquals(chat[name], offer[name], name)
        assertTrue(offer.size <= 16 && offer.values.all { it.length <= 64 })
        assertTrue(listOf("label", "label_fi").all { offer.getValue(it).length in 1..24 })
    }

    @Test
    fun theFeedRowNamesTheDefaultChatOrAsksForOne() {
        assertEquals("Pick a chat", OdMain.feedLinkOffer(nonce, key, "1.0.0", null, finnish = false)["note"])
        assertEquals("Valitse keskustelu", OdMain.feedLinkOffer(nonce, key, "1.0.0", null, finnish = true)["note"])
        // Nothing that is a name is left: ask, as with no chat.
        assertEquals("Pick a chat", OdMain.feedLinkOffer(nonce, key, "1.0.0", "\uD83E\uDD8A", finnish = false)["note"])
    }

    @Test
    fun aLongChatNameIsCutTo24CharactersWithAnEllipsis() {
        val note = OdMain.feedLinkOffer(nonce, key, "1.0.0", "Pohjoisen rintaman johtokeskus", finnish = true).getValue("note")
        assertEquals("Pohjoisen rintaman joht…", note)
        assertEquals(24, note.length)
        assertEquals("x".repeat(24), OdMain.feedLinkOffer(nonce, key, "1.0.0", "x".repeat(24), finnish = true)["note"])
    }

    @Test
    fun aChatNameIsMadeIntoWhatOdMainTakesAsText() {
        fun note(name: String) = OdMain.feedLinkOffer(nonce, key, "1.0.0", name, finnish = false).getValue("note")
        assertEquals("Alpha chat", note("Alpha chat"))
        assertEquals("Alpha chat", note("  Alpha chat "))
        assertEquals("Äänekoski ö", note("Äänekoski ö"))
        assertEquals("Alpha chat", note("Alpha \uD83E\uDD8Achat"))
        assertEquals("Alpha chat", note("Alpha |chat"))
    }

    @Test
    fun nothingOdMainRefusesGetsIntoANote() {
        fun note(name: String) = OdMain.feedLinkOffer(nonce, key, "1.0.0", name, finnish = false).getValue("note")
        assertEquals("AB", note("A\u202EB"))
        assertEquals("AB", note("A\u200DB"))
        assertEquals("AB", note("A\uFE0FB"))
        assertEquals("AB", note("A\u2800B"))
        assertEquals("AB", note("A\uE000B"))
        assertEquals("AB", note("A\uFFFFB"))
        assertEquals("AB", note("A\uD83E\uDD8AB"))
        assertEquals("AB", note("A|B"))
        assertEquals("A B", note("A\nB"))
        assertEquals("A B", note("A\u2028B"))
        assertEquals("A B", note("\nA\t\tB\n"))
    }

    @Test
    fun aNoteTakesAtMostTwoCombiningMarksInARowAndNoneFirst() {
        fun note(name: String) = OdMain.feedLinkOffer(nonce, key, "1.0.0", name, finnish = false).getValue("note")
        assertEquals("e\u0301\u0302", note("e\u0301\u0302\u0303\u0304"))
        assertEquals("e\u0301\u0302x", note("e\u0301\u0302\u0303x"))
        assertEquals("a", note("\u0301a"))
        assertEquals("Pick a chat", note("\u0301 \u0301"))
    }

    @Test
    fun aNoteWithNothingToDrawAsksForAChat() {
        for (name in listOf("", "   ", "|||", "\u200E", "\n")) {
            assertEquals("Pick a chat", OdMain.feedLinkOffer(nonce, key, "1.0.0", name, finnish = false)["note"], name)
        }
    }

    @Test
    fun offersTheAdminsChatSettingPickedInThePlugin() {
        val offer = OdMain.settingOffer(nonce, key, "Alpha chat", finnish = false)
        assertEquals("linkchat", offer["setting"])
        assertEquals("Chat for map links", offer["label"])
        assertEquals("1", offer["pick"])
        assertEquals("Alpha chat", offer["note"])
        assertEquals(nonce, offer["nonce"])
        assertEquals(key, offer["key"])
        assertNull(offer["opts"])
        assertEquals(setOf("v", "provider", "setting", "label", "pick", "note", "nonce", "key"), offer.keys)
        assertEquals("Linkkien keskustelu", OdMain.settingOffer(nonce, key, null, finnish = true)["label"])
    }

    @Test
    fun theSettingHasNoNoteUnlessThisPhoneHasTheChat() {
        assertNull(OdMain.settingOffer(nonce, key, null, finnish = false)["note"])
        assertNull(OdMain.settingOffer(nonce, key, "\uD83E\uDD8A", finnish = false)["note"])
        assertEquals(24, OdMain.settingOffer(nonce, key, "x".repeat(40), finnish = false).getValue("note").length)
    }

    @Test
    fun withdrawsEachTopicAndTheSetting() {
        for (topic in listOf("element", "link", "feedlink")) {
            assertEquals(
                mapOf("v" to "1", "provider" to "fi.opendefence.atak.matrix", "topic" to topic, "nonce" to nonce),
                OdMain.withdraw(nonce, topic),
            )
        }
        assertEquals(mapOf("v" to "1", "provider" to "fi.opendefence.atak.matrix", "nonce" to nonce), OdMain.settingWithdraw(nonce))
    }

    private val admin =
        "5fe2699884f2b4ac" // pragma: allowlist secret
    private val setting =
        mapOf(
            "v" to "1",
            "provider" to "fi.opendefence.atak.matrix",
            "key" to key,
            "setting" to "linkchat",
            "setup" to "s1",
            "value" to admin,
        )

    @Test
    fun takesTheAdminsChatFromItsSetting() {
        assertEquals(admin, OdMain.adminChat(key, setting::get)?.hash)
    }

    @Test
    fun aSettingWithoutAValueMeansNoAdminChat() {
        val taken = assertNotNull(OdMain.adminChat(key, (setting - "value").let { it::get }))
        assertNull(taken.hash)
    }

    @Test
    fun dropsAnyOtherSettingOrAValueThatIsNotAHash() {
        for ((name, value) in listOf(
            "key" to nonce,
            "provider" to "fi.opendefence.atak.main",
            "setting" to "quotas",
            "v" to "2",
            "value" to "x",
            "value" to admin.uppercase(),
            "value" to admin + "0",
            "value" to "",
        )) {
            assertNull(OdMain.adminChat(key, (setting + (name to value)).let { it::get }), "$name=$value")
        }
        for (name in listOf(
            "v",
            "provider",
            "key",
            "setting",
        )) {
            assertNull(OdMain.adminChat(key, (setting - name).let { it::get }), "without $name")
        }
    }

    private val pick = mapOf("v" to "1", "provider" to "fi.opendefence.atak.matrix", "key" to key, "setting" to "linkchat", "call" to call)

    @Test
    fun takesARequestToPickTheAdminsChat() = assertEquals(call, OdMain.pick(key, pick::get))

    @Test
    fun dropsAnyOtherRequestToPick() {
        for ((name, value) in listOf(
            "key" to nonce,
            "provider" to "fi.opendefence.atak.main",
            "setting" to "quotas",
            "v" to "2",
            "call" to "call",
            "call" to call.dropLast(1),
        )) {
            assertNull(OdMain.pick(key, (pick + (name to value)).let { it::get }), "$name=$value")
        }
        for (name in listOf(
            "v",
            "provider",
            "key",
            "setting",
            "call",
        )) {
            assertNull(OdMain.pick(key, (pick - name).let { it::get }), "without $name")
        }
    }

    @Test
    fun answersAPickWithTheHashOfTheRoomAndItsName() {
        val result = OdMain.picked(key, call, "!abc:alpha.example", "Alpha chat", false)
        assertEquals(
            mapOf("v" to "1", "call" to call, "key" to key, "state" to "picked", "value" to admin, "caption" to "Alpha chat"),
            result,
        )
        assertTrue(Regex("[a-z0-9-]{1,16}").matches(result.getValue("value")))
    }

    @Test
    fun theCaptionIsOneLineOfAtMost24CharactersOrChat() {
        fun caption(
            name: String?,
            finnish: Boolean = false,
        ) = OdMain.picked(key, call, "!abc:alpha.example", name, finnish).getValue("caption")
        assertEquals("x".repeat(24), caption("x".repeat(40)))
        assertEquals("Alpha chat", caption("Alpha\nchat"))
        assertEquals("AB", caption("A|B"))
        assertEquals("AB", caption("A\u202EB"))
        assertEquals("Chat", caption(null))
        assertEquals("Chat", caption(""))
        assertEquals("Chat", caption("\uD83E\uDD8A"))
        assertEquals("Chat", caption("|"))
        assertEquals("Keskustelu", caption(null, finnish = true))
        assertEquals("Keskustelu", caption("\uD83E\uDD8A", finnish = true))
        assertEquals("Alpha chat", caption("Alpha chat", finnish = true))
    }

    @Test
    fun answersACancelledPick() =
        assertEquals(mapOf("v" to "1", "call" to call, "key" to key, "state" to "cancel"), OdMain.pickCancelled(key, call))

    @Test
    fun readsTheTopicOfAHandOff() {
        assertEquals("element", assertNotNull(OdMain.handoff(key, handoff::get)).topic)
        assertEquals("link", assertNotNull(OdMain.handoff(key, (handoff + ("topic" to "link")).let { it::get })).topic)
        assertNull(OdMain.handoff(key, (handoff + ("topic" to "link")).let { it::get })?.feed)
    }

    @Test
    fun aFeedRowsHandOffNamesTheFeed() {
        val fed = handoff + ("topic" to "feedlink") + ("feed" to "Fires")
        val taken = assertNotNull(OdMain.handoff(key, fed::get))
        assertEquals("feedlink", taken.topic)
        assertEquals("Fires", taken.feed)
        assertEquals("ODMAIN.4f2a-11:x_y", taken.uid)
    }

    @Test
    fun aFeedNameALinkCannotCarryIsLeftOut() {
        for (feed in listOf("", "a|b", "x".repeat(65), "a\nb", "a\u202Eb", "a\uD83E")) {
            val fed = handoff + ("topic" to "feedlink") + ("feed" to feed)
            assertNull(assertNotNull(OdMain.handoff(key, fed::get)).feed, feed)
        }
        assertNull(assertNotNull(OdMain.handoff(key, (handoff + ("topic" to "feedlink")).let { it::get })).feed)
    }

    @Test
    fun onlyAFeedRowsHandOffCarriesAFeed() {
        for (topic in listOf("element", "link")) {
            val fed = handoff + ("topic" to topic) + ("feed" to "Fires")
            assertNull(assertNotNull(OdMain.handoff(key, fed::get)).feed, topic)
        }
    }

    @Test
    fun dropsAHandOffForATopicNotOffered() {
        val fed = handoff + ("topic" to "feedlink") + ("feed" to "Fires")
        assertNull(OdMain.handoff(key, fed::get, offered = setOf("element", "link")))
        assertNotNull(OdMain.handoff(key, fed::get, offered = setOf("feedlink")))
        assertNull(OdMain.handoff(key, handoff::get, offered = setOf("link")))
        assertNull(OdMain.handoff(key, (handoff + ("topic" to "setting")).let { it::get }, offered = setOf("setting")))
    }

    @Test
    fun aLinkHandOffEndsLikeAnyOther() {
        val taken = assertNotNull(OdMain.handoff(key, (handoff + ("topic" to "link")).let { it::get }))
        assertEquals("open", taken.result(key, State.OPEN)?.get("state"))
        assertEquals("sent", taken.result(key, State.SENT)?.get("state"))
        assertNull(taken.result(key, State.CANCEL))
    }
}
