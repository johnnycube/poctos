package io.github.johnnycube.poctos.data.db

import io.github.johnnycube.poctos.domain.model.ClusterId
import io.github.johnnycube.poctos.domain.model.DatabaseState
import io.github.johnnycube.poctos.domain.model.VaultRef
import io.github.johnnycube.poctos.domain.port.LocalDatabase
import io.github.johnnycube.poctos.domain.testing.FakeClusterRepository
import io.github.johnnycube.poctos.domain.testing.FakeCredentialVault
import io.github.johnnycube.poctos.domain.testing.FakeLocalDatabase
import io.github.johnnycube.poctos.domain.testing.Fixtures
import io.github.johnnycube.poctos.domain.usecase.cluster.ClusterStore
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.launch
import kotlinx.coroutines.test.advanceUntilIdle
import kotlinx.coroutines.test.runTest
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertTrue

/**
 * The sweep after the unlock deletes every key that no cluster names. A database that is not open has no clusters to name
 * one, and if that read as an empty list, a passing error would cost the user every key.
 */
class SweepBehindAFailureTest {
    private val stored = Fixtures.cluster(id = "stored")
    private val left = VaultRef.forCluster(ClusterId("left"))

    @Test
    fun `a database that is not open never looks like an empty list to the sweep`() = runTest {
        listOf(
            DatabaseState.Closed,
            DatabaseState.Opening,
            DatabaseState.Failed(mayPass = true),
            DatabaseState.Failed(mayPass = false),
            DatabaseState.Failed(mayPass = false, softwareKeys = true),
        ).forEach { state ->
            val states = MutableStateFlow(state)
            val database = object : LocalDatabase by FakeLocalDatabase() {
                override val state = states
            }
            val vault = FakeCredentialVault()
            listOf(stored.vaultRef, left).forEach { vault.put(it, Fixtures.identity()) }
            // What is behind it would say "no clusters" here, so only the state keeps the sweep away.
            val rows = FakeClusterRepository()
            val sweep = launch { ClusterStore(OpenedClusterRepository(rows, database), vault).removeLeftBehind() }
            advanceUntilIdle()
            assertEquals(setOf(stored.vaultRef, left), vault.refs(), "$state")

            // Once it opens, the sweep takes the key without a cluster, and that one alone.
            rows.save(stored)
            states.value = DatabaseState.Open(1)
            advanceUntilIdle()
            assertTrue(sweep.isCompleted, "$state")
            assertEquals(setOf(stored.vaultRef), vault.refs(), "$state")
        }
    }
}
