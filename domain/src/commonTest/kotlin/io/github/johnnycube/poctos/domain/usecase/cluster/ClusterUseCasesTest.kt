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
import io.github.johnnycube.poctos.domain.port.CredentialVault
import io.github.johnnycube.poctos.domain.session.DefaultClusterSessions
import io.github.johnnycube.poctos.domain.testing.FakeClusterRepository
import io.github.johnnycube.poctos.domain.testing.FakeClusterSessionFactory
import io.github.johnnycube.poctos.domain.testing.FakeClusterSessions
import io.github.johnnycube.poctos.domain.testing.FakeCredentialVault
import io.github.johnnycube.poctos.domain.testing.FakeLocalNetworkAccess
import io.github.johnnycube.poctos.domain.testing.FakeReauth
import io.github.johnnycube.poctos.domain.testing.FakeTalosconfigReader
import io.github.johnnycube.poctos.domain.testing.Fixtures
import io.github.johnnycube.poctos.domain.testing.SequentialIds
import io.github.johnnycube.poctos.domain.testing.TestTime
import io.github.johnnycube.poctos.domain.testing.TestWriteAuthority
import io.github.johnnycube.poctos.domain.write.OpenWriteWindow
import io.github.johnnycube.poctos.domain.write.ReauthPurpose
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.awaitCancellation
import kotlinx.coroutines.cancelAndJoin
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.launch
import kotlinx.coroutines.test.runCurrent
import kotlinx.coroutines.test.runTest
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFailsWith
import kotlin.test.assertFalse
import kotlin.test.assertNull
import kotlin.test.assertTrue

class ImportClustersTest {
    private val clusters = FakeClusterRepository()
    private val vault = FakeCredentialVault()
    private val time = TestTime()
    private val import = ImportClusters(ClusterStore(clusters, vault), SequentialIds(), time)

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

    /** Each context is told as it is stored, the one that a lock caught in the middle included. */
    @Test
    fun whatWasStoredIsToldAlsoToACancelledCaller() = runTest {
        val written = CompletableDeferred<Unit>()
        val slowVault = object : CredentialVault by vault {
            override suspend fun put(ref: VaultRef, secret: VaultSecret): Outcome<Unit> =
                vault.put(ref, secret).also { if (ref.value.contains("id-2")) written.await() }
        }
        val import = ImportClusters(ClusterStore(clusters, slowVault), SequentialIds(), time)
        val stored = mutableListOf<String>()
        val running = launch { import(listOf("a", "b", "c").map { Fixtures.context(it) }, onStored = stored::add) }
        runCurrent()
        assertEquals(listOf("a"), stored)
        running.cancel()
        written.complete(Unit)
        runCurrent()
        assertEquals(listOf("a", "b"), stored)
        assertEquals(stored, clusters.all.map { it.name })
    }

    @Test
    fun aLockedVaultRefusesTheImport() = runTest {
        vault.lock()
        assertEquals(Outcome.Failure(TalosFailure.VaultLocked), import(listOf(Fixtures.context())))
    }

    /**
     * A lock cancels the import (it forgets the talosconfig). Each context goes into the vault and then into the
     * database; a cancellation between the two would leave an encrypted key in the vault that no cluster names. A
     * context is stored whole or not at all, and the contexts after it are not started.
     */
    @Test
    fun aLockDuringTheImportLeavesEachContextWholeOrNotAtAll() = runTest {
        val written = CompletableDeferred<Unit>()
        val slowVault = object : CredentialVault by vault {
            override suspend fun put(ref: VaultRef, secret: VaultSecret): Outcome<Unit> =
                vault.put(ref, secret).also { written.await() }
        }
        val import = ImportClusters(ClusterStore(clusters, slowVault), SequentialIds(), time)
        val running = launch { import(listOf(Fixtures.context("lab"), Fixtures.context("garage"))) }
        runCurrent()
        running.cancel()
        written.complete(Unit)
        runCurrent()

        val rows = clusters.observeAll().first()
        assertEquals(listOf("lab"), rows.map { it.name })
        assertEquals(rows.map { it.vaultRef }.toSet(), vault.entries.keys)
    }

    /**
     * The lock resets the import screen, so whatever the last context's put answers must not reach it: neither a
     * failure (the vault locked while the put waited for it), shown after the unlock, nor a success, which navigates.
     */
    @Test
    fun aCallerCancelledDuringThePutGetsNoAnswer() = runTest {
        for (lockedBeforeThePut in listOf(false, true)) {
            val vault = FakeCredentialVault()
            val waiting = CompletableDeferred<Unit>()
            val slowVault = object : CredentialVault by vault {
                override suspend fun put(ref: VaultRef, secret: VaultSecret): Outcome<Unit> {
                    waiting.await()
                    return vault.put(ref, secret)
                }
            }
            val import = ImportClusters(ClusterStore(FakeClusterRepository(), slowVault), SequentialIds(), time)
            var answer: Outcome<*>? = null
            val running = launch { answer = import(listOf(Fixtures.context("lab"))) }
            runCurrent()
            running.cancel()
            if (lockedBeforeThePut) vault.lock()
            waiting.complete(Unit)
            runCurrent()
            assertNull(answer, "locked before the put: $lockedBeforeThePut")
        }
    }
}

