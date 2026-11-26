package fi.opendefence.atak.matrix.core

import kotlin.test.Test
import kotlin.test.assertFalse
import kotlin.test.assertTrue

class RoomIdTest {
    // Room version 12: '!' then the create event's sha256, unpadded URL-safe base64, and no server name.
    private val v12 = "!" + "aB3_-".repeat(8) + "xYz"

    @Test
    fun acceptsAClassicRoomId() {
        assertTrue(RoomId.isValid("!OGEhHVWSdvArJzumhm:alpha.deployment.example"))
        assertTrue(RoomId.isValid("!a.b_c=d/e+f-g:example"))
    }

    @Test
    fun acceptsARoomVersion12Id() {
        assertTrue(v12.length == 44)
        assertTrue(RoomId.isValid(v12))
    }

    @Test
    fun refusesAVersion12IdOfAnotherLength() {
        assertFalse(RoomId.isValid(v12.dropLast(1)))
        assertFalse(RoomId.isValid(v12 + "a"))
    }

    @Test
    fun refusesAVersion12IdWithStandardBase64() {
        assertFalse(RoomId.isValid(v12.replace('_', '/')))
        assertFalse(RoomId.isValid(v12.replace('-', '+')))
    }

    @Test
    fun refusesWhatIsNoRoomId() {
        assertFalse(RoomId.isValid(""))
        assertFalse(RoomId.isValid("!"))
        assertFalse(RoomId.isValid("@hawk:example"))
        assertFalse(RoomId.isValid("#room:example"))
        assertFalse(RoomId.isValid("!opaque:Example"))
        assertFalse(RoomId.isValid("!opaque:example/../x"))
        assertFalse(RoomId.isValid("!opaque id:example"))
        assertFalse(RoomId.isValid(v12.substring(1)))
    }

    @Test
    fun refusesALongId() {
        assertFalse(RoomId.isValid("!" + "a".repeat(201) + ":example"))
        assertFalse(RoomId.isValid("!a:" + "a".repeat(254)))
    }
}
