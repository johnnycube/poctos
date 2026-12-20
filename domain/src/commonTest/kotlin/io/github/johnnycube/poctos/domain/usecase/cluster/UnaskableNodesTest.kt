package io.github.johnnycube.poctos.domain.usecase.cluster

import io.github.johnnycube.poctos.domain.model.ClusterId
import io.github.johnnycube.poctos.domain.testing.FakeClusterRepository
import io.github.johnnycube.poctos.domain.testing.Fixtures
import kotlinx.coroutines.test.runTest
import kotlin.test.Test
import kotlin.test.assertEquals

class UnaskableNodesTest {
    @Test
    fun namesTheStoredEntriesThatNameNoMachine() = runTest {
        val old = Fixtures.cluster(nodes = listOf("10.0.0.1", "10.0.0.2,10.0.0.3", "knöten"))
        val load = LoadUnaskableNodes(FakeClusterRepository(listOf(old)))
        assertEquals(listOf("10.0.0.2,10.0.0.3", "knöten"), load(old.id))
        assertEquals(emptyList(), load(ClusterId("gone")))
    }
}
