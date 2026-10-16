package fi.opendefence.atak.matrix.core

import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNull

class AutoSignInTest {
    private val server = "whole-quail.example"

    @Test
    fun startsOnceForANewDeployment() {
        assertEquals(server, AutoSignIn.serverToStart(signedOut = true, inFront = true, server = server, tried = emptySet()))
        assertNull(AutoSignIn.serverToStart(signedOut = true, inFront = true, server = server, tried = setOf(server)))
        assertEquals(server, AutoSignIn.serverToStart(signedOut = true, inFront = true, server = server, tried = setOf("other.example")))
    }

    @Test
    fun waitsWhenSignedInInTheBackgroundOrUnconnected() {
        assertNull(AutoSignIn.serverToStart(signedOut = false, inFront = true, server = server, tried = emptySet()))
        assertNull(AutoSignIn.serverToStart(signedOut = true, inFront = false, server = server, tried = emptySet()))
        assertNull(AutoSignIn.serverToStart(signedOut = true, inFront = true, server = null, tried = emptySet()))
    }
}
