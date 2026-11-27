package fi.opendefence.atak.matrix.core

import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertNull
import kotlin.test.assertTrue

class OtherServerTest {
    @Test
    fun aHostNameIsTheServer() = assertEquals("matrix.org", OtherServer.parse("matrix.org"))

    @Test
    fun caseAndSpacesAreNormalised() = assertEquals("matrix.example.org", OtherServer.parse("  Matrix.Example.ORG "))

    @Test
    fun httpsAndAHostNameIsTheServer() = assertEquals("matrix.org", OtherServer.parse("https://matrix.org"))

    @Test
    fun aTrailingSlashIsDropped() = assertEquals("matrix.org", OtherServer.parse("https://matrix.org/"))

    @Test
    fun nothingIsRefused() = assertNull(OtherServer.parse(""))

    @Test
    fun aSingleLabelIsRefused() = assertNull(OtherServer.parse("localhost"))

    @Test
    fun httpIsRefused() = assertNull(OtherServer.parse("http://matrix.org"))

    @Test
    fun aPathIsRefused() = assertNull(OtherServer.parse("https://matrix.org/path"))

    @Test
    fun aPortIsRefused() = assertNull(OtherServer.parse("matrix.org:8448"))

    @Test
    fun aUserIsRefused() = assertNull(OtherServer.parse("user@matrix.org"))

    @Test
    fun anIpAddressIsRefused() = assertNull(OtherServer.parse("10.0.0.1"))

    @Test
    fun anIpAddressInAnotherFormIsRefused() = assertNull(OtherServer.parse("0x7f.0x0.0x0.0x1"))

    @Test
    fun aLabelStartingWithADashIsRefused() = assertNull(OtherServer.parse("-bad.org"))

    @Test
    fun anEmptyLabelIsRefused() = assertNull(OtherServer.parse("a..org"))

    @Test
    fun httpsAloneIsRefused() = assertNull(OtherServer.parse("https://"))

    @Test
    fun aLeadingDotIsRefused() = assertNull(OtherServer.parse(".org"))

    @Test
    fun anOverlongHostIsRefused() = assertNull(OtherServer.parse(List(4) { "a".repeat(63) }.joinToString(".") + ".org"))

    @Test
    fun theUserChoosingOffersIt() = assertTrue(OtherServer.offered(true, "d.fi", null))

    @Test
    fun noDeploymentOffersIt() = assertTrue(OtherServer.offered(false, null, null))

    @Test
    fun aDeploymentWithNoMatrixOffersIt() = assertTrue(OtherServer.offered(false, "d.fi", "d.fi"))

    @Test
    fun aDeploymentWithMatrixDoesNotOfferIt() = assertFalse(OtherServer.offered(false, "d.fi", null))

    @Test
    fun noMatrixAtAnotherDeploymentDoesNotOfferIt() = assertFalse(OtherServer.offered(false, "d.fi", "other.fi"))
}
