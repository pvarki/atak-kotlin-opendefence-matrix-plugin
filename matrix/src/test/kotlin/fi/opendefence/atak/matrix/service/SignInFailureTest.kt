package fi.opendefence.atak.matrix.service

import org.matrix.rustcomponents.sdk.ClientBuildException
import kotlin.test.Test
import kotlin.test.assertEquals

class SignInFailureTest {
    private val server = "alpha.deployment.example"
    private val noMatrix = "No Matrix sign-in found at alpha.deployment.example. Ask the deployment's administrator."

    @Test
    fun namesTheDeploymentWhenDiscoveryIsNotJson() =
        assertEquals(
            noMatrix,
            SignInFailure.detail(server, ClientBuildException.WellKnownDeserializationException("expected value at line 1 column 1")),
        )

    @Test
    fun namesTheDeploymentWhenDiscoveryIsMissing() =
        assertEquals(noMatrix, SignInFailure.detail(server, ClientBuildException.WellKnownLookupFailed("404")))

    @Test
    fun keepsTheCauseOfAnyOtherFailure() =
        assertEquals(
            "Could not start the sign-in: not a server name",
            SignInFailure.detail(server, IllegalArgumentException("not a server name")),
        )

    @Test
    fun saysSoWhenThereIsNoCause() = assertEquals("Could not start the sign-in", SignInFailure.detail(server, RuntimeException()))
}
