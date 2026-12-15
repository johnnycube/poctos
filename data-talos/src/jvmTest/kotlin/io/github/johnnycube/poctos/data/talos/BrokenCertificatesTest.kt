package io.github.johnnycube.poctos.data.talos

import io.github.johnnycube.poctos.domain.model.ContextPreview
import io.github.johnnycube.poctos.domain.model.ImportIssue
import io.github.johnnycube.poctos.domain.model.Outcome
import io.github.johnnycube.poctos.domain.model.SecretValue
import io.github.johnnycube.poctos.domain.model.TalosconfigPreview
import io.github.johnnycube.poctos.domain.model.TalosconfigText
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.test.runTest
import org.bouncycastle.asn1.ASN1EncodableVector
import org.bouncycastle.asn1.ASN1ObjectIdentifier
import org.bouncycastle.asn1.ASN1Primitive
import org.bouncycastle.asn1.DERSequence
import org.bouncycastle.asn1.DERSet
import org.bouncycastle.asn1.x500.X500Name
import org.bouncycastle.asn1.pkcs.RSAPublicKey
import org.bouncycastle.asn1.x500.style.BCStyle
import org.bouncycastle.asn1.x509.AlgorithmIdentifier
import org.bouncycastle.asn1.x509.SubjectPublicKeyInfo
import java.math.BigInteger
import java.security.KeyPair
import java.util.Base64
import kotlin.test.Test
import kotlin.test.assertContains
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertIs
import kotlin.time.Clock

/**
 * P2-32: a talosconfig is a file from anywhere. Whatever stands in its certificates and its key, the import answers with
 * a reason and never ends the app, and it reads a subject as Go's `crypto/x509` does, since that is what Talos uses.
 */
class BrokenCertificatesTest {
    private val pki = TestPki()
    private val reader = TalosconfigImport(Clock.System, Dispatchers.Unconfined)

    private suspend fun preview(vararg contexts: TestPki.Context): List<ContextPreview> {
        val outcome = reader.read(TalosconfigText(SecretValue(pki.talosconfig(null, *contexts))))
        return assertIs<Outcome.Success<TalosconfigPreview>>(outcome).value.contexts
    }

    /** A subject of one attribute per entry: its type, the ASN.1 tag of its value and the value's bytes as they are. */
    private fun subject(vararg values: Triple<ASN1ObjectIdentifier, Int, ByteArray>): X500Name {
        val parts = values.map { (type, tag, bytes) ->
            val value = ASN1Primitive.fromByteArray(byteArrayOf(tag.toByte(), bytes.size.toByte()) + bytes)
            DERSet(DERSequence(arrayOf(type, value)))
        }
        return X500Name.getInstance(DERSequence(ASN1EncodableVector().apply { parts.forEach(::add) }))
    }

    private suspend fun withSubject(name: X500Name): ContextPreview {
        val keys = TestPki.ed25519()
        return preview(context(TestPki.pem(pki.clientCertificate(name, keys)), keys)).single()
    }

    private fun context(crt: String, keys: KeyPair) =
        TestPki.Context("lab", listOf("10.0.0.1"), emptyList(), TestPki.pem(pki.ca), crt, TestPki.goEd25519KeyPem(keys))

    private fun pem(type: String, der: ByteArray) =
        "-----BEGIN $type-----\n${Base64.getMimeEncoder(64, "\n".toByteArray()).encodeToString(der)}\n-----END $type-----\n"

    private val broken = "os:admin".toByteArray() + byteArrayOf(0xFF.toByte(), 0xC0.toByte())

    @Test
    fun aSubjectThatIsNoTextIsABadCertificateWhereverItStands() = runTest {
        for (type in listOf(BCStyle.O, BCStyle.CN, BCStyle.OU)) {
            val context = withSubject(subject(Triple(BCStyle.O, UTF8, "os:reader".toByteArray()), Triple(type, UTF8, broken)))
            assertContains(context.issues, ImportIssue.BAD_CERTIFICATE)
            assertEquals(null, context.certificate)
            assertFalse(context.importable)
        }
    }

    /** Go refuses a certificate whose value is not what its type allows, so Talos never reads a role from it. */
    @Test
    fun aValueItsTypeDoesNotAllowIsABadCertificate() = runTest {
        val refused = listOf(
            NUMERIC to "os:admin".toByteArray(),
            PRINTABLE to "os_admin".toByteArray(),
            IA5 to "os:ädmin".toByteArray(Charsets.ISO_8859_1),
            BMP to "os:😀".toByteArray(Charsets.UTF_16BE),
            BMP to "os:﷐".toByteArray(Charsets.UTF_16BE),
        )
        for ((tag, bytes) in refused) {
            val context = withSubject(subject(Triple(BCStyle.O, tag, bytes)))
            assertContains(context.issues, ImportIssue.BAD_CERTIFICATE, "tag $tag")
        }
    }

