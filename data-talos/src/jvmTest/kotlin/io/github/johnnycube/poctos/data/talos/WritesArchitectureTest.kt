package io.github.johnnycube.poctos.data.talos

import io.github.johnnycube.poctos.domain.testing.KotlinSource
import io.github.johnnycube.poctos.domain.testing.ShippedSources
import java.io.File
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertTrue

/**
 * The gateway's half of "only through `SendMachineWrite`" (CONTRIBUTING.md, product rules), checked on every Kotlin file of
 * the repository outside the tests: only [TalosMachineWrites] names a write of talos-kmp.
 *
 * The scan matches the names, whatever the receiver and whatever the shape: `client.reboot(…)`, an alias's
 * `talos.reboot(…)`, `it.upgrade(…)` in a `let`, a bare `shutdown(…)` in `with(client) { … }`, a reference
 * `client::reboot`. The protocol's own requests and the machine service are forbidden too, so no code builds a write
 * around the library. The domain's `WriteGateArchitectureTest` shows that only the window makes the tickets
 * [TalosMachineWrites] takes.
 */
class WritesArchitectureTest {
    private val repository = File("..").canonicalFile
    /** Every Kotlin file outside the build output and the tests, wherever it lies (review R2-3). */
    private val sources: Map<String, String> = ShippedSources.files(repository)
        .associate { it.relativeTo(repository).invariantSeparatorsPath to it.readText() }

    @Test
    fun onlyTheWriteAdapterNamesAWriteOfTheLibrary() {
        assertTrue(repository.resolve("settings.gradle.kts").isFile, "ran in ${File(".").absolutePath}")
        assertTrue(sources.size > 100, "scanned ${sources.size} files")
        assertTrue(WRITE_ADAPTER in sources, "the adapter is at $WRITE_ADAPTER")
        assertTrue(sources.keys.any { it.startsWith("app-android/src/main/") }, "the app's sets are scanned too")
        assertEquals(emptyList(), offenders(sources.filterKeys { it != WRITE_ADAPTER }))
    }

    @Test
    fun theScanCatchesEveryShapeOfAWrite() {
        val shapes = mapOf(
            "direct" to "suspend fun a() { client.reboot(node) }",
            "alias" to "suspend fun a() { val talos = client; talos.shutdown(node) }",
            "with" to "suspend fun a() { with(client) { upgrade(node, image) } }",
            "run" to "suspend fun a() { client.run { reboot(node) } }",
            "apply with a space" to "suspend fun a() { client.apply { shutdown (node) } }",
            "let" to "suspend fun a() { client.let { it.reboot(node) } }",
            "reference" to "suspend fun a() { val go = client::reboot\n go(node) }",
            "trailing lambda" to "suspend fun a() { client.shutdown { } }",
            "request" to "fun a() = RebootRequest()",
            "upgrade request" to "import dev.talos.api.machine.UpgradeRequest\nfun a() = Unit",
            "machine service" to "fun a() = GrpcMachineServiceClient(grpc)",
            "method path" to "fun a() = \"/machine.MachineService/Reboot\".also { }",
            "template" to "suspend fun a() = \"${'$'}{client.reboot(node)}\"",
            "template in a raw string" to "suspend fun a() = \"\"\"x ${'$'}{client.let { it.upgrade(node, \"i\") }}\"\"\"",
            "backticks" to "suspend fun a() = client.`shutdown`(node)",
            "bare backticks" to "suspend fun a() = with(client) { `reboot`(node) }",
            "backticked reference" to "val go = client::`reboot`",
        )
        shapes.forEach { (shape, text) -> assertTrue(offenders(mapOf("x/src/commonMain/Sneaky.kt" to text)).isNotEmpty(), shape) }
    }

    @Test
    fun namesThatAreNoCallsAreNotWrites() {
        val harmless = """
            /** Calls client.reboot(node) in the adapter. */
            fun reboot(node: String) = Unit
            val text = "reboot(node) and ${'$'}node"
            val quote = '"'
            val reboot = "client.reboot(node)" // client.shutdown(node)
            val upgraded = MachineAction.Reboot
            val kind = MachineActionKind.UPGRADE
        """.trimIndent()
        assertEquals(emptyList(), offenders(mapOf("x/src/commonMain/Fine.kt" to harmless)))
    }

    @Test
    fun theWriteAdapterClaimsItsTicketBeforeAnything() {
        val adapter = sources.getValue(WRITE_ADAPTER)
        val send = adapter.substringAfter("override suspend fun send(ticket: WriteTicket)").lines().drop(1)
            .filter { it.isNotBlank() && !it.trimStart().startsWith("//") }
        assertTrue("ticket.claim() ?: return WriteResult.NotSent(NotSentReason.TICKET_REFUSED)" in send.first(), send.first())
        assertTrue("ticket.cluster != clusterId" in send[1], send[1])
        assertEquals(1, Regex("""override\s+suspend\s+fun""").findAll(adapter).count())
    }

    private fun offenders(files: Map<String, String>): List<String> = files.flatMap { (file, text) ->
        val raw = text.lines().filter { METHOD_PATH.containsMatchIn(it) }.map { "$file: ${it.trim()}" }
        val code = code(text)
        val writes = WRITE.findAll(code).map { "$file: ${it.value.trim()}" }
        val protocol = PROTOCOL.findAll(code).map { "$file: ${it.value}" }
        (writes + protocol).toList() + raw
    }

    private companion object {
        const val WRITE_ADAPTER = "data-talos/src/jvmMain/kotlin/io/github/johnnycube/poctos/data/talos/TalosMachineWrites.kt"

        const val NAMES = "reboot|shutdown|upgrade"

        /** A member call or reference (`.name`, `::name`), or a bare call (`name(`, `name {`) as inside `with`. */
        val WRITE = Regex("""(\.|::)\s*($NAMES)\b|(?<![\w.:])($NAMES)\s*[({]""")

        /** The protocol's write requests and the generated machine service client. */
        val PROTOCOL = Regex("""\b(Reboot|Shutdown|Upgrade)(Request|Response)\b|\bGrpcMachineServiceClient\b|\bMachineServiceClient\b""")

        /** A write's gRPC method, even in a string. */
        val METHOD_PATH = Regex("""machine\.MachineService/(Reboot|Shutdown|Upgrade)\b""")

        /**
         * The code without comments, string text, backticks and function declarations, so a KDoc or `fun reboot(…)` is no
         * call; the code inside a string's templates stays ([KotlinSource]).
         */
        fun code(source: String): String = KotlinSource.code(source)
            .replace(Regex("""\bfun\s+(<[^>]*>\s*)?([\w.]+\.)?($NAMES)\b"""), "fun declared")
    }
}
