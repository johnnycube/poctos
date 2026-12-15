package io.github.johnnycube.poctos.data.talos

import dev.talos.api.common.Data
import dev.talos.api.common.Metadata
import dev.talos.api.common.NetIPPrefix
import dev.talos.api.machine.Version
import dev.talos.api.machine.VersionInfo
import dev.talos.api.machine.VersionResponse
import dev.talos.api.resource.definitions.block.DiskSpec
import dev.talos.api.resource.definitions.block.MountStatusSpec
import dev.talos.api.resource.definitions.enums.BlockFilesystemType
import dev.talos.api.resource.definitions.enums.NethelpersLinkType
import dev.talos.api.resource.definitions.enums.NethelpersOperationalState
import dev.talos.api.resource.definitions.enums.NethelpersScope
import dev.talos.api.resource.definitions.network.AddressStatusSpec
import dev.talos.api.resource.definitions.network.LinkStatusSpec
import okio.ByteString.Companion.encodeUtf8
import okio.ByteString.Companion.toByteString
import java.io.DataInputStream
import java.io.File
import java.net.InetAddress
import java.net.ServerSocket
import java.net.Socket
import java.nio.file.Files
import java.security.KeyPair
import java.security.cert.X509Certificate
import java.time.Instant
import java.time.temporal.ChronoUnit
import java.util.concurrent.CopyOnWriteArrayList
import java.util.concurrent.TimeUnit
import kotlin.concurrent.thread
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertTrue

/**
 * The gateway after R8 with the rules of the release build (`app-android/proguard-rules.pro`), on the JVM: the build
 * shrinks the gateway's runtime classpath around [MinifiedProbe] (`minifyGateway` in this module's build file), and each
 * test runs that jar in a JVM of its own against a [FakeApid] of this one.
 *
 * Bouncy Castle's providers find their algorithms by class name, which R8 cannot see. A keep rule that is too narrow
 * shows here as a missing class or algorithm, for every key type a talosconfig may hold and both kinds of TLS 1.3
 * cipher, where a walk on a device only meets what one cluster happens to use. The device is still the proof for
 * Android (docs/RELEASING.md, "The minified check").
 */
class MinifiedGatewayTest {
    @Test
    fun anEd25519IdentityConnects() = assertConnects("ED25519")

    @Test
    fun anEcdsaIdentityConnects() = assertConnects("ECDSA", TestPki.p256()) { keys -> TestPki.pem(keys) }

    /** Each curve signs the handshake with its own hash: P-384 with SHA-384, P-521 with SHA-512. */
    @Test
    fun anEcdsaP384IdentityConnects() = assertConnects("ECDSA", TestPki.ec("secp384r1")) { keys -> TestPki.pem(keys) }

    @Test
    fun anEcdsaP521IdentityConnects() = assertConnects("ECDSA", TestPki.ec("secp521r1")) { keys -> TestPki.pem(keys) }

    @Test
    fun anRsaIdentityConnects() = assertConnects("RSA", TestPki.rsa()) { TestPki.pem(it) }

    /**
     * Talos makes Ed25519 CAs up to 1.14 and ECDSA P-384 ones since 1.15; siderolabs/crypto, which issues its
     * certificates, makes other ECDSA and RSA ones too: the server's and the client's keys are then of the CA's type, and
     * the CA signs ECDSA with the hash of its curve and RSA with SHA-512. The server then signs the handshake with ECDSA
     * or RSA-PSS too.
     */
    @Test
    fun aTalosClusterWithAnEcdsaP256CaConnects() = assertTalosShapedClusterConnects("ECDSA") { TestPki.p256() }

    @Test
    fun aTalosClusterWithAnEcdsaP384CaConnects() = assertTalosShapedClusterConnects("ECDSA") { TestPki.ec("secp384r1") }

    @Test
    fun aTalosClusterWithAnEcdsaP521CaConnects() = assertTalosShapedClusterConnects("ECDSA") { TestPki.ec("secp521r1") }

    @Test
    fun aTalosClusterWithAnRsaCaConnects() = assertTalosShapedClusterConnects("RSA") { TestPki.rsa() }

