package io.github.johnnycube.poctos.data.db

import app.cash.sqldelight.db.SqlDriver
import app.cash.turbine.test
import io.github.johnnycube.poctos.domain.model.DatabaseState
import io.github.johnnycube.poctos.domain.testing.Fixtures
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.test.runTest
import java.io.File
import java.io.IOException
import kotlin.coroutines.EmptyCoroutineContext
import kotlin.test.AfterTest
import kotlin.test.Test
import kotlin.test.assertContentEquals
import kotlin.test.assertEquals
import kotlin.test.assertFailsWith
import kotlin.test.assertFalse
import kotlin.test.assertTrue

/** The database on real files: what does not open is told and stays, and only [SqlLocalDatabase.delete] deletes. */
class SqlLocalDatabaseTest {
    private val file = File.createTempFile("poctos", ".db").also { it.delete() }
    private val errors = ArrayDeque<Throwable>()
    private var lost = false
    private var deleteFails = false

    private val files = object : DatabaseFiles {
        override fun open(): SqlDriver {
            errors.removeFirstOrNull()?.let { throw it }
            return JvmDatabases.at(file)
        }

        override fun delete() {
            if (deleteFails) throw IOException("not deleted")
            file.delete()
        }

        override fun listLost(): Boolean = lost

        override fun forgetLoss() {
            lost = false
        }

        override fun mayPass(error: Throwable): Boolean = error is IOException

        override fun softwareKeysOnly(error: Throwable): Boolean = error is SecurityException
    }

    private fun local() = SqlLocalDatabase(files, EmptyCoroutineContext)

    private fun SqlLocalDatabase.clusters() = OpenedClusterRepository(SqlClusterRepository(database, EmptyCoroutineContext), this)

    @AfterTest
    fun cleanUp() {
        file.delete()
    }

    @Test
    fun `it opens once and keeps what it held`() = runTest {
        val first = local()
        assertEquals(DatabaseState.Closed, first.state.value)
        first.open()
        first.open()
        assertEquals(DatabaseState.Open(1), first.state.value)
        first.clusters().save(Fixtures.cluster())

        val second = local()
        second.open()
        assertEquals(listOf(Fixtures.cluster()), second.clusters().observeAll().first())
    }

    @Test
    fun `software keys are told as what they are`() = runTest {
        errors += SecurityException("software")
        val local = local()
        local.open()
        assertEquals(DatabaseState.Failed(mayPass = false, softwareKeys = true), local.state.value)
    }

    @Test
    fun `an error that may pass is told, and the next try opens`() = runTest {
        errors += IOException("no answer")
        val local = local()
        local.open()
        assertEquals(DatabaseState.Failed(mayPass = true), local.state.value)
        local.open()
        assertEquals(DatabaseState.Open(1), local.state.value)
    }

    @Test
    fun `a library that does not load is a failure and no crash`() = runTest {
        errors += UnsatisfiedLinkError("sqlcipher")
        val local = local()
        local.open()
        assertEquals(DatabaseState.Failed(mayPass = false), local.state.value)
    }

    /** A wrong key reads like this too: the first page makes no sense. */
    @Test
    fun `a file that is no database is told and stays as it is, however often it is tried`() = runTest {
        val damaged = ByteArray(8192) { (it * 31).toByte() }
        file.writeBytes(damaged)
        val local = local()
        repeat(3) {
            local.open()
            assertEquals(DatabaseState.Failed(mayPass = false), local.state.value)
        }
        assertContentEquals(damaged, file.readBytes())

        local.delete()
        assertFalse(file.exists())
        assertEquals(DatabaseState.Deleted, local.state.value)
        local.open()
        assertEquals(DatabaseState.Open(1), local.state.value)
        assertEquals(emptyList(), local.clusters().observeAll().first())
    }

    /** One damaged page is enough, also one of an index: that would fail behind the first screen, as at the next import. */
    @Test
    fun `a damaged page is found while it opens, whichever it is`() = runTest {
        local().run {
            open()
            repeat(200) { clusters().save(Fixtures.cluster(id = "cluster-$it", name = "name-$it")) }
        }
        val whole = file.readBytes()
        val pages = whole.size / PAGE
        assertTrue(pages > 4)
        val missed = (0 until pages).filter { page ->
            val damaged = whole.clone().also { it.fill(-1, page * PAGE, (page + 1) * PAGE) }
            file.writeBytes(damaged)
            val local = local()
            local.open()
            assertContentEquals(damaged, file.readBytes(), "page $page")
            local.state.value != DatabaseState.Failed(mayPass = false)
        }
        assertEquals(emptyList(), missed, "of $pages pages")
    }

    /** A newer poctos wrote it, or a step of a migration fails. The old data is still there for the next version. */
    @Test
    fun `a migration that fails is told and changes nothing`() = runTest {
        JvmDatabases.at(file).run {
            execute(null, "PRAGMA user_version = 1", 0)
            close()
        }
        val before = file.readBytes()
        val local = local()
        repeat(2) {
            local.open()
            assertEquals(DatabaseState.Failed(mayPass = false), local.state.value)
        }
        assertContentEquals(before, file.readBytes())
    }

    @Test
    fun `a lost list is said until it is acknowledged`() = runTest {
        lost = true
        val local = local()
        local.open()
        assertTrue(local.listLost.value)
        local.acknowledgeLoss()
        assertFalse(local.listLost.value)
        assertFalse(lost)
    }

    /** A screen's state outlives a reset: it sees the old clusters go and the new ones come. */
    @Test
    fun `who observes the clusters follows a reset`() = runTest {
        val local = local()
        val clusters = local.clusters()
        clusters.observeAll().test {
            expectNoEvents()
            local.open()
            assertEquals(emptyList(), awaitItem())
            clusters.save(Fixtures.cluster(id = "old"))
            assertEquals(listOf("old"), awaitItem().map { it.id.value })
            local.delete()
            assertEquals(emptyList(), awaitItem())
            local.open()
            assertEquals(emptyList(), awaitItem())
            clusters.save(Fixtures.cluster(id = "new"))
            assertEquals(listOf("new"), awaitItem().map { it.id.value })
        }
    }

    @Test
    fun `a delete that fails is thrown, and what is left opens again`() = runTest {
        val local = local()
        local.open()
        local.clusters().save(Fixtures.cluster())
        deleteFails = true
        assertFailsWith<IOException> { local.delete() }
        assertEquals(DatabaseState.Closed, local.state.value)
        local.open()
        assertEquals(listOf(Fixtures.cluster()), local.clusters().observeAll().first())
    }

    private companion object {
        const val PAGE = 4096
    }
}
