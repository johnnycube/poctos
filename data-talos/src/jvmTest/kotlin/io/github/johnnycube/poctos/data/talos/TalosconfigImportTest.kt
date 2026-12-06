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
}
