package fi.opendefence.atak.matrix.service

/**
 * Where the browser sign-in finds the homeserver of [serverName] (docs/architecture.md, Finding the homeserver): the
 * server name's own Matrix discovery, as the platform serves it, else `synapse.<domain>`'s, where the docker-compose
 * deployment serves it while its server name answers with the Deploy App's page. Only that answer moves the lookup
 * on; any other failure is final, and so is synapse.<domain>'s own. Zero-touch sign-in never asks synapse.<domain>:
 * it needs no tap, so a name it reaches must be one the deployment declares. The deployment check (Matrix.checkServer)
 * asks it with no tap too, but adopts nothing (docs/architecture.md).
 */
internal object Discovery {
    suspend fun <T> browserSignIn(
        serverName: String,
        build: suspend (String) -> T,
    ): T =
        try {
            build(serverName)
        } catch (e: Exception) {
            if (!SignInFailure.noDiscovery(e)) throw e
            build("synapse.$serverName")
        }
}
