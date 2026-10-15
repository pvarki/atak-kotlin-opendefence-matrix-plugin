package fi.opendefence.atak.matrix.core

import kotlin.test.Test
import kotlin.test.assertEquals

class VoiceTest {
    @Test
    fun keepsTheLoudestOfEachShare() = assertEquals(listOf(0.5f, 0.9f), Voice.waveform(listOf(0.1f, 0.5f, 0.9f, 0.2f), 2))

    @Test
    fun keepsAShortRecordingAsItIs() = assertEquals(listOf(0.3f, 1f, 0f), Voice.waveform(listOf(0.3f, 7f, Float.NaN), 100))

    @Test
    fun hasNoBarsForNothing() {
        assertEquals(emptyList(), Voice.waveform(emptyList(), 100))
        assertEquals(emptyList(), Voice.waveform(listOf(0.5f), 0))
    }

    @Test
    fun spreadsAnUnevenShare() = assertEquals(3, Voice.waveform(List(7) { it / 7f }, 3).size)

    @Test
    fun showsLengthsAsAClock() {
        assertEquals("0:01", Voice.clock(300))
        assertEquals("0:02", Voice.clock(2_900))
        assertEquals("0:07", Voice.clock(7_000))
        assertEquals("12:30", Voice.clock(750_000))
        assertEquals("0:00", Voice.clock(-5))
    }
}
