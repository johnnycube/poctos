package io.github.johnnycube.poctos.domain.usecase.cluster

import io.github.johnnycube.poctos.domain.model.ClusterId
import io.github.johnnycube.poctos.domain.model.Outcome
import io.github.johnnycube.poctos.domain.model.TalosCluster
import io.github.johnnycube.poctos.domain.model.TalosFailure
import io.github.johnnycube.poctos.domain.port.ClusterRepository
import io.github.johnnycube.poctos.domain.testing.FakeClusterRepository
import io.github.johnnycube.poctos.domain.testing.Fixtures
import io.github.johnnycube.poctos.domain.testing.TestTime
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.async
import kotlinx.coroutines.test.runCurrent
import kotlinx.coroutines.test.runTest
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertIs
import kotlin.test.assertTrue
import kotlin.time.Duration.Companion.days

class AddDemoClusterTest {
    private val time = TestTime()
    private val clusters = FakeClusterRepository(listOf(Fixtures.cluster("lab")))

    private fun add(repository: ClusterRepository = clusters) =
        AddDemoCluster(repository, { Fixtures.cluster(ClusterId.DEMO.value).copy(addedAt = it) }, time)

    @Test
    fun theDemoIsAddedBesideTheOthersWithTheTimeOfTheTap() = runTest {
        assertEquals(Outcome.Success(ClusterId.DEMO), add()())
        assertEquals(setOf("lab", "demo-cluster"), clusters.all.map { it.id.value }.toSet())
        assertEquals(time.now(), clusters.find(ClusterId.DEMO)?.addedAt)
    }

    @Test
    fun aDemoThatIsThereStaysAsItIs() = runTest {
        add()()
        val first = clusters.find(ClusterId.DEMO)
        time.advanceBy(1.days)
        assertEquals(Outcome.Success(ClusterId.DEMO), add()())
        assertEquals(first, clusters.find(ClusterId.DEMO))
    }

    @Test
    fun aRowThatIsNotStoredIsAFailureWithoutItsText() = runTest {
        val failing = object : ClusterRepository by clusters {
            override suspend fun save(cluster: TalosCluster) = throw IllegalStateException("row: ${cluster.endpoints}")
        }
        val failure = assertIs<TalosFailure.Unexpected>(assertIs<Outcome.Failure>(add(failing)()).failure)
        assertFalse("192.168" in failure.toString(), "the cause's text may quote the row")
    }

    /** A screen that is gone gets no answer, also not a failure. */
    @Test
    fun aCancelledCallerIsCancelled() = runTest {
        val waiting = object : ClusterRepository by clusters {
            override suspend fun save(cluster: TalosCluster) = CompletableDeferred<Unit>().await()
        }
        val adding = async { add(waiting)() }
        runCurrent()
        adding.cancel()
        runCurrent()
        assertTrue(adding.isCancelled)
    }

    /** The id alone says that it is the demo: a cluster of the same name, host and CA under another id is a real one. */
    @Test
    fun onlyTheIdMakesTheDemo() {
        assertTrue(ClusterId.DEMO.isDemo && ClusterId("demo-cluster").isDemo)
        listOf("demo", "Demo-cluster", "demo-cluster ", "").forEach { assertFalse(ClusterId(it).isDemo, it) }
    }
}
