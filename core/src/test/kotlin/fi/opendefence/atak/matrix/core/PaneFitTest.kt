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
        assertEquals(30, PaneFit.steps(1200, 2000))
    }

    @Test
    fun roundsUpToAWholeStep() {
        assertEquals(31, PaneFit.steps(1201, 2000))
    }

    @Test
    fun neverTakesLessThanHalf() {
        assertEquals(25, PaneFit.steps(1, 2000))
        assertEquals(25, PaneFit.steps(796, 2104))
        assertEquals(25, PaneFit.steps(1000, 2000))
    }

    @Test
    fun neverTakesMoreThanTheCap() {
        assertEquals(36, PaneFit.steps(1440, 2000))
        assertEquals(36, PaneFit.steps(1999, 2000))
    }

    @Test
    fun doesNotOverflowOnAHugeNeed() {
        assertEquals(36, PaneFit.steps(Int.MAX_VALUE, 1))
    }

    @Test
    fun sharesTheRoomInFiftieths() {
        assertEquals(0.72, PaneFit.share(36))
        assertEquals(0.2, PaneFit.share(10))
    }
}
