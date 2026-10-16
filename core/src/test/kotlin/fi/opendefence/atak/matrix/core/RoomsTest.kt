package fi.opendefence.atak.matrix.core

import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertNull
import kotlin.test.assertTrue

class RoomsTest {
    private val server = "whole-quail.example"

    @Test
    fun picksTheDeploymentSpace() {
        val spaces = listOf("!own:x" to "#mine:$server", "!dep:x" to "#whole-quail-space:$server")
        assertEquals("!dep:x", Rooms.deploymentSpace(spaces, server))
    }

    @Test
    fun picksTheOnlySpace() = assertEquals("!only:x", Rooms.deploymentSpace(listOf("!only:x" to null), server))

    @Test
    fun picksNoneWhenUnclear() {
        assertNull(Rooms.deploymentSpace(emptyList(), server))
        assertNull(Rooms.deploymentSpace(listOf("!a:x" to null, "!b:x" to "#b:$server"), server))
        // Another server's deployment space is not ours.
        assertNull(Rooms.deploymentSpace(listOf("!a:x" to "#d-space:elsewhere", "!b:x" to null), server))
    }

    @Test
    fun keepsTheSpacePowerAndMakesTheCreatorAdmin() {
        val space = mapOf("@bot:s" to 200L, "@admin:s" to 100L, "@user:s" to 0L)
        assertEquals(mapOf("@bot:s" to 200, "@admin:s" to 100, "@me:s" to 100), Rooms.users(space, "@me:s"))
    }

    @Test
    fun neverLowersACreatorWhoRanksHigher() = assertEquals(mapOf("@me:s" to 150), Rooms.users(mapOf("@me:s" to 150L), "@me:s"))

    @Test
    fun capsAnOutsizedLevel() = assertEquals(Int.MAX_VALUE, Rooms.users(mapOf("@x:s" to Long.MAX_VALUE), "@me:s")["@x:s"])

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
