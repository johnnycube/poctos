package io.github.johnnycube.poctos.domain.usecase.cluster

import io.github.johnnycube.poctos.domain.model.ClusterId
import io.github.johnnycube.poctos.domain.model.ImportIssue
import io.github.johnnycube.poctos.domain.model.KeyAlgorithm
import io.github.johnnycube.poctos.domain.model.Outcome
import io.github.johnnycube.poctos.domain.model.SecretValue
import io.github.johnnycube.poctos.domain.model.TalosFailure
import io.github.johnnycube.poctos.domain.model.TalosRole
import io.github.johnnycube.poctos.domain.model.TalosconfigPreview
import io.github.johnnycube.poctos.domain.model.TalosconfigText
import io.github.johnnycube.poctos.domain.model.VaultRef
import io.github.johnnycube.poctos.domain.model.VaultSecret
import io.github.johnnycube.poctos.domain.testing.FakeClusterRepository
import io.github.johnnycube.poctos.domain.testing.FakeClusterSessions
import io.github.johnnycube.poctos.domain.testing.FakeCredentialVault
import io.github.johnnycube.poctos.domain.testing.FakeTalosconfigReader
import io.github.johnnycube.poctos.domain.testing.Fixtures
import io.github.johnnycube.poctos.domain.testing.SequentialIds
import io.github.johnnycube.poctos.domain.testing.TestTime
import kotlinx.coroutines.test.runTest
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertNull
import kotlin.test.assertTrue

class ImportClustersTest {
    private val clusters = FakeClusterRepository()
    private val vault = FakeCredentialVault()
    private val time = TestTime()
    private val import = ImportClusters(clusters, vault, SequentialIds(), time)

    @Test
    fun theIdentityGoesToTheVaultAndOnlyPublicFactsToTheDatabase() = runTest {
        val result = import(listOf(Fixtures.context(name = "lab", roles = Fixtures.roles(TalosRole.READER))))
        assertEquals(Outcome.Success(listOf(ClusterId("id-1"))), result)
        val stored = clusters.all.single()
        assertEquals("lab", stored.name)
        assertEquals("CA PEM", stored.caPem)
        assertEquals(Fixtures.fingerprint, stored.caFingerprint)
        assertEquals(setOf(TalosRole.READER), stored.identity.roles.known)
        assertEquals(KeyAlgorithm.ED25519, stored.identity.keyAlgorithm)
        assertEquals(time.now(), stored.addedAt)
        assertEquals(VaultSecret.TalosIdentity("CRT PEM", SecretValue("KEY PEM")), vault.entries[VaultRef("cluster/id-1/talos-identity")])
    }

    @Test
    fun severalContextsBecomeSeveralClusters() = runTest {
        import(listOf(Fixtures.context(name = "a"), Fixtures.context(name = "b")))
        assertEquals(listOf("a", "b"), clusters.all.map { it.name })
        assertEquals(2, vault.entries.size)
    }

    @Test
    fun aContextWithABlockingIssueImportsNothing() = runTest {
        val result = import(listOf(Fixtures.context(name = "a"), Fixtures.context(name = "b", issues = listOf(ImportIssue.KEY_MISMATCH))))
        assertTrue(result is Outcome.Failure)
        assertTrue(clusters.all.isEmpty())
        assertTrue(vault.entries.isEmpty())
    }

    @Test
    fun warningsDoNotBlock() = runTest {
        val result = import(listOf(Fixtures.context(issues = listOf(ImportIssue.CERTIFICATE_EXPIRED, ImportIssue.ALREADY_IMPORTED))))
        assertTrue(result is Outcome.Success)
    }

    @Test
    fun aVaultFailureLeavesNoRowBehind() = runTest {
        vault.failingPuts += VaultRef("cluster/id-1/talos-identity")
        assertEquals(Outcome.Failure(TalosFailure.Unexpected("put failed")), import(listOf(Fixtures.context())))
        assertTrue(clusters.all.isEmpty())
    }

    @Test
    fun aLockedVaultRefusesTheImport() = runTest {
        vault.lock()
        assertEquals(Outcome.Failure(TalosFailure.VaultLocked), import(listOf(Fixtures.context())))
    }
}

class PreviewTalosconfigTest {
    @Test
    fun marksContextsThatAreAlreadyStored() = runTest {
        val reader = FakeTalosconfigReader(
            Outcome.Success(TalosconfigPreview("lab", listOf(Fixtures.context(name = "lab"), Fixtures.context(name = "edge")))),
        )
        val preview = PreviewTalosconfig(reader, FakeClusterRepository(listOf(Fixtures.cluster(name = "lab"))))
        val result = (preview(TalosconfigText(SecretValue("yaml"))) as Outcome.Success).value
        assertEquals(listOf(ImportIssue.ALREADY_IMPORTED), result.contexts[0].issues)
        assertTrue(result.contexts[1].issues.isEmpty())
        assertTrue(result.contexts[0].importable)
    }

    @Test
    fun aReaderFailureIsPassedOn() = runTest {
        val preview = PreviewTalosconfig(FakeTalosconfigReader(), FakeClusterRepository())
        assertEquals(Outcome.Failure(TalosFailure.InvalidTalosconfig("not scripted")), preview(TalosconfigText(SecretValue("x"))))
    }
}

class RemoveClusterTest {
    @Test
    fun closesTheSessionDeletesTheIdentityAndTheRowEvenWhileLocked() = runTest {
        val cluster = Fixtures.cluster()
        val clusters = FakeClusterRepository(listOf(cluster))
        val vault = FakeCredentialVault(unlocked = false).apply { entries[cluster.vaultRef] = Fixtures.identity() }
        val sessions = FakeClusterSessions()
        RemoveCluster(clusters, vault, sessions)(cluster.id)
        assertEquals(listOf(cluster.id), sessions.disposed)
        assertEquals(listOf(cluster.vaultRef), vault.deleted)
        assertNull(clusters.find(cluster.id))
        assertFalse(cluster.vaultRef in vault.entries)
    }
}
