package io.github.johnnycube.poctos.domain.usecase.cluster

import io.github.johnnycube.poctos.domain.model.ClusterId
import io.github.johnnycube.poctos.domain.model.Outcome
import io.github.johnnycube.poctos.domain.model.TalosCluster
import io.github.johnnycube.poctos.domain.model.TalosFailure
import io.github.johnnycube.poctos.domain.model.VaultRef
import io.github.johnnycube.poctos.domain.model.VaultSecret
import io.github.johnnycube.poctos.domain.port.ClusterRepository
import io.github.johnnycube.poctos.domain.port.CredentialVault
import io.github.johnnycube.poctos.domain.testing.FakeClusterRepository
import io.github.johnnycube.poctos.domain.testing.FakeCredentialVault
import io.github.johnnycube.poctos.domain.testing.Fixtures
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.flow
import kotlinx.coroutines.launch
import kotlinx.coroutines.test.runCurrent
import kotlinx.coroutines.test.runTest
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFailsWith
import kotlin.test.assertFalse
import kotlin.test.assertIs
import kotlin.test.assertTrue

/** No private key in the vault without a cluster, however the import ends. */
class ClusterStoreTest {
    private val clusters = FakeClusterRepository()
    private val vault = FakeCredentialVault()
    private val lab = Fixtures.cluster("lab")

    private fun repository(save: suspend (TalosCluster) -> Unit) = object : ClusterRepository by clusters {
        override suspend fun save(cluster: TalosCluster) = save(cluster)
    }

    @Test
    fun aSaveThatThrowsIsAFailureWithoutItsTextAndTakesTheKeyBack() = runTest {
        val store = ClusterStore(repository { throw IllegalArgumentException("row: ${it.endpoints}") }, vault)
        val failure = assertIs<TalosFailure.Unexpected>(assertIs<Outcome.Failure>(store.store(lab, Fixtures.identity())).failure)
        assertFalse("192.168" in failure.toString(), "the cause's text may quote the row")
        assertTrue(vault.entries.isEmpty())
    }

    /** An error is no failure to show and goes on, but not before the key is gone. */
    @Test
    fun anErrorGoesOnAfterTheKeyWasTakenBack() = runTest {
        val store = ClusterStore(repository { throw NotImplementedError("out of memory, say") }, vault)
        assertFailsWith<NotImplementedError> { store.store(lab, Fixtures.identity()) }
        assertTrue(vault.entries.isEmpty())
    }

    @Test
    fun aSaveThatFailsAfterItWroteLeavesNoRowWithoutAKey() = runTest {
        val store = ClusterStore(
            repository {
                clusters.save(it)
                error("after the write")
            },
            vault,
        )
        assertIs<Outcome.Failure>(store.store(lab, Fixtures.identity()))
        assertTrue(vault.entries.isEmpty())
        assertTrue(clusters.all.isEmpty())
    }

    @Test
    fun aPutThatWroteAndThenFailedIsTakenBackToo() = runTest {
        for (put in listOf<() -> Outcome<Unit>>({ Outcome.Failure(TalosFailure.Unexpected("x")) }, { error("x") })) {
            val failing = object : CredentialVault by vault {
                override suspend fun put(ref: VaultRef, secret: VaultSecret): Outcome<Unit> {
                    vault.put(ref, secret)
                    return put()
                }
            }
            assertIs<Outcome.Failure>(ClusterStore(clusters, failing).store(lab, Fixtures.identity()))
            assertTrue(vault.entries.isEmpty())
            assertTrue(clusters.all.isEmpty())
        }
    }

    /**
     * The row was written, the save failed all the same, and the row cannot be removed, by an exception or an error: it
     * keeps its key. A row without one would be a cluster that answers nothing until it is imported again.
     */
    @Test
    fun aRowThatCannotBeRemovedKeepsItsKey() = runTest {
        for (failure in listOf(IllegalStateException("disk full"), NotImplementedError("out of memory, say"))) {
            val broken = object : ClusterRepository by clusters {
                override suspend fun save(cluster: TalosCluster) {
                    clusters.save(cluster)
                    error("after the write")
                }

                override suspend fun remove(id: ClusterId) = throw failure
            }
            val store = ClusterStore(broken, vault)
            assertIs<Outcome.Failure>(store.store(lab, Fixtures.identity()))
            assertEquals(listOf(lab), clusters.all)
            assertEquals(setOf(lab.vaultRef), vault.entries.keys)
            store.removeLeftBehind()
            assertEquals(setOf(lab.vaultRef), vault.entries.keys, "a whole cluster to the sweep")
        }
    }

