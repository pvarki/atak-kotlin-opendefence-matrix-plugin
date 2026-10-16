package fi.opendefence.atak.matrix.core

import fi.opendefence.atak.matrix.core.ClientSessions.Session
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertNotNull
import kotlin.test.assertNull
import kotlin.test.assertTrue

class ClientSessionsTest {
    private val server = "whole-quail.example"
    private val device = "ODMXDEVICE"

    private fun answer(
        userId: String = "@hawk:$server",
        deviceId: String = device,
        sessionId: String = "01J" + "0".repeat(23),
        token: String = "mpt_abc123",
        expires: Long = 7 * 24 * 3600,
    ) = Session(userId, deviceId, sessionId, token, expires)

    @Test
    fun acceptsASessionForThisDeviceOnThisServer() {
        assertNotNull(ClientSessions.check(answer(), server, device))
    }

    @Test
    fun refusesAnotherServerUserOrDevice() {
        assertNull(ClientSessions.check(answer(userId = "@hawk:elsewhere.example"), server, device))
        assertNull(ClientSessions.check(answer(userId = "@hawk:$server.evil"), server, device))
        assertNull(ClientSessions.check(answer(userId = "hawk:$server"), server, device))
        assertNull(ClientSessions.check(answer(userId = "@HAWK:$server"), server, device))
        assertNull(ClientSessions.check(answer(deviceId = "OTHERDEVIC"), server, device))
        assertNull(ClientSessions.check(answer(), server, "bad"))
    }

    @Test
    fun refusesOddSessionsTokensAndLifetimes() {
        assertNull(ClientSessions.check(answer(sessionId = "not-a-ulid"), server, device))
        assertNull(ClientSessions.check(answer(token = ""), server, device))
        assertNull(ClientSessions.check(answer(token = "has space"), server, device))
        assertNull(ClientSessions.check(answer(token = "x".repeat(4097)), server, device))
        assertNull(ClientSessions.check(answer(expires = 10), server, device))
        assertNull(ClientSessions.check(answer(expires = 365L * 24 * 3600), server, device))
    }

    @Test
    fun knowsADevice() {
        assertTrue(ClientSessions.isDevice("ODMX12AB9Z"))
        assertFalse(ClientSessions.isDevice("odmx12ab9z"))
        assertFalse(ClientSessions.isDevice("ODMX12AB9Z urn:synapse:admin:*"))
    }

    @Test
    fun renewsHalfwayThrough() = assertEquals(1_000L + 302_400_000L, ClientSessions.renewAt(1_000L, 7 * 24 * 3600))
}
