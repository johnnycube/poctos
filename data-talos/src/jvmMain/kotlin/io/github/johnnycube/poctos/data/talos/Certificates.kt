package io.github.johnnycube.poctos.data.talos

import io.github.johnnycube.poctos.domain.model.CaFingerprint
import io.github.johnnycube.poctos.domain.model.KeyAlgorithm
import io.github.johnnycube.poctos.domain.port.CertificateDates
import org.bouncycastle.asn1.pkcs.PrivateKeyInfo
import org.bouncycastle.asn1.x500.style.BCStyle
import org.bouncycastle.cert.X509CertificateHolder
import org.bouncycastle.jce.provider.BouncyCastleProvider
import org.bouncycastle.openssl.PEMKeyPair
import org.bouncycastle.openssl.PEMParser
import org.bouncycastle.operator.jcajce.JcaContentVerifierProviderBuilder
import kotlinx.coroutines.CancellationException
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
 * and what cannot be read is null, without a word of the input.
 */
internal object Certificates {
    /** Made on first use, not when Home first reads a date: building the provider takes a while, and dates need none. */
    private val provider by lazy { BouncyCastleProvider() }

    fun certificates(pem: String): List<X509CertificateHolder> = PEMParser(StringReader(pem)).use { parser ->
        generateSequence { parser.readObject() }.filterIsInstance<X509CertificateHolder>().toList()
    }

    /**
     * The first certificate of [pem] with all the import asks of it, or null if any of that cannot be read. Bouncy Castle
     * parses much of a certificate only when it is asked for, a name's text and the dates above all, so a hand-made one
     * can pass the parser and throw at a later question. Here every question is asked at once, inside [readable], and
     * [ReadCertificate] holds answers only.
     */
    fun certificate(pem: String): ReadCertificate? = readable {
        certificates(pem).firstOrNull()?.let { holder ->
            // Go reads the issuer's name by the same rules and refuses the certificate for it too.
            SubjectNames.attributes(holder.issuer)
            val subject = SubjectNames.attributes(holder.subject)
            ReadCertificate(
                holder = holder,
                organizations = subject.filter { it.first == BCStyle.O }.map { it.second },
                commonName = subject.lastOrNull { it.first == BCStyle.CN }?.second,
                notBefore = holder.notBefore.toInstant().toKotlinInstant(),
                notAfter = holder.notAfter.toInstant().toKotlinInstant(),
                keyAlgorithm = algorithmOf(holder.subjectPublicKeyInfo.algorithm.algorithm.id),
                fingerprint = fingerprint(holder),
            )
        }
    }

    /**
     * [read]'s answer, or null when the input made it throw: the one place for every exception Bouncy Castle has for a
     * certificate or key from anywhere, of many types and some unchecked. A cancellation and an [Error] go on.
     */
    private inline fun <T : Any> readable(read: () -> T?): T? = try {
        read()
    } catch (e: CancellationException) {
        throw e
    } catch (_: Exception) {
        null
    }

    /** SHA-256 of the DER encoding, the fingerprint `openssl x509 -fingerprint -sha256` shows. */
    fun fingerprint(certificate: X509CertificateHolder): CaFingerprint =
        CaFingerprint(MessageDigest.getInstance("SHA-256").digest(certificate.encoded).toHex())

    /** Whether [certificate] carries a valid signature of [issuer]. */
    fun isIssuedBy(certificate: ReadCertificate, issuer: ReadCertificate): Boolean = readable {
        certificate.holder.issuer == issuer.holder.subject &&
            certificate.holder.isSignatureValid(JcaContentVerifierProviderBuilder().setProvider(provider).build(issuer.holder))
    } ?: false

    /**
     * The private key of a PEM text: PKCS#8 (`PRIVATE KEY`, and Go's `ED25519 PRIVATE KEY`), SEC1 (`EC PRIVATE KEY`) or
     * PKCS#1 (`RSA PRIVATE KEY`). Unencrypted only, as talosctl writes them; null for anything else.
     */
    fun privateKey(pem: String): PrivateKey? = readable {
        val normalized = pem.replace("-----BEGIN ED25519 PRIVATE KEY-----", "-----BEGIN PRIVATE KEY-----")
            .replace("-----END ED25519 PRIVATE KEY-----", "-----END PRIVATE KEY-----")
        val info = PEMParser(StringReader(normalized)).use { parser ->
            when (val item = parser.readObject()) {
                is PrivateKeyInfo -> item
                is PEMKeyPair -> item.privateKeyInfo
                else -> null
            }
        }
        val algorithm = when (info?.let { algorithmOf(it.privateKeyAlgorithm.algorithm.id) }) {
            KeyAlgorithm.ED25519 -> "Ed25519"
            KeyAlgorithm.ECDSA -> "EC"
            KeyAlgorithm.RSA -> "RSA"
            KeyAlgorithm.UNKNOWN, null -> null
        }
        algorithm?.let { KeyFactory.getInstance(it, provider).generatePrivate(PKCS8EncodedKeySpec(info?.encoded)) }
    }

    /**
     * Whether [key] belongs to [certificate]: a random challenge signed with the key must verify with the certificate's
     * public key. Works the same for every key type, without deriving public keys by hand.
     */
    fun matches(key: PrivateKey, certificate: ReadCertificate): Boolean = readable {
        val algorithm = when (certificate.keyAlgorithm) {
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
                .generatePublic(java.security.spec.X509EncodedKeySpec(certificate.holder.subjectPublicKeyInfo.encoded))
            Signature.getInstance(algorithm, provider).run {
                initVerify(publicKey)
                update(challenge)
                verify(signature)
            }
        }
    } ?: false

    private fun algorithmOf(oid: String): KeyAlgorithm = when (oid) {
        "1.3.101.112" -> KeyAlgorithm.ED25519
        "1.2.840.10045.2.1" -> KeyAlgorithm.ECDSA
        "1.2.840.113549.1.1.1" -> KeyAlgorithm.RSA
        else -> KeyAlgorithm.UNKNOWN
    }

    private fun ByteArray.toHex(): String = joinToString("") { (it.toInt() and 0xff).toString(16).padStart(2, '0') }
}

/** A certificate whose parts were all read: nothing here throws any more. [holder] is for its signature and its key only. */
internal class ReadCertificate(
    val holder: X509CertificateHolder,
    /** The subject's organizations: Talos encodes the client's roles there. */
    val organizations: List<String>,
    /** The last one, as Go's `pkix.Name` has it. */
    val commonName: String?,
    val notBefore: Instant,
    val notAfter: Instant,
    val keyAlgorithm: KeyAlgorithm,
    val fingerprint: CaFingerprint,
)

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
