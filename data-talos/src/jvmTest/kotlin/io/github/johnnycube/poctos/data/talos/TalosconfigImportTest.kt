package io.github.johnnycube.poctos.data.talos

import io.github.johnnycube.poctos.domain.model.ImportIssue
import io.github.johnnycube.poctos.domain.model.KeyAlgorithm
import io.github.johnnycube.poctos.domain.model.Outcome
import io.github.johnnycube.poctos.domain.model.RoleAdvice
import io.github.johnnycube.poctos.domain.model.SecretValue
import io.github.johnnycube.poctos.domain.model.TalosFailure
import io.github.johnnycube.poctos.domain.model.TalosRole
import io.github.johnnycube.poctos.domain.model.TalosconfigPreview
import io.github.johnnycube.poctos.domain.model.TalosconfigText
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.test.runTest
import org.bouncycastle.asn1.x500.X500NameBuilder
import org.bouncycastle.asn1.x500.style.BCStyle
import java.security.MessageDigest
import java.time.Instant
import java.time.temporal.ChronoUnit
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertIs
import kotlin.test.assertTrue
import kotlin.time.Clock

class TalosconfigImportTest {
    private val pki = TestPki()
    private val reader = TalosconfigImport(Clock.System, Dispatchers.Unconfined)

    private suspend fun read(yaml: String): TalosconfigPreview =
        (reader.read(TalosconfigText(SecretValue(yaml))) as Outcome.Success).value

    @Test
    fun aReaderContextIsImportableAndRecommended() = runTest {
        val preview = read(pki.talosconfig("lab", pki.context("lab", "192.168.10.11")))
        val context = preview.contexts.single()
        assertEquals("lab", preview.currentContext)
        assertEquals(listOf("192.168.10.11"), context.endpoints)
        assertEquals(listOf("127.0.0.1"), context.nodes)
        assertEquals(emptyList(), context.issues)
        assertTrue(context.importable)
        assertEquals(setOf(TalosRole.READER), context.roles.known)
        assertEquals(RoleAdvice.READ_ONLY, context.roles.advice)
        assertEquals(KeyAlgorithm.ED25519, context.certificate?.keyAlgorithm)
        val expected = MessageDigest.getInstance("SHA-256").digest(pki.ca.encoded).joinToString("") { "%02x".format(it) }
        assertEquals(expected, context.caFingerprint?.sha256Hex)
        assertEquals(TestPki.pem(pki.ca), context.credentials?.caPem)
    }

    @Test
    fun theRolesComeFromTheSubjectOrganizations() = runTest {
        val preview = read(
            pki.talosconfig(
                null,
                pki.context("admin", "10.0.0.1", "os:admin"),
                pki.context("op", "10.0.0.1", "os:operator", "os:reader"),
            ),
        )
        assertEquals(listOf("admin", "op"), preview.contexts.map { it.name })
        assertEquals(RoleAdvice.ADMIN, preview.contexts[0].roles.advice)
        assertEquals(setOf(TalosRole.OPERATOR, TalosRole.READER), preview.contexts[1].roles.known)
    }

    /** poctos keeps the roles as lines, so a name with a line break is refused here, with its reason. */
    @Test
    fun aRoleWithALineBreakIsRefused() = runTest {
        for (role in listOf("os:reader\nos:admin", "os:reader\n", "os:reader\u0000")) {
            val context = read(pki.talosconfig("lab", pki.context("lab", "10.0.0.1", role))).contexts.single()
            assertFalse(context.importable, role)
            assertEquals(listOf(ImportIssue.BAD_ROLE_NAME), context.issues)
        }
    }

    /**
     * Talos trims each organization (`role.Parse`, 1.12 to 1.15), so one with blanks around a role gives that role.
     * The advice says so; a comma or a plus in a name arrives without the backslash an X.500 text form puts before it.
     */
    @Test
    fun theOrganizationsAreReadAsTalosReadsThem() = runTest {
        suspend fun roles(vararg organizations: String) =
            read(pki.talosconfig("lab", pki.context("lab", "10.0.0.1", *organizations))).contexts.single().roles
        for (padded in listOf(" os:admin", "os:admin ", "\tos:admin", "\u0085os:admin", "\u00A0os:admin")) {
            assertEquals(RoleAdvice.ADMIN, roles(padded).advice, padded)
        }
        assertEquals(listOf("a, b+c"), roles("a, b+c").names)
    }

