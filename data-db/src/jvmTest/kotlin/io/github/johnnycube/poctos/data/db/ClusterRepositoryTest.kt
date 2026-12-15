package io.github.johnnycube.poctos.data.db

import app.cash.turbine.test
import io.github.johnnycube.poctos.domain.model.ClusterId
import io.github.johnnycube.poctos.domain.model.IdentitySummary
import io.github.johnnycube.poctos.domain.model.KeyAlgorithm
import io.github.johnnycube.poctos.domain.model.TalosRole
import io.github.johnnycube.poctos.domain.model.TalosRoles
import io.github.johnnycube.poctos.domain.testing.Fixtures
import kotlinx.coroutines.test.runTest
import kotlin.coroutines.EmptyCoroutineContext
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFailsWith
import kotlin.test.assertNull
import kotlin.time.Instant

class ClusterRepositoryTest {
    private val db = TestDatabase(EmptyCoroutineContext)
    private val repository = SqlClusterRepository(db.database, EmptyCoroutineContext)

    @Test
    fun `every field survives a round trip`() = runTest {
        val variants = listOf(
            Fixtures.cluster(id = "reader"),
            Fixtures.cluster(id = "admin", name = "Admin", roles = TalosRoles(setOf(TalosRole.ADMIN, TalosRole.READER))),
            Fixtures.cluster(id = "custom", name = "custom", endpoints = listOf("[fd00::1]:50000"), nodes = emptyList())
                .copy(
                    identity = IdentitySummary(TalosRoles(emptySet(), listOf("os:custom")), null, KeyAlgorithm.ECDSA),
                    addedAt = Instant.parse("2026-12-01T08:30:15.123456789Z"),
                ),
        )
        variants.forEach { repository.save(it) }
        variants.forEach { assertEquals(it, repository.find(it.id)) }
    }

    /** P2-32: trimmed on the way, a padded role would come back as the exact one, and that opens poctos's writes. */
    @Test
    fun `a role with blanks around it comes back with them`() = runTest {
        val padded = Fixtures.cluster(id = "padded", roles = TalosRoles.fromOrganizations(listOf(" os:admin", "\u0085os:operator\r")))
        repository.save(padded)
        val read = repository.find(padded.id)
        assertEquals(padded, read)
        assertEquals(listOf(" os:admin", "\u0085os:operator\r"), read?.identity?.roles?.padded)
    }

    @Test
    fun `clusters are listed by name and every change is emitted`() = runTest {
        repository.observeAll().test {
            assertEquals(emptyList(), awaitItem())
            repository.save(Fixtures.cluster(id = "b", name = "basement"))
            assertEquals(listOf("basement"), awaitItem().map { it.name })
            repository.save(Fixtures.cluster(id = "a", name = "Attic"))
            assertEquals(listOf("Attic", "basement"), awaitItem().map { it.name })
            repository.save(Fixtures.cluster(id = "a", name = "cellar"))
            assertEquals(listOf("basement", "cellar"), awaitItem().map { it.name })
            repository.remove(ClusterId("b"))
            assertEquals(listOf("cellar"), awaitItem().map { it.name })
        }
    }

    @Test
    fun `remove deletes the row and nothing else`() = runTest {
        repository.save(Fixtures.cluster(id = "a"))
        repository.save(Fixtures.cluster(id = "b"))
        repository.remove(ClusterId("a"))
        assertNull(repository.find(ClusterId("a")))
        assertEquals(1, db.rows("cluster"))
    }

    @Test
    fun `a value with a newline is refused instead of corrupting a list`() = runTest {
        assertFailsWith<IllegalArgumentException> { repository.save(Fixtures.cluster(endpoints = listOf("a\nb"))) }
        assertEquals(0, db.rows("cluster"))
    }

    @Test
    fun `an unknown key algorithm reads back as unknown`() = runTest {
        repository.save(Fixtures.cluster(id = "a"))
        db.exec("PRAGMA ignore_check_constraints = ON")
        db.exec("UPDATE cluster SET key_algorithm = 'FUTURE' WHERE id = 'a'")
        assertEquals(KeyAlgorithm.UNKNOWN, repository.find(ClusterId("a"))?.identity?.keyAlgorithm)
    }
}
