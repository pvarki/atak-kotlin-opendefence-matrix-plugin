package fi.opendefence.atak.matrix.core

/**
 * When ODMatrix starts its sign-in by itself (docs/features.md, Sign-in): the first time ATAK is connected to a
 * deployment's TAK server, as the Deploy App's "Auto import package" leaves it, while nobody is signed in and ATAK is
 * in front. Once per deployment, ever: a sign-out or a cancelled browser is respected, and the Sign in button stays.
 */
object AutoSignIn {
    /** The deployment to sign in to now, or null to wait for the user. [tried] are the deployments already started. */
    fun serverToStart(
        signedOut: Boolean,
        inFront: Boolean,
        server: String?,
        tried: Set<String>,
    ): String? = server?.takeIf { signedOut && inFront && it !in tried }
}