    /**
     * One part of a subject may hold several attributes. Go takes each by its own type, whatever stands beside
     * it: the organizations are the roles, and the last common name is the name.
     */
    @Test
    fun onlyAnOrganizationIsARoleAlsoBesideAnotherAttribute() = runTest {
        val subject = X500NameBuilder(BCStyle.INSTANCE)
            .addMultiValuedRDN(arrayOf(BCStyle.CN, BCStyle.O, BCStyle.OU), arrayOf("os:admin", "os:reader", "os:operator"))
            .addMultiValuedRDN(arrayOf(BCStyle.O, BCStyle.CN), arrayOf("team", "a, b"))
            .build()
        val (keys, certificate) = pki.client(name = subject)
        val context = pki.context("lab", "10.0.0.1")
            .copy(crt = TestPki.pem(certificate), key = TestPki.goEd25519KeyPem(keys))
        val read = read(pki.talosconfig("lab", context)).contexts.single()
        assertEquals(listOf("os:reader", "team"), read.roles.names)
        assertEquals("a, b", read.certificate?.commonName)
    }

    @Test
    fun aKeyOfAnotherCertificateIsAMismatch() = runTest {
        val context = pki.context("lab", "10.0.0.1").copy(key = TestPki.goEd25519KeyPem(TestPki.ed25519()))
        val preview = read(pki.talosconfig(null, context)).contexts.single()
        assertEquals(listOf(ImportIssue.KEY_MISMATCH), preview.issues)
        assertFalse(preview.importable)
    }

    @Test
    fun aCertificateOfAnotherCaIsRefused() = runTest {
        val other = TestPki()
        val (keys, certificate) = other.client("os:reader")
        val context = TestPki.Context(
            "lab",
            listOf("10.0.0.1"),
            emptyList(),
            TestPki.pem(pki.ca),
            TestPki.pem(certificate),
            TestPki.goEd25519KeyPem(keys),
        )
        assertEquals(listOf(ImportIssue.NOT_ISSUED_BY_CA), read(pki.talosconfig(null, context)).contexts.single().issues)
    }

    @Test
    fun anExpiredCertificateIsAWarningNotABlock() = runTest {
        val (keys, certificate) = pki.client(
            "os:reader",
            notBefore = Instant.now().minus(10, ChronoUnit.DAYS),
            notAfter = Instant.now().minus(1, ChronoUnit.DAYS),
        )
        val context = TestPki.Context(
            "old",
            listOf("10.0.0.1"),
            emptyList(),
            TestPki.pem(pki.ca),
            TestPki.pem(certificate),
            TestPki.goEd25519KeyPem(keys),
        )
        val preview = read(pki.talosconfig(null, context)).contexts.single()
        assertEquals(listOf(ImportIssue.CERTIFICATE_EXPIRED), preview.issues)
        assertTrue(preview.importable)
    }

    @Test
    fun missingPartsAreNamed() = runTest {
        val context = TestPki.Context("bare", emptyList(), emptyList(), ca = null, crt = null, key = null)
        val preview = read(pki.talosconfig(null, context)).contexts.single()
        assertEquals(listOf(ImportIssue.NO_ENDPOINTS, ImportIssue.NO_CA, ImportIssue.NO_CERTIFICATE, ImportIssue.NO_KEY), preview.issues)
        assertEquals(null, preview.credentials)
    }

    @Test
    fun anEcdsaKeyInSec1FormWorks() = runTest {
        val keys = TestPki.p256()
        val (_, certificate) = pki.client("os:reader", keys = keys)
        val sec1 = TestPki.pem(keys)
        assertTrue(sec1.startsWith("-----BEGIN EC PRIVATE KEY-----"))
        val context = TestPki.Context("ec", listOf("10.0.0.1"), emptyList(), TestPki.pem(pki.ca), TestPki.pem(certificate), sec1)
        val preview = read(pki.talosconfig(null, context)).contexts.single()
        assertEquals(emptyList(), preview.issues)
        assertEquals(KeyAlgorithm.ECDSA, preview.certificate?.keyAlgorithm)
    }

