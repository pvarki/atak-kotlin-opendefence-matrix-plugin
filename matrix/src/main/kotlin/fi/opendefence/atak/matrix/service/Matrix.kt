package fi.opendefence.atak.matrix.service

import android.content.Context
import android.os.Build
import android.os.RemoteCallbackList
import android.os.RemoteException
import android.util.Log
import fi.opendefence.atak.matrix.ipc.IMatrixListener
import fi.opendefence.atak.matrix.ipc.RoomSummary
import kotlinx.coroutines.runBlocking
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
import java.util.UUID
import java.util.concurrent.Callable
import java.util.concurrent.Executors
import java.util.concurrent.TimeUnit

/**
 * The Matrix process's one client (PLAN.md §5): browser sign-in through MAS, the sealed session, restore, sync and
 * sign-out. All of it runs on one thread, in order. Listeners get every state change.
 */
internal object Matrix {
    const val SIGNED_OUT = 0
    const val SIGNING_IN = 1
    const val SIGNED_IN = 2
    const val FAILED = 3
    const val STARTING = 4

    // MAS takes a private-use redirect scheme that is the reverse DNS of a strict subdomain of client_uri's host.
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
    private val listeners = RemoteCallbackList<IMatrixListener>()
    private lateinit var dataRoot: File
    private lateinit var cacheRoot: File
    private lateinit var sessionFile: SealedFile
    private lateinit var keyFile: SealedFile

    private class Pending(
        val client: Client,
        val serverName: String,
        val extraCa: String?,
        val storeDir: String,
    )

    private var pending: Pending? = null

    @Volatile private var client: Client? = null
    private var sync: SyncService? = null
    private var syncState: TaskHandle? = null
    private val retry = Executors.newSingleThreadScheduledExecutor { Thread(it, "odmatrix-retry") }
    private const val RETRY_S = 10L

    @Volatile private var online = true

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

    /** The security states for ATAK: never a key, only what the pane shows (PLAN.md B4). */
    fun publishSecurity() {
        val waiting = Security.flow.stage == Security.Stage.INCOMING
        broadcast { onSecurity(verificationCode(), recoveryCode(), waiting) }
    }

    fun publishRooms(rooms: List<RoomSummary>) = broadcast { onRooms(rooms) }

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

    /** The URL to open in the browser, or "" when the sign-in could not start (FAILED is published). */
    fun beginSignIn(
        serverName: String,
        extraCa: String?,
    ): String =
        work
            .submit(
                Callable {
                    runBlocking {
                        try {
                            require(hostname.matches(serverName)) { "not a server name" }
                            // Signed in already, as after a restore that finished meanwhile: say so again, nothing failed.
                            client?.let {
                                publish(SIGNED_IN, it.userId())
                                return@runBlocking ""
                            }
                            val storeDir = "store-" + UUID.randomUUID()
                            val started = build(serverName, extraCa, storeDir, restoring = false)
                            pending?.let { drop(it.storeDir) }
                            pending = Pending(started, serverName, extraCa, storeDir)
                            publish(SIGNING_IN)
                            started.urlForOauth(oauth, null, null, null, null).loginUrl()
                        } catch (e: Exception) {
                            fail("Could not start the sign-in", e)
                            ""
                        }
                    }
                },
            ).get()

    /** Called by LoginActivity with MAS's redirect; the SDK checks its state and PKCE. */
    fun finishSignIn(callbackUrl: String) =
        work.execute {
            runBlocking {
                // Any app or web link can open the redirect: with no sign-in of ours in progress, it changes nothing.
                val started =
                    pending ?: run {
                        Log.w(TAG, "AUDIT ignored a sign-in callback with no sign-in in progress")
                        return@runBlocking
                    }
                pending = null
                try {
                    started.client.loginWithOauthCallback(callbackUrl)
                    val session = started.client.session()
                    save(SessionRecord.of(session, started.serverName, started.extraCa, started.storeDir))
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
                Security.stop()
                OpenRoom.close()
                Rooms.stop()
                syncState?.cancel()
                syncState = null
                online = true
                runCatching { sync?.stop() }
                runCatching { client?.logout() } // best effort: ends the session at MAS too
                record?.storeDir?.let(::drop)
                sessionFile.delete()
                Media.clearViewing()
                client = null
                sync = null
                record = null
                publish(SIGNED_OUT)
            }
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
                val restored = build(saved.homeserverUrl, saved.extraCa, saved.storeDir, restoring = true)
                restored.restoreSession(saved.toSession())
                client = restored
                startSync(restored)
                publish(SIGNED_IN, saved.userId)
            } catch (e: Exception) {
                fail("Could not reconnect", e, saved.userId)
            }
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
            .serverNameOrHomeserverUrl(server)
            .sqliteStore(SqliteStoreBuilder(data.path, cache.path).key(storeKey(keyFile)))
            // Message search (docs/ux.md, Chats search): the decrypted text is indexed here, encrypted at rest.
            .withSearchIndexStore(File(data, "search").path, Search.password(storeKey(keyFile)))
            .slidingSyncVersionBuilder(if (restoring) SlidingSyncVersionBuilder.NATIVE else SlidingSyncVersionBuilder.DISCOVER_NATIVE)
            .disableBuiltInRootCertificates() // PLAN.md B13: only TrustAnchors
            .addRootCertificates(TrustAnchors.der(extraCa))
            .setSessionDelegate(sessions)
            .userAgent(USER_AGENT)
            .autoEnableCrossSigning(true) // a user's first device sets up their identity at sign-in (PLAN.md R4)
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
    )
}
