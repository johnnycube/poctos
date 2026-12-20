package io.github.johnnycube.poctos.data.talos

import io.github.johnnycube.poctos.domain.model.TalosCluster
import org.bouncycastle.asn1.ASN1Encodable
import org.bouncycastle.asn1.DERUTF8String
import org.bouncycastle.asn1.x500.X500Name
import org.bouncycastle.asn1.x500.X500NameBuilder
import org.bouncycastle.asn1.x500.style.BCStyle
import org.bouncycastle.asn1.x509.BasicConstraints
import org.bouncycastle.asn1.x509.ExtendedKeyUsage
import org.bouncycastle.asn1.x509.Extension
import org.bouncycastle.asn1.x509.GeneralName
import org.bouncycastle.asn1.x509.GeneralNames
import org.bouncycastle.asn1.x509.KeyPurposeId
import org.bouncycastle.asn1.x509.SubjectPublicKeyInfo
import org.bouncycastle.cert.X509CertificateHolder
import org.bouncycastle.cert.X509v3CertificateBuilder
import org.bouncycastle.cert.jcajce.JcaX509CertificateConverter
import org.bouncycastle.jce.provider.BouncyCastleProvider
import org.bouncycastle.openssl.jcajce.JcaPEMWriter
import org.bouncycastle.operator.jcajce.JcaContentSignerBuilder
import java.io.StringWriter
import java.math.BigInteger
import java.security.KeyPair
import java.security.KeyPairGenerator
import java.security.cert.X509Certificate
import java.security.interfaces.ECPublicKey
import java.security.interfaces.RSAPublicKey
import java.security.spec.ECGenParameterSpec
import java.time.Instant
import java.time.temporal.ChronoUnit
import java.util.Base64
import java.util.Date
import java.util.concurrent.atomic.AtomicLong

/**
 * A throwaway PKI shaped like a Talos cluster's, generated per test: an Ed25519 CA with O=talos (or the given key),
 * Ed25519 server and client certificates (or the given keys), the client's roles as subject organizations. No key of a
 * real cluster is ever used in a test.
 *
 * The CA signs with [caSignature]; by default as Talos's siderolabs/crypto does: Ed25519 with Ed25519, ECDSA with the
 * hash of its curve as Go picks it, RSA with SHA-512 (`signatureAlgorithmForCA`), not Go's SHA-256.
 */
internal class TestPki(val caKeys: KeyPair = ed25519(), private val caSignature: String = talosSignature(caKeys)) {
    val ca: X509Certificate = issue(X500Name("O=talos"), caKeys, caKeys, ca = true)

    /**
     * The server's key and certificate. [keys] must be Bouncy Castle's: its JSSE server picks a credential by the key's
     * algorithm name, and the JDK says "EdDSA".
     */
    fun server(
        ip: String = "127.0.0.1",
        notBefore: Instant = Instant.now().minus(1, ChronoUnit.HOURS),
        notAfter: Instant = Instant.now().plus(1, ChronoUnit.DAYS),
        keys: KeyPair = serverEd25519(),
    ): Pair<KeyPair, X509Certificate> = keys to issue(
        X500Name("CN=talos-cp-1"),
        keys,
        caKeys,
        serverIp = ip,
        notBefore = notBefore,
        notAfter = notAfter,
    )

    fun client(
        vararg roles: String = arrayOf("os:reader"),
        keys: KeyPair = ed25519(),
        notBefore: Instant = Instant.now().minus(1, ChronoUnit.HOURS),
        notAfter: Instant = Instant.now().plus(1, ChronoUnit.DAYS),
        name: X500Name? = null,
    ): Pair<KeyPair, X509Certificate> {
        // The organizations as they are, not parsed from a text: a hand-made certificate may hold anything in them.
        val subject = name ?: X500NameBuilder(BCStyle.INSTANCE).apply {
            if (roles.isEmpty()) {
                addRDN(BCStyle.CN, "nobody")
            } else {
                addMultiValuedRDN(Array(roles.size) { BCStyle.O }, Array<ASN1Encodable>(roles.size) { DERUTF8String(roles[it]) })
            }
        }.build()
        return keys to issue(subject, keys, caKeys, client = true, notBefore = notBefore, notAfter = notAfter)
    }

    /** A client certificate for [name] as it is, which no parser has looked at: it may be one that a parser refuses. */
    fun clientCertificate(name: X500Name, keys: KeyPair): X509CertificateHolder =
        clientCertificate(name, SubjectPublicKeyInfo.getInstance(keys.public.encoded))

    fun clientCertificate(name: X500Name, key: SubjectPublicKeyInfo): X509CertificateHolder = build(name, key, caKeys, client = true)

    /** A talosconfig YAML as talosctl writes it, one entry per context. */
    fun talosconfig(current: String?, vararg contexts: Context): String = buildString {
        if (current != null) appendLine("context: $current")
        appendLine("contexts:")
        for (context in contexts) {
            appendLine("  ${context.name}:")
            appendLine("    endpoints:")
            context.endpoints.forEach { appendLine("      - $it") }
            if (context.nodes.isNotEmpty()) {
                appendLine("    nodes:")
                context.nodes.forEach { appendLine("      - $it") }
            }
            context.ca?.let { appendLine("    ca: ${b64(it)}") }
            context.crt?.let { appendLine("    crt: ${b64(it)}") }
            context.key?.let { appendLine("    key: ${b64(it)}") }
            context.auth?.let { auth ->
                appendLine("    auth:")
                auth.lines().forEach { appendLine("      $it") }
            }
            context.cluster?.let { appendLine("    cluster: $it") }
        }
    }

