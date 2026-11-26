package fi.opendefence.atak.matrix.core

/**
 * A person's name as the chat shows it. The platform names each user "<callsign> <deployment>", and the deployment is
 * the first label of its server name, so within one's own deployment the second word says nothing and takes room. It
 * is dropped only there: a name from another server keeps it, and a name that is nothing else stays whole.
 */
object DisplayName {
    /** [name] of [userId], without the own deployment when [userId] is on [ownServer]. */
    fun shown(
        name: String,
        userId: String,
        ownServer: String?,
    ): String = if (ownServer.isNullOrEmpty() || userId.substringAfter(':', "") != ownServer) name else withoutDeployment(name, ownServer)

    /** [name] without a last word that is [ownServer]'s deployment, as for a direct message's room name. */
    fun withoutDeployment(
        name: String,
        ownServer: String?,
    ): String {
        val deployment = ownServer.orEmpty().substringBefore('.')
        if (deployment.isEmpty()) return name
        val words = name.trim().split(' ').filter { it.isNotEmpty() }
        if (words.size < 2 || !words.last().equals(deployment, ignoreCase = true)) return name
        return words.dropLast(1).joinToString(" ")
    }
}
