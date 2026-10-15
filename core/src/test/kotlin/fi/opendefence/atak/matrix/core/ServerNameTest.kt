package fi.opendefence.atak.matrix.core

import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNull

class ServerNameTest {
    @Test
    fun takHostGivesItsDomain() =
        assertEquals("whole-quail.solution.dev.pvarki.fi", ServerName.fromConnectString("tak.whole-quail.solution.dev.pvarki.fi:8089:ssl"))

    @Test
    fun caseAndSpacesAreNormalised() = assertEquals("example.fi", ServerName.fromConnectString(" TAK.Example.FI:8089:ssl"))

    @Test
    fun aHostWithoutTheTakLabelIsRefused() = assertNull(ServerName.fromConnectString("example.fi:8089:ssl"))

    @Test
    fun aBareTakDomainIsRefused() = assertNull(ServerName.fromConnectString("tak.fi:8089:ssl"))

    @Test
    fun anIpAddressIsRefused() = assertNull(ServerName.fromConnectString("10.0.0.1:8089:ssl"))

    @Test
    fun badLabelsAreRefused() {
        assertNull(ServerName.fromConnectString("tak.exa_mple.fi:8089:ssl"))
        assertNull(ServerName.fromConnectString("tak..fi:8089:ssl"))
        assertNull(ServerName.fromConnectString("tak.-x.fi:8089:ssl"))
    }

    @Test
    fun anOverlongHostIsRefused() =
        assertNull(
            ServerName.fromConnectString("tak." + List(5) { "a".repeat(60) }.joinToString(".") + ".fi:8089:ssl"),
        )
}
