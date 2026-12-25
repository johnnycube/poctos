package io.github.johnnycube.poctos.data.demo

import app.cash.sqldelight.db.QueryResult
import app.cash.sqldelight.db.SqlCursor
import app.cash.sqldelight.db.SqlDriver
import io.github.johnnycube.poctos.data.db.JvmDatabases
import io.github.johnnycube.poctos.data.db.PoctosDatabase
import io.github.johnnycube.poctos.data.db.SqlActionLog
import io.github.johnnycube.poctos.data.db.SqlClusterRepository
import io.github.johnnycube.poctos.data.db.SqlListSortStore
import io.github.johnnycube.poctos.domain.model.ActionLogEntry
import io.github.johnnycube.poctos.domain.model.ActionOutcome
import io.github.johnnycube.poctos.domain.model.ClusterId
import io.github.johnnycube.poctos.domain.model.ListSort
import io.github.johnnycube.poctos.domain.model.MachineAction
import io.github.johnnycube.poctos.domain.model.MachineActionKind
import io.github.johnnycube.poctos.domain.model.SortedList
import io.github.johnnycube.poctos.domain.model.WriteResult
import io.github.johnnycube.poctos.domain.model.WriteTarget
import io.github.johnnycube.poctos.domain.session.DefaultClusterSessions
import io.github.johnnycube.poctos.domain.testing.FakeClusterSessionFactory
import io.github.johnnycube.poctos.domain.testing.FakeCredentialVault
import io.github.johnnycube.poctos.domain.testing.FakeLocalNetworkAccess
import io.github.johnnycube.poctos.domain.testing.FakeReauth
import io.github.johnnycube.poctos.domain.testing.Fixtures
import io.github.johnnycube.poctos.domain.testing.SequentialIds
import io.github.johnnycube.poctos.domain.testing.TestWriteAuthority
import io.github.johnnycube.poctos.domain.usecase.cluster.AddDemoCluster
import io.github.johnnycube.poctos.domain.usecase.cluster.CheckLocalNetwork
import io.github.johnnycube.poctos.domain.usecase.cluster.RemoveCluster
import io.github.johnnycube.poctos.domain.write.Confirmation
import io.github.johnnycube.poctos.domain.write.ReauthPurpose
import io.github.johnnycube.poctos.domain.write.SeenLeaving
import io.github.johnnycube.poctos.domain.write.ShownWrite
import kotlinx.coroutines.test.StandardTestDispatcher
import kotlinx.coroutines.test.runTest
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertIs

/**
 * Add the demo, sort a list, restart a machine, remove the demo: the app's own database is as it was, and so is the vault. The
 * database is the real one, in memory. For the vault's file stands [FakeCredentialVault], whose entries are compared: the real vault
 * is Android's. It is asked for nothing but the delete that every removal makes, and that writes its file only when it holds the entry.
 */
class DemoLeavesNothingBehindTest {
    /** Every row of every table of [driver] as text, so a new table counts without being named here. */
    private fun contents(driver: SqlDriver): Map<String, List<String>> {
        fun <T> all(sql: String, read: (SqlCursor) -> T): List<T> = driver.executeQuery(
            identifier = null,
            sql = sql,
            mapper = { cursor -> QueryResult.Value(buildList { while (cursor.next().value) add(read(cursor)) }) },
            parameters = 0,
        ).value
        return all("SELECT name FROM sqlite_master WHERE type = 'table' AND name NOT LIKE 'sqlite_%'") { it.getString(0)!! }
            .associateWith { table ->
                val columns = all("SELECT name FROM pragma_table_info('$table')") { it.getString(0)!! }
                all("SELECT ${columns.joinToString(" || '|' || ") { "quote($it)" }} FROM $table") { it.getString(0)!! }
            }
    }

    @Test
    fun theDatabaseAndTheVaultAreAsTheyWere() = runTest {
        val driver = JvmDatabases.inMemory()
        val database = PoctosDatabase(driver)
        val dispatcher = StandardTestDispatcher(testScheduler)
        val clock = SchedulerClock(this)
        val time = testScheduler.timeSource
        val clusters = SqlClusterRepository(database, dispatcher)
        val stored = SqlActionLog(database, dispatcher)
        val sorts = SqlListSortStore(database, dispatcher)
        val vault = FakeCredentialVault()

        // Somebody's own cluster, with a key, a sorted list and a write.
        val lab = Fixtures.cluster("lab")
        clusters.save(lab)
        vault.put(lab.vaultRef, Fixtures.identity())
        sorts.save(lab.id, SortedList.MEMBERS, ListSort("NAME", descending = true))
        stored.append(
            ActionLogEntry(
                clock.now(), "mine", lab.id, "lab", listOf("os:admin"), "10.0.0.21", "w-1",
                MachineActionKind.REBOOT, ActionOutcome.STARTED, detail = null, ca = lab.caFingerprint,
            ),
        )
        val before = contents(driver)
        val keys = vault.entries.toMap()

        val reauth = FakeReauth()
        val authority = TestWriteAuthority(time, verifier = reauth, clusters = clusters)
        val gateway = FakeClusterSessionFactory()
        val factory = DemoSessionFactory(gateway, authority.window, clock, time)
        val sessions = DefaultClusterSessions(factory, clusters, vault, CheckLocalNetwork(FakeLocalNetworkAccess()))
        val send = authority.sendMachineWrite(clusters, sessions, DemoActionLog(stored), SeenLeaving(), clock, SequentialIds("attempt-"))
        assertEquals(ClusterId.DEMO, AddDemoCluster(clusters, DemoClusterRow(), clock)().value())
        sorts.save(ClusterId.DEMO, SortedList.MEMBERS, ListSort("CPU", descending = false))
        val proof = reauth.authenticate(ReauthPurpose.OpenWriteWindow(ClusterId.DEMO)).value()
        authority.openWriteWindow(ClusterId.DEMO, proof)
        val target = DemoMachine.WORKER_1.let { WriteTarget(it.address, it.hostname, controlPlane = false) }
        val typed = Confirmation.Typed(target.hostname, ShownWrite(ClusterId.DEMO, target, MachineActionKind.REBOOT))
        assertIs<WriteResult.Accepted>(send(ClusterId.DEMO, target, MachineAction.Reboot, typed))
        assertEquals(1, contents(driver).getValue("action_log").size, "the demo's write is in no table while it is there either")
        assertEquals(2, contents(driver).getValue("cluster").size)

        RemoveCluster(clusters, vault, sessions, authority.window)(ClusterId.DEMO)
        assertEquals(before, contents(driver))
        assertEquals(keys, vault.entries)
        assertEquals(0, vault.reads)
        assertEquals(0, gateway.created.size)
    }
}