    /** A CA made by hand: Go and openssl sign with SHA-256 by default, `openssl -sha384` and Vault with SHA-384. */
    @Test
    fun aClusterWithAnRsaCaSigningWithSha256Connects() =
        assertConnects("ED25519", pki = TestPki(caKeys = TestPki.rsa(), caSignature = "SHA256withRSA"))

    @Test
    fun aClusterWithAnRsaCaSigningWithSha384Connects() =
        assertConnects("ED25519", pki = TestPki(caKeys = TestPki.rsa(), caSignature = "SHA384withRSA"))

    @Test
    fun aes128GcmConnects() = assertConnects("ED25519", cipherSuite = "TLS_AES_128_GCM_SHA256")

    @Test
    fun aesGcmConnects() = assertConnects("ED25519", cipherSuite = "TLS_AES_256_GCM_SHA384")

    /** What a node without AES hardware prefers. */
    @Test
    fun chaCha20Poly1305Connects() = assertConnects("ED25519", cipherSuite = "TLS_CHACHA20_POLY1305_SHA256")

    /** What Talos picks since its Go offers it; without ML-KEM in the app the handshake would quietly fall back to X25519. */
    @Test
    fun thePostQuantumHybridKeyExchangeConnects() = assertConnects("ED25519", namedGroup = "X25519MLKEM768")

    @Test
    fun theX25519KeyExchangeConnects() = assertConnects("ED25519", namedGroup = "x25519")

    @Test
    fun theP256KeyExchangeConnects() = assertConnects("ED25519", namedGroup = "secp256r1")

    /**
     * The cluster's CA is the only trust anchor. The shrunk gateway refuses a server of another CA, and for the same
     * reason as the plain one: a refusal for a class R8 removed would read differently.
     */
    @Test
    fun aServerOfAnotherCaIsRefused() = assertRefusedAlike("Unable to find certificate chain") { pki, keys ->
        val other = TestPki(caKeys = keys())
        FakeApid(other, clientCa = pki, presented = other.server(keys = keys()))
    }

    @Test
    fun anExpiredServerCertificateIsRefused() = assertRefusedAlike("certificate expired on") { pki, keys ->
        val now = Instant.now()
        val expired = pki.server(keys = keys(), notBefore = now.minus(2, ChronoUnit.DAYS), notAfter = now.minus(1, ChronoUnit.DAYS))
        FakeApid(pki, presented = expired)
    }

    /**
     * OkHttp's check of the address runs after the handshake, on the certificate Bouncy Castle parsed; since talos-kmp
     * 0.4.0 the mismatch is its own failure (P2-11), shrunk and plain alike.
     */
    @Test
    fun aServerCertificateForAnotherAddressIsRefused() = assertRefusedAlike(
        "does not name 127.0.0.1; it names 192.0.2.1",
        failure = "ServerNameMismatch",
    ) { pki, keys ->
        FakeApid(pki, presented = pki.server(keys = keys(), ip = "192.0.2.1"))
    }

    /**
     * A server that speaks only TLS 1.2, as a proxy that ends TLS might: refused with the failure of its own, and for the
     * TLS version, not for a class R8 removed from the handshake or from the check of the alert.
     */
    @Test
    fun aServerThatSpeaksOnlyTls12IsRefused() = assertRefusedAlike("protocol_version", failure = "TlsVersionUnsupported") { pki, keys ->
        FakeApid(pki, presented = pki.server(keys = keys()), protocols = listOf("TLSv1.2"))
    }

    /**
     * A server whose TLS predates TLS 1.3: it ignores `supported_versions` and answers in TLS 1.2. The client then raises
     * the `protocol_version` alert itself, where a server that knows TLS 1.3 sends it ([aServerThatSpeaksOnlyTls12IsRefused]):
     * talos-kmp looks for both, and the server here sees the client's alert, so this is the path that was taken.
     */
    @Test
    fun aServerThatAnswersInTls12IsRefused() {
        val pki = TestPki()
        ServerSocket(0, 4, InetAddress.getLoopbackAddress()).use { listener ->
            val alerts = CopyOnWriteArrayList<Int>()
            thread(isDaemon = true) {
                while (true) {
                    val socket = runCatching { listener.accept() }.getOrNull() ?: break
                    socket.use { answerInTls12(it, alerts) }
                }
            }
            val talosconfig = pki.talosconfig("probe", pki.context("probe", "127.0.0.1:${listener.localPort}"))
            val (plainExit, plainOutput) = probe(talosconfig, shrunk = false)
            val (exit, output) = probe(talosconfig)
            val plain = verdict(plainOutput).orEmpty()
            assertTrue(plain.startsWith("FAILED version: TlsVersionUnsupported("), plainOutput)
            assertTrue(plain.substringAfter(" because: ").contains("protocol_version"), plainOutput)
            assertEquals(plain, verdict(output), "plain:\n$plainOutput\nshrunk:\n$output")
            assertEquals(1, plainExit, plainOutput)
            assertEquals(1, exit, output)
            // Two connections per probe, the gateway's and the one that asks why; each ended with the client's alert.
            assertEquals(List(4) { PROTOCOL_VERSION_ALERT }, alerts)
        }
    }

