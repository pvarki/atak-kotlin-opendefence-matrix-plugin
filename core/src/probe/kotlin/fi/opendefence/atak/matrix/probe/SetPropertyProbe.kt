package fi.opendefence.atak.matrix.probe

object SetPropertyProbe {
    fun probe(
        key: String,
        value: String,
    ): String? = System.setProperty(key, value)
}
