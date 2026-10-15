package fi.opendefence.atak.matrix

import android.content.Context
import android.content.Intent
import android.graphics.drawable.Drawable
import android.net.Uri
import android.view.View
import android.widget.Button
import android.widget.TextView
import com.atak.plugins.impl.PluginContextProvider
import com.atak.plugins.impl.PluginLayoutInflater
import com.atakmap.comms.TAKServerListener
import fi.opendefence.atak.matrix.core.PluginLog
import fi.opendefence.atak.matrix.core.ServerName
import gov.tak.api.commons.graphics.Bitmap
import gov.tak.api.plugin.IPlugin
import gov.tak.api.plugin.IServiceController
import gov.tak.api.ui.IHostUIService
import gov.tak.api.ui.Pane
import gov.tak.api.ui.PaneBuilder
import gov.tak.api.ui.ToolbarItem
import gov.tak.api.ui.ToolbarItemAdapter
import gov.tak.platform.marshal.MarshalManager

/**
 * The plugin's composition root in ATAK's process. ATAK creates it from assets/plugin.xml; whatever onStart
 * registers, onStop unregisters. Matrix itself runs in the plugin's own process, behind [MatrixLink].
 */
class MatrixPlugin(
    services: IServiceController,
) : IPlugin {
    private val context: Context =
        requireNotNull(services.getService(PluginContextProvider::class.java))
            .pluginContext
            .apply { setTheme(R.style.PluginTheme) }
    private val ui: IHostUIService? = services.getService(IHostUIService::class.java)
    private val log = PluginLog(TAG)
    private val view: View = PluginLayoutInflater.inflate(context, R.layout.pane, null)
    private val status: TextView = view.findViewById(R.id.status)
    private val action: Button = view.findViewById(R.id.action)
    private val security: TextView = view.findViewById(R.id.security)
    private val securityAction: Button = view.findViewById(R.id.security_action)
    private val link = MatrixLink(context, log, ::show, ::showSecurity) { } // the pane lists chats in the next step
    private var signedIn = false
    private var pane: Pane? = null

    private val toolbarItem =
        ToolbarItem
            .Builder(
                context.getString(R.string.app_name),
                MarshalManager.marshal(context.getDrawable(R.drawable.ic_plugin), Drawable::class.java, Bitmap::class.java),
            ).setIdentifier(context.packageName) // stable, so ATAK keeps the user's toolbar layout
            .setListener(
                // An object, not a SAM lambda: lambdas break in release builds.
                object : ToolbarItemAdapter() {
                    override fun onClick(item: ToolbarItem) = showPane()
                },
            ).build()

    init {
        action.setOnClickListener(
            object : View.OnClickListener {
                override fun onClick(v: View) = act()
            },
        )
        securityAction.setOnClickListener(
            object : View.OnClickListener {
                override fun onClick(v: View) = link.openSecurity()
            },
        )
    }

    override fun onStart() {
        ui?.addToolbarItem(toolbarItem)
        link.bind()
        log.info("started")
    }

    override fun onStop() {
        link.unbind()
        pane?.let { ui?.closePane(it) }
        pane = null
        ui?.removeToolbarItem(toolbarItem)
        log.info("stopped")
    }

    private fun act() {
        action.isEnabled = false
        if (signedIn) return link.signOut()
        val server = serverName() ?: return show(MatrixLink.SIGNED_OUT, "", context.getString(R.string.status_no_server))
        link.signIn(
            server,
        ) { url -> view.context.startActivity(Intent(Intent.ACTION_VIEW, Uri.parse(url)).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)) }
    }

    // The deployment's Matrix server, from the TAK server ATAK is connected to (PLAN.md §5).
    private fun serverName(): String? =
        TAKServerListener
            .getInstance()
            ?.connectedServers
            .orEmpty()
            .firstNotNullOfOrNull { ServerName.fromConnectString(it.connectString) }

    private fun show(
        state: Int,
        userId: String,
        detail: String,
    ) {
        signedIn = state == MatrixLink.SIGNED_IN
        status.text =
            when (state) {
                MatrixLink.SIGNED_IN -> context.getString(R.string.status_signed_in, userId)
                MatrixLink.SIGNING_IN -> context.getString(R.string.status_signing_in)
                MatrixLink.FAILED -> detail
                else -> detail.ifEmpty { context.getString(R.string.status_signed_out) }
            }
        action.setText(if (signedIn) R.string.action_sign_out else R.string.action_sign_in)
        action.isEnabled = state != MatrixLink.SIGNING_IN
    }

    // One line and one button when E2EE needs the user, nothing otherwise (PLAN.md §4: no nagging).
    private fun showSecurity(
        verification: Int,
        recovery: Int,
        requestWaiting: Boolean,
    ) {
        val need =
            when {
                !signedIn -> null
                requestWaiting -> R.string.security_request to R.string.action_review
                verification == UNVERIFIED -> R.string.security_unverified to R.string.action_verify
                verification == VERIFIED && recovery == RECOVERY_DISABLED -> R.string.security_no_recovery to R.string.action_set_up
                else -> null
            }
        security.visibility = if (need == null) View.GONE else View.VISIBLE
        securityAction.visibility = security.visibility
        need?.let { (message, button) ->
            security.setText(message)
            securityAction.setText(button)
        }
    }

    private fun showPane() {
        val host = ui ?: return
        val shown =
            pane ?: PaneBuilder(view)
                .setMetaValue(Pane.RELATIVE_LOCATION, Pane.Location.Default)
                .setMetaValue(Pane.PREFERRED_WIDTH_RATIO, 0.5)
                .setMetaValue(Pane.PREFERRED_HEIGHT_RATIO, 0.5)
                .build()
                .also { pane = it }
        if (!host.isPaneVisible(shown)) host.showPane(shown, null)
    }

    private companion object {
        const val TAG = "OdMatrix"

        // IMatrixListener.onSecurity's codes.
        const val VERIFIED = 1
        const val UNVERIFIED = 2
        const val RECOVERY_DISABLED = 2
    }
}
