package fi.opendefence.atak.matrix.service

import java.io.ByteArrayInputStream
import java.io.ByteArrayOutputStream
import java.io.InputStreamReader
import java.io.OutputStreamWriter
import java.util.Properties

/** What a signed-in Matrix process keeps between runs, besides the SDK's own stores. Always stored sealed. */
internal data class SessionRecord(
    val serverName: String,
    val extraCa: String?,
    val storeDir: String,
    val accessToken: String,
    val refreshToken: String?,
    val userId: String,
    val deviceId: String,
    val homeserverUrl: String,
    val oauthData: String?,
    val slidingSync: String,
    // Zero-touch sign-in (docs/security/zero-touch-sign-in.md): matrixrmapi's session, and when to ask for its renewal
    // (ms since the epoch).
    val clientSession: String? = null,
    val renewAt: Long? = null,
    // A session on a server the user typed, not the deployment's (docs/decisions.md B20).
    val typed: Boolean = false,
) {
    fun encode(): ByteArray {
        val props = Properties()
        fields().forEach { (key, value) -> if (value != null) props.setProperty(key, value) }
        return ByteArrayOutputStream().also { out -> OutputStreamWriter(out, Charsets.UTF_8).use { props.store(it, null) } }.toByteArray()
    }

    private fun fields() =
        listOf(
            "serverName" to serverName,
            "extraCa" to extraCa,
            "storeDir" to storeDir,
            "accessToken" to accessToken,
            "refreshToken" to refreshToken,
            "userId" to userId,
            "deviceId" to deviceId,
            "homeserverUrl" to homeserverUrl,
            "oauthData" to oauthData,
            "slidingSync" to slidingSync,
            "clientSession" to clientSession,
            "renewAt" to renewAt?.toString(),
            "typed" to (if (typed) "true" else null),
        )

    companion object {
        fun decode(bytes: ByteArray): SessionRecord {
            val props = Properties().apply { InputStreamReader(ByteArrayInputStream(bytes), Charsets.UTF_8).use(::load) }

            fun need(key: String) = requireNotNull(props.getProperty(key)) { "session record lacks $key" }
            return SessionRecord(
                serverName = need("serverName"),
                extraCa = props.getProperty("extraCa"),
                storeDir = need("storeDir"),
                accessToken = need("accessToken"),
                refreshToken = props.getProperty("refreshToken"),
                userId = need("userId"),
                deviceId = need("deviceId"),
                homeserverUrl = need("homeserverUrl"),
                oauthData = props.getProperty("oauthData"),
                slidingSync = need("slidingSync"),
                clientSession = props.getProperty("clientSession"),
                renewAt = props.getProperty("renewAt")?.toLongOrNull(),
                typed = props.getProperty("typed") == "true",
            )
        }
    }
}
