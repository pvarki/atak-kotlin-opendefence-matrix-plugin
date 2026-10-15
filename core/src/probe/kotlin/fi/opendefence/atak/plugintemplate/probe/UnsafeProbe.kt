package fi.opendefence.atak.plugintemplate.probe

import sun.misc.Unsafe

object UnsafeProbe {
    fun probe(unsafe: Unsafe): Int = unsafe.addressSize()
}