    /** Go keeps no string of another type, so to Talos such an organization is not there. */
    @Test
    fun anOrganizationOfATypeGoDropsIsNoRole() = runTest {
        for (tag in listOf(VISIBLE, GENERAL, UNIVERSAL_OCTETS)) {
            val context = withSubject(
                subject(Triple(BCStyle.O, tag, "os:admin".toByteArray()), Triple(BCStyle.O, UTF8, "os:reader".toByteArray())),
            )
            assertEquals(emptyList(), context.issues, "tag $tag")
            assertEquals(listOf("os:reader"), context.roles.names, "tag $tag")
        }
    }

    @Test
    fun everyTypeGoReadsIsRead() = runTest {
        val text = "os:admin"
        for (tag in listOf(UTF8, PRINTABLE, IA5, T61)) {
            assertEquals(listOf(text), withSubject(subject(Triple(BCStyle.O, tag, text.toByteArray()))).roles.names, "tag $tag")
        }
        val wide = text.toByteArray(Charsets.UTF_16BE)
        // One null character at the end is the terminator some writers add, and Go takes it off.
        for (bytes in listOf(wide, wide + byteArrayOf(0, 0))) {
            assertEquals(listOf(text), withSubject(subject(Triple(BCStyle.O, BMP, bytes))).roles.names)
        }
        assertEquals(listOf("12 34"), withSubject(subject(Triple(BCStyle.O, NUMERIC, "12 34".toByteArray()))).roles.names)
        assertEquals(listOf("é"), withSubject(subject(Triple(BCStyle.O, T61, byteArrayOf(0xE9.toByte())))).roles.names)
    }

    @Test
    fun anEmptySubjectHasNoRoleAndNoName() = runTest {
        val context = withSubject(X500Name(emptyArray()))
        assertEquals(emptyList(), context.issues)
        assertEquals(emptyList(), context.roles.names)
        assertEquals(null, context.certificate?.commonName)
    }

    @Test
    fun brokenPemIsNamedByItsPart() = runTest {
        val good = pki.context("lab", "10.0.0.1")
        val inside = { pem: String? -> pem!!.lines().let { (it.take(1) + "%%%not base64%%%" + it.drop(2)).joinToString("\n") } }
        val (ca, crt, key) = preview(
            good.copy(name = "c1", ca = inside(good.ca)),
            good.copy(name = "c2", crt = inside(good.crt)),
            good.copy(name = "c3", key = inside(good.key)),
        )
        assertEquals(listOf(ImportIssue.BAD_CA), ca.issues)
        assertEquals(listOf(ImportIssue.BAD_CERTIFICATE), crt.issues)
        assertEquals(listOf(ImportIssue.UNSUPPORTED_KEY), key.issues)
    }

    /** Keys no one can make: a modulus of 100,000 bits, of zero, a curve nobody knows, no curve, no point. As a CA's key too. */
    @Test
    fun aKeyWithOddParametersIsNamedAndEndsNothing() = runTest {
        fun rsa(modulus: BigInteger, exponent: Long) =
            SubjectPublicKeyInfo(AlgorithmIdentifier(RSA), RSAPublicKey(modulus, BigInteger.valueOf(exponent)))
        val point = TestPki.p256().public.encoded.takeLast(65).toByteArray()
        val rsaKeys = TestPki.rsa()
        val ecKeys = TestPki.p256()
        val odd = listOf(
            rsa(BigInteger.ONE.shiftLeft(100_000).add(BigInteger.ONE), 65_537) to rsaKeys,
            rsa(BigInteger.ZERO, 0) to rsaKeys,
            rsa(BigInteger.ONE.negate(), -1) to rsaKeys,
            SubjectPublicKeyInfo(AlgorithmIdentifier(EC, ASN1ObjectIdentifier("1.2.3.4")), point) to ecKeys,
            SubjectPublicKeyInfo(AlgorithmIdentifier(EC), point) to ecKeys,
            SubjectPublicKeyInfo(AlgorithmIdentifier(EC, ASN1ObjectIdentifier("1.2.840.10045.3.1.7")), ByteArray(0)) to ecKeys,
        )
        for ((key, keys) in odd) {
            val name = subject(Triple(BCStyle.O, UTF8, "talos".toByteArray()))
            val certificate = TestPki.pem(pki.clientCertificate(name, key))
            val asClient = TestPki.Context(
                name = "client",
                endpoints = listOf("10.0.0.1"),
                ca = TestPki.pem(pki.ca),
                crt = certificate,
                key = pem("PRIVATE KEY", keys.private.encoded),
            )
            val (asCa, client) = preview(pki.context("ca", "10.0.0.1").copy(ca = certificate), asClient)
            assertContains(client.issues, ImportIssue.KEY_MISMATCH)
            assertContains(asCa.issues, ImportIssue.NOT_ISSUED_BY_CA)
        }
    }

