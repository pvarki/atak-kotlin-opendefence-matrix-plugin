package fi.opendefence.atak.matrix.service

import android.app.ActivityManager
import android.content.Context
import android.net.Uri
import android.os.Process
import android.os.RemoteException
import android.util.Log
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.launch
import org.matrix.rustcomponents.sdk.ClientProperties
import org.matrix.rustcomponents.sdk.Room
import org.matrix.rustcomponents.sdk.WidgetCapabilities
import org.matrix.rustcomponents.sdk.WidgetCapabilitiesProvider
import org.matrix.rustcomponents.sdk.WidgetDriverAndHandle
import org.matrix.rustcomponents.sdk.generateWebviewUrl
import org.matrix.rustcomponents.sdk.getElementCallRequiredPermissions
import org.matrix.rustcomponents.sdk.makeWidgetDriver
import org.matrix.rustcomponents.sdk.newVirtualElementCallWidget
import uniffi.matrix_sdk.EncryptionSystem
import uniffi.matrix_sdk.Intent
import uniffi.matrix_sdk.NotificationType
import uniffi.matrix_sdk.VirtualElementCallWidgetConfig
import uniffi.matrix_sdk.VirtualElementCallWidgetProperties
import java.io.IOException
import java.net.HttpURLConnection
import java.net.URL
import java.util.Locale
import java.util.UUID

/**
 * Element Call for one room at a time (docs/features.md, Calls; docs/decisions.md B17). The page runs in the call
 * screen's own process; here the SDK's widget driver answers it with this client, and grants it only what Element Call
 * needs, in that room, for this device. The token never leaves this process: the page sees widget API messages only.
 */
