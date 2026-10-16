package fi.opendefence.atak.matrix

import com.atakmap.comms.NetConnectString
import fi.opendefence.atak.matrix.core.ClientSessions
import org.json.JSONException
import org.json.JSONObject
import java.io.ByteArrayOutputStream
import java.io.IOException
import java.io.InputStream
import java.net.URL
import javax.net.ssl.HttpsURLConnection

/**
 * Zero-touch sign-in (PLAN.md S12; docs/security/zero-touch-sign-in.md): matrixrmapi's client-session route, asked
 * with the user's TAK client certificate through [TakKeySockets]. Its answer is checked ([ClientSessions.check])
 * before it goes anywhere. Blocking: call it off the UI thread. Logs status codes only, never the answer.
 */
internal object ZeroTouch {
    /** What the platform said. */
    sealed interface Outcome

    /** A session for this device. */
    class Issued(
        val session: ClientSessions.Session,
    ) : Outcome

    /** No session: [status] is the HTTP status, or -1 when there was no answer at all. */
    class Failed(
        val status: Int,
    ) : Outcome

    private const val TIMEOUT_MS = 15_000
    private const val MAX_ANSWER = 16 * 1024

    /** A new session for [device], or the renewal of [session], on the deployment [server] that ATAK's [tak] serves. */
    fun request(
        server: String,
        tak: NetConnectString,
        device: String,
        session: String?,
    ): Outcome {
        val body = JSONObject().put("device_id", device)
        if (session != null) body.put("session_id", session)
        val (status, answer) = post(server, tak, "/api/v1/clients/session", body)
        val issued = answer?.let(::parse)?.let { ClientSessions.check(it, server, device) }
        return if (status == HttpsURLConnection.HTTP_OK && issued != null) Issued(issued) else Failed(status)
    }

    /** Ends [session] at MAS, for sign-out; true when matrixrmapi did. */
    fun revoke(
        server: String,
        tak: NetConnectString,
        session: String,
    ): Boolean =
        post(server, tak, "/api/v1/clients/session/revoke", JSONObject().put("session_id", session)).first == HttpsURLConnection.HTTP_OK

    // The status, and the body of a 200; -1 when there was no answer at all.
    private fun post(
        server: String,
        tak: NetConnectString,
        path: String,
        body: JSONObject,
    ): Pair<Int, String?> {
        val connection = URL("https", "matrix.$server", path).openConnection() as HttpsURLConnection
        return try {
            connection.sslSocketFactory = TakKeySockets(tak)
            connection.instanceFollowRedirects = false
            connection.connectTimeout = TIMEOUT_MS
            connection.readTimeout = TIMEOUT_MS
            connection.requestMethod = "POST"
            connection.doOutput = true
            connection.setRequestProperty("Content-Type", "application/json")
            connection.outputStream.use { it.write(body.toString().toByteArray(Charsets.UTF_8)) }
            val status = connection.responseCode
            status to if (status == HttpsURLConnection.HTTP_OK) connection.inputStream.use(::bounded) else null
        } catch (e: IOException) {
            -1 to null
        } catch (e: IllegalStateException) {
            -1 to null // ATAK has no client certificate for that server
        } finally {
            connection.disconnect()
        }
    }

    private fun parse(answer: String): ClientSessions.Session? =
        try {
            val json = JSONObject(answer)
            ClientSessions.Session(
                userId = json.getString("user_id"),
                deviceId = json.getString("device_id"),
                sessionId = json.getString("session_id"),
                accessToken = json.getString("access_token"),
                expiresInSeconds = json.getLong("expires_in"),
            )
        } catch (e: JSONException) {
            null
        }

    // At most MAX_ANSWER bytes: anything longer is not an answer of the route's.
    private fun bounded(input: InputStream): String {
        val out = ByteArrayOutputStream()
        val buffer = ByteArray(4096)
        while (true) {
            val n = input.read(buffer)
            if (n < 0) break
            if (out.size() + n > MAX_ANSWER) throw IOException("answer too long")
            out.write(buffer, 0, n)
        }
        return out.toString("UTF-8")
    }
}
