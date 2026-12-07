package io.github.johnnycube.poctos.data.talos

import dev.talos.api.common.Metadata
import dev.talos.api.machine.Version
import dev.talos.api.machine.VersionInfo
import dev.talos.api.machine.VersionResponse
import java.io.File
import java.nio.file.Files
import java.security.KeyPair
import java.security.KeyPairGenerator
import java.util.concurrent.TimeUnit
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

    @Test
    fun anRsaIdentityConnects() {
        val keys = KeyPairGenerator.getInstance("RSA").apply { initialize(2048) }.generateKeyPair()
        assertConnects("RSA", keys) { TestPki.pem(it) }
    }

    /** Talos signs with Ed25519; a CA somebody made by hand may not. */
    @Test
    fun aClusterWithAnEcdsaCaConnects() = assertConnects("ED25519", pki = TestPki(caKeys = TestPki.p256()))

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
     * Bouncy Castle replaces some of what it looks up by name without a word when R8 removed it. The connections above
     * still work then, on other code than the one that was tested, so the probe asks for each of them.
     */
    @Test
    fun nothingIsQuietlyReplaced() {
        val (exit, output) = run(MinifiedProbe.REPLACEMENTS)
        assertEquals("OK", verdict(output), output)
        assertEquals(0, exit, output)
    }

    private fun assertConnects(
        algorithm: String,
        keys: KeyPair = TestPki.ed25519(),
        pki: TestPki = TestPki(),
        cipherSuite: String? = null,
        namedGroup: String? = null,
        keyPem: (KeyPair) -> String = TestPki::goEd25519KeyPem,
    ) {
        FakeApid(pki, cipherSuites = cipherSuite?.let(::listOf), namedGroups = namedGroup?.let(::listOf)).use { apid ->
            apid.answer(
                "/machine.MachineService/Version",
                VersionResponse(listOf(Version(metadata = Metadata(hostname = "cp-1"), version = VersionInfo(tag = "v1.14.7")))),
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
            assertEquals("OK key=$algorithm issues=[] version=v1.14.7", verdict(output), output)
            assertEquals(0, exit, output)
            assertEquals(1, apid.requests.size)
            if (cipherSuite != null) assertEquals(listOf(cipherSuite), apid.negotiatedCipherSuites)
        }
    }

    /** The line the probe ends with, among whatever its libraries logged around it. */
    private fun verdict(output: String): String? =
        output.lines().lastOrNull { it.startsWith(MinifiedProbe.VERDICT) }?.removePrefix(MinifiedProbe.VERDICT)

    /** Connects with [talosconfig] from the shrunk jar. */
    private fun probe(talosconfig: String): Pair<Int, String> {
        // The talosconfig holds only keys this test generated; the file is still private and gone afterwards.
        val file = Files.createTempFile("probe", ".talosconfig").toFile()
        try {
            file.writeText(talosconfig)
            return run(file.path)
        } finally {
            file.delete()
        }
    }

    /** Runs [MinifiedProbe] from the shrunk jar and returns its exit code and everything it printed. */
    private fun run(argument: String): Pair<Int, String> {
        val jar = File(checkNotNull(System.getProperty(JAR_PROPERTY)) { "$JAR_PROPERTY is not set: run the test through Gradle" })
        assertTrue(jar.isFile, "$jar is missing")
        val java = File(System.getProperty("java.home"), "bin/java").path
        val process = ProcessBuilder(java, "-cp", jar.path, "io.github.johnnycube.poctos.data.talos.MinifiedProbe", argument)
            .redirectErrorStream(true)
            .start()
        val output = process.inputStream.bufferedReader().readText()
        if (!process.waitFor(1, TimeUnit.MINUTES)) {
            process.destroyForcibly()
            return -1 to "$output\nThe probe did not end within a minute."
        }
        return process.exitValue() to output
    }

    private companion object {
        const val JAR_PROPERTY = "poctos.minifiedGateway"
    }
}
