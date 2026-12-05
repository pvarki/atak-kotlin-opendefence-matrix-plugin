package fi.opendefence.atak.matrix.core

import kotlin.test.Test
import kotlin.test.assertEquals

class PaneFitTest {
    @Test
    fun takesTheCapWhereTheNeedOrTheRoomIsUnknown() {
        assertEquals(PaneFit.CAP, PaneFit.steps(0, 2000))
        assertEquals(PaneFit.CAP, PaneFit.steps(-5, 2000))
        assertEquals(PaneFit.CAP, PaneFit.steps(100, 0))
        assertEquals(PaneFit.CAP, PaneFit.steps(100, -1))
    }

    @Test
    fun takesExactlyWhatTheScreenNeeds() {
        assertEquals(10, PaneFit.steps(400, 2000))
    }

    @Test
    fun roundsUpToAWholeStep() {
        assertEquals(11, PaneFit.steps(401, 2000))
        assertEquals(1, PaneFit.steps(1, 2000))
    }

    @Test
    fun neverTakesMoreThanHalf() {
        assertEquals(25, PaneFit.steps(1000, 2000))
        assertEquals(25, PaneFit.steps(1999, 2000))
    }

    @Test
    fun doesNotOverflowOnAHugeNeed() {
        assertEquals(25, PaneFit.steps(Int.MAX_VALUE, 1))
    }

    @Test
    fun sharesTheRoomInFiftieths() {
        assertEquals(0.5, PaneFit.share(25))
        assertEquals(0.2, PaneFit.share(10))
    }
}