class PreviewTalosconfigTest {
    @Test
    fun marksContextsThatAreAlreadyStored() = runTest {
        val reader = FakeTalosconfigReader(
            Outcome.Success(TalosconfigPreview("lab", listOf(Fixtures.context(name = "lab"), Fixtures.context(name = "garage")))),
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
        RemoveCluster(clusters, vault, sessions, TestWriteAuthority().window)(cluster.id)
        assertEquals(setOf(cluster.id), sessions.disposed.toSet())
        assertEquals(listOf(cluster.vaultRef), vault.deleted)
        assertNull(clusters.find(cluster.id))
        assertFalse(cluster.vaultRef in vault.entries)
    }

    private val lab = Fixtures.cluster(endpoints = listOf("talos.example.com"))
    private val garage = Fixtures.cluster(id = "garage")
    private val stored = FakeClusterRepository(listOf(lab, garage))
    private val kept = FakeCredentialVault().apply { entries[lab.vaultRef] = Fixtures.identity() }
    private val factory = FakeClusterSessionFactory()
    private val reauth = FakeReauth()
    private val authority = TestWriteAuthority(verifier = reauth, clusters = stored)
    private val registry = DefaultClusterSessions(factory, stored, kept, CheckLocalNetwork(FakeLocalNetworkAccess()))

    /** Removes [lab] while something opens it again in the middle, before its vault entry is deleted by [ending]. */
    private suspend fun removeWhileOpened(ending: suspend (VaultRef) -> Unit) {
        registry.resume()
        registry.open(lab.id)
        val vault = object : CredentialVault by kept {
            override suspend fun delete(ref: VaultRef) {
                assertTrue(registry.open(lab.id) is Outcome.Success)
                ending(ref)
            }
        }
        RemoveCluster(stored, vault, registry, authority.window)(lab.id)
    }

    private fun assertNoClientIsLeft() {
        assertEquals(2, factory.created.size)
        assertTrue(factory.created.all { it.closed })
        assertTrue(registry.live.value.isEmpty())
    }

    /** What follows a write or polls may open the cluster again between two steps: no client may outlive the removal with the key. */
    @Test
    fun aSessionOpenedDuringTheRemovalIsClosedToo() = runTest {
        removeWhileOpened(kept::delete)
        assertNoClientIsLeft()
    }

    @Test
    fun aSessionOpenedDuringARemovalThatFailsIsClosedToo() = runTest {
        assertFailsWith<IllegalStateException> { removeWhileOpened { error("no space left") } }
        assertNoClientIsLeft()
    }

    @Test
    fun aSessionOpenedDuringARemovalThatIsCancelledIsClosedToo() = runTest {
        val removal = launch { removeWhileOpened { awaitCancellation() } }
        runCurrent()
        assertEquals(2, factory.created.size)
        removal.cancelAndJoin()
        assertNoClientIsLeft()
    }

    private suspend fun openWindow(of: ClusterId) {
        val proof = (reauth.authenticate(ReauthPurpose.OpenWriteWindow(of)) as Outcome.Success).value
        assertTrue(authority.openWriteWindow(of, proof) is OpenWriteWindow.Result.Opened)
    }

    /** The demo keeps its id when it is added again, and would find the window of its last visit open. */
    @Test
    fun theWriteWindowClosesWithItsClusterAndNoOther() = runTest {
        openWindow(lab.id)
        openWindow(garage.id)
        RemoveCluster(stored, kept, registry, authority.window)(lab.id)
        assertFalse(authority.window.isOpen(lab.id))
        assertTrue(authority.window.isOpen(garage.id))
        stored.save(lab)
        assertFalse(authority.window.isOpen(lab.id), "the same id again")
    }

    /** A prompt that was answered in the middle opens one for a cluster that is on its way out. */
    @Test
    fun aWindowOpenedDuringTheRemovalIsClosedTooAlsoWhenItFails() = runTest {
        assertFailsWith<IllegalStateException> {
            removeWhileOpened {
                openWindow(lab.id)
                error("no space left")
            }
        }
        assertFalse(authority.window.isOpen(lab.id))
    }

    /** From the first step on nothing more is sent, not only once the row is gone. */
    @Test
    fun theWriteWindowIsClosedBeforeAnythingIsDeleted() = runTest {
        openWindow(lab.id)
        removeWhileOpened { assertFalse(authority.window.isOpen(lab.id)) }
    }
}
