package io.github.johnnycube.poctos.domain.usecase.cluster

import io.github.johnnycube.poctos.domain.model.ClusterId
import io.github.johnnycube.poctos.domain.testing.FakeClusterRepository
import io.github.johnnycube.poctos.domain.testing.Fixtures
import kotlinx.coroutines.test.runTest
import kotlin.test.Test
import kotlin.test.assertEquals

class UnusableEntriesTest {
    @Test
    fun namesTheStoredEntriesThatNameNoMachine() = runTest {
        val old = Fixtures.cluster(nodes = listOf("10.0.0.1", "10.0.0.2,10.0.0.3", "knöten"))
        val load = LoadUnusableEntries(FakeClusterRepository(listOf(old)))
        assertEquals(listOf("10.0.0.2,10.0.0.3", "knöten"), load(old.id))
        assertEquals(emptyList(), load(ClusterId("gone")))
    }

    /** The endpoints first, as the talosconfig has them. Without a usable one the failure of the list names the first already. */
    @Test
    fun namesTheEndpointsThatAreLeftOutBesideAUsableOne() = runTest {
        val old = Fixtures.cluster(id = "old", endpoints = listOf("10.1", "cp-1.lab", "cp..lab"), nodes = listOf("a,b"))
        val lost = Fixtures.cluster(id = "lost", endpoints = listOf("10.1"), nodes = listOf("a,b"))
        val load = LoadUnusableEntries(FakeClusterRepository(listOf(old, lost)))
        assertEquals(listOf("10.1", "cp..lab", "a,b"), load(old.id))
        assertEquals(listOf("a,b"), load(lost.id))
    }
}
