package fi.opendefence.atak.matrix.service

import android.annotation.SuppressLint
import android.content.Context
import android.os.Build
import android.os.RemoteCallbackList
import android.os.RemoteException
import android.util.Log
import fi.opendefence.atak.matrix.core.ClientSessions
import fi.opendefence.atak.matrix.core.OtherServer
import fi.opendefence.atak.matrix.ipc.IMatrixListener
import fi.opendefence.atak.matrix.ipc.LiveShare
import fi.opendefence.atak.matrix.ipc.RoomSummary
import kotlinx.coroutines.delay
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.withTimeoutOrNull
import org.matrix.rustcomponents.sdk.Client
import org.matrix.rustcomponents.sdk.ClientBuilder
import org.matrix.rustcomponents.sdk.ClientException
import org.matrix.rustcomponents.sdk.ClientSessionDelegate
import org.matrix.rustcomponents.sdk.OAuthConfiguration
import org.matrix.rustcomponents.sdk.RecoveryState
import org.matrix.rustcomponents.sdk.Session
import org.matrix.rustcomponents.sdk.SlidingSyncVersion
import org.matrix.rustcomponents.sdk.SlidingSyncVersionBuilder
import org.matrix.rustcomponents.sdk.SqliteStoreBuilder
import org.matrix.rustcomponents.sdk.SyncService
import org.matrix.rustcomponents.sdk.SyncServiceState
import org.matrix.rustcomponents.sdk.SyncServiceStateObserver
import org.matrix.rustcomponents.sdk.TaskHandle
import org.matrix.rustcomponents.sdk.VerificationState
import java.io.File
import java.security.SecureRandom
import java.util.UUID
import java.util.concurrent.Callable
import java.util.concurrent.Executors
import java.util.concurrent.ScheduledFuture
import java.util.concurrent.TimeUnit
import java.util.concurrent.TimeoutException

/**
 * The Matrix process's one client (docs/architecture.md): browser sign-in through MAS, the sealed session, restore,
 * sync and sign-out. All of it runs on one thread, in order. Listeners get every state change.
 */
internal object Matrix {
    const val SIGNED_OUT = 0
    const val SIGNING_IN = 1
    const val SIGNED_IN = 2
    const val FAILED = 3
    const val STARTING = 4
    const val NO_MATRIX = 5

    // MAS takes a private-use redirect scheme that is the reverse DNS of a strict subdomain of client_uri's host.
    private const val CLIENT_DEVICE = "client-device"
    private const val DEVICE_LENGTH = 10
    private const val DEVICE_CHARS = "ABCDEFGHIJKLMNOPQRSTUVWXYZ0123456789"
    private const val RENEW_RETRY_MS = 3_600_000L

    // The deployment check gives up after this: discovery's own retries cannot be shortened.
    private const val PROBE_S = 30L

    private const val REDIRECT = "fi.opendefence.atak.matrix:/callback"
    private val oauth =
        OAuthConfiguration(
            clientName = "OpenDefence Matrix",
            redirectUri = REDIRECT,
            clientUri = "https://opendefence.fi/",
            logoUri = null,
            tosUri = null,
            policyUri = null,
            staticRegistrations = emptyMap(),
        )
    private val hostname = Regex("[a-z0-9.-]{1,253}")

    // MAS names a session's device from this, as "name/version (model; Android version; build)".
    private val USER_AGENT =
        "OpenDefence Matrix/${BuildConfig.PLUGIN_VERSION} " +
            "(${Build.MANUFACTURER} ${Build.MODEL}; Android ${Build.VERSION.RELEASE}; ${Build.ID})"

    private val work = Executors.newSingleThreadExecutor { Thread(it, "odmatrix-matrix") }
    private val probes = Executors.newSingleThreadExecutor { Thread(it, "odmatrix-probe") }
    private val listeners = RemoteCallbackList<IMatrixListener>()
    private lateinit var dataRoot: File
    private lateinit var cacheRoot: File
    private lateinit var webRoots: List<File> // the call screen's page data

    // The application's context, which lives as long as this process: it ends the call screen's process.
    @SuppressLint("StaticFieldLeak")
    private lateinit var app: Context

    private lateinit var sessionFile: SealedFile
    private lateinit var keyFile: SealedFile

