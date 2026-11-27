package fi.opendefence.atak.matrix.service

import fi.opendefence.atak.matrix.core.OtherServer
import org.matrix.rustcomponents.sdk.ClientBuildException
import org.matrix.rustcomponents.sdk.OAuthException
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

    @Test
    fun asksToCheckTheAddressWhenTheTypedServerHasNoDiscovery() =
        assertEquals(
            "No Matrix server found at alpha.deployment.example. Check the address.",
            SignInFailure.detail(server, ClientBuildException.WellKnownDeserializationException("expected value"), typed = true),
        )

    @Test
    fun namesAServerWithoutBrowserSignIn() =
        assertEquals(
            "alpha.deployment.example does not offer sign-in in the browser, which OD Matrix needs.",
            SignInFailure.detail(server, OAuthException.NotSupported("no OAuth")),
        )

    @Test
    fun aFoundDeploymentChecksAsFound() = assertEquals(OtherServer.FOUND, SignInFailure.check(null))

    @Test
    fun noDiscoveryChecksAsNone() = assertEquals(OtherServer.NONE, SignInFailure.check(ClientBuildException.WellKnownLookupFailed("404")))

    @Test
    fun anUnreachableServerChecksAsUnknown() =
        assertEquals(OtherServer.UNKNOWN, SignInFailure.check(ClientBuildException.ServerUnreachable("tls")))

    @Test
    fun anyOtherErrorChecksAsUnknown() = assertEquals(OtherServer.UNKNOWN, SignInFailure.check(IllegalArgumentException()))
}
