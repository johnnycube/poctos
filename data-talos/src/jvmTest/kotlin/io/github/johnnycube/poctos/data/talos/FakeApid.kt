package io.github.johnnycube.poctos.data.talos

import com.squareup.wire.Message
import mockwebserver3.Dispatcher
import mockwebserver3.MockResponse
import mockwebserver3.MockWebServer
import mockwebserver3.RecordedRequest
import okhttp3.Headers.Companion.headersOf
import okhttp3.Protocol
import okio.Buffer
import org.bouncycastle.jsse.BCSSLSocket
import org.bouncycastle.jsse.provider.BouncyCastleJsseProvider
import java.net.InetAddress
import java.net.Socket
import java.security.KeyPair
import java.security.KeyStore
import java.security.Principal
import java.security.PrivateKey
import java.security.SecureRandom
import java.security.cert.X509Certificate
import java.util.concurrent.CopyOnWriteArrayList
import javax.net.ssl.SSLContext
import javax.net.ssl.SSLEngine
import javax.net.ssl.SSLSocket
import javax.net.ssl.SSLSocketFactory
import javax.net.ssl.TrustManagerFactory
import javax.net.ssl.X509ExtendedKeyManager

/**
 * A gRPC server over HTTP/2 and TLS with an Ed25519 key that requires a client certificate from the test CA, like
 * apid; the same approach as talos-kmp's own tests. Answers per full method name ("/machine.MachineService/Version").
 * [protocols] restricts the TLS versions it speaks, for example to `TLSv1.2` alone, as a proxy that ends TLS might;
 * by default it speaks what Bouncy Castle's "TLSv1.3" context enables.
 */