    private class Pending(
        val client: Client,
        val serverName: String,
        val extraCa: String?,
        val storeDir: String,
        val typed: Boolean,
    )

    private var pending: Pending? = null

    @Volatile private var client: Client? = null
    private var sync: SyncService? = null
    private var syncState: TaskHandle? = null
    private val retry = Executors.newSingleThreadScheduledExecutor { Thread(it, "odmatrix-retry") }
    private var renewal: ScheduledFuture<*>? = null
    private val random = SecureRandom()
    private const val RETRY_S = 10L
    private const val LOGOUT_MS = 3_000L
    private const val HANG_UP_MS = 2_000L // the call screen closes 1.5 s after it asks Element Call to leave
    private const val POLL_MS = 100L
    private const val WIPE_S = 8L

    /** Whether the sync is up: false while it is offline or has failed (OpenRoom holds a narrowed position back then). */
    @Volatile var online = true
        private set

    @Volatile private var record: SessionRecord? = null

    // Until restore() has looked for a saved session: neither signed in nor out yet.
    @Volatile private var state = Triple(STARTING, "", "")

    @Synchronized
    fun init(context: Context) {
        if (::dataRoot.isInitialized) return
        // No SDK logging, in any build: its per-target defaults log OAuth at TRACE, access and refresh tokens included,
        // and a lower global level cannot quiet them. Never call initPlatform.
        dataRoot = File(context.noBackupFilesDir, "matrix").apply { mkdirs() }
        cacheRoot = File(context.cacheDir, "matrix").apply { mkdirs() }
        webRoots = CallActivity.webData(context)
        app = context.applicationContext
        sessionFile = SealedFile(File(dataRoot, "session.sealed"))
        keyFile = SealedFile(File(dataRoot, "store-key.sealed"))
        work.execute { restore() }
    }

    fun attach(listener: IMatrixListener) {
        listeners.register(listener)
        val (s, user, detail) = state
        runCatching { listener.onState(s, user, detail) }
        runCatching { listener.onSecurity(verificationCode(), recoveryCode(), Security.flow.stage == Security.Stage.INCOMING) }
        runCatching { listener.onRooms(Rooms.snapshot) }
        runCatching { listener.onConnection(online) }
        runCatching { listener.onLiveLocations(LiveShares.snapshot) }
        renewalDue()?.let { r -> runCatching { listener.onRenewSession(r.serverName, r.deviceId, r.clientSession.orEmpty()) } }
    }

    fun detach(listener: IMatrixListener) {
        listeners.unregister(listener)
    }

    /** The signed-in client, or null: for media, which must not hold up Matrix's thread. */
    fun client(): Client? = client

    /** Runs [step] with the signed-in client on Matrix's thread and waits; [fallback] when signed out or it fails. */
    fun <T> signedIn(
        fallback: T,
        step: suspend (Client) -> T,
    ): T =
        work
            .submit(
                Callable {
                    runBlocking {
                        val signedIn = client ?: return@runBlocking fallback
                        try {
                            step(signedIn)
                        } catch (e: Exception) {
                            Log.e(TAG, "a request failed", e)
                            fallback
                        }
                    }
                },
            ).get()

    /** Runs [step] on Matrix's thread; a failure is logged, never thrown into a binder or SDK thread. */
    fun background(step: suspend () -> Unit) =
        work.execute {
            runBlocking {
                try {
                    step()
                } catch (e: Exception) {
                    Log.e(TAG, "a background step failed", e)
                }
            }
        }

    /** The security states for ATAK: never a key, only what the pane shows (docs/decisions.md B4). */
    fun publishSecurity() {
        val waiting = Security.flow.stage == Security.Stage.INCOMING
        broadcast { onSecurity(verificationCode(), recoveryCode(), waiting) }
    }

    fun publishRooms(rooms: List<RoomSummary>) = broadcast { onRooms(rooms) }

    fun publishLiveLocations(shares: List<LiveShare>) = broadcast { onLiveLocations(shares) }

    // The codes IMatrixListener documents.
    private fun verificationCode() =
        when (Security.verification) {
            VerificationState.VERIFIED -> 1
            VerificationState.UNVERIFIED -> 2
            else -> 0
        }

    private fun recoveryCode() =
        when (Security.recovery) {
            RecoveryState.ENABLED -> 1
            RecoveryState.DISABLED -> 2
            RecoveryState.INCOMPLETE -> 3
            else -> 0
        }

