package fi.opendefence.atak.matrix.service

import java.security.MessageDigest
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFailsWith

class TrustAnchorsTest {
    private fun fixture(name: String) = checkNotNull(javaClass.getResource("/$name")).readText()

    private fun bundled(name: String) = checkNotNull(TrustAnchors::class.java.getResource(name)).readText()

    private fun sha256(der: ByteArray) = MessageDigest.getInstance("SHA-256").digest(der).joinToString("") { "%02X".format(it) }

    @Test
    fun bundledRootsAreTheIsrgRoots() {
        assertEquals(
            listOf(
                "96BCEC06264976F37460779ACF28C5A7CFE8A3C0AAE11A8FFCEE05C0BDDF08C6", // pragma: allowlist secret (public root fingerprint)
                "69729B8E15A86EFC177A57AFB7171DFC64ADD28C2FCA8CF1507E34453CCB1470", // pragma: allowlist secret (public root fingerprint)
            ),
            TrustAnchors.der(null).map(::sha256),
        )
    }

    @Test
    fun bundledRootsAreFoundByAbsolutePath() = assert(TrustAnchors.bundled.all { it.startsWith("/fi/opendefence/atak/matrix/service/") })

    @Test
    fun aDeploymentCaIsAdded() = assertEquals(3, TrustAnchors.der(bundled("isrg-root-x1.pem")).size)

    @Test
    fun aBlankExtraIsIgnored() = assertEquals(2, TrustAnchors.der("  ").size)

    @Test
    fun aLeafIsRefused() {
        assertFailsWith<IllegalArgumentException> { TrustAnchors.der(fixture("leaf.pem")) }
    }

    @Test
    fun garbageIsRefused() {
        assertFailsWith<IllegalArgumentException> { TrustAnchors.der("-----BEGIN CERTIFICATE-----\nnope\n-----END CERTIFICATE-----\n") }
    }

    @Test
    fun tooManyAreRefused() {
        val three = bundled("isrg-root-x1.pem") + bundled("isrg-root-x2.pem") + bundled("isrg-root-x1.pem")
        assertFailsWith<IllegalArgumentException> { TrustAnchors.der(three) }
    }
}
