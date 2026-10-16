package fi.opendefence.atak.matrix.service

import kotlinx.coroutines.runBlocking
import org.matrix.rustcomponents.sdk.WidgetCapabilities
import org.matrix.rustcomponents.sdk.WidgetEventFilter
import uniffi.matrix_sdk.Intent
import kotlin.test.Test
import kotlin.test.assertEquals

class CallWidgetsTest {
    private val member = WidgetEventFilter.StateWithType("org.matrix.msc3401.call.member")
    private val keys = WidgetEventFilter.MessageLikeWithType("io.element.call.encryption_keys")
    private val message = WidgetEventFilter.MessageLikeWithType("m.room.message")
    private val name = WidgetEventFilter.StateWithType("m.room.name")

    private fun capabilities(
        read: List<WidgetEventFilter>,
        send: List<WidgetEventFilter>,
        all: Boolean,
    ) = WidgetCapabilities(read, send, all, all, all, all, all)

    private val needed = capabilities(listOf(member, keys), listOf(member, keys), all = false).copy(sendDelayedEvent = true)

    private fun grant(asked: WidgetCapabilities) = runBlocking { CallGrant(needed).acquireCapabilities(asked) }

    @Test
    fun grantsWhatElementCallNeeds() {
        val asked = capabilities(listOf(member, keys), listOf(member), all = false).copy(sendDelayedEvent = true)
        assertEquals(asked, grant(asked))
    }

    @Test
    fun neverGrantsMoreThanItNeeds() {
        // A hostile page asks to read and send messages, rename the room, and every other power.
        val asked = capabilities(listOf(member, message), listOf(keys, message, name), all = true)
        val granted = grant(asked)
        assertEquals(listOf(member), granted.read)
        assertEquals(listOf(keys), granted.send)
        assertEquals(needed.copy(read = listOf(member), send = listOf(keys)), granted)
    }

    @Test
    fun aDirectMessageRingsAndKeepsItsKind() {
        assertEquals(Intent.START_CALL_DM, callIntent(direct = true, joining = false, video = true))
        assertEquals(Intent.START_CALL_DM_VOICE, callIntent(direct = true, joining = false, video = false))
        assertEquals(Intent.JOIN_EXISTING_DM, callIntent(direct = true, joining = true, video = true))
        assertEquals(Intent.JOIN_EXISTING_DM_VOICE, callIntent(direct = true, joining = true, video = false))
    }

    @Test
    fun aRoomStartsOrJoinsItsCall() {
        assertEquals(Intent.START_CALL, callIntent(direct = false, joining = false, video = false))
        assertEquals(Intent.JOIN_EXISTING, callIntent(direct = false, joining = true, video = true))
    }
}
