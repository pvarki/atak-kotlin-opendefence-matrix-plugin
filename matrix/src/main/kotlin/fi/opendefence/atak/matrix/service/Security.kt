package fi.opendefence.atak.matrix.service

import org.matrix.rustcomponents.sdk.Client
import org.matrix.rustcomponents.sdk.EnableRecoveryProgress
import org.matrix.rustcomponents.sdk.EnableRecoveryProgressListener
import org.matrix.rustcomponents.sdk.RecoveryState
import org.matrix.rustcomponents.sdk.RecoveryStateListener
import org.matrix.rustcomponents.sdk.SessionVerificationController
import org.matrix.rustcomponents.sdk.SessionVerificationControllerDelegate
import org.matrix.rustcomponents.sdk.SessionVerificationData
import org.matrix.rustcomponents.sdk.SessionVerificationRequestDetails
import org.matrix.rustcomponents.sdk.TaskHandle
import org.matrix.rustcomponents.sdk.VerificationState
import org.matrix.rustcomponents.sdk.VerificationStateListener

/**
 * This device's end-to-end encryption (docs/features.md, Encryption and verification; docs/decisions.md B4): its
 * verification, the account's recovery, and emoji verification with the user's other devices. Secrets stay in this
 * process: ATAK learns only the states, and SecurityActivity, here, does everything that shows or takes a recovery key
 * (JM).
 */
internal object Security {
    enum class Stage { IDLE, REQUESTED, INCOMING, STARTING, COMPARING, DONE, CANCELLED, FAILED }

    data class Flow(
        val stage: Stage = Stage.IDLE,
        val emojis: List<Pair<String, String>> = emptyList(),
        val from: String = "",
    )

    @Volatile var verification = VerificationState.UNKNOWN
        private set

    @Volatile var recovery = RecoveryState.UNKNOWN
        private set

    @Volatile var flow = Flow()
        private set

    /** SecurityActivity's redraw, while it is shown. */
    @Volatile var onChange: (() -> Unit)? = null

    private var client: Client? = null
    private var controller: SessionVerificationController? = null
    private val handles = mutableListOf<TaskHandle>()

    suspend fun start(signedIn: Client) {
        client = signedIn
        val encryption = signedIn.encryption()
        handles +=
            encryption.verificationStateListener(
                object : VerificationStateListener {
                    override fun onUpdate(status: VerificationState) {
                        verification = status
                        changed()
                    }
                },
            )
        handles +=
            encryption.recoveryStateListener(
                object : RecoveryStateListener {
                    override fun onUpdate(status: RecoveryState) {
                        recovery = status
                        changed()
                    }
                },
            )
        encryption.waitForE2eeInitializationTasks()
        verification = encryption.verificationState()
        recovery = encryption.recoveryState()
        controller = signedIn.getSessionVerificationController().also { it.setDelegate(delegate) }
        changed()
    }

    fun stop() {
        handles.forEach { it.cancel() }
        handles.clear()
        controller?.setDelegate(null)
        controller = null
        client = null
        verification = VerificationState.UNKNOWN
        recovery = RecoveryState.UNKNOWN
        flow = Flow()
        changed()
    }

    // SecurityActivity's actions; each runs on Matrix's thread.
    fun requestVerification() =
        Matrix.background {
            setFlow(Stage.REQUESTED)
            controller().requestDeviceVerification()
        }

    fun acceptIncoming() =
        Matrix.background {
            setFlow(Stage.STARTING)
            controller().acceptVerificationRequest()
        }

    fun confirm(match: Boolean) =
        Matrix.background {
            if (match) controller().approveVerification() else controller().declineVerification()
        }

    fun cancel() =
        Matrix.background {
            runCatching { controller().cancelVerification() }
            setFlow(Stage.IDLE)
        }

    fun recover(
        key: String,
        failed: () -> Unit,
    ) = Matrix.background { runCatching { client().encryption().recover(key.trim()) }.onFailure { failed() } }

    /** A new recovery key, for SecurityActivity to show once; never stored. */
    fun createRecoveryKey(shown: (String) -> Unit) = Matrix.background { shown(client().encryption().enableRecovery(false, null, quiet)) }

    fun reset() = setFlow(Stage.IDLE)

    private val quiet =
        object : EnableRecoveryProgressListener {
            override fun onUpdate(status: EnableRecoveryProgress) = Unit
        }

    private val delegate =
        object : SessionVerificationControllerDelegate {
            override fun didReceiveVerificationRequest(details: SessionVerificationRequestDetails) {
                setFlow(Stage.INCOMING, from = details.deviceDisplayName ?: details.deviceId)
                Matrix.background { controller().acknowledgeVerificationRequest(details.senderProfile.userId, details.flowId) }
            }

            // The request is ready. Only the side that asked starts the emoji exchange; the side that accepted waits
            // for it, so the two never race to start one each.
            override fun didAcceptVerificationRequest() {
                val asked = flow.stage == Stage.REQUESTED
                setFlow(Stage.STARTING)
                if (asked) Matrix.background { controller().startSasVerification() }
            }

            override fun didStartSasVerification() = setFlow(Stage.STARTING)

            override fun didReceiveVerificationData(data: SessionVerificationData) {
                val emojis = (data as? SessionVerificationData.Emojis)?.emojis?.map { it.symbol() to it.description() }.orEmpty()
                setFlow(if (emojis.isEmpty()) Stage.FAILED else Stage.COMPARING, emojis)
            }

            override fun didFail() = setFlow(Stage.FAILED)

            override fun didCancel() = setFlow(Stage.CANCELLED)

            override fun didFinish() = setFlow(Stage.DONE)
        }

    private fun setFlow(
        stage: Stage,
        emojis: List<Pair<String, String>> = emptyList(),
        from: String = flow.from,
    ) {
        flow = Flow(stage, emojis, from)
        changed()
    }

    private fun changed() {
        onChange?.invoke()
        Matrix.publishSecurity()
    }

    private fun controller() = checkNotNull(controller) { "not signed in" }

    private fun client() = checkNotNull(client) { "not signed in" }
}
