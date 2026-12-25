package io.github.johnnycube.poctos.data.demo

import io.github.johnnycube.poctos.data.db.JvmDatabases
import io.github.johnnycube.poctos.data.db.PoctosDatabase
import io.github.johnnycube.poctos.data.db.SqlClusterRepository
import io.github.johnnycube.poctos.domain.model.ClusterId
import io.github.johnnycube.poctos.domain.model.Outcome
import io.github.johnnycube.poctos.domain.model.TalosRole
import io.github.johnnycube.poctos.domain.testing.TestTime
import io.github.johnnycube.poctos.domain.usecase.cluster.AddDemoCluster
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.test.StandardTestDispatcher
import kotlinx.coroutines.test.runTest
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNull
import kotlin.test.assertTrue

class DemoClusterRowTest {
    private val time = TestTime()

    /** The schema checks the CA and the fingerprint of every row; the demo's passes as it is, without a weaker check. */
    @Test
    fun theDatabaseTakesTheRowAndGivesItBackUnchanged() = runTest {
        val clusters = SqlClusterRepository(PoctosDatabase(JvmDatabases.inMemory()), StandardTestDispatcher(testScheduler))
        val row = DemoClusterRow()
        assertEquals(Outcome.Success(ClusterId.DEMO), AddDemoCluster(clusters, row, time)())
        assertEquals(listOf(row.addedAt(time.now())), clusters.observeAll().first())
        clusters.remove(ClusterId.DEMO)
        assertEquals(emptyList(), clusters.observeAll().first())
    }

    @Test
    fun theRowNamesNothingReal() {
        val row = DemoClusterRow().addedAt(time.now())
        assertEquals(listOf("cp-1.demo.invalid", "cp-2.demo.invalid"), row.endpoints)
        assertEquals(row.endpoints, row.usableEndpoints)
        assertTrue("This is no certificate" in row.caPem)
        assertTrue(Regex("[0-9a-f]{64}").matches(row.caFingerprint.sha256Hex))
        assertEquals(setOf(TalosRole.OPERATOR), row.identity.roles.known)
        assertNull(row.identity.notAfter, "nothing expires, so nothing is announced")
        assertNull(row.withoutUsableEndpoint)
    }
}
