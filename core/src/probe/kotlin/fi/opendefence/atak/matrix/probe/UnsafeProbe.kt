package fi.opendefence.atak.matrix.probe

import sun.misc.Unsafe

object UnsafeProbe {
    fun probe(unsafe: Unsafe): Int = unsafe.addressSize()
}
