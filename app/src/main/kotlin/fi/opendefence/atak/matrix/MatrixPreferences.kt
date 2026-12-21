package fi.opendefence.atak.matrix

import android.content.Context
import android.content.SharedPreferences
import com.atakmap.android.preference.PluginPreferenceFragment
import com.atakmap.android.util.PdfHelper
import com.atakmap.coremap.filesystem.FileSystemUtils
import fi.opendefence.atak.matrix.core.PositionRule
import java.lang.ref.WeakReference

/**
 * ODMatrix's page in ATAK's Settings > Tool Preferences: what ATAK notifies about, the order of the chat list, and rows
 * that open the account, message security, calls, the user manual and the licences. Android recreates a fragment
 * through its no-argument constructor, so the plugin's context and actions are set once in [remember] and held weakly;
 * the plugin keeps them alive while it is loaded.
 *
 * The settings live in [Prefs], ODMatrix's own file in ATAK's storage, where the pane reads them. The page's own
 * PreferenceManager writes under the plugin's package, which ATAK's process cannot create, so no row persists itself:
 * each choice is written into [Prefs] here.
 */
class MatrixPreferences : PluginPreferenceFragment(context(), R.xml.odmatrix_preferences) {
    private var shared: SharedPreferences? = null

    // A change from the pane, such as the search's order, shows at once in the open page.
    private val changes =
        object : SharedPreferences.OnSharedPreferenceChangeListener {
            override fun onSharedPreferenceChanged(
                prefs: SharedPreferences,
                key: String?,
            ) = bind(prefs)
        }

    @Suppress("DEPRECATION", "OVERRIDE_DEPRECATION") // ATAK's Tool Preferences host android.preference fragments
    private val edits =
        object : android.preference.Preference.OnPreferenceChangeListener {
            override fun onPreferenceChange(
                preference: android.preference.Preference,
                newValue: Any?,
            ): Boolean {
                val value = newValue as? String ?: return false
                shared?.edit()?.putString(preference.key, value)?.apply() ?: return false
                return true
            }
        }

    // The servers that see the position: stored as PositionRule.normal reads them, whatever was typed.
    @Suppress("DEPRECATION", "OVERRIDE_DEPRECATION") // as edits
    private val serverEdits =
        object : android.preference.Preference.OnPreferenceChangeListener {
            override fun onPreferenceChange(
                preference: android.preference.Preference,
                newValue: Any?,
            ): Boolean {
                val value = PositionRule.normal(newValue as? String ?: return false)
                shared?.edit()?.putString(KEY_SERVERS, value)?.apply()
                return false
            }
        }

    @Suppress("DEPRECATION", "OVERRIDE_DEPRECATION") // as edits
    override fun onResume() {
        super.onResume()
        val prefs = Prefs.get()
        shared = prefs
        bind(prefs)
        bindRows()
        prefs.registerOnSharedPreferenceChangeListener(changes)
    }

    @Suppress("DEPRECATION", "OVERRIDE_DEPRECATION") // as edits
    override fun onPause() {
        shared?.unregisterOnSharedPreferenceChangeListener(changes)
        shared = null
        super.onPause()
    }

    // A dialog text set as a resource in the XML shows as its number in ATAK's dialog, so the lists are filled here.
    @Suppress("DEPRECATION") // as edits
    private fun bind(prefs: SharedPreferences) {
        val c = context()
        list(
            Notifier.KEY_MODE,
            c.getString(R.string.notify_title),
            Notifier.Mode.entries.map { it.name },
            listOf(c.getString(R.string.notify_all), c.getString(R.string.notify_dm), c.getString(R.string.notify_off)),
            Notifier.modeOf(prefs).name,
        )
        list(
            ChatSearch.KEY_ORDER,
            c.getString(R.string.order_label),
            listOf(ChatSearch.NAME, ChatSearch.RECENT),
            listOf(c.getString(R.string.order_name), c.getString(R.string.order_recent)),
            if (ChatSearch.byName(prefs)) ChatSearch.NAME else ChatSearch.RECENT,
        )
        servers(PositionRule.normal(serversOf(prefs)))
        val actions = actions.get()
        findPreference(ACCOUNT)?.summary =
            actions?.userId()?.takeIf { it.isNotEmpty() }?.let { c.getString(R.string.settings_account, it) }
                ?: c.getString(R.string.prefs_signed_out)
    }

