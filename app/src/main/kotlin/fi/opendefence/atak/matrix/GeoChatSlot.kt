package fi.opendefence.atak.matrix

import com.atakmap.android.navigation.NavButtonManager
import com.atakmap.android.navigation.views.loadout.LoadoutManager

/**
 * The plugin's button takes GeoChat's place in ATAK's toolbar while the plugin runs, in every
 * toolbar loadout that has GeoChat. Only in memory: the saved loadouts keep GeoChat, so it is back when the plugin
 * stops or is removed. A loadout the user saves meanwhile keeps the swap, as their own choice.
 *
 * GeoChat, once off the toolbar, would show in ATAK's Tools list instead: the plugin hides it there too, the same
 * way. It stays in that list's edit mode, where the user can show it again.
 */
internal class GeoChatSlot(
    private val reference: String,
) {
    // Loadout uid to the button key the plugin took.
    private val taken = HashMap<String, String>()

    // Uids of the loadouts whose Tools list the plugin hid GeoChat in.
    private val hidden = HashSet<String>()

    // ATAK adds the plugin's button a moment after onStart.
    private val models =
        object : NavButtonManager.OnModelListChangedListener {
            override fun onModelListChanged() = take()
        }

    fun start() {
        NavButtonManager.getInstance()?.addModelListChangedListener(models)
        take()
    }

    fun stop() {
        val buttons = NavButtonManager.getInstance() ?: return
        buttons.removeModelListChangedListener(models)
        val loadouts = LoadoutManager.getInstance() ?: return
        val geoChat = buttons.getModelByReference(GEOCHAT) ?: return
        for ((uid, key) in taken) {
            val loadout = loadouts.getLoadout(uid) ?: continue
            if (loadout.getButton(key)?.reference.let { it != null && it != reference }) continue
            loadout.setButton(key, geoChat)
            loadouts.notifyLoadoutChanged(loadout)
        }
        taken.clear()
        for (uid in hidden) {
            val loadout = loadouts.getLoadout(uid) ?: continue
            loadout.setToolVisible(GEOCHAT, true)
            loadouts.notifyLoadoutChanged(loadout)
        }
        hidden.clear()
    }

    private fun take() {
        val buttons = NavButtonManager.getInstance() ?: return
        val loadouts = LoadoutManager.getInstance() ?: return
        val ours = buttons.getModelByReference(reference) ?: return
        val geoChat = buttons.getModelByReference(GEOCHAT) ?: return
        for (loadout in loadouts.loadouts) {
            var changed = false
            val key = if (loadout.containsButton(ours)) null else loadout.getButtonKey(geoChat)
            if (key != null) {
                loadout.setButton(key, ours)
                taken[loadout.uid] = key
                changed = true
            }
            // A GeoChat the user keeps on the toolbar beside the plugin's button stays as it is.
            if (!loadout.containsButton(geoChat) && loadout.isToolVisible(GEOCHAT)) {
                loadout.setToolVisible(GEOCHAT, false)
                hidden += loadout.uid
                changed = true
            }
            if (changed) loadouts.notifyLoadoutChanged(loadout)
        }
    }

    private companion object {
        // ATAK's GeoChat tool.
        const val GEOCHAT = "chatnext.xml"
    }
}