    /**
     * The URL to open in the browser, or "" when the sign-in could not start (FAILED is published). [typed]: a server
     * the user typed, asked exactly (docs/decisions.md B20).
     */
    fun beginSignIn(
        serverName: String,
        extraCa: String?,
        typed: Boolean,
    ): String =
        work
            .submit(
                Callable {
                    runBlocking {
                        val storeDir = "store-" + UUID.randomUUID()
                        try {
                            require(hostname.matches(serverName)) { "not a server name" }
                            if (typed) require(OtherServer.parse(serverName) == serverName) { "not a server name" }
                            // Signed in already, as after a restore that finished meanwhile: say so again, nothing
                            // failed.
                            client?.let {
                                publish(SIGNED_IN, it.userId())
                                return@runBlocking ""
                            }
                            val started =
                                if (typed) {
                                    build(serverName, extraCa, storeDir, restoring = false)
                                } else {
                                    Discovery.browserSignIn(serverName) { build(it, extraCa, storeDir, restoring = false) }
                                }
                            pending?.let { drop(it.storeDir) }
                            pending = Pending(started, serverName, extraCa, storeDir, typed)
                            publish(SIGNING_IN)
                            started.urlForOauth(oauth, null, null, null, null).loginUrl()
                        } catch (e: Exception) {
                            Log.e(TAG, SignInFailure.WHAT, e)
                            pending?.takeIf { it.storeDir == storeDir }?.let {
                                runCatching { it.client.close() }
                                pending = null
                            }
                            drop(storeDir)
                            val detail = SignInFailure.detail(serverName, e, typed)
                            if (!typed && SignInFailure.noDiscovery(e)) {
                                publish(NO_MATRIX, serverName, detail)
                            } else {
                                publish(FAILED, detail = detail)
                            }
                            ""
                        }
                    }
                },
            ).get()

    /**
     * Whether [serverName]'s deployment serves Matrix where the browser sign-in looks ([Discovery]), without signing
     * in: an in-memory client, closed at once. On its own thread, so an unreachable server never holds up a sign-in.
     */
    fun checkServer(serverName: String): Int {
        val future =
            probes.submit(
                Callable {
                    runBlocking {
                        val error =
                            try {
                                require(hostname.matches(serverName)) { "not a server name" }
                                Discovery.browserSignIn(serverName) { probe(it) }.close()
                                null
                            } catch (e: Exception) {
                                e
                            }
                        SignInFailure.check(error)
                    }
                },
            )
        return try {
            future.get(PROBE_S, TimeUnit.SECONDS)
        } catch (e: TimeoutException) {
            future.cancel(true)
            OtherServer.UNKNOWN
        }
    }

    // A client for discovery only: nothing stored, the same trust as every other client (docs/decisions.md B13).
    private suspend fun probe(server: String): Client =
        ClientBuilder()
            .serverNameOrHomeserverUrl(server)
            .inMemoryStore()
            .disableBuiltInRootCertificates()
            .addRootCertificates(TrustAnchors.der(null))
            .userAgent(USER_AGENT)
            .build()

    /** Called by LoginActivity with MAS's redirect; the SDK checks its state and PKCE. */
    fun finishSignIn(callbackUrl: String) =
        work.execute {
            runBlocking {
                // Any app or web link can open the redirect: with no sign-in in progress, it changes nothing.
                val started =
                    pending ?: run {
                        Log.w(TAG, "AUDIT ignored a sign-in callback with no sign-in in progress")
                        return@runBlocking
                    }
                pending = null
                try {
                    started.client.loginWithOauthCallback(callbackUrl)
                    val session = started.client.session()
                    save(SessionRecord.of(session, started.serverName, started.extraCa, started.storeDir, started.typed))
                    client = started.client
                    startSync(started.client)
                    publish(SIGNED_IN, session.userId)
                } catch (e: Exception) {
                    drop(started.storeDir)
                    fail("Sign-in did not finish", e)
                }
            }
        }

    fun signOut() =
        work.execute {
            runBlocking {
                renewal?.cancel(false)
                endCall()
                runCatching { client?.logout() } // best effort: ends the session at MAS too
                stopClient()
                online = true
                record?.storeDir?.let(::drop)
                sessionFile.delete()
                // A new sign-in gets a new device: this one's keys are gone with the store.
                File(dataRoot, CLIENT_DEVICE).delete()
                Media.clearViewing()
                dropWebData()
                record = null
                publish(SIGNED_OUT)
            }
        }

