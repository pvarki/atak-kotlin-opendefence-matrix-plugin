package fi.opendefence.atak.matrix.core

import kotlin.test.Test
import kotlin.test.assertFalse
import kotlin.test.assertTrue

class CallRingTest {
    private val me = "@hawk:example.org"
    private val caller = "@eagle:example.org"
    private val now = 1_800_000_000_000L
    private val notice = CallRing.Notice(caller, now - 5_000, joined = false, declinedBy = emptyList())

    private fun rings(
        direct: Boolean = true,
        with: CallRing.Notice = notice,
        inCall: List<String> = listOf(caller),
    ) = CallRing.rings(direct, me, with, inCall, now)

    @Test
    fun ringsForANewCallInADirectMessage() = assertTrue(rings())

    @Test
    fun aGroupCallOnlyNotifies() = assertFalse(rings(direct = false))

    @Test
    fun neverRingsForItsOwnCall() {
        assertFalse(rings(with = notice.copy(sender = me), inCall = listOf(me)))
    }

    @Test
    fun stopsOnceAnsweredDeclinedOrOver() {
        assertFalse(rings(inCall = listOf(caller, me)))
        assertFalse(rings(with = notice.copy(joined = true)))
        assertFalse(rings(with = notice.copy(declinedBy = listOf(me))))
        assertFalse(rings(inCall = emptyList()))
    }

    @Test
    fun anOldNoticeNoLongerRings() {
        assertTrue(rings(with = notice.copy(sentAtMs = now - CallRing.RING_MS + 1)))
        assertFalse(rings(with = notice.copy(sentAtMs = now - CallRing.RING_MS)))
    }
}
