package io.github.johnnycube.poctos.domain.usecase.lock

import io.github.johnnycube.poctos.domain.model.ClusterId
import io.github.johnnycube.poctos.domain.model.DatabaseState
import io.github.johnnycube.poctos.domain.model.Outcome
import io.github.johnnycube.poctos.domain.model.TalosFailure
import io.github.johnnycube.poctos.domain.model.VaultRef
import io.github.johnnycube.poctos.domain.port.ClusterRepository
import io.github.johnnycube.poctos.domain.port.CredentialVault
import io.github.johnnycube.poctos.domain.port.LocalDatabase
import io.github.johnnycube.poctos.domain.testing.FakeClusterRepository
import io.github.johnnycube.poctos.domain.testing.FakeClusterSessions
import io.github.johnnycube.poctos.domain.testing.FakeCredentialVault
import io.github.johnnycube.poctos.domain.testing.FakeLocalDatabase
import io.github.johnnycube.poctos.domain.testing.FakeReauth
import io.github.johnnycube.poctos.domain.testing.Fixtures
import io.github.johnnycube.poctos.domain.testing.TestWriteAuthority
import io.github.johnnycube.poctos.domain.usecase.cluster.ClusterStore
import io.github.johnnycube.poctos.domain.write.ReauthPurpose
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.launch
import kotlinx.coroutines.test.runCurrent
import kotlinx.coroutines.test.runTest
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertTrue

class ResetAppTest {
    private val steps = mutableListOf<String>()
    private val sessions = FakeClusterSessions()
    private val reauth = FakeReauth()
    private val vault = FakeCredentialVault()
    private val lab = Fixtures.cluster(id = "lab")
    private val authority = TestWriteAuthority(verifier = reauth, clusters = FakeClusterRepository(listOf(lab)))

    /** Every read of it fails, as one whose key is lost does. */
    private val unreadable = object : ClusterRepository by FakeClusterRepository(listOf(lab)) {
        override fun observeAll() = error("the database does not open")

        override suspend fun find(id: ClusterId) = error("the database does not open")
    }

    private fun reset(database: LocalDatabase, vault: CredentialVault = this.vault, store: ClusterStore = ClusterStore(unreadable, vault)) =
        ResetApp(
            sessions,
            authority.window,
            store,
            object : LocalDatabase by database {
                override suspend fun delete() {
                    steps += if (sessions.suspended) "database" else "database with open sessions"
                    database.delete()
                }
            },
            object : CredentialVault by vault {
                override suspend fun reset() {
                    steps += "vault"
                    vault.reset()
                }
            },
        )

    @Test
    fun closesTheSessionsAndTheWriteWindowThenDeletesTheDatabaseThenTheVault() = runTest {
        val purpose = ReauthPurpose.OpenWriteWindow(lab.id)
        authority.openWriteWindow(lab.id, (reauth.authenticate(purpose) as Outcome.Success).value)
        assertTrue(authority.window.isOpen(lab.id))
        sessions.open(lab.id)
        vault.put(VaultRef.forCluster(lab.id), Fixtures.identity())
        val database = FakeLocalDatabase(DatabaseState.Failed(mayPass = false)).also { it.open() }

        assertEquals(Outcome.Success(Unit), reset(database)())
        assertEquals(listOf("database", "vault"), steps)
        assertFalse(authority.window.isOpen(lab.id))
        assertTrue(sessions.live.value.isEmpty())
        assertEquals(DatabaseState.Deleted, database.state.value)
        assertEquals(emptySet(), vault.refs())
    }

    /** A vault without its keys beside clusters that need them would be the worse half to be left with. */
    @Test
    fun aDatabaseThatStaysKeepsTheVault() = runTest {
        val database = FakeLocalDatabase().apply { failingDelete = true }
        assertEquals(Outcome.Failure(TalosFailure.ResetIncomplete), reset(database)())
        assertEquals(listOf("database"), steps)
        database.failingDelete = false
        assertEquals(Outcome.Success(Unit), reset(database)())
    }

    @Test
    fun aVaultThatStaysIsToldAndTheNextResetWorks() = runTest {
        vault.failingReset = true
        assertEquals(Outcome.Failure(TalosFailure.ResetIncomplete), reset(FakeLocalDatabase())())
        vault.failingReset = false
        assertEquals(Outcome.Success(Unit), reset(FakeLocalDatabase())())
    }

    @Test
    fun whoeverAskedForItMayGoAway() = runTest {
        val gate = CompletableDeferred<Unit>()
        val slow = object : LocalDatabase by FakeLocalDatabase() {
            override suspend fun delete() = gate.await()
        }
        val asking = launch { reset(slow)() }
        runCurrent()
        asking.cancel()
        runCurrent()
        val before = steps.toList()
        // First, or a failed check below would wait for the reset for ever.
        gate.complete(Unit)
        runCurrent()
        assertTrue(asking.isCompleted)
        assertEquals(listOf("database"), before)
        assertEquals(listOf("database", "vault"), steps)
    }

    /** An import holds the store between its row and its key. */
    @Test
    fun anImportThatRunsEndsFirst() = runTest {
        val store = ClusterStore(unreadable, vault)
        val importing = CompletableDeferred<Unit>()
        launch { store.whileNothingIsStored { importing.await() } }
        runCurrent()
        val resetting = launch { reset(FakeLocalDatabase(), store = store)() }
        runCurrent()
        assertEquals(emptyList(), steps)
        importing.complete(Unit)
        resetting.join()
        assertEquals(listOf("database", "vault"), steps)
    }
}

class MayStartOverTest {
    @Test
    fun onlyWhileTheLastTrySaysThatTheNextCannotWork() = runTest {
        val states = listOf(
            DatabaseState.Opening,
            DatabaseState.Failed(mayPass = true),
            // A new database would need the same hardware.
            DatabaseState.Failed(mayPass = false, softwareKeys = true),
            DatabaseState.Deleted,
            DatabaseState.Open(1),
        )
        (states + DatabaseState.Failed(mayPass = false)).forEach { state ->
            val database = FakeLocalDatabase(state)
            assertFalse(MayStartOver(database)(), "closed")
            database.open()
            assertEquals(state == DatabaseState.Failed(mayPass = false), MayStartOver(database)(), "$state")
        }
    }
}
