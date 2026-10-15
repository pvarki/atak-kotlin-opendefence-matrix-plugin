package fi.opendefence.atak.matrix.core

import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNull

class MatrixIdTest {
    private val server = "whole-quail.solution.dev.pvarki.fi"

    @Test
    fun lowercasesTheCallsign() = assertEquals("@hawk:$server", MatrixId.ofCallsign("HAWK", server))

    @Test
    fun keepsDigitsAndPunctuationSynapseAllows() = assertEquals("@hawk-2.a:$server", MatrixId.ofCallsign(" Hawk-2.A ", server))

    @Test
    fun refusesWhatCannotBeALocalpart() {
        assertNull(MatrixId.ofCallsign("Hawk 2", server))
        assertNull(MatrixId.ofCallsign("Häkä", server))
        assertNull(MatrixId.ofCallsign("hawk:evil.example", server))
        assertNull(MatrixId.ofCallsign("", server))
    }

    @Test
    fun needsAServer() = assertNull(MatrixId.ofCallsign("HAWK", ""))
}
