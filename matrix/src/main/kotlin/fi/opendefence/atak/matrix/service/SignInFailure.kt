package fi.opendefence.atak.matrix.service

import org.matrix.rustcomponents.sdk.ClientBuildException

/** What the pane says when a browser sign-in could not start. The log keeps the exception itself. */
internal object SignInFailure {
    const val WHAT = "Could not start the sign-in"

    /**
     * A deployment that does not serve Matrix discovery at its server name answers with a web page or nothing, and
     * the SDK's parser error tells the user nothing: name the server instead. [server] has passed Matrix's hostname
     * check.
     */
    fun detail(
        server: String,
        error: Exception,
    ): String =
        if (noDiscovery(error)) {
            "No Matrix sign-in found at $server. Ask the deployment's administrator."
        } else {
            error.message?.let { "$WHAT: $it" } ?: WHAT
        }

    /** The host answered over TLS, but with no Matrix discovery: a web page, or nothing at its well-known path. */
    fun noDiscovery(error: Exception) =
        error is ClientBuildException.WellKnownDeserializationException || error is ClientBuildException.WellKnownLookupFailed
}
