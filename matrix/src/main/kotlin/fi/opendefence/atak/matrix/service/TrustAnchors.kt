package fi.opendefence.atak.matrix.service

import java.io.ByteArrayInputStream
import java.security.cert.CertificateException
import java.security.cert.CertificateFactory
import java.security.cert.X509Certificate

/**
 * The only roots the Matrix process trusts for TLS (docs/decisions.md B13): ISRG Root X1 and X2, which ship in the APK,
 * plus a deployment CA that the data package may deliver (docs/platform.md, P7). Everything else, the system store
 * included, is refused.
 */
object TrustAnchors {
    // SHA-256 96:BC:EC:06:...:BD:DF:08:C6 and 69:72:9B:8E:...:3C:CB:14:70; check with openssl when they change.
    // Absolute paths: release builds move this class to another package, and a relative lookup would follow it.
    internal val bundled = listOf("isrg-root-x1.pem", "isrg-root-x2.pem").map { "/fi/opendefence/atak/matrix/service/$it" }

    // A deployment delivers one CA, maybe with an intermediate; more is a mistake or an attack.
    const val MAX_EXTRA = 2

    /** The bundled roots and the deployment's CA, as DER. Throws on any PEM that is not CA certificates only. */
    fun der(extraPem: String?): List<ByteArray> =
        bundled.flatMap { name ->
            parse(checkNotNull(javaClass.getResourceAsStream(name)) { "$name is missing" }.use { it.readBytes() })
        } + extraPem?.takeIf { it.isNotBlank() }?.let { pem -> parse(pem.toByteArray()).also { require(it.size <= MAX_EXTRA) } }.orEmpty()

    private fun parse(pem: ByteArray): List<ByteArray> {
        val certs =
            try {
                CertificateFactory.getInstance("X.509").generateCertificates(ByteArrayInputStream(pem))
            } catch (e: CertificateException) {
                throw IllegalArgumentException("not a PEM certificate", e)
            }
        require(certs.isNotEmpty()) { "no certificate" }
        return certs.map { cert ->
            require(cert is X509Certificate && cert.basicConstraints >= 0) { "not a CA certificate" }
            cert.encoded
        }
    }
}
