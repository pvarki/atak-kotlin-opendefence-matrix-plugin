package fi.opendefence.atak.matrix.service

import kotlinx.coroutines.runBlocking
import org.matrix.rustcomponents.sdk.ClientBuildException
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFailsWith

class DiscoveryTest {
    private val server = "alpha.deployment.example"
    private val asked = mutableListOf<String>()

    private fun signIn(vararg answers: Exception?): String =
        runBlocking {
            Discovery.browserSignIn(server) { host ->
                asked += host
                answers[asked.size - 1]?.let { throw it }
                host
            }
        }

    @Test
    fun theServerNameAnswersFirst() {
        assertEquals(server, signIn(null))
        assertEquals(listOf(server), asked)
    }

    @Test
    fun aPageInsteadOfDiscoveryMovesOnToSynapse() {
        assertEquals("synapse.$server", signIn(ClientBuildException.WellKnownDeserializationException("expected value"), null))
        assertEquals(listOf(server, "synapse.$server"), asked)
    }

    @Test
    fun anyOtherFailureIsFinal() {
        assertFailsWith<ClientBuildException.ServerUnreachable> { signIn(ClientBuildException.ServerUnreachable("tls")) }
        assertEquals(listOf(server), asked)
    }

    @Test
    fun synapsesOwnFailureIsTheOneReported() {
        assertFailsWith<ClientBuildException.ServerUnreachable> {
            signIn(ClientBuildException.WellKnownLookupFailed("404"), ClientBuildException.ServerUnreachable("tls"))
        }
        assertEquals(listOf(server, "synapse.$server"), asked)
    }
}
