package fi.opendefence.atak.matrix

import android.os.Handler
import android.os.Looper
import com.atakmap.comms.NetConnectString
import com.atakmap.comms.TAKServerListener
import fi.opendefence.atak.matrix.core.PluginLog
import fi.opendefence.atak.matrix.core.ServerName
import java.util.concurrent.Executors

/**
 * Zero-touch sign-in's steps in ATAK's process (PLAN.md S12; docs/security/zero-touch-sign-in.md): ask matrixrmapi
 * with the TAK certificate of the connected server ([ZeroTouch]), hand the session to the Matrix process, renew it
 * when asked, revoke it at sign-out. Network work runs on its own thread; results come back on the UI thread.
 */
internal class ZeroTouchSignIn(
    private val link: MatrixLink,
    private val log: PluginLog,
) {
    private val work = Executors.newSingleThreadExecutor()
    private val main = Handler(Looper.getMainLooper())

    /**
     * Signs in to the deployment [server] with no tap. [fallback] runs on the UI thread when that cannot happen: a
     * platform without the route, no TAK certificate for the server, no connection, or a refusal.
     */
    fun signIn(
        server: String,
        fallback: () -> Unit,
    ) = link.clientDevice { device ->
        run {
            val outcome = takFor(server)?.let { ZeroTouch.request(server, it, device, null) }
            if (outcome is ZeroTouch.Issued) {
                link.adoptSession(server, outcome.session) { took -> if (!took) fallback() }
            } else {
                log.info("zero-touch sign-in unavailable (${(outcome as? ZeroTouch.Failed)?.status ?: "no TAK connection"})")
                main.post(
                    object : Runnable {
                        override fun run() = fallback()
                    },
                )
            }
        }
    }

    /** Renews [session] for [device]; when it cannot yet, the Matrix process asks again within the hour. */
    fun renew(
        server: String,
        device: String,
        session: String,
    ) = run {
        val outcome = takFor(server)?.let { ZeroTouch.request(server, it, device, session) }
        if (outcome is ZeroTouch.Issued) {
            link.adoptSession(server, outcome.session) { took -> if (!took) log.info("a renewed session was not taken") }
        } else {
            log.info("zero-touch renewal unavailable (${(outcome as? ZeroTouch.Failed)?.status ?: "no TAK connection"})")
        }
    }

    /** Revokes [session] at MAS, best effort, then [then] on the UI thread: a session left behind expires by itself. */
    fun revoke(
        server: String,
        session: String,
        then: () -> Unit,
    ) = run {
        val revoked = takFor(server)?.let { ZeroTouch.revoke(server, it, session) } == true
        if (!revoked) log.audit("zero-touch session not revoked at sign-out; it expires by itself")
        main.post(
            object : Runnable {
                override fun run() = then()
            },
        )
    }

    // The connected TAK server of the deployment: its client certificate is the one ATAK uses for it.
    private fun takFor(server: String): NetConnectString? =
        TAKServerListener
            .getInstance()
            ?.connectedServers
            .orEmpty()
            .firstOrNull { ServerName.fromConnectString(it.connectString) == server }
            ?.let { NetConnectString.fromString(it.connectString) }

    private fun run(step: () -> Unit) =
        work.execute(
            object : Runnable {
                override fun run() = step()
            },
        )
}
