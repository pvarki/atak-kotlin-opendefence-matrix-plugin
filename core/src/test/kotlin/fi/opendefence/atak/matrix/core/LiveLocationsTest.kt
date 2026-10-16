package fi.opendefence.atak.matrix.core

import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNotEquals
import kotlin.test.assertTrue

class LiveLocationsTest {
    private val server = "example.org"
    private val me = "@hawk:$server"
    private val now = 1_800_000_000_000L
    private val eagle =
        LiveLocations.Share("@eagle:$server", "EAGLE", now - 60_000, 3_600_000, "geo:60.17,24.94;u=8", now - 5_000)

    private fun markers(
        vararg shares: LiveLocations.Share,
        tak: Set<String> = emptySet(),
    ) = LiveLocations.markers(shares.toList(), me, server, tak, now)

    @Test
    fun showsALiveShare() {
        val m = markers(eagle).single()
        assertEquals("@eagle:$server", m.userId)
        assertEquals(60.17, m.position.lat)
        assertEquals(now - 5_000 + LiveLocations.FRESH_MS, m.staleMs)
    }

    @Test
    fun leavesOutTheUserOtherServersAndTakContacts() {
        assertTrue(markers(eagle.copy(userId = me)).isEmpty())
        assertTrue(markers(eagle.copy(userId = "@eagle:elsewhere.org")).isEmpty())
        assertTrue(markers(eagle, tak = setOf(eagle.userId)).isEmpty())
    }

    @Test
    fun leavesOutEndedOldAndBadShares() {
        assertTrue(markers(eagle.copy(timeoutMs = 60_000)).isEmpty())
        assertTrue(markers(eagle.copy(fixMs = now - LiveLocations.FRESH_MS - 1)).isEmpty())
        assertTrue(markers(eagle.copy(fixMs = now + 120_000)).isEmpty())
        assertTrue(markers(eagle.copy(geoUri = null)).isEmpty())
        assertTrue(markers(eagle.copy(geoUri = "geo:91,24")).isEmpty())
    }

    @Test
    fun onePersonOneMarkerAtTheNewestFix() {
        val older = eagle.copy(geoUri = "geo:61,25", fixMs = now - 50_000)
        assertEquals(60.17, markers(older, eagle).single().position.lat)
    }

    @Test
    fun staysStaleNoLaterThanTheShareEnds() {
        val ending = eagle.copy(timeoutMs = 61_000)
        assertEquals(now + 1_000, markers(ending).single().staleMs)
    }

    @Test
    fun capsTheMarkersAndCleansNames() {
        val many = (0 until LiveLocations.MAX + 5).map { eagle.copy(userId = "@u$it:$server", fixMs = now - it) }
        assertEquals(LiveLocations.MAX, markers(*many.toTypedArray()).size)
        assertEquals("EAGLE", markers(eagle.copy(name = "EAGLE\u0000\n")).single().name)
    }

    @Test
    fun theUidNeverNamesAnythingElse() {
        val uid = LiveLocations.uid("@a..b/c:$server")
        assertTrue(uid.startsWith("odmatrix-live.") && uid.drop(14).all { it in "0123456789abcdef" })
        assertNotEquals(uid, LiveLocations.uid("@a..b/d:$server"))
    }
}