    /** A full disk refuses the save and the removal, and still reads: there is no row, so the key goes at once. */
    @Test
    fun aKeyGoesAtOnceWhenTheDatabaseOnlyReads() = runTest {
        val full = object : ClusterRepository by clusters {
            override suspend fun save(cluster: TalosCluster) = error("disk full")

            override suspend fun remove(id: ClusterId) = error("disk full")
        }
        assertIs<Outcome.Failure>(ClusterStore(full, vault).store(lab, Fixtures.identity()))
        assertTrue(vault.entries.isEmpty())
    }

    /** Nobody can tell whether there is a row: the key waits for the sweep, which finds none once the database reads. */
    @Test
    fun aKeyWhoseRowIsInDoubtWaitsForTheSweep() = runTest {
        val broken = object : ClusterRepository by clusters {
            override suspend fun save(cluster: TalosCluster) = error("cannot open")

            override suspend fun remove(id: ClusterId) = error("cannot open")

            override suspend fun find(id: ClusterId): TalosCluster? = throw NotImplementedError("out of memory, say")
        }
        val store = ClusterStore(broken, vault)
        assertIs<Outcome.Failure>(store.store(lab, Fixtures.identity()))
        assertEquals(setOf(lab.vaultRef), vault.entries.keys)
        store.removeLeftBehind()
        assertTrue(vault.entries.isEmpty())
    }

    /** The vault file cannot be written a second time, or the process ended between the halves: the next unlock cleans. */
    @Test
    fun whatCouldNotBeTakenBackGoesWithTheNextSweepAndNothingElseDoes() = runTest {
        var stuck = true
        val sticky = object : CredentialVault by vault {
            override suspend fun delete(ref: VaultRef) = if (stuck) error("disk full") else vault.delete(ref)
        }
        val kept = Fixtures.cluster("kept", name = "kept")
        val store = ClusterStore(
            object : ClusterRepository by clusters {
                override suspend fun save(cluster: TalosCluster) = if (cluster == kept) clusters.save(cluster) else error("disk full")
            },
            sticky,
        )
        assertEquals(Outcome.Success(Unit), store.store(kept, Fixtures.identity()))
        assertIs<Outcome.Failure>(store.store(lab, Fixtures.identity()))
        val other = VaultRef("something/else")
        vault.entries[other] = Fixtures.identity()
        store.removeLeftBehind()
        assertEquals(setOf(kept.vaultRef, lab.vaultRef, other), vault.entries.keys)
        stuck = false
        store.removeLeftBehind()
        assertEquals(setOf(kept.vaultRef, other), vault.entries.keys)
    }

    /** A list of clusters that cannot be read says nothing about the keys: none is deleted, and nothing crashes. */
    @Test
    fun aDatabaseThatCannotBeReadDeletesNoKey() = runTest {
        vault.entries[lab.vaultRef] = Fixtures.identity()
        val unreadable = object : ClusterRepository by clusters {
            override fun observeAll(): Flow<List<TalosCluster>> = flow { error("cannot open") }
        }
        ClusterStore(unreadable, vault).removeLeftBehind()
        assertEquals(setOf(lab.vaultRef), vault.entries.keys)
    }

    /** An import from before the lock may still write its row while the next unlock sweeps. */
    @Test
    fun theSweepNeverTakesTheKeyOfAnImportBetweenItsHalves() = runTest {
        val saving = CompletableDeferred<Unit>()
        val store = ClusterStore(
            repository {
                saving.await()
                clusters.save(it)
            },
            vault,
        )
        launch { store.store(lab, Fixtures.identity()) }
        runCurrent()
        assertEquals(setOf(lab.vaultRef), vault.entries.keys, "the first half")
        launch { store.removeLeftBehind() }
        runCurrent()
        saving.complete(Unit)
        runCurrent()
        assertEquals(setOf(lab.vaultRef), vault.entries.keys)
        assertEquals(listOf(lab), clusters.all)
    }
}
