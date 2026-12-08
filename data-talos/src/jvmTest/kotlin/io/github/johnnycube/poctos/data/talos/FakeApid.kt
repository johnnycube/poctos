package io.github.johnnycube.poctos.data.talos

import com.squareup.wire.Message
import cosi.resource.GetRequest
import cosi.resource.GetResponse
import cosi.resource.ListRequest
import cosi.resource.ListResponse
import cosi.resource.Resource
import cosi.resource.Spec
import dev.talos.api.machine.Reboot
import dev.talos.api.machine.RebootRequest
import dev.talos.api.machine.RebootResponse
import dev.talos.api.machine.Shutdown
import dev.talos.api.machine.ShutdownRequest
import dev.talos.api.machine.ShutdownResponse
import dev.talos.api.machine.Upgrade
import dev.talos.api.machine.UpgradeRequest
import dev.talos.api.machine.UpgradeResponse
import mockwebserver3.Dispatcher
import mockwebserver3.MockResponse
import mockwebserver3.MockWebServer
import mockwebserver3.RecordedRequest
import mockwebserver3.SocketHandler
import okhttp3.Headers.Companion.headersOf
import okhttp3.Protocol
import okio.Buffer
import okio.ByteString.Companion.toByteString
import okio.IOException
import okio.buffer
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
import java.util.concurrent.CountDownLatch
import java.util.concurrent.LinkedBlockingQueue
import java.util.concurrent.TimeUnit
import javax.net.ssl.SSLContext
import javax.net.ssl.SSLEngine
import javax.net.ssl.SSLSocket
import javax.net.ssl.SSLSocketFactory
import javax.net.ssl.TrustManagerFactory
import javax.net.ssl.X509ExtendedKeyManager
import cosi.resource.Metadata as CosiMetadata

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

    /**
     * Answers [method] with a stream the test drives, as apid keeps a followed log open (taken from talos-kmp's own
     * tests). Every call gets its own [FakeStream], in the order of the calls; [status] and [message] are the trailers
     * each sends when it ends.
     */
    fun stream(method: String, status: Int = 0, message: String? = null): FakeStreams {
        val streams = FakeStreams()
        on(method) {
            val trailers = when (message) {
                null -> headersOf("grpc-status", "$status")
                else -> headersOf("grpc-status", "$status", "grpc-message", message)
            }
            MockResponse.Builder()
                .addHeader("content-type", "application/grpc")
                .socketHandler(streams.open())
                // A response without a body says "Content-Length: 0"; this one has a body of unknown length.
                .removeHeader("Content-Length")
                .trailers(trailers)
                .build()
        }
        return streams
    }

    /**
     * Answers the COSI `Get` and `List` calls from [resources] as apid does (taken from talos-kmp's own tests): by the
     * namespace, type and id of the request; a type it has none of with `PERMISSION_DENIED` "not supported", and the
     * resource definitions, which the client asks to tell that from a refusal, only for the types it has. [refused] are
     * types the role may not read.
     */
    fun cosi(resources: List<Resource>, refused: Set<String> = emptySet()) {
        val types = resources.mapNotNull { it.metadata?.type }.toSet()
        fun all(namespace: String, type: String): List<Resource> = when (type) {
            DEFINITION_TYPE -> types.map { cosiResource("meta", DEFINITION_TYPE, it.lowercase(), ByteArray(0)) }
            else -> resources
        }.filter { it.metadata?.namespace == namespace && it.metadata?.type == type }
        fun refusal(type: String): MockResponse? = when {
            type in refused -> status(7, "not authorized")
            type != DEFINITION_TYPE && types.none { it.equals(type, ignoreCase = true) } ->
                status(7, "resource type \"$type\" is not supported")
            else -> null
        }
        on("/cosi.resource.State/Get") { request ->
            val sent = GetRequest.ADAPTER.decode(grpcBody(request))
            refusal(sent.type) ?: all(sent.namespace, sent.type).firstOrNull { it.metadata?.id == sent.id }?.let { ok(GetResponse(it)) }
                ?: status(5, "resource ${sent.type}(${sent.namespace}/${sent.id}@undefined) doesn't exist")
        }
        on("/cosi.resource.State/List") { request ->
            val sent = ListRequest.ADAPTER.decode(grpcBody(request))
            refusal(sent.type) ?: ok(*all(sent.namespace, sent.type).sortedBy { it.metadata?.id }.map { ListResponse(it) }.toTypedArray())
        }
    }

    /**
     * Answers the writes Reboot, Shutdown and Upgrade from [writes] as a Talos node does: by the role in the client
     * certificate, with `FAILED_PRECONDITION` in container mode, and otherwise with a new actor id.
     */
    fun writes(writes: FakeWrites) {
        on(FakeWrites.REBOOT) { writes.answer(it, FakeWrites.REBOOT, RebootRequest.ADAPTER.decode(grpcBody(it))) }
        on(FakeWrites.SHUTDOWN) { writes.answer(it, FakeWrites.SHUTDOWN, ShutdownRequest.ADAPTER.decode(grpcBody(it))) }
        on(FakeWrites.UPGRADE) { writes.answer(it, FakeWrites.UPGRADE, UpgradeRequest.ADAPTER.decode(grpcBody(it))) }
    }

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
        const val DEFINITION_TYPE = "ResourceDefinitions.meta.cosi.dev"

        /** A resource as apid sends it, its spec in protobuf. */
        fun cosiResource(namespace: String, type: String, id: String, spec: ByteArray) = Resource(
            CosiMetadata(namespace = namespace, type = type, id = id, version = "1", owner = "test", phase = "running"),
            Spec(proto_spec = spec.toByteString()),
        )

        fun cosiResource(namespace: String, type: String, id: String, spec: Message<*, *>) =
            cosiResource(namespace, type, id, spec.encode())

        /** The message of a unary request, without the gRPC frame's five bytes. */
        fun grpcBody(request: RecordedRequest): ByteArray = request.body!!.toByteArray().drop(5).toByteArray()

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