    /** The talosconfig `talosctl` writes since Talos 1.15: CA, certificate and key are ECDSA on P-384, the key in SEC1 form. */
    @Test
    fun theEcdsaP384TalosconfigOfTalos115Works() = runTest {
        val newer = TestPki(caKeys = TestPki.ec("secp384r1"))
        val keys = TestPki.ec("secp384r1")
        val (_, certificate) = newer.client("os:reader", keys = keys)
        val context = newer.context("new", "10.0.0.1").copy(crt = TestPki.pem(certificate), key = TestPki.pem(keys))
        val preview = read(newer.talosconfig(null, context)).contexts.single()
        assertEquals(emptyList(), preview.issues)
        assertEquals(KeyAlgorithm.ECDSA, preview.certificate?.keyAlgorithm)
    }

    /** `talosctl gen config --with-pqc` of Talos 1.15: no key poctos can use, said at the import and not at the first call. */
    @Test
    fun aPostQuantumTalosconfigIsRefusedForItsKey() = runTest {
        val provider = org.bouncycastle.jce.provider.BouncyCastleProvider()
        val keys = java.security.KeyPairGenerator.getInstance("ML-DSA-65", provider).generateKeyPair()
        val newer = TestPki(caKeys = keys, caSignature = "ML-DSA-65")
        val (_, certificate) = newer.client("os:reader", keys = keys)
        val context = newer.context("pqc", "10.0.0.1").copy(crt = TestPki.pem(certificate), key = TestPki.pem(keys.private))
        val preview = read(newer.talosconfig(null, context)).contexts.single()
        assertEquals(listOf(ImportIssue.UNSUPPORTED_KEY), preview.issues)
        assertFalse(preview.importable)
    }

    @Test
    fun garbageIsNotATalosconfigAndTheMessageQuotesNothing() = runTest {
        val secret = "-----BEGIN PRIVATE KEY----- not yaml: [ {"
        val failure = (reader.read(TalosconfigText(SecretValue(secret))) as Outcome.Failure).failure
        assertIs<TalosFailure.InvalidTalosconfig>(failure)
        assertFalse("PRIVATE" in failure.reason)
        assertIs<Outcome.Failure>(reader.read(TalosconfigText(SecretValue("contexts: {}"))))
    }

    @Test
    fun theCredentialsNeverShowTheirKey() = runTest {
        val preview = read(pki.talosconfig(null, pki.context("lab", "10.0.0.1")))
        assertFalse("PRIVATE KEY" in preview.toString())
    }

    /** An Omni talosconfig's context, as Omni writes it: an Omni URL, a SideroV1 identity, a cluster, no certificate. */
    private val omni = TestPki.Context(
        "example-omni-cluster",
        listOf("https://example.omni.invalid"),
        ca = null,
        crt = null,
        key = null,
        auth = "siderov1:\n  identity: someone@example.invalid",
        cluster = "cluster",
    )

    /** One reason that says why, not the three missing parts, and no identity anywhere. */
    @Test
    fun anOmniContextIsRefusedForItsSignInAlone() = runTest {
        val preview = read(pki.talosconfig(omni.name, omni)).contexts.single()
        assertEquals(listOf(ImportIssue.SIGNS_IN_THROUGH_OMNI), preview.issues)
        assertFalse(preview.importable)
        assertEquals(null, preview.credentials)
        assertEquals(listOf("https://example.omni.invalid"), preview.endpoints)
        assertFalse("someone" in preview.toString())
    }

