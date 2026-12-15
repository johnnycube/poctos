package io.github.johnnycube.poctos.data.talos

import io.github.johnnycube.poctos.domain.model.CaFingerprint
import io.github.johnnycube.poctos.domain.model.KeyAlgorithm
import io.github.johnnycube.poctos.domain.port.CertificateDates
import org.bouncycastle.asn1.ASN1ObjectIdentifier
import org.bouncycastle.asn1.ASN1String
import org.bouncycastle.asn1.pkcs.PrivateKeyInfo
import org.bouncycastle.asn1.x500.style.BCStyle
import org.bouncycastle.asn1.x500.style.IETFUtils
import org.bouncycastle.cert.X509CertificateHolder
import org.bouncycastle.jce.provider.BouncyCastleProvider
import org.bouncycastle.openssl.PEMKeyPair
import org.bouncycastle.openssl.PEMParser
import org.bouncycastle.operator.jcajce.JcaContentVerifierProviderBuilder
import kotlinx.coroutines.CoroutineDispatcher
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import java.io.StringReader
import java.security.KeyFactory
import java.security.MessageDigest
import java.security.PrivateKey
import java.security.SecureRandom
import java.security.Signature
import java.security.spec.PKCS8EncodedKeySpec
import kotlin.time.Instant
import kotlin.time.toKotlinInstant

/**
 * Reading the certificates and keys of a talosconfig, with Bouncy Castle's provider as talos-kmp does: it parses
 * Ed25519 everywhere, while Android's own provider cannot before Android 13. Nothing here keeps or logs key material,
 * and every failure is a plain [IllegalArgumentException] without input text.
 */
internal object Certificates {
    /** Made on first use, not when Home first reads a date: building the provider takes a while, and dates need none. */
    private val provider by lazy { BouncyCastleProvider() }

    fun certificates(pem: String): List<X509CertificateHolder> = PEMParser(StringReader(pem)).use { parser ->
        generateSequence { parser.readObject() }.filterIsInstance<X509CertificateHolder>().toList()
    }

    /** SHA-256 of the DER encoding, the fingerprint `openssl x509 -fingerprint -sha256` shows. */
    fun fingerprint(certificate: X509CertificateHolder): CaFingerprint =
        CaFingerprint(MessageDigest.getInstance("SHA-256").digest(certificate.encoded).toHex())

    /** The subject's organizations: Talos encodes the client's roles there. */
    fun organizations(certificate: X509CertificateHolder): List<String> = subject(certificate, BCStyle.O)

    /** The last one, as Go's `pkix.Name` has it. */
    fun commonName(certificate: X509CertificateHolder): String? = subject(certificate, BCStyle.CN).lastOrNull()

    /**
     * The subject's attributes of one [type], as Go's `pkix.Name` reads them: one by one, whatever else stands in the same
     * part of the name. `getRDNs(O)` gives whole parts, so a common name beside an organization was taken for a role.
     *
     * The text itself, as Go hands it to Talos. `IETFUtils.valueToString` is for X.500 names written as text: it puts a
     * backslash before a blank at either end and before a comma or a plus, so `" os:admin"` was no role to poctos (P2-32).
     */
    private fun subject(certificate: X509CertificateHolder, type: ASN1ObjectIdentifier): List<String> =
        certificate.subject.rdNs.flatMap { it.typesAndValues.toList() }
            .filter { it.type == type }
            .map { (it.value as? ASN1String)?.string ?: IETFUtils.valueToString(it.value) }

    fun keyAlgorithm(certificate: X509CertificateHolder): KeyAlgorithm =
        algorithmOf(certificate.subjectPublicKeyInfo.algorithm.algorithm.id)

    /** Whether [certificate] carries a valid signature of [issuer]. */
    fun isIssuedBy(certificate: X509CertificateHolder, issuer: X509CertificateHolder): Boolean = try {
        certificate.issuer == issuer.subject &&
            certificate.isSignatureValid(JcaContentVerifierProviderBuilder().setProvider(provider).build(issuer))
    } catch (_: Exception) {
        false
    }

