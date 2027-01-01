package fi.opendefence.atak.matrix

import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.os.Handler
import android.os.Looper
import android.os.SystemClock
import com.atakmap.android.ipc.AtakBroadcast
import com.atakmap.android.navigation.NavButtonManager
import fi.opendefence.atak.matrix.core.OdMain

/**
 * Send to Matrix behind ODMain's Send to… (docs/features.md, ODMain): while ODMain answers, ODMatrix offers "Chat…"
 * there and adds no radial button of its own. And "Link in chat…", the feed row's link and the admin's chat for map
 * links (docs/features.md, Map links), as far as ODMain's PING reply says it takes them. And Chat on ODMain's thumb bar,
 * drawn from the toolbar item the plugin's package names, with the unread count; a tap on it does as the toolbar item
 * does. [OdMain] checks every message; this only moves them over ATAK's bus, reading each extra with getStringExtra.
 * Main thread only.
 */
internal class OdMainLink(
    private val context: Context,
    private val version: String,
    private val tapped: () -> Unit,
    private val links: LinkDefaults,
    private val picker: RoomPicker,
    private val handoff: (OdMain.Call, reply: (OdMain.State) -> Unit) -> Unit,
) {
    private val icon = context.packageName
    private val main = Handler(Looper.getMainLooper())
    private var key = ""
    private var ping = "" // the id of the latest PING: only its reply counts
    private var nonce: String? = null // ODMain's, from that reply
    private var has = emptySet<String>() // what that reply says ODMain takes beyond the first offers
    private var signedIn = false
    private var unread = 0
    private var badged = 0L // when the last count went out, in uptime
    private var noted: Pair<String?, String?>? = null // the chat names the last offers carried
    private var notedAt = 0L // when they went out, in uptime

    private val absent =
        object : Runnable {
            override fun run() {
                nonce = null
            }
        }

    private val later =
        object : Runnable {
            override fun run() = badge()
        }

    private val renote =
        object : Runnable {
            override fun run() {
                val held = nonce ?: return
                if (signedIn && names() != noted) offerChoices(held)
            }
        }

    // ODMain refuses a bar button whose toolbar picture ATAK does not hold yet, as when this plugin loads into a running
    // ATAK: the button is offered once the picture is there, and again whenever ATAK's toolbar changes.
    private val toolbar =
        object : NavButtonManager.OnModelListChangedListener {
            override fun onModelListChanged() = offer()
        }

    private val receiver =
        object : BroadcastReceiver() {
            override fun onReceive(
                c: Context,
                intent: Intent,
            ) {
                try {
                    when (intent.action) {
                        OdMain.PING_RESULT -> {
                            replied(intent)
                        }

                        // Anyone can send one: only a cue, never a nonce.
                        OdMain.DISCOVER -> {
                            if (nonce != null && intent.getStringExtra("nonce") == nonce) offer() else ask()
                        }

                        OdMain.HANDOFF -> {
                            OdMain.handoff(key, intent::getStringExtra, offered())?.let { call -> handoff(call) { answer(call, it) } }
                        }

                        // Only while ODMain said it takes the setting: the same guard as for the feed row.
                        OdMain.SETTING -> {
                            if (OdMain.PICK in has) {
                                OdMain.adminChat(key, intent::getStringExtra)?.let { links.admin = it.hash }
                                notes()
                            }
                        }

                        OdMain.SETTING_PICK -> {
                            if (OdMain.PICK in has) OdMain.pick(key, intent::getStringExtra)?.let(::pick)
                        }

                        OdMain.BAR_TAP -> {
                            if (OdMain.tap(key, intent::getStringExtra)) tapped()
                        }
                    }
                } catch (_: RuntimeException) {
                    // An extra that cannot be read is dropped, as ODMain's ApiBridge drops one: nothing may throw on ATAK's
                    // main thread.
                }
            }
        }

    fun start() {
        key = OdMain.token()
        val filter = AtakBroadcast.DocumentedIntentFilter(OdMain.PING_RESULT)
        filter.addAction(OdMain.DISCOVER)
        filter.addAction(OdMain.HANDOFF)
        filter.addAction(OdMain.SETTING)
        filter.addAction(OdMain.SETTING_PICK)
        filter.addAction(OdMain.BAR_TAP)
        AtakBroadcast.getInstance().registerReceiver(receiver, filter)
        NavButtonManager.getInstance()?.addModelListChangedListener(toolbar)
        ask()
    }

    fun stop() {
        signedIn(false)
        AtakBroadcast.getInstance().unregisterReceiver(receiver)
        NavButtonManager.getInstance()?.removeModelListChangedListener(toolbar)
        main.removeCallbacks(absent)
        main.removeCallbacks(later)
        main.removeCallbacks(renote)
        nonce = null
    }

    /** Offered while signed in, withdrawn at sign-out. */
    fun signedIn(now: Boolean) {
        if (now == signedIn) return
        signedIn = now
        if (now) {
            ask()
        } else {
            main.removeCallbacks(renote)
            nonce?.let {
                send(OdMain.WITHDRAW, OdMain.withdraw(it))
                send(OdMain.WITHDRAW, OdMain.withdraw(it, OdMain.LINK))
                if (OdMain.FEED in has) send(OdMain.WITHDRAW, OdMain.withdraw(it, OdMain.FEED_LINK))
                if (OdMain.PICK in has) send(OdMain.SETTING_WITHDRAW, OdMain.settingWithdraw(it))
                send(OdMain.BAR_WITHDRAW, OdMain.barWithdraw(it))
            }
        }
    }

    /**
     * The names the offers carry may have changed: a chat renamed or joined, a default chosen, the admin's chat told.
     * They go out again, at most once in 10 s.
     */
    fun notes() {
        if (nonce == null || !signedIn || names() == noted) return
        main.removeCallbacks(renote)
        main.postDelayed(renote, (notedAt + NOTES_MS - SystemClock.uptimeMillis()).coerceAtLeast(0))
    }

    /** The unread count for Chat's badge: it goes out on each change, at most once a second. */
    fun unread(count: Int) {
        if (count == unread) return
        unread = count
        main.removeCallbacks(later)
        main.postDelayed(later, (badged + BADGE_MS - SystemClock.uptimeMillis()).coerceAtLeast(0))
    }

    /**
     * Whether ODMain answered the latest PING. It asks again, so that the next menu knows.
     * A menu shows what the last PING said, so an ODMain unloaded mid-run brings the button back one menu late.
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
        has = OdMain.has(intent::getStringExtra)
        offer()
    }

    // A repeat of an offer, or of a count, that ODMain holds is free. ODMain counts a tap on Chat as missed unless an
    // offer or a count follows its DISCOVER within 3 s: so never debounced.
    private fun offer() {
        val held = nonce ?: return
        if (!signedIn) return
        send(OdMain.OFFER, OdMain.offer(held, key, version))
        send(OdMain.OFFER, OdMain.linkOffer(held, key, version))
        offerChoices(held)
        if (NavButtonManager.getInstance()?.getModelByReference(icon)?.image == null) return
        send(OdMain.BAR_OFFER, OdMain.barOffer(held, key, version, icon))
        if (unread != 0) badge()
    }

    // The feed row and the admin's chat, with the chat names they carry: what ODMain's reply says it takes.
    private fun offerChoices(held: String) {
        val finnish = PhoneLanguage.finnish(context)
        if (OdMain.FEED in has) send(OdMain.OFFER, OdMain.feedLinkOffer(held, key, version, links.room()?.name, finnish))
        if (OdMain.PICK in has) send(OdMain.SETTING_OFFER, OdMain.settingOffer(held, key, links.adminRoom()?.name, finnish))
        noted = names()
        notedAt = SystemClock.uptimeMillis()
    }

    private fun names() = Pair(links.room()?.name, links.adminRoom()?.name)

    // The hand-offs ODMatrix has offered, so that one for a row never offered is dropped.
    private fun offered() = setOfNotNull(OdMain.ELEMENT, OdMain.LINK, OdMain.FEED_LINK.takeIf { OdMain.FEED in has })

    // ODMain asks for the admin's chat: the same list as Chat…, with no check row. One answer ends it.
    private fun pick(call: String) {
        val held = key
        val finnish = PhoneLanguage.finnish(context)
        var done = false

        fun end(result: Map<String, String>) {
            if (done) return
            done = true
            send(OdMain.SETTING_PICK_RESULT, result)
        }
        val shown =
            signedIn &&
                picker.show(
                    context.getString(R.string.link_pick_title),
                    picked = { chat, _ -> chat?.let { end(OdMain.picked(held, call, it.id, it.name, finnish)) } },
                    dismissed = { end(OdMain.pickCancelled(held, call)) },
                )
        if (!shown) end(OdMain.pickCancelled(held, call))
    }

    private fun badge() {
        val held = nonce ?: return
        if (!signedIn) return
        badged = SystemClock.uptimeMillis()
        send(OdMain.BAR_BADGE, OdMain.badge(held, unread))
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
        const val BADGE_MS = 1000L // ODMain's contract: a count at most once a second
        const val NOTES_MS = 10_000L // names offered again at most once in 10 s
    }
}