internal class FakeApid(
    pki: TestPki,
    clientCa: TestPki = pki,
    /** The key and certificate the server presents, with [pki]'s CA after it. */
    presented: Pair<KeyPair, X509Certificate> = pki.server(),
    cipherSuites: List<String>? = null,
    namedGroups: List<String>? = null,
    protocols: List<String>? = null,
) : AutoCloseable {
    private val handlers = mutableMapOf<String, (RecordedRequest) -> MockResponse>()
    val requests = CopyOnWriteArrayList<RecordedRequest>()

    /** The cipher suite of every request's connection, in the order of [requests]. */
    val negotiatedCipherSuites: List<String> get() = requests.mapNotNull { it.handshake?.cipherSuite?.javaName }

    /** The TLS version of every request's connection, in the order of [requests]. */
    val negotiatedTlsVersions: List<String> get() = requests.mapNotNull { it.handshake?.tlsVersion?.javaName }
    private val server = MockWebServer()

    init {
        // All Bouncy Castle on the server side, key and crypto: it stands in for Go's TLS in apid. The client under test
        // runs with the platform crypto, as in production.
        val jsse = BouncyCastleJsseProvider(org.bouncycastle.jce.provider.BouncyCastleProvider())
        val (keys, certificate) = presented
        // The key object goes to the handshake as is: a key store would re-encode it and hand back the JDK's key.
        val keyManagers = arrayOf(ServerKeyManager(keys.private, arrayOf(certificate, pki.ca)))
        val trustStore = KeyStore.getInstance("PKCS12").apply {
            load(null, null)
            setCertificateEntry("ca", clientCa.ca)
        }
        val trustManagers = TrustManagerFactory.getInstance("PKIX", jsse).apply { init(trustStore) }.trustManagers
        val context = SSLContext.getInstance("TLSv1.3", jsse).apply { init(keyManagers, trustManagers, SecureRandom()) }
        val restricted = cipherSuites != null || namedGroups != null || protocols != null
        server.useHttps(if (restricted) Restricted(context.socketFactory, cipherSuites, namedGroups, protocols) else context.socketFactory)
        server.requireClientAuth()
        server.protocols = listOf(Protocol.HTTP_2, Protocol.HTTP_1_1)
        server.dispatcher = object : Dispatcher() {
            override fun dispatch(request: RecordedRequest): MockResponse {
                requests += request
                val handler = handlers[request.url.encodedPath] ?: return status(12, "unimplemented")
                return handler(request)
            }
        }
        server.start()
    }

    val endpoint: String get() = "127.0.0.1:${server.port}"

    fun on(method: String, handler: (RecordedRequest) -> MockResponse) {
        handlers[method] = handler
    }

    fun answer(method: String, vararg messages: Message<*, *>) = on(method) { ok(*messages) }

    override fun close() = server.close()

    /**
     * A server that accepts only these cipher suites or key exchange groups, as a node does whose hardware decides
     * between AES and ChaCha20, or whose Go is older than the post-quantum key exchange; or only these TLS versions,
     * as a server that is not apid.
     */
    private class Restricted(
        private val delegate: SSLSocketFactory,
        private val cipherSuites: List<String>?,
        private val namedGroups: List<String>?,
        private val protocols: List<String>?,
    ) : SSLSocketFactory() {
        private fun Socket.restricted(): Socket = also { socket ->
            if (protocols != null) (socket as SSLSocket).enabledProtocols = protocols.toTypedArray()
            if (cipherSuites != null) (socket as SSLSocket).enabledCipherSuites = cipherSuites.toTypedArray()
            if (namedGroups != null) {
                socket as BCSSLSocket
                socket.parameters = socket.parameters.apply { namedGroups = this@Restricted.namedGroups.toTypedArray() }
            }
        }

        override fun getDefaultCipherSuites(): Array<String> = delegate.defaultCipherSuites

        override fun getSupportedCipherSuites(): Array<String> = delegate.supportedCipherSuites

        override fun createSocket(socket: Socket?, host: String?, port: Int, autoClose: Boolean): Socket =
            delegate.createSocket(socket, host, port, autoClose).restricted()

        override fun createSocket(host: String?, port: Int): Socket = delegate.createSocket(host, port).restricted()

        override fun createSocket(host: String?, port: Int, localHost: InetAddress?, localPort: Int): Socket =
            delegate.createSocket(host, port, localHost, localPort).restricted()

        override fun createSocket(host: InetAddress?, port: Int): Socket = delegate.createSocket(host, port).restricted()

        override fun createSocket(address: InetAddress?, port: Int, localAddress: InetAddress?, localPort: Int): Socket =
            delegate.createSocket(address, port, localAddress, localPort).restricted()
    }

    private class ServerKeyManager(
        private val key: PrivateKey,
        private val chain: Array<X509Certificate>,
    ) : X509ExtendedKeyManager() {
        override fun chooseServerAlias(keyType: String?, issuers: Array<out Principal>?, socket: Socket?) = "server"

        override fun chooseEngineServerAlias(keyType: String?, issuers: Array<out Principal>?, engine: SSLEngine?) = "server"

        override fun getServerAliases(keyType: String?, issuers: Array<out Principal>?) = arrayOf("server")

        override fun getClientAliases(keyType: String?, issuers: Array<out Principal>?): Array<String>? = null

        override fun chooseClientAlias(keyType: Array<out String>?, issuers: Array<out Principal>?, socket: Socket?): String? = null

        override fun getCertificateChain(alias: String?) = chain.clone()

        override fun getPrivateKey(alias: String?) = key
    }

    companion object {
        fun ok(vararg messages: Message<*, *>): MockResponse {
            val body = Buffer()
            for (message in messages) {
                val bytes = message.encode()
                body.writeByte(0).writeInt(bytes.size).write(bytes)
            }
            return MockResponse.Builder()
                .addHeader("content-type", "application/grpc")
                .body(body)
                .trailers(headersOf("grpc-status", "0"))
                .build()
        }

        fun status(code: Int, message: String): MockResponse = MockResponse.Builder()
            .addHeader("content-type", "application/grpc")
            .body(Buffer())
            .trailers(headersOf("grpc-status", code.toString(), "grpc-message", message))
            .build()
    }
}
