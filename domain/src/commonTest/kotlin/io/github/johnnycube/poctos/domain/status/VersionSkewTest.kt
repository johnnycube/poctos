package io.github.johnnycube.poctos.domain.status

import io.github.johnnycube.poctos.domain.testing.Fixtures
import kotlin.test.Test
import kotlin.test.assertEquals

class VersionSkewTest {
    @Test
    fun aClusterOnOneVersionHasNoSkew() {
        val members = listOf(Fixtures.member("a", "10.0.0.1"), Fixtures.member("b", "10.0.0.2"))
        assertEquals(emptyList(), VersionSkew.of(members))
    }

    @Test
    fun differentVersionsAreNamedOldestFirstWithTheirCount() {
        val members = listOf(
            Fixtures.member("a", "10.0.0.1", version = "v1.14.7"),
            Fixtures.member("b", "10.0.0.2", version = "v1.9.2"),
            Fixtures.member("c", "10.0.0.3", version = "v1.14.7"),
            Fixtures.member("d", "10.0.0.4", version = "v1.14.10"),
        )
        assertEquals(
            listOf(VersionShare("v1.9.2", 1), VersionShare("v1.14.7", 2), VersionShare("v1.14.10", 1)),
            VersionSkew.of(members),
        )
    }

    @Test
    fun aMemberWithoutAVersionDoesNotCount() {
        val members = listOf(Fixtures.member("a", "10.0.0.1"), Fixtures.member("b", "10.0.0.2").copy(operatingSystem = ""))
        assertEquals(emptyList(), VersionSkew.of(members))
    }

    @Test
    fun theVersionComesOutOfTheOperatingSystem() {
        assertEquals("v1.14.7", VersionSkew.versionOf("Talos (v1.14.7)"))
        assertEquals("something else", VersionSkew.versionOf("something else"))
    }
}