    /**
     * The private key of a PEM text: PKCS#8 (`PRIVATE KEY`, and Go's `ED25519 PRIVATE KEY`), SEC1 (`EC PRIVATE KEY`) or
     * PKCS#1 (`RSA PRIVATE KEY`). Unencrypted only, as talosctl writes them.
     */
    fun privateKey(pem: String): PrivateKey {
        val normalized = pem.replace("-----BEGIN ED25519 PRIVATE KEY-----", "-----BEGIN PRIVATE KEY-----")
            .replace("-----END ED25519 PRIVATE KEY-----", "-----END PRIVATE KEY-----")
        val info = try {
            PEMParser(StringReader(normalized)).use { parser ->
                when (val item = parser.readObject()) {
                    is PrivateKeyInfo -> item
                    is PEMKeyPair -> item.privateKeyInfo
                    else -> null
                }
            }
        } catch (_: Exception) {
            null
        } ?: throw IllegalArgumentException("not an unencrypted PEM private key")
        val algorithm = when (algorithmOf(info.privateKeyAlgorithm.algorithm.id)) {
            KeyAlgorithm.ED25519 -> "Ed25519"
            KeyAlgorithm.ECDSA -> "EC"
            KeyAlgorithm.RSA -> "RSA"
            KeyAlgorithm.UNKNOWN -> throw IllegalArgumentException("unsupported key algorithm")
        }
        return KeyFactory.getInstance(algorithm, provider).generatePrivate(PKCS8EncodedKeySpec(info.encoded))
    }

    /**
     * Whether [key] belongs to [certificate]: a random challenge signed with the key must verify with the certificate's
     * public key. Works the same for every key type, without deriving public keys by hand.
     */
    fun matches(key: PrivateKey, certificate: X509CertificateHolder): Boolean = try {
        val algorithm = when (keyAlgorithm(certificate)) {
            KeyAlgorithm.ED25519 -> "Ed25519"
            KeyAlgorithm.ECDSA -> "SHA256withECDSA"
            KeyAlgorithm.RSA -> "SHA256withRSA"
            KeyAlgorithm.UNKNOWN -> null
        }
        if (algorithm == null) {
            false
        } else {
            val challenge = ByteArray(32).also(SecureRandom()::nextBytes)
            val signature = Signature.getInstance(algorithm, provider).run {
                initSign(key)
                update(challenge)
                sign()
            }
            val publicKey = KeyFactory.getInstance(key.algorithm, provider)
                .generatePublic(java.security.spec.X509EncodedKeySpec(certificate.subjectPublicKeyInfo.encoded))
            Signature.getInstance(algorithm, provider).run {
                initVerify(publicKey)
                update(challenge)
                verify(signature)
            }
        }
    } catch (_: Exception) {
        false
    }

    private fun algorithmOf(oid: String): KeyAlgorithm = when (oid) {
        "1.3.101.112" -> KeyAlgorithm.ED25519
        "1.2.840.10045.2.1" -> KeyAlgorithm.ECDSA
        "1.2.840.113549.1.1.1" -> KeyAlgorithm.RSA
        else -> KeyAlgorithm.UNKNOWN
    }

    private fun ByteArray.toHex(): String = joinToString("") { (it.toInt() and 0xff).toString(16).padStart(2, '0') }
}

/**
 * When a PEM text's certificates end, read with Bouncy Castle as at the import: the CA that the member list and Home
 * warn about before it expires (P3-5). A text that holds no readable certificate has no date.
 *
 * A CA bundle holds more than one certificate while the CA is rotated: the old and the new one, and the nodes accept
 * both until the rotation is done. Its date is the latest end of all: the talosconfig works as long as one of them is
 * valid, and the old one's end, which the rotation is there to get past, is no reason to warn. Lines before the PEM
 * text are skipped, as `talosctl` does.
 *
 * Each text is parsed once, on [computation], never on the caller's thread: Home asks again whenever a cluster
 * changes, the member list on every refresh. The few texts of the last clusters asked are kept with their dates,
 * public certificates only, in memory. The app holds one instance, so Home and the member list share them.
 */
class TalosCertificateDates(private val computation: CoroutineDispatcher = Dispatchers.Default) : CertificateDates {
    private val dates = object : LinkedHashMap<String, Instant?>(KEPT, 0.75f, true) {
        override fun removeEldestEntry(eldest: MutableMap.MutableEntry<String, Instant?>): Boolean = size > KEPT
    }

    override suspend fun notAfter(pem: String): Instant? {
        synchronized(dates) { if (pem in dates) return dates[pem] }
        val date = withContext(computation) {
            try {
                Certificates.certificates(pem).maxOfOrNull { it.notAfter.toInstant().toKotlinInstant() }
            } catch (_: Exception) {
                null
            }
        }
        synchronized(dates) { dates[pem] = date }
        return date
    }

    private companion object {
        /** More clusters than anyone keeps on a phone. */
        const val KEPT = 32
    }
}