    /**
     * ATAK's Clear Content (docs/security.md): a call in progress ends first, then everything sign-out removes and the
     * rest of this process's Matrix data goes, before ATAK quits, so nothing restores the session at the next start.
     * The server's logout is best effort, cut short after [LOGOUT_MS]. Waits until done, at most [WIPE_S]; a Matrix
     * thread held up longer is not waited for, and the files go anyway.
     */
    fun wipe() {
        val done =
            work.submit(
                Callable {
                    runBlocking {
                        renewal?.cancel(false)
                        pending?.let { runCatching { it.client.close() } }
                        pending = null
                        endCall()
                        client?.let { signedIn -> runCatching { withTimeoutOrNull(LOGOUT_MS) { signedIn.logout() } } }
                        stopClient()
                        online = true
                        record = null
                        wipeFiles()
                        publish(SIGNED_OUT)
                    }
                },
            )
        try {
            done.get(WIPE_S, TimeUnit.SECONDS)
        } catch (e: Exception) {
            Log.e(TAG, "AUDIT Clear Content did not wait for Matrix's thread", e)
            CallWidgets.endScreen(app)
            wipeFiles()
        }
    }

    // A call in progress leaves first, while this client can still send its leave. Then the call screen's process ends,
    // with the page data it holds open (docs/security/calls.md).
    private suspend fun endCall() {
        if (CallWidgets.hangUp()) withTimeoutOrNull(HANG_UP_MS) { while (CallWidgets.active) delay(POLL_MS) }
        CallWidgets.close()
        CallWidgets.endScreen(app)
    }

    // The call screen's page data, once its process has ended. A file that stays is named, never what it holds.
    private fun dropWebData() = webRoots.filterNot { it.deleteRecursively() }.forEach { Log.e(TAG, "AUDIT could not delete ${it.name}") }

    // The stores, the sealed session and store key, the device and every cached file.
    private fun wipeFiles() {
        dataRoot.listFiles()?.forEach { it.deleteRecursively() }
        cacheRoot.listFiles()?.forEach { it.deleteRecursively() }
        dropWebData()
        Media.clear()
    }

    private fun restore() =
        runBlocking {
            val saved =
                try {
                    sessionFile.read()?.let(SessionRecord::decode)
                } catch (e: Exception) {
                    Log.e(TAG, "AUDIT the sealed session does not open; signed out", e)
                    sessionFile.delete()
                    null
                } ?: return@runBlocking publish(SIGNED_OUT)
            record = saved
            try {
                resume(saved)
            } catch (e: Exception) {
                fail("Could not reconnect", e, saved.userId)
            }
        }

    // The client for a saved session, syncing; renewal scheduled when matrixrmapi issued it.
    private suspend fun resume(saved: SessionRecord) {
        val restored = build(saved.homeserverUrl, saved.extraCa, saved.storeDir, restoring = true)
        restored.restoreSession(saved.toSession())
        client = restored
        startSync(restored)
        scheduleRenewal()
        publish(SIGNED_IN, saved.userId)
    }

    // Everything a signed-in client runs, stopped and closed; the stores stay.
    private suspend fun stopClient() {
        Search.stop()
        Security.stop()
        OpenRoom.close()
        LiveShares.stop()
        Rooms.stop()
        syncState?.cancel()
        syncState = null
        runCatching { sync?.stop() }
        runCatching { sync?.close() }
        runCatching { client?.close() }
        client = null
        sync = null
    }

    /**
     * The device zero-touch sign-in asks for (docs/security/zero-touch-sign-in.md): made once and kept, so a renewal
     * keeps its keys.
     */
    fun clientDevice(): String = work.submit(Callable { device() }).get()

    private fun device(): String {
        val file = File(dataRoot, CLIENT_DEVICE)
        file
            .takeIf { it.isFile }
            ?.readText()
            ?.trim()
            ?.takeIf(ClientSessions::isDevice)
            ?.let { return it }
        return String(CharArray(DEVICE_LENGTH) { DEVICE_CHARS[random.nextInt(DEVICE_CHARS.length)] }).also(file::writeText)
    }

