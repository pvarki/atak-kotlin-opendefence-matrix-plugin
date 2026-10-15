package fi.opendefence.atak.plugintemplate.probe

object SetPropertyProbe {
    fun probe(
        key: String,
        value: String,
    ): String? = System.setProperty(key, value)
}