    @Suppress("DEPRECATION") // as edits
    private fun list(
        key: String,
        title: String,
        values: List<String>,
        names: List<String>,
        chosen: String,
    ) {
        (findPreference(key) as? android.preference.ListPreference)?.apply {
            isPersistent = false
            onPreferenceChangeListener = edits
            dialogTitle = title
            entries = names.toTypedArray()
            entryValues = values.toTypedArray()
            value = chosen
            summary = names[values.indexOf(chosen).coerceAtLeast(0)]
        }
    }

    @Suppress("DEPRECATION") // as edits
    private fun servers(setting: String) {
        val c = context()
        (findPreference(KEY_SERVERS) as? android.preference.EditTextPreference)?.apply {
            isPersistent = false
            onPreferenceChangeListener = serverEdits
            dialogTitle = c.getString(R.string.prefs_servers)
            text = setting
            summary =
                when (setting) {
                    PositionRule.EVERY -> c.getString(R.string.prefs_servers_every)
                    "" -> c.getString(R.string.prefs_servers_own)
                    else -> setting
                }
        }
    }

    @Suppress("DEPRECATION", "OVERRIDE_DEPRECATION") // as edits
    private fun bindRows() {
        row(ACCOUNT, toMap = true) { it.openPane() }
        row(SECURITY) { it.openSecurity() }
        row(CALLS) { it.allowCalls() }
        row(LICENCES, toMap = true) { it.openLicences() }
        bindManual()
    }

    // A row that opens the pane closes Settings first: the pane sits beside the map, under Settings' window.
    @Suppress("DEPRECATION", "OVERRIDE_DEPRECATION") // as edits
    private fun row(
        key: String,
        toMap: Boolean = false,
        then: (Actions) -> Unit,
    ) {
        findPreference(key)?.onPreferenceClickListener =
            object : android.preference.Preference.OnPreferenceClickListener {
                override fun onPreferenceClick(row: android.preference.Preference): Boolean {
                    if (toMap) activity?.finish()
                    actions.get()?.let(then)
                    return true
                }
            }
    }

    /**
     * The user manual row: ATAK's PdfHelper copies the PDF from the plugin's assets under ATAK's tools folder and opens it
     * in the device's PDF viewer. Only TPP builds carry the PDF (README, Release), so elsewhere the row says so.
     */
    @Suppress("DEPRECATION", "OVERRIDE_DEPRECATION") // as edits
    private fun bindManual() {
        val row = findPreference(MANUAL) ?: return
        val c = context()
        if (c.assets.list("")?.contains(MANUAL_ASSET) != true) {
            row.summary = c.getString(R.string.prefs_manual_missing)
            row.isEnabled = false
            return
        }
        row.onPreferenceClickListener =
            object : android.preference.Preference.OnPreferenceClickListener {
                override fun onPreferenceClick(row: android.preference.Preference): Boolean {
                    val host = activity ?: return true
                    PdfHelper.extractAndShow(c, host, MANUAL_ASSET, FileSystemUtils.getItem(MANUAL_FILE).path, true)
                    return true
                }
            }
    }

    /** What the page's rows ask of the plugin. */
    interface Actions {
        fun userId(): String

        fun openPane()

        fun openSecurity()

        fun allowCalls()

        fun openLicences()
    }

    companion object {
        const val KEY = "fi.opendefence.atak.matrix.preferences"

        /** The servers whose members may see the user's position (docs/decisions.md B21), as the user typed them. */
        const val KEY_SERVERS = "position_servers"
        private const val ACCOUNT = "odmatrix_account"
        private const val SECURITY = "odmatrix_security"
        private const val CALLS = "odmatrix_calls"
        private const val LICENCES = "odmatrix_licences"
        private const val MANUAL = "odmatrix_user_manual"
        private const val MANUAL_ASSET = "usermanual.pdf"
        private const val MANUAL_FILE = "tools/odmatrix/usermanual.pdf"

        private var plugin = WeakReference<Context>(null)
        private var actions = WeakReference<Actions>(null)

        fun remember(
            context: Context,
            actions: Actions,
        ) {
            plugin = WeakReference(context)
            this.actions = WeakReference(actions)
        }

        internal fun context(): Context = checkNotNull(plugin.get()) { "ODMatrix is not loaded" }

        /** The setting as stored; every server until the user changes it. */
        fun serversOf(prefs: SharedPreferences): String = prefs.getString(KEY_SERVERS, null) ?: PositionRule.EVERY
    }
}