    /** matrixrmapi's session in use, for renewal and sign-out; "" when signed in otherwise, or not at all. */
    fun clientSession(): String = record?.clientSession.orEmpty()

    /** The deployment's server name, or null when signed out or on another server (docs/decisions.md B20). */
    fun deploymentServer(): String? = record?.takeUnless { it.typed }?.serverName

    /**
     * Adopts a session matrixrmapi issued (docs/security/zero-touch-sign-in.md): the first sign-in of
     * this device, or the renewal of the session in use. Checked again here: ATAK's side checked it too. False when
     * it is not a session for this device, or it did not start.
     */
    fun adoptSession(
        serverName: String,
        session: ClientSessions.Session,
    ): Boolean =
        work
            .submit(
                Callable {
                    runBlocking {
                        val now = System.currentTimeMillis()
                        if (!hostname.matches(serverName) || ClientSessions.check(session, serverName, device()) == null) {
                            Log.w(TAG, "AUDIT refused a client session that is not this device's")
                            return@runBlocking false
                        }
                        val renewAt = ClientSessions.renewAt(now, session.expiresInSeconds)
                        val current = record
                        if (client != null) {
                            // A renewal: the same session and device, a new token, the same stores.
                            if (current?.clientSession != session.sessionId) return@runBlocking false
                            stopClient()
                            val renewed = current.copy(accessToken = session.accessToken, renewAt = renewAt)
                            save(renewed)
                            try {
                                resume(renewed)
                            } catch (e: Exception) {
                                fail("Could not reconnect", e, renewed.userId)
                            }
                            return@runBlocking true
                        }
                        val storeDir = "store-" + UUID.randomUUID()
                        try {
                            val built = build(serverName, null, storeDir, restoring = false)
                            val first =
                                SessionRecord(
                                    serverName = serverName,
                                    extraCa = null,
                                    storeDir = storeDir,
                                    accessToken = session.accessToken,
                                    refreshToken = null,
                                    userId = session.userId,
                                    deviceId = session.deviceId,
                                    homeserverUrl = built.homeserver(),
                                    oauthData = null,
                                    slidingSync = SlidingSyncVersion.NATIVE.name,
                                    clientSession = session.sessionId,
                                    renewAt = renewAt,
                                )
                            built.restoreSession(first.toSession())
                            save(first)
                            client = built
                            startSync(built)
                            scheduleRenewal()
                            publish(SIGNED_IN, first.userId)
                            true
                        } catch (e: Exception) {
                            Log.e(TAG, "a client session did not start", e)
                            drop(storeDir)
                            false
                        }
                    }
                },
            ).get()

    // A zero-touch session due for renewal, or null.
    private fun renewalDue(): SessionRecord? =
        record?.takeIf { it.clientSession != null && (it.renewAt ?: 0) <= System.currentTimeMillis() }

    // Asks ATAK's side to renew halfway through the session's life, then hourly until it has.
    private fun scheduleRenewal() {
        renewal?.cancel(false)
        val r = record ?: return
        val at = r.renewAt ?: return
        if (r.clientSession == null) return
        val delay = (at - System.currentTimeMillis()).coerceAtLeast(0)
        renewal =
            retry.scheduleWithFixedDelay(
                {
                    renewalDue()?.let { due -> broadcast { onRenewSession(due.serverName, due.deviceId, due.clientSession.orEmpty()) } }
                },
                delay,
                RENEW_RETRY_MS,
                TimeUnit.MILLISECONDS,
            )
    }

    private suspend fun build(
        server: String,
        extraCa: String?,
        storeDir: String,
        restoring: Boolean,
    ): Client {
        val data = File(dataRoot, storeDir).apply { mkdirs() }
        val cache = File(cacheRoot, storeDir).apply { mkdirs() }
        return ClientBuilder()
            // A saved session names its homeserver: a restore asks no discovery, which needs the network, so a phone
            // that starts offline still restores it.
            .let { if (restoring) it.homeserverUrl(server) else it.serverNameOrHomeserverUrl(server) }
            .sqliteStore(SqliteStoreBuilder(data.path, cache.path).key(storeKey(keyFile)))
            // Message search (docs/features.md, Search): the decrypted text is indexed here, encrypted at rest.
            .withSearchIndexStore(File(data, "search").path, Search.password(storeKey(keyFile)))
            .slidingSyncVersionBuilder(if (restoring) SlidingSyncVersionBuilder.NATIVE else SlidingSyncVersionBuilder.DISCOVER_NATIVE)
            .disableBuiltInRootCertificates() // docs/decisions.md B13: only TrustAnchors
            .addRootCertificates(TrustAnchors.der(extraCa))
            .setSessionDelegate(sessions)
            .userAgent(USER_AGENT)
            // A user's first device sets up their identity at sign-in (docs/features.md, Encryption and verification).
            .autoEnableCrossSigning(true)
            .build()
    }

