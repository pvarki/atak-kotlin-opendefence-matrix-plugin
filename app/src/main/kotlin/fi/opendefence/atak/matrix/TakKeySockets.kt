package fi.opendefence.atak.matrix

import com.atakmap.comms.NetConnectString
import com.atakmap.net.CertificateManager
import java.net.InetAddress
import java.net.Socket
import javax.net.ssl.SSLSocketFactory

/**
 * TLS with the user's TAK client certificate, for zero-touch sign-in's one HTTPS call
 * (docs/security/zero-touch-sign-in.md). The only class in ATAK's process the deny scan lets reach ATAK's
 * key-carrying socket factory (gradle/class-scan-exceptions-app.txt). It never sees the key or its password: ATAK's
 * factory, for the connected TAK [server], holds them. Not shared from ATAK's cache, strict hostname checks, ATAK's
 * CAs and its public ones, never the Android system store.
 */
internal class TakKeySockets(
    server: NetConnectString,
) : SSLSocketFactory() {
    // ATAK 5.8 deprecates this factory and its getter for getSockFactory2 and ExtendedSSLSocketFactory2, which 5.6 lacks.
    // One source tree builds for both, so this stays until 5.6 is dropped (docs/roadmap.md). The deny scan still
    // refuses the 5.8 pair everywhere, here included.
    @Suppress("DEPRECATION")
    private val atak: CertificateManager.ExtendedSSLSocketFactory =
        checkNotNull(CertificateManager.getSockFactory(false, server, false)) { "ATAK has no client certificate for $server" }

    // HttpsURLConnection connects a plain socket and layers TLS on it here.
    override fun createSocket(
        socket: Socket,
        host: String,
        port: Int,
        autoClose: Boolean,
    ): Socket = atak.createSocket(socket, host, port, autoClose)

    override fun createSocket(
        host: String,
        port: Int,
    ): Socket = createSocket(Socket(host, port), host, port, true)

    override fun createSocket(
        host: String,
        port: Int,
        localHost: InetAddress,
        localPort: Int,
    ): Socket = createSocket(Socket(host, port, localHost, localPort), host, port, true)

    override fun createSocket(
        host: InetAddress,
        port: Int,
    ): Socket = createSocket(Socket(host, port), host.hostName, port, true)

    override fun createSocket(
        address: InetAddress,
        port: Int,
        localAddress: InetAddress,
        localPort: Int,
    ): Socket = createSocket(Socket(address, port, localAddress, localPort), address.hostName, port, true)

    // The connection takes its suites from the socket ATAK's factory makes.
    override fun getDefaultCipherSuites(): Array<String> = emptyArray()

    override fun getSupportedCipherSuites(): Array<String> = emptyArray()
}