    /** Reads the ClientHello, answers with a TLS 1.2 ServerHello and records the alert the client sends back. */
    private fun answerInTls12(socket: Socket, alerts: MutableList<Int>) {
        socket.soTimeout = 30_000
        val input = DataInputStream(socket.getInputStream())
        val header = ByteArray(5).also(input::readFully)
        input.readFully(ByteArray(((header[3].toInt() and 0xff) shl 8) or (header[4].toInt() and 0xff)))
        // ServerHello: TLS 1.2, a random, no session id, TLS_ECDHE_ECDSA_WITH_AES_128_GCM_SHA256, no compression, no
        // extensions. Nothing of TLS 1.3, so the client reads the version from the legacy field.
        val body = byteArrayOf(3, 3) + ByteArray(32) { it.toByte() } + byteArrayOf(0, 0xc0.toByte(), 0x2b, 0)
        val handshake = byteArrayOf(2, 0, 0, body.size.toByte()) + body
        socket.getOutputStream().apply {
            write(byteArrayOf(22, 3, 3, 0, handshake.size.toByte()) + handshake)
            flush()
        }
        val record = ByteArray(5).also(input::readFully)
        val content = ByteArray(((record[3].toInt() and 0xff) shl 8) or (record[4].toInt() and 0xff)).also(input::readFully)
        if (record[0].toInt() == ALERT) alerts += content.last().toInt() and 0xff
    }

    /**
     * Bouncy Castle replaces some of what it looks up by name without a word when R8 removed it. The connections above
     * still work then, on other code than the one that was tested, so the probe asks for each of them, and for every
     * certificate signature with Bouncy Castle alone.
     */
    @Test
    fun nothingIsQuietlyReplaced() {
        val (exit, output) = run(MinifiedProbe.REPLACEMENTS)
        assertEquals("OK", verdict(output), output)
        assertEquals(0, exit, output)
    }

    /**
     * What the client offers before any server answers: the ClientHello of the gateway before and after R8. They may
     * differ in the finite field groups, which no Talos node uses and the rules leave out, and in nothing else: not in
     * the versions, the cipher suites, the signature schemes, the other groups or the key shares.
     */
    @Test
    fun theShrunkGatewayOffersWhatThePlainOneOffers() {
        val plain = clientHello(shrunk = false)
        val shrunk = clientHello(shrunk = true)
        assertTrue(plain.groups.any { it in FINITE_FIELD_GROUPS }, "the plain gateway offers finite field groups: $plain")
        assertEquals(plain.copy(groups = plain.groups.filter { it !in FINITE_FIELD_GROUPS }), shrunk)
    }

    /**
     * TLS 1.3 alone, as apid speaks it (P2-15): `supported_versions` holds 0x0304 and nothing else, and the cipher suites
     * are TLS 1.3's three of Go, in Go's order. Before and after R8, so the rules cannot let an older version back in.
     *
     * Not a case of the test above, which compares the two builds whatever they offer: this one needs talos-kmp from
     * 27abe42 on, which the app needs anyway to compile (`TalosException.TlsVersionUnsupported`); `v0.1.1` offered TLS
     * 1.2 and its suites too.
     */
    @Test
    fun theGatewayOffersTls13Alone() {
        for (shrunk in listOf(false, true)) {
            val hello = clientHello(shrunk)
            assertEquals(listOf(TLS_1_3), hello.versions, "supported_versions, shrunk=$shrunk")
            assertEquals(listOf(0x1301, 0x1302, 0x1303), hello.cipherSuites, "cipher suites, shrunk=$shrunk")
        }
    }