    /** A SideroV1 sign-in is Omni's, whatever else the context holds, a cluster to route to included. */
    @Test
    fun aContextWithACertificateIsStillRefusedWhenItSignsInThroughOmni() = runTest {
        val withCertificate = pki.context("lab", "https://omni.invalid").copy(auth = "siderov1:\n  identity: someone@example.invalid")
        val routedToo = withCertificate.copy(name = "lab-routed", cluster = "lab")
        val preview = read(pki.talosconfig(null, withCertificate, routedToo))
        assertEquals(2, preview.contexts.size)
        preview.contexts.forEach { context ->
            assertEquals(listOf(ImportIssue.SIGNS_IN_THROUGH_OMNI), context.issues, context.name)
            assertEquals(null, context.credentials, context.name)
            assertEquals(null, context.caFingerprint, context.name)
            assertFalse(context.importable, context.name)
        }
    }

    /**
     * A client certificate and no sign-in of its own, but a `cluster` for Omni to route to. It does not sign in
     * through Omni; it names a cluster that only Omni's proxy routes by, which poctos, connecting to the machines
     * directly, cannot use. Refused with that reason, alone, with or without the certificate.
     */
    @Test
    fun aContextThatOnlyNamesAClusterToRouteToIsRefusedForThat() = runTest {
        val routed = pki.context("routed", "omni.invalid:443").copy(cluster = "lab")
        val routedBare = TestPki.Context("routed-bare", listOf("omni.invalid:443"), ca = null, crt = null, key = null, cluster = "lab")
        val preview = read(pki.talosconfig(null, routed, routedBare))
        assertEquals(2, preview.contexts.size)
        preview.contexts.forEach { context ->
            assertEquals(listOf(ImportIssue.ROUTES_THROUGH_OMNI), context.issues, context.name)
            assertEquals(null, context.credentials, context.name)
            assertEquals(null, context.caFingerprint, context.name)
            assertFalse(context.importable, context.name)
        }
    }

    @Test
    fun anotherSignInIsRefusedWithItsOwnReason() = runTest {
        val basic = TestPki.Context(
            "basic",
            listOf("10.0.0.1"),
            ca = null,
            crt = null,
            key = null,
            auth = "basic:\n  username: u\n  password: p",
        )
        val other = pki.context("other", "10.0.0.1").copy(auth = "token:\n  value: t")
        // The sign-in is the reason, a cluster to route to beside it or not.
        val basicRouted = basic.copy(name = "basic-routed", cluster = "lab")
        val preview = read(pki.talosconfig(null, basic, other, basicRouted))
        assertEquals(3, preview.contexts.size)
        preview.contexts.forEach { context ->
            assertEquals(listOf(ImportIssue.UNSUPPORTED_SIGN_IN), context.issues, context.name)
            assertEquals(null, context.credentials, context.name)
            assertFalse(context.importable, context.name)
        }
        assertFalse("password" in preview.toString() || ": p" in preview.toString())
    }

    /** The other contexts of the same file import as usual. */
    @Test
    fun theOtherContextsOfAnOmniFileImport() = runTest {
        val preview = read(pki.talosconfig(omni.name, omni, pki.context("lab", "10.0.0.1")))
        assertEquals(listOf("example-omni-cluster", "lab"), preview.contexts.map { it.name })
        assertFalse(preview.contexts[0].importable)
        assertTrue(preview.contexts[1].importable)
        assertEquals(emptyList(), preview.contexts[1].issues)
    }

    /** One entry per node: the library can name no other, and would throw at the first call. */
    @Test
    fun aNodeThatCannotBeNamedIsRefused() = runTest {
        for (node in listOf("10.0.0.2,10.0.0.3", "knöten", "a b")) {
            val context = pki.context("lab", "10.0.0.1").copy(nodes = listOf("10.0.0.1", "\"$node\""))
            val preview = read(pki.talosconfig(null, context)).contexts.single()
            assertEquals(listOf(ImportIssue.BAD_ENDPOINT), preview.issues, node)
            assertEquals(listOf(node), preview.badEntries)
            assertFalse(preview.importable)
        }
    }

    /** An endpoint written as a URL with a certificate is an ordinary context; it is dialled at 443. */
    @Test
    fun aContextWithAUrlEndpointImports() = runTest {
        val preview = read(pki.talosconfig(null, pki.context("lab", "https://cp-1.lab"))).contexts.single()
        assertEquals(emptyList(), preview.issues)
        assertEquals(listOf("https://cp-1.lab"), preview.endpoints)
        assertTrue(preview.importable)
    }
}