internal object CallWidgets {
    private const val CLIENT_ID = "fi.opendefence.atak.matrix"
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.IO)

    private class Call(
        val widget: WidgetDriverAndHandle,
        val room: Room,
        val jobs: MutableList<Job> = mutableListOf(),
        var screen: ICallWidget? = null,
    )

    @Volatile private var call: Call? = null

    /**
     * The page to load for a call in [roomId], or "" when it cannot start. One call at a time: a new one ends the last.
     * It never holds this object's lock while it waits for Matrix's thread, which takes that lock to end a call.
     */
    fun open(
        roomId: String,
        video: Boolean,
    ): String {
        close()
        Ringer.answered(roomId) // answered here, or from the ring
        val base = elementCall() ?: return ""
        val opened =
            Matrix.signedIn<Pair<Call, String>?>(null) { client ->
                val room = checkNotNull(client.getRoom(roomId)) { "not a room of this user" }
                val direct = room.isDirect()
                val joining = room.hasActiveRoomCall()
                val settings =
                    newVirtualElementCallWidget(
                        VirtualElementCallWidgetProperties(
                            elementCallUrl = "$base/room", // Element Call's call route; "/" is its own home page
                            widgetId = UUID.randomUUID().toString(),
                            parentUrl = HOST, // the call screen's own page hosts Element Call
                            encryption = if (room.isEncrypted()) EncryptionSystem.PerParticipantKeys else EncryptionSystem.Unencrypted,
                        ),
                        VirtualElementCallWidgetConfig(
                            intent = callIntent(direct, joining, video),
                            hideHeader = true,
                            preload = false,
                            appPrompt = false,
                            confineToRoom = true,
                            // A new call in a direct message rings the other person; in a room it only notifies.
                            sendNotificationType =
                                when {
                                    joining -> null
                                    direct -> NotificationType.RING
                                    else -> NotificationType.NOTIFICATION
                                },
                        ),
                    )
                val url = generateWebviewUrl(settings, room, ClientProperties(CLIENT_ID, Locale.getDefault().toLanguageTag(), "dark"))
                val widget = makeWidgetDriver(settings)
                val granted = getElementCallRequiredPermissions(client.userId(), client.deviceId())
                Call(widget, room).also { c -> c.jobs += scope.launch { runDriver(c, granted) } } to url
            } ?: return ""
        synchronized(this) {
            close()
            call = opened.first
        }
        return opened.second
    }

    /** The page is listening: the driver's messages go to [widget] from now on, in order. */
    @Synchronized
    fun ready(widget: ICallWidget) {
        val c = call ?: return
        c.screen = widget
        c.jobs +=
            scope.launch {
                while (true) {
                    val message = c.widget.handle.recv() ?: break
                    try {
                        widget.toWidget(message)
                    } catch (_: RemoteException) {
                        break // the call screen is gone
                    }
                }
                runCatching { widget.ended() }
            }
    }

    /** A widget API message from the page; the driver checks it against what was granted. */
    fun fromWidget(message: String) {
        call?.widget?.handle?.send(message)
    }

    /** Whether a call's widget driver runs: until the call screen goes away. */
    val active: Boolean get() = call != null

    /**
     * Asks the call screen to end the call, as its notification's Hang up does: Element Call sends its leave through the
     * driver, then the screen closes. False when no call screen listens.
     */
    @Synchronized
    fun hangUp(): Boolean {
        val screen = call?.screen ?: return false
        return try {
            screen.hangUp()
            true
        } catch (_: RemoteException) {
            false
        }
    }

    /**
     * Ends the call screen's process, `:call`, in a call or kept by Android after one: its web view holds the page's
     * storage and cookies open, in memory and in files already deleted. Only this plugin's own process. The kill is a
     * signal: this returns once the process has gone, or after about a second.
     */
    fun endScreen(context: Context) {
        val name = context.packageName + ":call"
        val processes = context.getSystemService(ActivityManager::class.java) ?: return

        fun screens() = processes.runningAppProcesses.orEmpty().filter { it.processName == name }
        screens().forEach { Process.killProcess(it.pid) }
        repeat(GONE_POLLS) {
            if (screens().isEmpty()) return
            Thread.sleep(GONE_POLL_MS)
        }
    }

    @Synchronized
    fun close() {
        val c = call ?: return
        call = null
        c.jobs.forEach { it.cancel() }
        runCatching { c.widget.handle.close() }
        runCatching { c.widget.driver.close() }
    }

    private suspend fun runDriver(
        c: Call,
        granted: WidgetCapabilities,
    ) {
        try {
            c.widget.driver.run(c.room, CallGrant(granted))
        } catch (e: CancellationException) {
            throw e // the call ended
        } catch (e: Exception) {
            Log.e(TAG, "the call's widget driver stopped", e)
        }
    }

    /**
     * Where Element Call is served: the deployment's own `call.<domain>` (docs/platform.md, P14); a debug build may
     * name another. None when signed out or on another server.
     */
    fun elementCall(): String? {
        val server = Matrix.deploymentServer() ?: return null // no calls on another server (docs/decisions.md B20)
        return BuildConfig.ELEMENT_CALL_URL.ifEmpty { "https://call.$server" }
    }

    /** The call screen's own page, which hosts Element Call: a name that never resolves, so nothing else serves it. */
    const val HOST = "https://odmatrix.invalid"

    /**
     * Whether Element Call answers at [url]'s call route, asked before the call screen asks for the camera and microphone
     * (docs/features.md, Calls). Anything but an answer below 400 means no: a name that does not resolve, nothing
     * listening, a certificate the call screen would refuse, or a missing page. Off the main thread: it waits up to
     * [PROBE_MS].
     */
    fun serves(url: String): Boolean {
        val page = Uri.parse(url)
        val route = URL("${page.scheme}://${page.authority}/room")
        return try {
            val http = route.openConnection() as HttpURLConnection
            try {
                http.connectTimeout = PROBE_MS
                http.readTimeout = PROBE_MS
                http.instanceFollowRedirects = false
                http.requestMethod = "HEAD"
                http.responseCode < HttpURLConnection.HTTP_BAD_REQUEST
            } finally {
                http.disconnect()
            }
        } catch (e: IOException) {
            // No name, nothing listening, no answer or a certificate the page would refuse as well: no Element Call.
            Log.i(TAG, "Element Call did not answer: ${e.javaClass.simpleName}")
            false
        }
    }

    private const val PROBE_MS = 5_000
    private const val GONE_POLLS = 10
    private const val GONE_POLL_MS = 100L
}

/** Grants what the page asks for, as far as Element Call needs it for this user and device: never more. */
internal class CallGrant(
    private val needed: WidgetCapabilities,
) : WidgetCapabilitiesProvider {
    override suspend fun acquireCapabilities(capabilities: WidgetCapabilities) =
        WidgetCapabilities(
            read = capabilities.read.filter { it in needed.read },
            send = capabilities.send.filter { it in needed.send },
            requiresClient = capabilities.requiresClient && needed.requiresClient,
            updateDelayedEvent = capabilities.updateDelayedEvent && needed.updateDelayedEvent,
            sendDelayedEvent = capabilities.sendDelayedEvent && needed.sendDelayedEvent,
            downloadFiles = capabilities.downloadFiles && needed.downloadFiles,
            rtcTransports = capabilities.rtcTransports && needed.rtcTransports,
        )
}

/** How Element Call opens: a direct message's call rings, and joining differs from starting. */
internal fun callIntent(
    direct: Boolean,
    joining: Boolean,
    video: Boolean,
) = when {
    direct && joining -> if (video) Intent.JOIN_EXISTING_DM else Intent.JOIN_EXISTING_DM_VOICE
    direct -> if (video) Intent.START_CALL_DM else Intent.START_CALL_DM_VOICE
    joining -> Intent.JOIN_EXISTING
    else -> Intent.START_CALL
}
