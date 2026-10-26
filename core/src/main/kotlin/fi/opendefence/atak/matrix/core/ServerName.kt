package fi.opendefence.atak.matrix.core

/**
 * The Matrix server name of an OpenDefence deployment, from ATAK's TAK server connect string (`host:port:proto`).
 * The platform serves TAK at `tak.<domain>` and Matrix discovery at `https://<domain>/.well-known/matrix/client`, so
 * the server name is the host without its `tak.` label (docs/architecture.md). Anything else yields null, never a
 * guess.
 */
object ServerName {
    private val label = Regex("[a-z0-9]([a-z0-9-]{0,61}[a-z0-9])?")

    fun fromConnectString(connect: String): String? {
        val host = connect.substringBefore(':').trim().lowercase()
        val labels = host.split('.')
        if (labels.size < 3 || labels.first() != "tak" || !labels.all(label::matches) || host.length > 253) return null
        return labels.drop(1).joinToString(".")
    }
}