/** The streams of one method, in the order the calls arrived. */
internal class FakeStreams {
    private val opened = LinkedBlockingQueue<FakeStream>()

    fun open(): FakeStream = FakeStream().also { opened += it }

    /** The stream of the next call, waiting for the call to arrive. */
    fun next(): FakeStream = checkNotNull(opened.poll(10, TimeUnit.SECONDS)) { "no call arrived" }
}

/**
 * One response stream, as apid keeps one open for a followed log: messages go out when the test says so, and the test
 * sees the client leave (it resets the HTTP/2 stream when its call is cancelled).
 */
internal class FakeStream : SocketHandler {
    private sealed interface Step {
        class Send(val frames: Buffer, val written: CountDownLatch) : Step

        data object End : Step

        data object Break : Step
    }

    private val steps = LinkedBlockingQueue<Step>()
    private val clientGone = CountDownLatch(1)

    @Volatile
    private var over = false

    /** Sends the messages in one write and returns when the server has written them. False when it could not. */
    fun send(vararg messages: Message<*, *>): Boolean {
        val frames = Buffer()
        for (message in messages) {
            val bytes = message.encode()
            frames.writeByte(0).writeInt(bytes.size).write(bytes)
        }
        val written = CountDownLatch(1)
        steps += Step.Send(frames, written)
        repeat(500) {
            if (written.await(20, TimeUnit.MILLISECONDS)) return true
            if (over) return false
        }
        return false
    }

    /** Ends the stream with its trailers. */
    fun end() {
        steps += Step.End
    }

    /** Resets the stream without trailers, as a connection that breaks does. */
    fun breakOff() {
        steps += Step.Break
    }

    /** Whether the client reset the stream within [seconds]. */
    fun awaitClientGone(seconds: Long = 5): Boolean = clientGone.await(seconds, TimeUnit.SECONDS)

    override fun handle(socket: okio.Socket) {
        val sink = socket.sink.buffer()
        try {
            while (true) {
                when (val step = steps.poll(20, TimeUnit.MILLISECONDS)) {
                    // Flushing fails once the client has reset the stream.
                    null -> sink.flush()
                    is Step.Send -> {
                        sink.write(step.frames, step.frames.size)
                        sink.flush()
                        step.written.countDown()
                    }
                    Step.End -> {
                        sink.close()
                        return
                    }
                    Step.Break -> {
                        socket.cancel()
                        return
                    }
                }
            }
        } catch (_: IOException) {
            clientGone.countDown()
        } finally {
            over = true
        }
    }
}

/**
 * The writes a [FakeApid] answers, as a Talos node of 1.12 to 1.14 does. A copy of talos-kmp's own test fake (its
 * `FakeApid.kt`, internal to its tests), so the gateway is tested against the same behaviour:
 *
 * - by the roles in the organizations of the client certificate: Reboot and Shutdown for `os:admin` and `os:operator`,
 *   Upgrade for `os:admin` alone; any other role is `PERMISSION_DENIED` "not authorized", before anything happens;
 * - with [containerMode], as a node in docker: `FAILED_PRECONDITION` "method is not supported in container mode";
 * - otherwise accepted, with a new actor id, and for Upgrade the ack "Upgrade request received".
 *
 * [received] holds each request that passed the role check, with the node it named.
 */
internal class FakeWrites(private val containerMode: Boolean = false) {
    data class Received(val method: String, val node: String?, val request: Message<*, *>, val actorId: String?)

    val received = CopyOnWriteArrayList<Received>()

    fun answer(call: RecordedRequest, method: String, request: Message<*, *>): MockResponse {
        if (roles(call).none { it in ALLOWED.getValue(method) }) return FakeApid.status(7, "not authorized")
        if (containerMode) {
            received += Received(method, call.headers["node"], request, null)
            return FakeApid.status(9, "method is not supported in container mode")
        }
        val actorId = java.util.UUID.randomUUID().toString()
        received += Received(method, call.headers["node"], request, actorId)
        return when (method) {
            REBOOT -> FakeApid.ok(RebootResponse(listOf(Reboot(actor_id = actorId))))
            SHUTDOWN -> FakeApid.ok(ShutdownResponse(listOf(Shutdown(actor_id = actorId))))
            else -> FakeApid.ok(UpgradeResponse(listOf(Upgrade(ack = "Upgrade request received", actor_id = actorId))))
        }
    }

    /** The organizations of the client certificate: Talos's roles. */
    private fun roles(call: RecordedRequest): Set<String> {
        val certificate = call.handshake!!.peerCertificates.first() as X509Certificate
        return org.bouncycastle.asn1.x500.X500Name(certificate.subjectX500Principal.name)
            .getRDNs(org.bouncycastle.asn1.x500.style.BCStyle.O)
            .flatMap { rdn -> rdn.typesAndValues.map { it.value.toString() } }
            .toSet()
    }

    companion object {
        const val REBOOT = "/machine.MachineService/Reboot"
        const val SHUTDOWN = "/machine.MachineService/Shutdown"
        const val UPGRADE = "/machine.MachineService/Upgrade"

        private val ALLOWED = mapOf(
            REBOOT to setOf("os:admin", "os:operator"),
            SHUTDOWN to setOf("os:admin", "os:operator"),
            UPGRADE to setOf("os:admin"),
        )
    }
}