    private suspend fun startSync(signedIn: Client) {
        // Offline mode: the SDK reports OFFLINE when the network goes and resumes by itself when it returns.
        val started = signedIn.syncService().withOfflineMode().finish()
        syncState = started.state(syncStates(started))
        started.start()
        sync = started
        Rooms.start(started)
        Security.start(signedIn)
        Search.start(signedIn)
    }

    private fun syncStates(of: SyncService) =
        object : SyncServiceStateObserver {
            override fun onUpdate(state: SyncServiceState) {
                online = state != SyncServiceState.OFFLINE && state != SyncServiceState.ERROR
                broadcast { onConnection(online) }
                // The SDK stops sending when the network fails; messages written meanwhile go once it is back.
                if (state == SyncServiceState.RUNNING) background { client?.enableAllSendQueues(true) }
                // An error is not offline, so the SDK will not resume: start again, a little later.
                if (state == SyncServiceState.ERROR) {
                    retry.schedule({ background { if (sync === of) of.start() } }, RETRY_S, TimeUnit.SECONDS)
                }
            }
        }

    // The SDK refreshes tokens on its own threads and hands the new session here.
    private val sessions =
        object : ClientSessionDelegate {
            override fun retrieveSessionFromKeychain(userId: String): Session =
                record?.takeIf { it.userId == userId }?.toSession() ?: throw ClientException.Generic("no session", null)

            override fun saveSessionInKeychain(session: Session) {
                record?.let { save(it.with(session)) }
            }
        }

    @Synchronized
    private fun save(updated: SessionRecord) {
        sessionFile.write(updated.encode())
        record = updated
    }

    private fun drop(storeDir: String) {
        File(dataRoot, storeDir).deleteRecursively()
        File(cacheRoot, storeDir).deleteRecursively()
    }

    private fun fail(
        what: String,
        error: Exception?,
        userId: String = "",
    ) {
        Log.e(TAG, what, error)
        publish(FAILED, userId, error?.message?.let { "$what: $it" } ?: what)
    }

    @Synchronized
    private fun publish(
        s: Int,
        userId: String = "",
        detail: String = "",
    ) {
        state = Triple(s, userId, detail)
        broadcast { onState(s, userId, detail) }
    }

    @Synchronized
    private fun broadcast(event: IMatrixListener.() -> Unit) {
        val n = listeners.beginBroadcast()
        try {
            repeat(n) {
                try {
                    listeners.getBroadcastItem(it).event()
                } catch (_: RemoteException) {
                    // a dead listener: RemoteCallbackList drops it
                }
            }
        } finally {
            listeners.finishBroadcast()
        }
    }

    private fun SessionRecord.toSession() =
        Session(
            accessToken = accessToken,
            refreshToken = refreshToken,
            userId = userId,
            deviceId = deviceId,
            homeserverUrl = homeserverUrl,
            oauthData = oauthData,
            slidingSyncVersion = SlidingSyncVersion.valueOf(slidingSync),
        )

    private fun SessionRecord.with(session: Session) =
        copy(accessToken = session.accessToken, refreshToken = session.refreshToken, oauthData = session.oauthData ?: oauthData)

    private fun SessionRecord.Companion.of(
        session: Session,
        serverName: String,
        extraCa: String?,
        storeDir: String,
        typed: Boolean,
    ) = SessionRecord(
        serverName = serverName,
        extraCa = extraCa,
        storeDir = storeDir,
        accessToken = session.accessToken,
        refreshToken = session.refreshToken,
        userId = session.userId,
        deviceId = session.deviceId,
        homeserverUrl = session.homeserverUrl,
        oauthData = session.oauthData,
        slidingSync = session.slidingSyncVersion.name,
        typed = typed,
    )
}
