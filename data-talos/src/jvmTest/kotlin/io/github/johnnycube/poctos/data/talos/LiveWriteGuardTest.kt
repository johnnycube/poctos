package io.github.johnnycube.poctos.data.talos

import io.github.johnnycube.poctos.domain.model.TalosVersion
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNotNull
import kotlin.test.assertNull

/** The live write test runs only where Talos refuses every write before it acts. */
class LiveWriteGuardTest {
    private fun version(tag: String, platform: String) = TalosVersion(tag, "", "Talos", "amd64", platform)

    @Test
    fun aClusterInDockerOnARecentTalosMayBeWrittenTo() {
        val docker = mapOf("10.5.0.2" to version("v1.12.0", "container"), "10.5.0.3" to version("v2.0.1", "container"))
        assertNull(LiveWriteGuard.refusal(docker))
    }

    @Test
    fun oneRealMachineIsEnoughToRefuse() {
        val mixed = mapOf("10.5.0.2" to version("v1.14.7", "container"), "10.5.0.3" to version("v1.14.7", "metal"))
        val refusal = LiveWriteGuard.refusal(mixed)
        assertEquals(true, refusal?.contains("10.5.0.3: metal"))
        assertNotNull(LiveWriteGuard.refusal(mapOf("10.5.0.2" to version("v1.14.7", ""))))
    }

    @Test
    fun anOlderOrUnreadableReleaseRefusesAndSoDoesNoNode() {
        assertNotNull(LiveWriteGuard.refusal(mapOf("10.5.0.2" to version("v1.11.5", "container"))))
        assertNotNull(LiveWriteGuard.refusal(mapOf("10.5.0.2" to version("latest", "container"))))
        assertNotNull(LiveWriteGuard.refusal(emptyMap()))
    }
}
