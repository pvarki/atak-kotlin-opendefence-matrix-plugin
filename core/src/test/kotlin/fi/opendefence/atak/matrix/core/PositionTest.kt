package fi.opendefence.atak.matrix.core

import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertNull
import kotlin.test.assertTrue

class PositionTest {
    private val helsinki = Position(60.169857, 24.938379, 5.0)

    @Test
    fun writesAGeoUri() = assertEquals("geo:60.169857,24.938379;u=5", helsinki.geoUri())

    @Test
    fun readsItBack() = assertEquals(helsinki, Position.parse(helsinki.geoUri()))

    @Test
    fun readsWithoutAccuracy() = assertEquals(Position(-33.5, 151.0, 0.0), Position.parse("geo:-33.5,151"))

    @Test
    fun refusesWhatIsNotAPosition() {
        assertNull(Position.parse("geo:91,10"))
        assertNull(Position.parse("geo:10,181"))
        assertNull(Position.parse("geo:0,0"))
        assertNull(Position.parse("geo:60.1,24.9;crs=wgs84"))
        assertNull(Position.parse("geo:60.1,24.9;u=5 javascript:x"))
        assertNull(Position.parse("geo:" + "1".repeat(200)))
        assertNull(Position.of(Double.NaN, 24.0, 1.0))
    }

    @Test
    fun measuresDistance() {
        val north = Position(60.169857 + 0.001, 24.938379, 5.0)
        assertEquals(111.2, helsinki.metresTo(north), 0.5)
    }

    @Test
    fun lineIsDueWhenMovedOrStale() {
        val near = Position(60.1699, 24.9384, 5.0)
        val far = Position(60.1710, 24.9384, 5.0)
        assertTrue(Position.lineDue(null, 0, helsinki, 1_000))
        assertFalse(Position.lineDue(helsinki, 0, near, 60_000))
        assertTrue(Position.lineDue(helsinki, 0, far, 60_000))
        assertTrue(Position.lineDue(helsinki, 0, near, Position.STALE_MS + 1))
    }

    @Test
    fun dropsOnlyATrailingLine() {
        assertEquals("Moving north", Position.withoutLine("Moving north\n\n📍 35V LG 81050 42081"))
        assertEquals("📍 here\nthen more", Position.withoutLine("📍 here\nthen more"))
        assertEquals("No line", Position.withoutLine("No line"))
        assertEquals("", Position.withoutLine("📍 35V LG 81050 42081"))
        assertEquals("Moving north", Position.withoutLine("Moving north\n📍 a\n\n📍 35V LG 81050 42081").substringBefore('\n'))
    }

    @Test
    fun anEditKeepsTheLine() {
        assertEquals("Moving east\n\n📍 35V LG 81050 42081", Position.keepLine("Moving north\n\n📍 35V LG 81050 42081", "Moving east"))
        assertEquals("Moving east", Position.keepLine("Moving north", "Moving east"))
    }
}
