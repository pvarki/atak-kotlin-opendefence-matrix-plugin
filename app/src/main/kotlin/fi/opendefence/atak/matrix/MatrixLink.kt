package fi.opendefence.atak.matrix

import android.app.ActivityOptions
import android.content.ComponentName
import android.content.Context
import android.content.Intent
import android.content.ServiceConnection
import android.graphics.Bitmap
import android.os.Build
import android.os.Bundle
import android.os.Handler
import android.os.IBinder
import android.os.Looper
import android.os.ParcelFileDescriptor
import fi.opendefence.atak.matrix.core.ClientSessions
import fi.opendefence.atak.matrix.core.MapLink
import fi.opendefence.atak.matrix.core.OtherServer
import fi.opendefence.atak.matrix.core.PluginLog
import fi.opendefence.atak.matrix.ipc.IMatrixListener
import fi.opendefence.atak.matrix.ipc.IMatrixService
import fi.opendefence.atak.matrix.ipc.ITimelineListener
import fi.opendefence.atak.matrix.ipc.LiveShare
import fi.opendefence.atak.matrix.ipc.MessageInfo
import fi.opendefence.atak.matrix.ipc.MessageItem
import fi.opendefence.atak.matrix.ipc.Origin
import fi.opendefence.atak.matrix.ipc.OverlayFile
import fi.opendefence.atak.matrix.ipc.Person
import fi.opendefence.atak.matrix.ipc.RoomDetails
import fi.opendefence.atak.matrix.ipc.RoomSummary
import fi.opendefence.atak.matrix.ipc.SearchHit
import java.io.File
import java.util.concurrent.Executors

/**
 * ATAK's side of the Matrix process (docs/architecture.md): binds it, makes every call off the UI thread, and reports
 * its state on the UI thread. It never touches the SDK; only the AIDL crosses.
 */
