package io.github.johnnycube.poctos.data.db

import io.github.johnnycube.poctos.domain.model.Outcome
import io.github.johnnycube.poctos.domain.model.TalosRole
import io.github.johnnycube.poctos.domain.model.TalosRoles
import io.github.johnnycube.poctos.domain.testing.FakeCredentialVault
import io.github.johnnycube.poctos.domain.testing.Fixtures
import io.github.johnnycube.poctos.domain.testing.SequentialIds
import io.github.johnnycube.poctos.domain.testing.TestTime
import io.github.johnnycube.poctos.domain.usecase.cluster.ClusterStore
import io.github.johnnycube.poctos.domain.usecase.cluster.ImportClusters
import kotlinx.coroutines.test.runTest
import kotlin.coroutines.EmptyCoroutineContext
import kotlin.test.Test
import kotlin.test.assertIs
import kotlin.test.assertTrue

/** The import on the real tables: what the database refuses must not leave a private key in the vault (P2-32). */
class ImportOnTheDatabaseTest {
    private val db = TestDatabase(EmptyCoroutineContext)
    private val clusters = SqlClusterRepository(db.database, EmptyCoroutineContext)
    private val vault = FakeCredentialVault()
    private val import = ImportClusters(ClusterStore(clusters, vault), SequentialIds(), TestTime())

    @Test
    fun `a role the database refuses is a failure, not a crash, and leaves no key behind`() = runTest {
        val roles = TalosRoles(setOf(TalosRole.READER), listOf("custom\nos:admin"))
        assertIs<Outcome.Failure>(import(listOf(Fixtures.context("lab", roles = roles))))
        assertTrue(vault.entries.isEmpty(), "a private key without a cluster")
    }

    @Test
    fun `a database that cannot write is a failure and leaves no key behind`() = runTest {
        db.exec("PRAGMA query_only = ON")
        assertIs<Outcome.Failure>(import(listOf(Fixtures.context("lab"))))
        assertTrue(vault.entries.isEmpty(), "a private key without a cluster")
    }
}