    /** Thousands of values inside each other, so that a reader that goes down into them runs out of its stack. */
    @Test
    fun deepNestingIsABadCertificate() = runTest {
        val indefinite = ByteArray(60_000) { if (it % 2 == 0) 0x30 else 0x80.toByte() }
        var definite = byteArrayOf(5, 0)
        repeat(3_000) { definite = DERSequenceHeader.of(definite) }
        for (der in listOf(indefinite, definite)) {
            val good = pki.context("lab", "10.0.0.1")
            val (ca, crt, key) = preview(
                good.copy(name = "c1", ca = pem("CERTIFICATE", der)),
                good.copy(name = "c2", crt = pem("CERTIFICATE", der)),
                good.copy(name = "c3", key = pem("PRIVATE KEY", der)),
            )
            assertContains(ca.issues, ImportIssue.BAD_CA)
            assertContains(crt.issues, ImportIssue.BAD_CERTIFICATE)
            assertContains(key.issues, ImportIssue.UNSUPPORTED_KEY)
        }
    }

    /**
     * Every byte of the CA, the certificate and the key changed, one at a time, to three other values: lengths, types,
     * dates, key parameters, texts. No change may throw. A changed certificate can be imported only if it still says the
     * same: the parser writes a flag of an extension back as DER has it, so four of the changes are none to it.
     */
    @Test
    fun noChangedByteEndsTheImport() = runTest {
        for (authority in listOf(pki, TestPki(caKeys = TestPki.p256()))) {
            val keys = if (authority === pki) TestPki.ed25519() else TestPki.p256()
            val (_, certificate) = authority.client("os:reader", keys = keys)
            val good = TestPki.Context(
                name = "lab",
                endpoints = listOf("10.0.0.1"),
                ca = TestPki.pem(authority.ca),
                crt = TestPki.pem(certificate),
                key = pem("PRIVATE KEY", keys.private.encoded),
            )
            val original = preview(good).single()
            assertEquals(emptyList(), original.issues)
            changed(certificate.encoded).chunked(100).forEach { part ->
                preview(*part.mapIndexed { i, der -> good.copy(name = "c$i", crt = pem("CERTIFICATE", der)) }.toTypedArray())
                    .forEach { if (it.importable) assertEquals(original.certificate, it.certificate) }
            }
            changed(authority.ca.encoded).chunked(100).forEach { part ->
                preview(*part.mapIndexed { i, der -> good.copy(name = "c$i", ca = pem("CERTIFICATE", der)) }.toTypedArray())
            }
            changed(keys.private.encoded).chunked(100).forEach { part ->
                preview(*part.mapIndexed { i, der -> good.copy(name = "c$i", key = pem("PRIVATE KEY", der)) }.toTypedArray())
            }
        }
    }

    private fun changed(der: ByteArray): List<ByteArray> = der.indices.flatMap { at ->
        listOf(0xFF, 0x01, 0x80).map { flip -> der.copyOf().also { it[at] = (it[at].toInt() xor flip).toByte() } }
    }

    private object DERSequenceHeader {
        fun of(content: ByteArray): ByteArray {
            val size = content.size
            val length = if (size < 128) byteArrayOf(size.toByte()) else byteArrayOf(0x82.toByte(), (size shr 8).toByte(), size.toByte())
            return byteArrayOf(0x30) + length + content
        }
    }

    private companion object {
        val RSA = ASN1ObjectIdentifier("1.2.840.113549.1.1.1")
        val EC = ASN1ObjectIdentifier("1.2.840.10045.2.1")
        const val UNIVERSAL_OCTETS = 0x04
        const val UTF8 = 0x0C
        const val NUMERIC = 0x12
        const val PRINTABLE = 0x13
        const val T61 = 0x14
        const val IA5 = 0x16
        const val VISIBLE = 0x1A
        const val GENERAL = 0x1B
        const val BMP = 0x1E
    }
}