    /** The parts of a ClientHello that do not change from one handshake to the next. */
    private data class ClientHello(
        val cipherSuites: List<Int>,
        val versions: List<Int>,
        val groups: List<Int>,
        val signatureSchemes: List<Int>,
        /** Group and length of each key share; the key itself is new every time. */
        val keyShares: List<Pair<Int, Int>>,
        /** Type and length of every extension, in the order sent. The groups have their own field. */
        val extensions: List<Pair<Int, Int>>,
    )

    /** Lets the probe connect to a socket that only reads its first TLS record and hangs up. */
    private fun clientHello(shrunk: Boolean): ClientHello {
        val pki = TestPki()
        val keys = TestPki.ed25519()
        val (_, certificate) = pki.client("os:reader", keys = keys)
        ServerSocket(0, 1, InetAddress.getLoopbackAddress()).use { listener ->
            var record = ByteArray(0)
            val reader = thread {
                runCatching {
                    listener.accept().use { socket ->
                        socket.soTimeout = 30_000
                        val input = DataInputStream(socket.getInputStream())
                        val header = ByteArray(5).also(input::readFully)
                        record = ByteArray(((header[3].toInt() and 0xff) shl 8) or (header[4].toInt() and 0xff)).also(input::readFully)
                    }
                }
            }
            val context = TestPki.Context(
                "probe",
                listOf("127.0.0.1:${listener.localPort}"),
                emptyList(),
                TestPki.pem(pki.ca),
                TestPki.pem(certificate),
                TestPki.goEd25519KeyPem(keys),
            )
            val (_, output) = probe(pki.talosconfig("probe", context), shrunk)
            reader.join(30_000)
            assertTrue(record.isNotEmpty(), "no ClientHello arrived: $output")
            return parseClientHello(record)
        }
    }

    private fun parseClientHello(message: ByteArray): ClientHello {
        // Handshake type and length, the legacy version and the random come first.
        var position = 4 + 2 + 32
        fun u8() = message[position++].toInt() and 0xff
        fun u16() = (u8() shl 8) or u8()
        fun u16sUntil(stop: Int) = buildList { while (position < stop) add(u16()) }
        assertEquals(1, message[0].toInt(), "a ClientHello")
        val sessionId = u8()
        position += sessionId
        val cipherSuites = (0 until u16() / 2).map { u16() }
        val compressionMethods = u8()
        position += compressionMethods
        val extensionsLength = u16()
        val end = position + extensionsLength
        var versions = emptyList<Int>()
        var groups = emptyList<Int>()
        var signatureSchemes = emptyList<Int>()
        val keyShares = mutableListOf<Pair<Int, Int>>()
        val extensions = mutableListOf<Pair<Int, Int>>()
        while (position < end) {
            val type = u16()
            val length = u16()
            val stop = position + length
            when (type) {
                SUPPORTED_GROUPS -> {
                    u16()
                    groups = u16sUntil(stop)
                }
                SIGNATURE_ALGORITHMS -> {
                    u16()
                    signatureSchemes = u16sUntil(stop)
                }
                SUPPORTED_VERSIONS -> {
                    u8()
                    versions = u16sUntil(stop)
                }
                KEY_SHARE -> {
                    u16()
                    while (position < stop) {
                        val group = u16()
                        val size = u16()
                        position += size
                        keyShares += group to size
                    }
                }
            }
            extensions += type to if (type == SUPPORTED_GROUPS) 0 else length
            position = stop
        }
        return ClientHello(cipherSuites, versions, groups, signatureSchemes, keyShares, extensions)
    }

    /** A cluster whose CA, server and client have keys of one type, made by [keys] for each. */
    private fun assertTalosShapedClusterConnects(algorithm: String, keys: () -> KeyPair) {
        val pki = TestPki(caKeys = keys())
        assertConnects(algorithm, keys(), pki, server = pki.server(keys = keys())) { TestPki.pem(it) }
    }

