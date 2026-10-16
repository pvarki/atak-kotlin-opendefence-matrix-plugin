package fi.opendefence.atak.matrix.core

/**
 * Zero-touch sign-in (PLAN.md S12, docs/security/zero-touch-sign-in.md): what matrixrmapi's client-session route may
 * answer, and when a session is renewed. Its answer crosses into the Matrix process, so every field is checked here
 * first, on both sides of the binder: a user on the deployment's own server, the device ODMatrix asked for, a ULID,
 * a token of plain characters, and a sane lifetime.
 */
object ClientSessions {
    private val device = Regex("[A-Z0-9]{10}")
    private val ulid = Regex("[0-9A-HJKMNP-TV-Z]{26}")
    private val localpart = Regex("[a-z0-9._=/+-]{1,200}")
    private const val MAX_TOKEN = 4096
    private const val MIN_LIFETIME_S = 300L
    private const val MAX_LIFETIME_S = 30L * 24 * 3600

    /** The device id ODMatrix generates and keeps: what matrix-rust-sdk would, and matrixrmapi accepts. */
    fun isDevice(id: String): Boolean = device.matches(id)

    /** A session as matrixrmapi answers it. */
    class Session(
        val userId: String,
        val deviceId: String,
        val sessionId: String,
        val accessToken: String,
        val expiresInSeconds: Long,
    )

    /** [answer] when it is a session for [device] on [server]; null for anything else. */
    fun check(
        answer: Session,
        server: String,
        device: String,
    ): Session? =
        answer.takeIf {
            isDevice(device) &&
                it.deviceId == device &&
                it.userId.startsWith("@") &&
                it.userId.substringAfter(':', "") == server &&
                localpart.matches(it.userId.substring(1).substringBefore(':')) &&
                ulid.matches(it.sessionId) &&
                it.accessToken.length in 1..MAX_TOKEN &&
                it.accessToken.all { c -> c in '!'..'~' } &&
                it.expiresInSeconds in MIN_LIFETIME_S..MAX_LIFETIME_S
        }

    /** When a session issued at [issuedAtMs] is renewed: halfway through its life, so a day offline costs nothing. */
    fun renewAt(
        issuedAtMs: Long,
        expiresInSeconds: Long,
    ): Long = issuedAtMs + expiresInSeconds * 1000 / 2
}
