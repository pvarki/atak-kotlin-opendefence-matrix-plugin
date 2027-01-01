package fi.opendefence.atak.matrix

import android.app.LocaleManager
import android.content.Context
import android.content.ContextWrapper
import android.content.res.AssetManager
import android.content.res.Configuration
import android.content.res.Resources
import android.os.Build
import android.os.LocaleList
import android.view.LayoutInflater
import java.util.Locale

/**
 * The plugin's context in the phone's language. ATAK keeps its app language at en-US ahead of the phone's, and
 * Android counts default resources as English, so values-fi never shows through ATAK's plugin context. This context
 * overrides only the locale and keeps ATAK's plugin context underneath, so the class loader stays ATAK's. The Matrix
 * process already follows the phone by itself.
 */
internal class PhoneLanguage private constructor(
    plugin: Context,
    private val localized: Resources,
) : ContextWrapper(plugin) {
    private val theme: Resources.Theme = localized.newTheme().apply { setTo(plugin.theme) }

    override fun getResources(): Resources = localized

    override fun getAssets(): AssetManager = localized.assets

    override fun getTheme(): Resources.Theme = theme

    override fun setTheme(resid: Int) = theme.applyStyle(resid, true)

    // Inflaters, ATAK's PluginLayoutInflater among them, would otherwise inflate through ATAK's English resources.
    override fun getSystemService(name: String): Any? =
        super.getSystemService(name).let { if (it is LayoutInflater) it.cloneInContext(this) else it }

    companion object {
        /** Read once, when the plugin starts: a language changed while ATAK runs shows after the plugin loads again. */
        fun of(plugin: Context): Context {
            val phone = Configuration().apply { setLocales(phoneLocales(plugin)) }
            return PhoneLanguage(plugin, plugin.createConfigurationContext(phone).resources)
        }

        /** The language the plugin shows, for sorting and dates: Locale.getDefault() in ATAK's process is en-US. */
        fun locale(context: Context): Locale = context.resources.configuration.locales[0]

        /** Whether the plugin shows Finnish. */
        fun finnish(context: Context): Boolean = locale(context).language == "fi"

        private fun phoneLocales(plugin: Context): LocaleList =
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
                plugin.getSystemService(LocaleManager::class.java).systemLocales
            } else {
                Resources.getSystem().configuration.locales
            }
    }
}
