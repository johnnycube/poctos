package io.github.johnnycube.poctos.data.talos

import io.github.johnnycube.poctos.domain.model.CaFingerprint
import io.github.johnnycube.poctos.domain.model.ClusterId
import io.github.johnnycube.poctos.domain.model.IdentitySummary
import io.github.johnnycube.poctos.domain.model.LogEvent
import io.github.johnnycube.poctos.domain.model.LogSource
import io.github.johnnycube.poctos.domain.model.Outcome
import io.github.johnnycube.poctos.domain.model.SecretValue
import io.github.johnnycube.poctos.domain.model.TalosCluster
import io.github.johnnycube.poctos.domain.model.TalosconfigText
import io.github.johnnycube.poctos.domain.model.VaultSecret
import io.github.johnnycube.taloskmp.client.TalosClients
import io.github.johnnycube.taloskmp.client.TalosEndpoint
import io.github.johnnycube.taloskmp.client.TalosException
import io.github.johnnycube.taloskmp.client.TalosIdentity
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.runBlocking
import org.bouncycastle.jce.provider.BouncyCastleProvider
import org.bouncycastle.jsse.provider.BouncyCastleJsseProvider
import java.io.File
import java.security.AlgorithmParameters
import java.security.KeyStore
import java.security.SecureRandom
import java.security.Signature
import java.security.cert.CertPathBuilder
import java.security.cert.CertStore
import java.security.cert.CollectionCertStoreParameters
import javax.net.ssl.ExtendedSSLSession
import javax.net.ssl.SSLContext
import javax.net.ssl.TrustManagerFactory
import javax.net.ssl.X509ExtendedTrustManager
import kotlin.system.exitProcess
import kotlin.time.Clock

/**
 * What the app does with a talosconfig, as a program: read it for the review, build the session, ask the first node for
 * its version, follow its kernel log to the first line, list its disks, links, addresses and mounts, and read the CA's
 * end date. [MinifiedGatewayTest] runs it from the jar that R8 shrinks with the app's rules, so it may only use what
 * the gateway's runtime classpath holds: no test fixture, no `kotlin.test`.
 */
object MinifiedProbe {
    const val REPLACEMENTS = "--replacements"
    const val VERDICT = "probe: "

    @JvmStatic
    fun main(args: Array<String>) {
        val line = if (args.single() == REPLACEMENTS) replacements() else connect(File(args.single()))
        // Marked: a thread that is still closing its socket may log after this line. One line, whatever the messages hold.
        println(VERDICT + line.lines().joinToString(" | ") { it.trim() })
        // OkHttp's threads would keep the process for a minute.
        exitProcess(if (line.startsWith("OK")) 0 else 1)
    }

    private fun connect(talosconfig: File): String {
        val text = TalosconfigText(SecretValue(talosconfig.readText()))
        return runBlocking {
            val preview = when (val read = TalosconfigImport(Clock.System, Dispatchers.Default).read(text)) {
                is Outcome.Failure -> return@runBlocking "FAILED import: ${read.failure}"
                is Outcome.Success -> read.value.contexts.single()
            }
            val credentials = preview.credentials ?: return@runBlocking "FAILED import: ${preview.issues}"
            val certificate = preview.certificate ?: return@runBlocking "FAILED import: no certificate summary"
            val cluster = TalosCluster(
                id = ClusterId("probe"),
                name = preview.name,
                endpoints = preview.endpoints,
                nodes = preview.nodes,
                caPem = credentials.caPem,
                caFingerprint = preview.caFingerprint ?: CaFingerprint(""),
                identity = IdentitySummary(certificate.roles, certificate.notAfter, certificate.keyAlgorithm),
                addedAt = Clock.System.now(),
            )
            val identity = VaultSecret.TalosIdentity(credentials.certificatePem, credentials.privateKeyPem)
            val session = when (val created = TalosSessionFactory.readOnly(Dispatchers.IO).create(cluster) { Outcome.Success(identity) }) {
                is Outcome.Failure -> return@runBlocking "FAILED session: ${created.failure}"
                is Outcome.Success -> created.value
            }
            try {
                when (val version = session.version(null)) {
                    is Outcome.Failure -> "FAILED version: ${version.failure} because: ${why(cluster, identity)}"
                    is Outcome.Success -> when (val log = session.log(null, LogSource.Kernel, 0).first()) {
                        // Each resource decodes its spec with classes of its own, which R8 must keep readable.
                        is LogEvent.Line -> {
                            val disks = session.disks(null)
                            val links = session.networkLinks(null)
                            val addresses = session.networkAddresses(null)
                            val mounts = session.mounts(null)
                            when {
                                disks is Outcome.Failure -> "FAILED disks: ${disks.failure}"
                                links is Outcome.Failure -> "FAILED links: ${links.failure}"
                                addresses is Outcome.Failure -> "FAILED addresses: ${addresses.failure}"
                                mounts is Outcome.Failure -> "FAILED mounts: ${mounts.failure}"
                                // The CA's end date as the certificate warning reads it, through Bouncy Castle after R8.
                                else ->
                                    "OK key=${certificate.keyAlgorithm} issues=${preview.issues} version=${version.value.tag} " +
                                        "log=${log.line.text} disks=${disks.getOrNull()!!.joinToString { it.devPath }} " +
                                        "links=${links.getOrNull()!!.joinToString { "${it.id}:${it.state}:${it.hardware}" }} " +
                                        "addresses=" +
                                        "${addresses.getOrNull()!!.joinToString { "${it.address}@${it.linkName}:${it.scope}" }} " +
                                        "mounts=${mounts.getOrNull()!!.joinToString { "${it.target}:${it.filesystem}:${it.encrypted}" }} " +
                                        "caEnds=${TalosCertificateDates().notAfter(credentials.caPem) != null}"
                            }
                        }
                        else -> "FAILED log: $log"
                    }
                }
            } finally {
                session.close()
            }
        }
    }