    private fun assertConnects(
        algorithm: String,
        keys: KeyPair = TestPki.ed25519(),
        pki: TestPki = TestPki(),
        cipherSuite: String? = null,
        namedGroup: String? = null,
        server: Pair<KeyPair, X509Certificate> = pki.server(),
        keyPem: (KeyPair) -> String = TestPki::goEd25519KeyPem,
    ) {
        FakeApid(pki, presented = server, cipherSuites = cipherSuite?.let(::listOf), namedGroups = namedGroup?.let(::listOf)).use { apid ->
            apid.answer(
                "/machine.MachineService/Version",
                VersionResponse(listOf(Version(metadata = Metadata(hostname = "cp-1"), version = VersionInfo(tag = "v1.14.7")))),
            )
            // A followed log reads a stream of messages, which the version's single answer does not.
            apid.answer("/machine.MachineService/Dmesg", Data(common_bytes = "kern: info: probe\n".encodeUtf8()))
            // A COSI resource decodes its spec from bytes of its own, which R8 must leave readable.
            apid.cosi(
                listOf(
                    FakeApid.cosiResource("runtime", "Disks.block.talos.dev", "sda", DiskSpec(size = 1, dev_path = "/dev/sda")),
                    FakeApid.cosiResource(
                        "network",
                        "LinkStatuses.net.talos.dev",
                        "eth0",
                        LinkStatusSpec(
                            type = NethelpersLinkType.LINK_ETHER,
                            mtu = 1500,
                            operational_state = NethelpersOperationalState.OPER_STATE_UP,
                        ),
                    ),
                    FakeApid.cosiResource(
                        "network",
                        "AddressStatuses.net.talos.dev",
                        "eth0/10.5.0.2/24",
                        AddressStatusSpec(
                            address = NetIPPrefix(byteArrayOf(10, 5, 0, 2).toByteString(), 24),
                            link_name = "eth0",
                            scope = NethelpersScope.SCOPE_GLOBAL,
                        ),
                    ),
                    FakeApid.cosiResource(
                        "runtime",
                        "MountStatuses.block.talos.dev",
                        "EPHEMERAL",
                        MountStatusSpec(target = "/var", filesystem = BlockFilesystemType.FILESYSTEM_TYPE_XFS),
                    ),
                ),
            )
            val (_, certificate) = pki.client("os:reader", keys = keys)
            val context = TestPki.Context(
                "probe",
                listOf(apid.endpoint),
                emptyList(),
                TestPki.pem(pki.ca),
                TestPki.pem(certificate),
                keyPem(keys),
            )
            val (exit, output) = probe(pki.talosconfig("probe", context))
            val expected = "OK key=$algorithm issues=[] version=v1.14.7 log=kern: info: probe disks=/dev/sda " +
                "links=eth0:UP:ETHERNET addresses=10.5.0.2/24@eth0:GLOBAL mounts=/var:xfs:false caEnds=true"
            assertEquals(expected, verdict(output), output)
            assertEquals(0, exit, output)
            assertEquals(
                listOf("/machine.MachineService/Version", "/machine.MachineService/Dmesg") + List(4) { "/cosi.resource.State/List" },
                apid.requests.map { it.url.encodedPath },
            )
            if (cipherSuite != null) assertEquals(List(6) { cipherSuite }, apid.negotiatedCipherSuites)
            assertEquals(List(6) { "TLSv1.3" }, apid.negotiatedTlsVersions)
        }
    }

    /**
     * Connects with a valid identity of a fresh cluster to the server [apid] makes for it, once with the shrunk gateway
     * and once with the plain one: both must fail before any request, with the same [failure] and causes, and the causes
     * must name [reason]. A class that R8 removed from the check would fail the handshake too, but for another reason.
     * For a cluster with the Ed25519 keys of Talos up to 1.14, and for one with the P-384 keys of 1.15: [apid] gets the
     * maker of the server's keys with the cluster's PKI.
     */
    private fun assertRefusedAlike(reason: String, failure: String = "Unreachable", apid: (TestPki, () -> KeyPair) -> FakeApid) {
        assertRefusedAlike(reason, failure, TestPki::ed25519, TestPki::serverEd25519, TestPki::goEd25519KeyPem, apid)
        val p384 = { TestPki.ec("secp384r1") }
        assertRefusedAlike(reason, failure, p384, p384, { TestPki.pem(it) }, apid)
    }