    data class Context(
        val name: String,
        val endpoints: List<String>,
        val nodes: List<String> = emptyList(),
        val ca: String?,
        val crt: String?,
        val key: String?,
        /** The `auth` mapping, as YAML lines below it (`siderov1:` and so on); null for none. */
        val auth: String? = null,
        /** The `cluster` key, as Omni's talosconfigs carry it. */
        val cluster: String? = null,
    )

    /** A complete context of this PKI with a client of [roles]. */
    fun context(name: String, endpoint: String, vararg roles: String = arrayOf("os:reader")): Context {
        val (keys, certificate) = client(*roles)
        return Context(name, listOf(endpoint), listOf("127.0.0.1"), pem(ca), pem(certificate), goEd25519KeyPem(keys))
    }

    private fun issue(
        subject: X500Name,
        subjectKeys: KeyPair,
        issuerKeys: KeyPair,
        ca: Boolean = false,
        serverIp: String? = null,
        client: Boolean = false,
        notBefore: Instant = Instant.now().minus(1, ChronoUnit.HOURS),
        notAfter: Instant = Instant.now().plus(1, ChronoUnit.DAYS),
    ): X509Certificate = JcaX509CertificateConverter().setProvider(BouncyCastleProvider())
        .getCertificate(
            build(
                subject,
                SubjectPublicKeyInfo.getInstance(subjectKeys.public.encoded),
                issuerKeys,
                ca,
                serverIp,
                client,
                notBefore,
                notAfter,
            ),
        )

    private fun build(
        subject: X500Name,
        subjectKey: SubjectPublicKeyInfo,
        issuerKeys: KeyPair,
        ca: Boolean = false,
        serverIp: String? = null,
        client: Boolean = false,
        notBefore: Instant = Instant.now().minus(1, ChronoUnit.HOURS),
        notAfter: Instant = Instant.now().plus(1, ChronoUnit.DAYS),
    ): X509CertificateHolder {
        val builder = X509v3CertificateBuilder(
            X500Name("O=talos"),
            BigInteger.valueOf(serial.incrementAndGet()),
            Date.from(notBefore),
            Date.from(notAfter),
            subject,
            subjectKey,
        )
        builder.addExtension(Extension.basicConstraints, true, BasicConstraints(ca))
        if (serverIp != null) {
            builder.addExtension(Extension.subjectAlternativeName, false, GeneralNames(GeneralName(GeneralName.iPAddress, serverIp)))
            builder.addExtension(Extension.extendedKeyUsage, false, ExtendedKeyUsage(KeyPurposeId.id_kp_serverAuth))
        }
        if (client) builder.addExtension(Extension.extendedKeyUsage, false, ExtendedKeyUsage(KeyPurposeId.id_kp_clientAuth))
        val signer = JcaContentSignerBuilder(caSignature).build(issuerKeys.private)
        return builder.build(signer)
    }

    companion object {
        private val serial = AtomicLong(1)

        fun ed25519(): KeyPair = KeyPairGenerator.getInstance("Ed25519").generateKeyPair()

        /** For [server], which needs Bouncy Castle's. */
        fun serverEd25519(): KeyPair = KeyPairGenerator.getInstance("Ed25519", BouncyCastleProvider()).generateKeyPair()

        fun p256(): KeyPair = ec("secp256r1")

        /** What siderolabs/crypto signs with for a CA of [keys]: for ECDSA Go's hash of the curve, for RSA SHA-512. */
        fun talosSignature(keys: KeyPair): String = when (val key = keys.public) {
            is ECPublicKey -> when (key.params.order.bitLength()) {
                256 -> "SHA256withECDSA"
                384 -> "SHA384withECDSA"
                else -> "SHA512withECDSA"
            }
            is RSAPublicKey -> "SHA512withRSA"
            else -> "Ed25519"
        }

        /**
         * An ECDSA key on [curve], one of the NIST curves Go's crypto/x509 writes. Bouncy Castle's key: its SEC1 form
         * names the curve inside the key, as Go's x509.MarshalECPrivateKey does.
         */
        fun ec(curve: String): KeyPair = KeyPairGenerator.getInstance("EC", BouncyCastleProvider())
            .apply { initialize(ECGenParameterSpec(curve)) }
            .generateKeyPair()

        /** Bouncy Castle's key, so it serves as the server's key as well. */
        fun rsa(): KeyPair = KeyPairGenerator.getInstance("RSA", BouncyCastleProvider()).apply { initialize(2048) }.generateKeyPair()

        fun pem(vararg items: Any): String = StringWriter().also { out ->
            JcaPEMWriter(out).use { writer -> items.forEach(writer::writeObject) }
        }.toString()

        /** The key as Go's crypto/x509 writes an Ed25519 key: PKCS#8 under "ED25519 PRIVATE KEY". */
        fun goEd25519KeyPem(keys: KeyPair): String {
            val body = Base64.getMimeEncoder(64, "\n".toByteArray()).encodeToString(keys.private.encoded)
            return "-----BEGIN ED25519 PRIVATE KEY-----\n$body\n-----END ED25519 PRIVATE KEY-----\n"
        }

        fun b64(text: String): String = Base64.getEncoder().encodeToString(text.toByteArray())
    }
}

/**
 * [this] cluster with [caPem] as its CA and that CA's fingerprint, as the import stores it: the gateway reports the CA a
 * session's client trusts from its PEM, so a write test needs the two to agree.
 */
internal fun TalosCluster.trusting(caPem: String): TalosCluster =
    copy(caPem = caPem, caFingerprint = Certificates.fingerprint(Certificates.certificates(caPem).first()))