internal class MatrixLink(
    private val context: Context,
    private val log: PluginLog,
    private val onState: (state: Int, userId: String, detail: String) -> Unit,
    private val onSecurity: (verification: Int, recovery: Int, requestWaiting: Boolean) -> Unit,
    private val onRooms: (List<RoomSummary>) -> Unit,
    private val serversSetting: () -> String,
    private val onConnection: (online: Boolean) -> Unit,
) {
    private val calls = Executors.newSingleThreadExecutor()
    private val checks = Executors.newSingleThreadExecutor()

    // Downloads take their time; they must not hold up a message being sent.
    private val media = Executors.newFixedThreadPool(2)
    private val main = Handler(Looper.getMainLooper())

    @Volatile private var service: IMatrixService? = null

    // The open room's subscription, made again when the Matrix process comes back: a restarted process has no
    // listener for it, and the pane would keep showing what it had. Set and cleared on [calls] only.
    @Volatile private var openedRoom: (() -> Unit)? = null

    /** Live location shares in the user's rooms (docs/features.md, Live locations), on the UI thread. */
    var onLiveLocations: (List<LiveShare>) -> Unit = {}

    /** Zero-touch sign-in's session is due for renewal (IMatrixListener.onRenewSession); on the UI thread. */
    var onRenew: (serverName: String, deviceId: String, sessionId: String) -> Unit = { _, _, _ -> }

    private val listener =
        object : IMatrixListener.Stub() {
            override fun onState(
                state: Int,
                userId: String?,
                detail: String?,
            ) = report(state, userId.orEmpty(), detail.orEmpty())

            override fun onSecurity(
                verification: Int,
                recovery: Int,
                requestWaiting: Boolean,
            ) {
                main.post(
                    object : Runnable {
                        override fun run() = this@MatrixLink.onSecurity(verification, recovery, requestWaiting)
                    },
                )
            }

            override fun onConnection(online: Boolean) = onMain { this@MatrixLink.onConnection(online) }

            override fun onRenewSession(
                serverName: String?,
                deviceId: String?,
                sessionId: String?,
            ) {
                if (serverName != null && deviceId != null && sessionId != null) onMain { onRenew(serverName, deviceId, sessionId) }
            }

            override fun onLiveLocations(shares: MutableList<LiveShare>?) {
                val copy = shares.orEmpty().toList()
                onMain { onLiveLocations(copy) }
            }

            override fun onRooms(rooms: MutableList<RoomSummary>?) {
                val copy = rooms.orEmpty().toList()
                main.post(
                    object : Runnable {
                        override fun run() = this@MatrixLink.onRooms(copy)
                    },
                )
            }
        }

    private val connection =
        object : ServiceConnection {
            override fun onServiceConnected(
                name: ComponentName,
                binder: IBinder,
            ) {
                val bound = IMatrixService.Stub.asInterface(binder)
                call {
                    if (bound.apiVersion() == API_VERSION) {
                        bound.attach(listener)
                        // Before a room reopens: its position rule needs the setting.
                        bound.positionServers(serversSetting())
                        service = bound
                        openedRoom?.invoke()
                    } else {
                        report(FAILED, "", "This Matrix service does not match the plugin")
                    }
                }
            }

            override fun onServiceDisconnected(name: ComponentName) {
                service = null
                report(FAILED, "", "The Matrix service stopped. ATAK reconnects it.")
            }
        }

    fun bind() {
        val intent = Intent().setComponent(ComponentName(context.packageName, SERVICE))
        if (!context.bindService(intent, connection, Context.BIND_AUTO_CREATE)) report(FAILED, "", "The Matrix service is missing")
    }

    fun unbind() {
        val bound = service
        service = null
        calls.execute(
            object : Runnable {
                override fun run() {
                    runCatching { bound?.detach(listener) }
                    runCatching { context.unbindService(connection) }
                }
            },
        )
    }

    /** Starts a sign-in; [open] gets the browser URL on the UI thread. */
    fun signIn(
        serverName: String,
        open: (String) -> Unit,
    ) = call {
        val url = connected().beginSignIn(serverName, null) // no extra CA: only the pinned ISRG roots (docs/decisions.md B13)
        if (url.isNotEmpty()) {
            main.post(
                object : Runnable {
                    override fun run() = open(url)
                },
            )
        }
    }

    /** Starts a sign-in at a server the user typed (docs/decisions.md B20); [open] gets the browser URL on the UI thread. */
    fun signInOther(
        serverName: String,
        open: (String) -> Unit,
    ) = call {
        val url = connected().beginOtherSignIn(serverName)
        if (url.isNotEmpty()) {
            main.post(
                object : Runnable {
                    override fun run() = open(url)
                },
            )
        }
    }

    /**
     * Whether [serverName]'s deployment serves Matrix ([OtherServer]'s codes); [then] gets the answer on the UI thread.
     * On its own thread: a server that does not answer takes minutes, and must not hold up the other calls.
     */
    fun checkServer(
        serverName: String,
        then: (Int) -> Unit,
    ) = checks.execute(
        object : Runnable {
            override fun run() {
                val found =
                    try {
                        connected().checkServer(serverName)
                    } catch (e: Exception) {
                        log.info("binder call failed: $e")
                        OtherServer.UNKNOWN
                    }
                main.post(
                    object : Runnable {
                        override fun run() = then(found)
                    },
                )
            }
        },
    )

    fun signOut() = call { connected().signOut() }

    /** Whether this session offers calls (IMatrixService.callsOffered: none on another server); [then] gets it on the UI thread. */
    fun callsOffered(then: (Boolean) -> Unit) =
        call {
            val offered = connected().callsOffered()
            onMain { then(offered) }
        }

    /** The device zero-touch sign-in asks for; [then] gets it on the UI thread. */
    fun clientDevice(then: (String) -> Unit) =
        call {
            val device = connected().clientDevice().orEmpty()
            onMain { then(device) }
        }

    /** Zero-touch sign-in's session in use, or ""; [then] gets it on the UI thread. */
    fun clientSession(then: (String) -> Unit) =
        call {
            val session = connected().clientSession().orEmpty()
            onMain { then(session) }
        }

    /** Hands a session matrixrmapi issued to the Matrix process; [then] learns on the UI thread whether it took it. */
    fun adoptSession(
        serverName: String,
        session: ClientSessions.Session,
        then: (Boolean) -> Unit,
    ) = change(then) {
        adoptSession(serverName, session.userId, session.deviceId, session.sessionId, session.accessToken, session.expiresInSeconds)
    }

    /** People matching [term]; [then] gets them on the UI thread, empty when none or the service is away. */
    fun searchPeople(
        term: String,
        then: (List<Person>) -> Unit,
    ) = call {
        val found = connected().searchPeople(term).orEmpty().toList()
        onMain { then(found) }
    }

    /** The direct chat with [userId], made if there is none; [then] gets its room id, or "" when it failed. */
    fun directChat(
        userId: String,
        then: (String) -> Unit,
    ) = call {
        val roomId = connected().directChat(userId).orEmpty()
        onMain { then(roomId) }
    }

    /** Messages whose contents match [query], from the Matrix process's index; [then] gets them on the UI thread. */
    fun searchMessages(
        query: String,
        then: (List<SearchHit>) -> Unit,
    ) = call {
        val found = connected().searchMessages(query).orEmpty().toList()
        onMain { then(found) }
    }

    fun shareCot(
        roomId: String,
        cotXml: String,
        name: String,
        geoUri: String,
    ) = call { connected().shareCot(roomId, cotXml, name, geoUri) }

    /**
     * Shares a map item's photos into [roomId], one after the other, on the download pool so no message waits for them.
     * The Matrix process re-encodes each without its metadata, or refuses it: an exception or a refusal counts as failed.
     * [then] gets how many were queued and how many were not, on the UI thread.
     */
    fun sharePhotos(
        roomId: String,
        files: List<File>,
        caption: String,
        then: (sent: Int, failed: Int) -> Unit,
    ) = media.execute(
        object : Runnable {
            override fun run() {
                val sent = files.count { sharePhoto(roomId, it, caption) }
                onMain { then(sent, files.size - sent) }
            }
        },
    )

    // Whether the Matrix process took one photo: it re-encodes it first, so a refusal or a failure is false.
    private fun sharePhoto(
        roomId: String,
        file: File,
        caption: String,
    ): Boolean =
        try {
            ParcelFileDescriptor.open(file, ParcelFileDescriptor.MODE_READ_ONLY).use {
                connected().sharePhoto(roomId, it, file.name, caption) == 0
            }
        } catch (_: Exception) {
            log.info("a map item's photo was not shared") // no path, no cause: both can name the item
            false
        }

    /** Runs [work] on the download pool, off the UI thread, for what reads ATAK's storage. */
    fun offMain(work: () -> Unit) =
        media.execute(
            object : Runnable {
                override fun run() {
                    try {
                        work()
                    } catch (_: Exception) {
                        log.info("background work failed")
                    }
                }
            },
        )

    /** The rooms the user's spaces offer; [then] gets them on the UI thread, empty when none or the service is away. */
    fun joinableRooms(then: (List<RoomSummary>) -> Unit) =
        call {
            val found = connected().joinableRooms().orEmpty().toList()
            onMain { then(found) }
        }

    fun joinRoom(
        roomId: String,
        then: (joined: Boolean) -> Unit,
    ) = call {
        val joined = connected().joinRoom(roomId)
        onMain { then(joined) }
    }

    /** The space new rooms go into; [then] gets its name on the UI thread, or "" when there is none. */
    fun roomSpace(then: (String) -> Unit) =
        call {
            val name = connected().roomSpace().orEmpty()
            onMain { then(name) }
        }

    /** Makes a room in that space; [then] gets its id on the UI thread, or "" when it failed. */
    fun createRoom(
        name: String,
        topic: String,
        then: (String) -> Unit,
    ) = call {
        val roomId = connected().createRoom(name, topic).orEmpty()
        onMain { then(roomId) }
    }

    /** A room's info; [then] gets it on the UI thread, or null when it failed. */
    fun roomDetails(
        roomId: String,
        then: (RoomDetails?) -> Unit,
    ) = call {
        val found = connected().roomDetails(roomId)
        onMain { then(found) }
    }

    fun renameRoom(
        roomId: String,
        name: String,
        then: (Boolean) -> Unit,
    ) = change(then) { renameRoom(roomId, name) }

    fun setTopic(
        roomId: String,
        topic: String,
        then: (Boolean) -> Unit,
    ) = change(then) { setTopic(roomId, topic) }

    fun invite(
        roomId: String,
        userId: String,
        then: (Boolean) -> Unit,
    ) = change(then) { invite(roomId, userId) }

    fun removeMember(
        roomId: String,
        userId: String,
        ban: Boolean,
        then: (Boolean) -> Unit,
    ) = change(then) { removeMember(roomId, userId, ban) }

    fun setRole(
        roomId: String,
        userId: String,
        level: Int,
        then: (Boolean) -> Unit,
    ) = change(then) { setRole(roomId, userId, level) }

    fun removeFromSpace(
        roomId: String,
        then: (Boolean) -> Unit,
    ) = change(then) { removeFromSpace(roomId) }

    fun leaveRoom(
        roomId: String,
        then: (Boolean) -> Unit,
    ) = change(then) { leaveRoom(roomId) }

    // A change to a room; [then] learns on the UI thread whether the server made it.
    private fun change(
        then: (Boolean) -> Unit,
        work: IMatrixService.() -> Boolean,
    ) = call {
        val ok = connected().work()
        onMain { then(ok) }
    }

    /**
     * Opens a room, or its thread when [threadRoot] is the thread's first message; its rows and who is typing arrive
     * on the UI thread until the next openRoom or closeRoom.
     */
    fun openRoom(
        roomId: String,
        threadRoot: String?,
        onItems: (items: List<MessageItem>, atStart: Boolean) -> Unit,
        onTyping: (names: List<String>) -> Unit,
        onPositionRule: (rule: Int, server: String) -> Unit,
        onNotSent: (name: String, why: Int) -> Unit,
    ) = call {
        val listener =
            object : ITimelineListener.Stub() {
                override fun onItems(
                    items: MutableList<MessageItem>?,
                    atStart: Boolean,
                ) {
                    val copy = items.orEmpty().toList()
                    onMain { onItems(copy, atStart) }
                }

                override fun onTyping(names: Array<out String>?) {
                    val copy = names.orEmpty().toList()
                    onMain { onTyping(copy) }
                }

                override fun onPositionRule(
                    rule: Int,
                    server: String?,
                ) = onMain { onPositionRule(rule, server.orEmpty()) }

                override fun onNotSent(
                    name: String?,
                    why: Int,
                ) = onMain { onNotSent(name.orEmpty(), why) }
            }
        val subscribe = {
            if (threadRoot == null) connected().openRoom(roomId, listener) else connected().openThread(roomId, threadRoot, listener)
        }
        openedRoom = subscribe
        subscribe()
    }

    /**
     * The servers whose members may see the user's position, as [PositionRule.servers] reads them. Not connected: nothing
     * to tell, the setting goes when the service connects (onServiceConnected), so a change made meanwhile raises no error.
     */
    fun positionServers(setting: String) {
        val bound = service ?: return
        call { bound.positionServers(setting) }
    }

    fun closeRoom() =
        call {
            openedRoom = null
            connected().closeRoom()
        }

    fun loadOlder() = call { connected().loadOlder() }

    fun markRead() = call { connected().markRead() }

    fun typing(on: Boolean) = call { connected().typing(on) }

    fun send(
        text: String,
        replyTo: String?,
        from: Origin?,
    ) = call { connected().send(text, replyTo, from) }

    /** A message that links a map item, in the open room itself (docs/features.md, Map links). */
    fun sendLinked(
        text: String,
        from: Origin?,
        link: MapLink,
    ) = call { connected().sendLinked(text, from, link.uid, link.type, link.name, link.feed.orEmpty()) }

    fun edit(
        itemId: String,
        text: String,
    ) = call { connected().edit(itemId, text) }

    fun delete(itemId: String) = call { connected().delete(itemId) }

    fun retry(itemId: String) = call { connected().retry(itemId) }

    /** A message's details; [then] gets them on the UI thread, or null when the server does not have it yet. */
    fun messageInfo(
        itemId: String,
        then: (MessageInfo?) -> Unit,
    ) = call {
        val details = connected().messageInfo(itemId)
        onMain { then(details) }
    }

    fun react(
        itemId: String,
        key: String,
    ) = call { connected().react(itemId, key) }

    /** The user's choices for a poll in the open room (docs/features.md, Polls), replacing any earlier. */
    fun vote(
        itemId: String,
        answerIds: List<String>,
    ) = call { connected().vote(itemId, answerIds.toTypedArray()) }

    fun createPoll(
        question: String,
        answers: List<String>,
        disclosed: Boolean,
    ) = call { connected().createPoll(question, answers.toTypedArray(), disclosed) }

    fun endPoll(itemId: String) = call { connected().endPoll(itemId) }

    /**
     * A file message checked as an overlay in the Matrix process (docs/features.md, Map overlays); [then] gets it on
     * the UI thread.
     */
    fun overlay(
        itemId: String,
        then: (OverlayFile) -> Unit,
    ) = media.execute(
        object : Runnable {
            override fun run() {
                val checked =
                    runCatching { connected().overlay(itemId) }.getOrNull()
                        ?: OverlayFile().apply {
                            result = OverlayFile.FAILED
                            kind = ""
                        }
                onMain { then(checked) }
            }
        },
    )

    /**
     * An image message's picture, decoded and scaled in the Matrix process; [then] gets it on the UI thread, or null.
     */
    fun image(
        itemId: String,
        maxPx: Int,
        then: (Bitmap?) -> Unit,
    ) = fetch({ then(null) }) {
        val picture = connected().image(itemId, maxPx)
        onMain { then(picture) }
    }

    /** An image's or a file's content, read only; [then] gets it on the UI thread, or null. */
    fun file(
        itemId: String,
        then: (ParcelFileDescriptor?) -> Unit,
    ) = fetch({ then(null) }) {
        val content = connected().file(itemId)
        onMain { then(content) }
    }

    /** Opens a file message in the app the user picks, from the Matrix process's private storage; else [failed]. */
    fun viewFile(
        itemId: String,
        failed: () -> Unit,
    ) = fetch(failed) {
        val viewer = connected().viewFile(itemId)
        onMain {
            if (viewer == null) return@onMain failed()
            viewer.send(context, 0, null, null, null, null, startFromForeground())
        }
    }

    /** Sends a photo or a file to the open room; the Matrix process reads [data], and ATAK's copy closes here. */
    fun sendMedia(
        data: ParcelFileDescriptor,
        name: String,
        mime: String,
        kind: Int,
        original: Boolean,
        caption: String?,
        replyTo: String?,
        from: Origin?,
    ) = call { data.use { connected().sendMedia(it, name, mime, kind, original, caption, replyTo, from) } }

    /** Sends a voice message to the open room; ATAK's copy of [data] closes here. */
    fun sendVoice(
        data: ParcelFileDescriptor,
        mime: String,
        durationMs: Long,
        waveform: FloatArray,
        replyTo: String?,
        from: Origin?,
    ) = call { data.use { connected().sendVoice(it, mime, durationMs, waveform, replyTo, from) } }

    private fun fetch(
        failed: () -> Unit,
        work: () -> Unit,
    ) = media.execute(
        object : Runnable {
            override fun run() {
                try {
                    work()
                } catch (e: Exception) {
                    log.info("media call failed: $e")
                    onMain(failed)
                }
            }
        },
    )

    private fun onMain(then: () -> Unit) {
        main.post(
            object : Runnable {
                override fun run() = then()
            },
        )
    }

    /** Opens the Matrix process's security screen; ATAK, in front, sends the PendingIntent that screen allows. */
    fun openSecurity() =
        call {
            val screen = connected().securityScreen()
            main.post(
                object : Runnable {
                    override fun run() = screen.send(context, 0, null, null, null, null, startFromForeground())
                },
            )
        }

    /**
     * What keeps calls from ringing on this phone (IMatrixService.callAlerts), on the UI thread; nothing while unbound.
     */
    fun callAlerts(then: (Int) -> Unit) =
        calls.execute(
            object : Runnable {
                override fun run() {
                    val missing = runCatching { service?.callAlerts() }.getOrNull() ?: return
                    onMain { then(missing) }
                }
            },
        )

    /** Asks for what lets calls ring here; ATAK, in front, sends the PendingIntent. */
    fun openCallAlerts() =
        call {
            val screen = connected().callAlertsScreen()
            main.post(
                object : Runnable {
                    override fun run() = screen.send(context, 0, null, null, null, null, startFromForeground())
                },
            )
        }

    /**
     * Opens the call screen for the room (docs/features.md, Calls), with the camera when [video]; ATAK, in front, sends
     * it.
     */
    fun openCall(
        roomId: String,
        video: Boolean,
    ) = call {
        val screen = connected().callScreen(roomId, video)
        main.post(
            object : Runnable {
                override fun run() = screen.send(context, 0, null, null, null, null, startFromForeground())
            },
        )
    }

    // Android 14+ starts another app's activity from a PendingIntent only when the sender in front opts in.
    private fun startFromForeground(): Bundle? =
        when {
            Build.VERSION.SDK_INT >= 36 -> {
                ActivityOptions
                    .makeBasic()
                    .setPendingIntentBackgroundActivityStartMode(ActivityOptions.MODE_BACKGROUND_ACTIVITY_START_ALLOW_IF_VISIBLE)
                    .toBundle()
            }

            Build.VERSION.SDK_INT >= 34 -> {
                @Suppress("DEPRECATION") // the API 34-35 spelling of ALLOW_IF_VISIBLE
                ActivityOptions
                    .makeBasic()
                    .setPendingIntentBackgroundActivityStartMode(ActivityOptions.MODE_BACKGROUND_ACTIVITY_START_ALLOWED)
                    .toBundle()
            }

            else -> {
                null
            }
        }

    /**
     * ATAK's Clear Content: has the Matrix process wipe its data (IMatrixService.wipe) and waits until it has, on the
     * caller's thread, never ATAK's main thread. A service still connecting gets [CONNECT_WAIT_MS]. False when it
     * could not be asked, or did not answer.
     */
    fun wipe(): Boolean {
        val deadline = System.currentTimeMillis() + CONNECT_WAIT_MS
        while (service == null && System.currentTimeMillis() < deadline) Thread.sleep(CONNECT_POLL_MS)
        val bound = service ?: return false
        return try {
            bound.wipe()
            true
        } catch (e: Exception) {
            log.info("Clear Content's wipe failed: $e")
            false
        }
    }

    private fun connected() = checkNotNull(service) { "The Matrix service is not connected yet" }

    private fun call(work: () -> Unit) =
        calls.execute(
            object : Runnable {
                override fun run() {
                    try {
                        work()
                    } catch (e: Exception) {
                        log.info("binder call failed: $e")
                        report(FAILED, "", e.message ?: "The Matrix service did not answer")
                    }
                }
            },
        )

    private fun report(
        state: Int,
        userId: String,
        detail: String,
    ) {
        main.post(
            object : Runnable {
                override fun run() = onState(state, userId, detail)
            },
        )
    }

    companion object {
        const val SIGNED_OUT = 0
        const val SIGNING_IN = 1
        const val SIGNED_IN = 2
        const val FAILED = 3
        const val STARTING = 4
        const val NO_MATRIX = 5
        private const val API_VERSION = 32
        private const val CONNECT_WAIT_MS = 5_000L
        private const val CONNECT_POLL_MS = 100L
        private const val SERVICE = "fi.opendefence.atak.matrix.service.MatrixService"
    }
}