    /**
     * Why the call failed, below the failure the app shows: the messages of the causes the gateway does not pass on, from
     * the same call through talos-kmp. A server of another CA and an expired server certificate both end in the same TLS
     * alert; the causes say which check refused it, and whether it was a check at all and not a class R8 removed.
     */
    private suspend fun why(cluster: TalosCluster, identity: VaultSecret.TalosIdentity): String {
        val client = TalosClients.create(
            cluster.endpoints.map(TalosEndpoint::parse),
            cluster.caPem,
            TalosIdentity.Pem(identity.certificatePem, identity.privateKeyPem.reveal()),
        )
        return try {
            client.version(null)
            "it worked the second time"
        } catch (e: TalosException) {
            generateSequence<Throwable>(e) { it.cause }.joinToString(" <- ") { it.message?.lineSequence()?.first() ?: "(no message)" }
        } finally {
            client.close()
        }
    }

    /**
     * The signatures of the certificates a talosconfig and a node may hold. A certificate Bouncy Castle parsed verifies
     * itself with any provider when its own lacks the algorithm, so the TLS chain check would pass on the platform's
     * code; only the import, which asks Bouncy Castle alone, would refuse the certificate, as not issued by the CA.
     * Ed25519 and ECDSA as siderolabs/crypto signs, RSA with SHA-512 as it signs and with SHA-256 and SHA-384 as Go,
     * openssl and Vault do, and RSA-PSS, which TLS 1.3 needs anyway.
     */
    private val CERTIFICATE_SIGNATURES = listOf(
        "Ed25519",
        "SHA256withECDSA",
        "SHA384withECDSA",
        "SHA512withECDSA",
        "SHA256withRSA",
        "SHA384withRSA",
        "SHA512withRSA",
        "SHA256withRSAandMGF1",
        "SHA384withRSAandMGF1",
        "SHA512withRSAandMGF1",
    )

    /**
     * What Bouncy Castle looks up by name and replaces without a word when the class is gone: by the platform's
     * implementation, by a slower way, or by a lesser class of its own. No connection fails then, so each is asked for
     * here the way Bouncy Castle asks.
     */
    private fun replacements(): String {
        val provider = BouncyCastleProvider()
        val jsse = BouncyCastleJsseProvider(provider)
        val trustManager = TrustManagerFactory.getInstance("PKIX", jsse)
            .apply { init(KeyStore.getInstance(KeyStore.getDefaultType()).apply { load(null) }) }
            .trustManagers.single()
        val session = SSLContext.getInstance("TLSv1.3", jsse).apply { init(null, arrayOf(trustManager), SecureRandom()) }
            .createSSLEngine().session
        val replaced = listOfNotNull(
            // TLS asks for a curve's parameters to see whether it can offer the curve; without them it generates a key.
            "AlgorithmParameters EC".takeIf { runCatching { AlgorithmParameters.getInstance("EC", provider) }.isFailure },
            // The path from the server's certificate to the CA, and the certificates the server sent for it. The
            // platform's builder and store would take their place: it is their path check that would decide then.
            "CertPathBuilder PKIX".takeIf { runCatching { CertPathBuilder.getInstance("PKIX", provider) }.isFailure },
            "CertStore Collection".takeIf {
                runCatching { CertStore.getInstance("Collection", CollectionCertStoreParameters(), provider) }.isFailure
            },
            // The trust manager and session the JSSE provider hands out know the endpoint only in these classes.
            "X509ExtendedTrustManager".takeIf { trustManager !is X509ExtendedTrustManager },
            "ExtendedSSLSession".takeIf { session !is ExtendedSSLSession },
        ) + CERTIFICATE_SIGNATURES.filter { runCatching { Signature.getInstance(it, provider) }.isFailure }.map { "Signature $it" }
        return if (replaced.isEmpty()) "OK" else "FAILED replaced: $replaced"
    }
}