    private fun assertRefusedAlike(
        reason: String,
        failure: String,
        keys: () -> KeyPair,
        serverKeys: () -> KeyPair,
        keyPem: (KeyPair) -> String,
        apid: (TestPki, () -> KeyPair) -> FakeApid,
    ) {
        val pki = TestPki(caKeys = keys())
        apid(pki, serverKeys).use { server ->
            server.answer(
                "/machine.MachineService/Version",
                VersionResponse(listOf(Version(metadata = Metadata(hostname = "cp-1"), version = VersionInfo(tag = "v1.14.7")))),
            )
            val clientKeys = keys()
            val (_, certificate) = pki.client("os:reader", keys = clientKeys)
            val context = TestPki.Context(
                "probe",
                listOf(server.endpoint),
                emptyList(),
                TestPki.pem(pki.ca),
                TestPki.pem(certificate),
                keyPem(clientKeys),
            )
            val talosconfig = pki.talosconfig("probe", context)
            val (plainExit, plainOutput) = probe(talosconfig, shrunk = false)
            val (exit, output) = probe(talosconfig)
            val plain = verdict(plainOutput)
            assertTrue(plain.orEmpty().startsWith("FAILED version: $failure("), plainOutput)
            assertTrue(plain.orEmpty().substringAfter(" because: ").contains(reason), plainOutput)
            assertEquals(plain, verdict(output), "plain:\n$plainOutput\nshrunk:\n$output")
            assertEquals(1, plainExit, plainOutput)
            assertEquals(1, exit, output)
            assertEquals(0, server.requests.size)
        }
    }

    /** The line the probe ends with, among whatever its libraries logged around it. */
    private fun verdict(output: String): String? =
        output.lines().lastOrNull { it.startsWith(MinifiedProbe.VERDICT) }?.removePrefix(MinifiedProbe.VERDICT)

    /** Connects with [talosconfig] from the shrunk jar, or from the classes before R8. */
    private fun probe(talosconfig: String, shrunk: Boolean = true): Pair<Int, String> {
        // The talosconfig holds only keys this test generated; the file is still private and gone afterwards.
        val file = Files.createTempFile("probe", ".talosconfig").toFile()
        try {
            file.writeText(talosconfig)
            return run(file.path, shrunk)
        } finally {
            file.delete()
        }
    }

    /**
     * Runs [MinifiedProbe] from the shrunk jar, or from the same classes as they were before R8, and returns its exit
     * code and everything it printed.
     */
    private fun run(argument: String, shrunk: Boolean = true): Pair<Int, String> {
        val property = if (shrunk) JAR_PROPERTY else PLAIN_PROPERTY
        val classpath = checkNotNull(System.getProperty(property)) { "$property is not set: run the test through Gradle" }
        if (shrunk) assertTrue(File(classpath).isFile, "$classpath is missing")
        val java = File(System.getProperty("java.home"), "bin/java").path
        // Into a file: reading a pipe to its end would wait for a probe that hangs, and the timeout would never come.
        val log = Files.createTempFile("probe", ".log").toFile()
        try {
            val process = ProcessBuilder(java, "-cp", classpath, "io.github.johnnycube.poctos.data.talos.MinifiedProbe", argument)
                .redirectErrorStream(true)
                .redirectOutput(log)
                .start()
            if (!process.waitFor(1, TimeUnit.MINUTES)) {
                process.destroyForcibly().waitFor()
                return -1 to "${log.readText()}\nThe probe did not end within a minute."
            }
            return process.exitValue() to log.readText()
        } finally {
            log.delete()
        }
    }

    private companion object {
        const val JAR_PROPERTY = "poctos.minifiedGateway"
        const val PLAIN_PROPERTY = "poctos.plainGateway"

        const val SUPPORTED_GROUPS = 10
        const val SIGNATURE_ALGORITHMS = 13
        const val SUPPORTED_VERSIONS = 43
        const val KEY_SHARE = 51

        const val TLS_1_3 = 0x0304

        const val ALERT = 21
        const val PROTOCOL_VERSION_ALERT = 70

        /** ffdhe2048, ffdhe3072 and ffdhe4096: the finite field groups, whose provider classes the rules do not keep. */
        val FINITE_FIELD_GROUPS = 0x0100..0x0102
    }
}
