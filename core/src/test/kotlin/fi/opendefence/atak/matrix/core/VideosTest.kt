package fi.opendefence.atak.matrix.core

import fi.opendefence.atak.matrix.core.Videos.Container
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNull

class VideosTest {
    @Test
    fun aPhoneRecordingGoesIntoMp4() {
        assertEquals(Container.MP4, Videos.container(listOf("video/avc", "audio/mp4a-latm")))
        assertEquals(Container.MP4, Videos.container(listOf("video/hevc")))
    }

    @Test
    fun vp9AndOpusGoIntoWebm() = assertEquals(Container.WEBM, Videos.container(listOf("video/x-vnd.on2.vp9", "audio/opus")))

    @Test
    fun refusesWhatTheMuxerCannotWriteOrMixes() {
        assertNull(Videos.container(listOf("audio/mp4a-latm")))
        assertNull(Videos.container(listOf("video/avc", "video/avc")))
        assertNull(Videos.container(listOf("video/avc", "audio/mp4a-latm", "audio/mp4a-latm")))
        assertNull(Videos.container(listOf("video/avc", "audio/opus")))
        assertNull(Videos.container(listOf("video/avc", "text/3gpp-tt")))
        assertNull(Videos.container(listOf("video/av01")))
    }

    @Test
    fun aTurnedVideoShowsTurned() {
        assertEquals(1080 to 1920, Videos.shown(1920, 1080, 90))
        assertEquals(1080 to 1920, Videos.shown(1920, 1080, -90))
        assertEquals(1920 to 1080, Videos.shown(1920, 1080, 180))
    }
}
