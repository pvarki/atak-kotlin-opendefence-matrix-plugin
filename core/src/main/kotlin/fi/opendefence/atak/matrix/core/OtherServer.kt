package fi.opendefence.atak.matrix.core

/**
 * Another Matrix server than the deployment's (docs/decisions.md B20): what the user may type, and when the sign-in
 * card offers it by itself.
 */
object OtherServer {
    /** What [IMatrixService.checkServer] found at a deployment: Matrix discovery, none, or no answer. */
    const val FOUND = 0
    const val NONE = 1
    const val UNKNOWN = 2

    private val label = Regex("[a-z0-9]([a-z0-9-]{0,61}[a-z0-9])?")

    /**
     * The server name in [input], in lower case: a host name, also as `https://host` or `https://host/`. Nothing
     * else: no http, port, path or user, and the last label starts with a letter, so no IP address in any form. Null
     * when [input] is not one.
     */
    fun parse(input: String): String? {
        var host = input.trim().lowercase()
        if (host.startsWith("https://")) host = host.removePrefix("https://").removeSuffix("/")
        val labels = host.split('.')
        if (labels.size < 2 || host.length > 253 || !labels.all(label::matches)) return null
        if (!labels.last().first().isLetter()) return null
        return host
    }

    /**
     * Whether the sign-in card shows the other-server field: the user chose it in Settings ([chosen]), no deployment
     * is connected ([deployment] null), or the connected deployment serves no Matrix ([noMatrixAt] is it).
     */
    fun offered(
        chosen: Boolean,
        deployment: String?,
        noMatrixAt: String?,
    ): Boolean = chosen || deployment == null || deployment == noMatrixAt
}
