package io.github.johnnycube.poctos.data.talos

import io.github.johnnycube.poctos.domain.model.TalosVersion
import io.github.johnnycube.poctos.domain.testing.KotlinSource
import java.io.File
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNotNull
import kotlin.test.assertNull
import kotlin.test.assertTrue

/**
 * The live write test runs only where Talos refuses every write before it acts. The owner's rule (Q71, 8 December
 * 2026): "never reboot a real machine. At most docker Talos VMs". So every node must run in docker on Talos 1.12 or
 * newer, there is no option, environment variable or property that lifts it, and every test that takes a cluster
 * from the environment and sends a write asks [LiveWriteGuard] first and stops unless it says yes.
 */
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

    /** Q71: no test that reads the environment sends a write without the guard's yes, before its first plan or send. */
    @Test
    fun everyTestThatSendsWritesToAClusterFromTheEnvironmentAsksTheGuardFirst() {
        val repository = File("..").canonicalFile
        assertTrue(repository.resolve("settings.gradle.kts").isFile, "ran in ${File(".").absolutePath}")
        val live = testSources(repository).filterValues { readsTheEnvironment(it) && sendsWrites(it) }
        assertEquals(setOf("data-talos/src/jvmTest/kotlin/io/github/johnnycube/poctos/data/talos/LiveTalosWritesTest.kt"), live.keys)
        assertEquals(emptyList(), live.filterValues { !asksTheGuardFirst(it) }.keys.toList())
    }

    /** The scan above, on a live test that sends without asking, one that asks too late, and the guarded one. */
    @Test
    fun theRuleCatchesALiveWriteTestWithoutTheGuard() {
        val unguarded = """
            fun a() = runBlocking {
                val path = System.getenv("X")
                val send = SendMachineWrite(repository, sessions, window, log, clock, ids)
                send(cluster.id, target, MachineAction.Reboot, Confirmation.Held())
            }
        """
        val late = """
            fun a() = runBlocking {
                val path = System.getenv("X")
                val send = SendMachineWrite(repository, sessions, window, log, clock, ids)
                send(cluster.id, target, MachineAction.Reboot, Confirmation.Held())
                val refusal = LiveWriteGuard.refusal(versions)
                assumeTrue("no", refusal == null)
            }
        """
        val guarded = """
            fun a() = runBlocking {
                val path = System.getenv("X")
                val send = SendMachineWrite(repository, sessions, window, log, clock, ids)
                val refusal = LiveWriteGuard.refusal(versions)
                assumeTrue("no", refusal == null)
                send(cluster.id, target, MachineAction.Reboot, Confirmation.Held())
            }
        """
        for (text in listOf(unguarded, late, guarded)) assertTrue(readsTheEnvironment(text) && sendsWrites(text))
        assertEquals(listOf(false, false, true), listOf(unguarded, late, guarded).map(::asksTheGuardFirst))
    }

    /** The guard itself reads nothing that could lift it: no environment, no property, no file. */
    @Test
    fun theGuardHasNoWayAround() {
        val guard = File("src/jvmTest/kotlin/io/github/johnnycube/poctos/data/talos/LiveWriteGuard.kt").readText()
        val code = KotlinSource.code(guard)
        for (escape in listOf("System.", "File(", "readText")) {
            assertTrue(escape !in code, "LiveWriteGuard uses $escape")
        }
        assertTrue("container" in guard, "the guard names the docker platform")
    }

    private fun testSources(repository: File): Map<String, String> = repository.walkTopDown()
        .onEnter { it.name != "build" && !it.name.startsWith(".") }
        .filter { it.isFile && it.extension == "kt" }
        .map { it.relativeTo(repository).invariantSeparatorsPath to it }
        .filter { (path, _) -> Regex("""/src/[^/]*[Tt]est[^/]*/""").containsMatchIn(path) }
        .associate { (path, file) -> path to file.readText() }

    private fun readsTheEnvironment(text: String): Boolean = Regex("""System\.(getenv|getProperty)\b""").containsMatchIn(KotlinSource.code(text))

    private fun sendsWrites(text: String): Boolean = WRITE.containsMatchIn(KotlinSource.code(text))

    /** The guard is asked, and its yes is required, before the first write is planned or sent. */
    private fun asksTheGuardFirst(text: String): Boolean {
        val code = KotlinSource.code(text)
        val asked = Regex("""LiveWriteGuard\.refusal\(""").find(code)?.range?.first ?: return false
        val required = Regex("""assumeTrue\([^)]*refusal\s*==\s*null\s*\)""").find(code, asked)?.range?.first ?: return false
        val firstWrite = Regex("""\b(plan|send)\(""").find(code)?.range?.first ?: return true
        return required < firstWrite
    }

    private companion object {
        /** What sends or prepares a write: the gate, the port, the adapter, the library's calls. */
        val WRITE = Regex("""\b(SendMachineWrite|PlanMachineWrite|MachineWrites|TalosMachineWrites)\b|\.(reboot|shutdown)\(""")
    }
}
