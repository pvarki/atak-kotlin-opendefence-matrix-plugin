package fi.opendefence.atak.matrix

import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.os.Handler
import android.os.Looper
import com.atakmap.android.ipc.AtakBroadcast
import fi.opendefence.atak.matrix.core.OdMain

/**
 * Send to Matrix behind ODMain's Send to… (PLAN.md S19): while ODMain answers, ODMatrix offers "To Element" there and
 * adds no radial button of its own. [OdMain] checks every message; this only moves them over ATAK's bus, reading each
 * extra with getStringExtra. Main thread only.
 */
internal class OdMainLink(
    private val version: String,
    private val handoff: (OdMain.Call, reply: (OdMain.State) -> Unit) -> Unit,
) {
    private val main = Handler(Looper.getMainLooper())
    private var key = ""
    private var ping = "" // the id of the latest PING: only its reply counts
    private var nonce: String? = null // ODMain's, from that reply
    private var signedIn = false

    private val absent =
        object : Runnable {
            override fun run() {
                nonce = null
            }
        }

    private val receiver =
        object : BroadcastReceiver() {
            override fun onReceive(
                c: Context,
                intent: Intent,
            ) {
                when (intent.action) {
                    OdMain.PING_RESULT -> replied(intent)

                    // Anyone can send one: only a cue, never a nonce.
                    OdMain.DISCOVER -> if (nonce != null && intent.getStringExtra("nonce") == nonce) offer() else ask()

                    OdMain.HANDOFF -> OdMain.handoff(key, intent::getStringExtra)?.let { call -> handoff(call) { answer(call, it) } }
                }
            }
        }

    fun start() {
        key = OdMain.token()
        val filter = AtakBroadcast.DocumentedIntentFilter(OdMain.PING_RESULT)
        filter.addAction(OdMain.DISCOVER)
        filter.addAction(OdMain.HANDOFF)
        AtakBroadcast.getInstance().registerReceiver(receiver, filter)
        ask()
    }

    fun stop() {
        signedIn(false)
        AtakBroadcast.getInstance().unregisterReceiver(receiver)
        main.removeCallbacks(absent)
        nonce = null
    }

    /** Offered while signed in, withdrawn at sign-out. */
    fun signedIn(now: Boolean) {
        if (now == signedIn) return
        signedIn = now
        if (now) ask() else nonce?.let { send(OdMain.WITHDRAW, OdMain.withdraw(it)) }
    }

    /**
     * Whether ODMain answered the latest PING. It asks again, so that the next menu knows.
     * ponytail: a menu shows what the last PING said; an ODMain unloaded mid-run brings the button back one menu late.
     */
    fun answering(): Boolean = (nonce != null).also { ask() }

    private fun ask() {
        ping = OdMain.token()
        main.removeCallbacks(absent)
        main.postDelayed(absent, ABSENT_MS)
        send(OdMain.PING, OdMain.ping(ping))
    }

    private fun replied(intent: Intent) {
        val got = OdMain.nonce(ping, intent::getStringExtra) ?: return
        main.removeCallbacks(absent)
        nonce = got
        offer()
    }

    // A repeat of an offer ODMain holds is free.
    private fun offer() {
        val held = nonce ?: return
        if (signedIn) send(OdMain.OFFER, OdMain.offer(held, key, version))
    }

    private fun answer(
        call: OdMain.Call,
        state: OdMain.State,
    ) = call.result(key, state)?.let { send(OdMain.RESULT, it) }

    private fun send(
        action: String,
        extras: Map<String, String>,
    ) = AtakBroadcast.getInstance().sendBroadcast(Intent(action).apply { extras.forEach { (k, v) -> putExtra(k, v) } })

    private companion object {
        const val ABSENT_MS = 500L // ODMain's contract: no reply in 500 ms means it is absent
    }
}
