package fi.opendefence.atak.matrix.core

import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertNull
import kotlin.test.assertTrue

class RoomsTest {
    private val server = "alpha.example"

    private val bot = "@matrixrmapi-bot:$server"

    @Test
    fun picksTheSpaceThePlatformMade() {
        val spaces = mapOf("!own:x" to listOf("@me:$server"), "!dep:x" to listOf(bot))
        assertEquals("!dep:x", Rooms.deploymentSpace(spaces, server))
    }

    @Test
    fun picksNoSpaceAUserMade() {
        assertNull(Rooms.deploymentSpace(emptyMap(), server))
        assertNull(Rooms.deploymentSpace(mapOf("!fake:x" to listOf("@mallory:$server")), server))
        // Another server's bot does not make the deployment's space.
        assertNull(Rooms.deploymentSpace(mapOf("!other:x" to listOf("@matrixrmapi-bot:elsewhere")), server))
    }

    // A `users` entry for the creator is refused by a room version 12 server, and a `users` key of any kind replaces
    // the default map, which holds the creator at 100 up to version 11: the request names nobody.
    @Test
    fun namesNoUserInANewRoom() = assertEquals(emptyMap(), Rooms.NEW_ROOM_USERS)

    @Test
    fun letsMembersCallAndOnlyAdminsChangeLevels() {
        assertEquals(Rooms.MEMBER, Rooms.EVENTS["org.matrix.msc3401.call.member"])
        assertEquals(Rooms.ADMIN, Rooms.EVENTS["m.room.power_levels"])
        assertEquals(Rooms.MODERATOR, Rooms.EVENTS["m.room.name"])
    }

    @Test
    fun namesRoles() {
        assertEquals(Rooms.ADMIN, Rooms.role(200))
        assertEquals(Rooms.ADMIN, Rooms.role(100))
        assertEquals(Rooms.MODERATOR, Rooms.role(75))
        assertEquals(Rooms.MEMBER, Rooms.role(49))
        assertEquals(Rooms.MEMBER, Rooms.role(-1))
    }

    @Test
    fun actsOnlyOnLowerRanks() {
        assertTrue(Rooms.outranks(100, 50))
        assertFalse(Rooms.outranks(100, 100))
        assertFalse(Rooms.outranks(50, 100))
    }

    @Test
    fun offersRolesUpToTheUsersOwn() {
        assertEquals(listOf(Rooms.MODERATOR, Rooms.ADMIN), Rooms.rolesFor(100, 0))
        assertEquals(listOf(Rooms.MEMBER, Rooms.ADMIN), Rooms.rolesFor(100, 50))
        assertEquals(listOf(Rooms.MEMBER, Rooms.MODERATOR), Rooms.rolesFor(50, 25))
        assertEquals(emptyList(), Rooms.rolesFor(50, 50))
        assertEquals(emptyList(), Rooms.rolesFor(0, 0))
    }

    @Test
    fun checksNames() {
        assertEquals("Recon", Rooms.name("  Recon "))
        assertNull(Rooms.name("   "))
        assertNull(Rooms.name("a".repeat(Rooms.MAX_NAME + 1)))
        assertEquals("a".repeat(Rooms.MAX_NAME), Rooms.name("a".repeat(Rooms.MAX_NAME)))
        assertNull(Rooms.name("two\nlines"))
    }

    @Test
    fun checksTopics() {
        assertEquals("", Rooms.topic("  "))
        assertEquals("Line one\nline two", Rooms.topic("Line one\nline two\n"))
        assertNull(Rooms.topic("bell\u0007"))
        assertNull(Rooms.topic("a".repeat(Rooms.MAX_TOPIC + 1)))
    }
}
