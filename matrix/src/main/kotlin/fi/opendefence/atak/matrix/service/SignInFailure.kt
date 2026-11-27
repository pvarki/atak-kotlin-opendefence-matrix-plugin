package fi.opendefence.atak.matrix.service

import fi.opendefence.atak.matrix.core.OtherServer
import org.matrix.rustcomponents.sdk.ClientBuildException
import org.matrix.rustcomponents.sdk.OAuthException

/** What the pane says when a browser sign-in could not start. The log keeps the exception itself. */
internal object SignInFailure {
    const val WHAT = "Could not start the sign-in"

    /**
     * A deployment that does not serve Matrix discovery at its server name answers with a web page or nothing, and
     * the SDK's parser error tells the user nothing: name the server instead. [server] has passed Matrix's hostname
     * check. [typed] is a server the user typed, so the advice is to check the address, not to ask an administrator.
     */
    fun detail(
        server: String,
        error: Exception,
        typed: Boolean = false,
    ): String =
        when {
            noDiscovery(error) && typed -> "No Matrix server found at $server. Check the address."
            noDiscovery(error) -> "No Matrix sign-in found at $server. Ask the deployment's administrator."
            error is OAuthException.NotSupported -> "$server does not offer sign-in in the browser, which OD Matrix needs."
            else -> error.message?.let { "$WHAT: $it" } ?: WHAT
        }

    /** What a deployment check found, from the error it ended with or null: one of [OtherServer]'s codes. */
    fun check(error: Exception?): Int =
        when {
            error == null -> OtherServer.FOUND
            noDiscovery(error) -> OtherServer.NONE
            else -> OtherServer.UNKNOWN
        }

    /** The host answered over TLS, but with no Matrix discovery: a web page, or nothing at its well-known path. */
    fun noDiscovery(error: Exception) =
        error is ClientBuildException.WellKnownDeserializationException || error is ClientBuildException.WellKnownLookupFailed
}
