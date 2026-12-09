package io.github.johnnycube.poctos.data.talos.writes

import io.github.johnnycube.poctos.domain.testing.KotlinSource
import io.github.johnnycube.poctos.domain.testing.ShippedSources
import java.io.File
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertTrue

/**
 * The gateway's half of "only through `SendMachineWrite`" (the repository guide, product rules), checked on every Kotlin
 * file of the repository outside the tests: only [TalosMachineWrites] names a write of talos-kmp, and nothing names its
 * upgrade, that adapter included. The owner took the upgrade out (Q66, 8 December 2026), and talos-kmp keeps its call.
 * Force and the power-cycle mode are not sent either (Q68): the adapter passes the node and nothing else.
 *
 * The scan matches the names, whatever the receiver and whatever the shape: `client.reboot(…)`, an alias's
 * `talos.reboot(…)`, `it.upgrade(…)` in a `let`, a bare `shutdown(…)` in `with(client) { … }`, a reference
 * `client::reboot`. A write built around the library, from the protocol's own requests, the machine service or a gRPC
 * method path, is the domain's `theGatewaysNameOnlyTheAllowedPackages`: the gateway names none of the protocol's
 * packages and no gRPC client. The domain's `WriteGateArchitectureTest` shows that only the window makes the tickets
 * [TalosMachineWrites] takes, and that only the app's graph builds the write channel ([TalosWriteChannels]) the adapter
 * lives in (M4-5 step A2).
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

    /**
     * Q66: the library's `upgrade` is named nowhere, the write adapter included, so no code path of poctos can send one.
     * Its request and its gRPC method are in the protocol's packages, which the gateway may not name.
     */
    @Test
    fun nothingNamesTheUpgradeOfTheLibraryTheWriteAdapterIncluded() {
        assertEquals(emptyList(), upgrades(sources))
    }

    /** The breach evidence: the adapter as it was before Q66, and every other shape of an upgrade, fail the scan. */
    @Test
    fun theUpgradeScanCatchesTheAdapterAsItWasAndEveryShape() {
        val adapterBeforeQ66 = sources.getValue(WRITE_ADAPTER).replace(
            "MachineAction.Shutdown -> client.shutdown(write.node)",
            "MachineAction.Shutdown -> client.shutdown(write.node)\n" +
                "                    is MachineAction.Upgrade -> client.upgrade(write.node, action.image, timeout = UPGRADE_ANSWER_TIMEOUT)",
        )
        assertTrue(adapterBeforeQ66 != sources.getValue(WRITE_ADAPTER), "the adapter still has the line the breach goes after")
        assertEquals(1, upgrades(mapOf(WRITE_ADAPTER to adapterBeforeQ66)).size)
        val shapes = listOf(
            "suspend fun a() { client.upgrade(node, image) }",
            "suspend fun a() { with(client) { upgrade(node, image) } }",
            "val go = client::upgrade",
            "suspend fun a() = client.`upgrade`(node, image)",
        )
        shapes.forEach { assertTrue(upgrades(mapOf(WRITE_ADAPTER to it)).isNotEmpty(), it) }
    }

    /** Q68: a reboot and a shutdown go out with the library's defaults: the node, no mode, no force. */
    @Test
    fun theAdapterSendsRebootAndShutdownWithTheDefaults() {
        val calls = WRITE_CALL.findAll(code(sources.getValue(WRITE_ADAPTER))).map { it.value }.toList()
        assertEquals(listOf("client.reboot(write.node)", "client.shutdown(write.node)"), calls)
        val powerCycle = WRITE_CALL.findAll(code("suspend fun a() = client.reboot(write.node, RebootMode.POWERCYCLE)")).map { it.value }
        assertEquals(listOf("client.reboot(write.node, RebootMode.POWERCYCLE)"), powerCycle.toList())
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
            val stage = MachineStage.UPGRADING
        """.trimIndent()
        assertEquals(emptyList(), offenders(mapOf("x/src/commonMain/Fine.kt" to harmless)))
    }

    /**
     * M4-5 step A2: before anything else the adapter refuses a ticket the graph's window did not issue, then takes the
     * write once and refuses one for another cluster; then it compares the client's cluster with the ticket's
     * ([everyAdapterComparesTheClientsServerWithTheTickets]).
     */
    @Test
    fun theWriteAdapterChecksItsTicketBeforeAnything() {
        val adapter = sources.getValue(WRITE_ADAPTER)
        val send = adapter.substringAfter("override suspend fun send(ticket: WriteTicket)").lines().drop(1)
            .filter { it.isNotBlank() && !it.trimStart().startsWith("//") }
        assertEquals("if (!ticket.issuedBy(window)) return WriteResult.NotSent(NotSentReason.TICKET_REFUSED)", send[0].trim())
        assertEquals("val write = ticket.takeSend() ?: return WriteResult.NotSent(NotSentReason.TICKET_REFUSED)", send[1].trim())
        assertTrue(BOUND_TO_THE_GRAPHS_WINDOW.containsMatchIn(adapter), "the window comes from the graph, with no default")
        assertTrue("ticket.cluster != clusterId" in send[2], send[2])
        assertEquals(1, Regex("""override\s+suspend\s+fun""").findAll(adapter).count())
    }

    /**
     * M4-5 step A2 (Q13): the adapter compares the client it is about to send on with the cluster the ticket's user
     * confirmed after it took the write and before the call, and asks the ticket again right before the call.
     */
    @Test
    fun everyAdapterComparesTheClientsServerWithTheTickets() {
        val adapter = code(sources.getValue(WRITE_ADAPTER))
        val check = SERVER_CHECK.find(adapter)
        assertTrue(check != null, "the adapter compares the client's cluster with the ticket's")
        val call = WRITE_CALL.find(adapter)
        assertTrue(call != null && check.range.first < call.range.first, "before the call")
        assertTrue(adapter.indexOf("ticket.takeSend()") in 0 until check.range.first, "after the write was taken")
        val still = adapter.indexOf("ticket.stillAllowed()")
        assertTrue(still > check.range.first && still < call.range.first, "and the ticket asked again right before the call")
    }

    /**
     * Only the channel's adapter uses a ticket: no other main code of the repository outside the domain and its fakes
     * takes a ticket's write or asks a ticket anything (`issuedBy`, `stillAllowed`, `server.admits`), as in pock8s.
     */
    @Test
    fun onlyTheChannelsAdapterUsesATicket() {
        val takers = sources.filterKeys { it != WRITE_ADAPTER && !it.startsWith("domain/") && !it.startsWith("domain-testing/") }
            .flatMap { (file, text) -> TICKET_USE.findAll(code(text)).map { "$file: ${it.value}" }.toList() }
        assertEquals(emptyList(), takers)
        listOf("ticket.takeSend()", "t.claim(window)", "if (ticket.issuedBy(w)) 1", "x.stillAllowed()", "t.server.admits(e, f)")
            .plus(listOf("t.claimForTests()", "with(t) { takeSend() }", "val f = t::takeSend", "t.run { stillAllowed() }"))
            .plus(listOf("with(t.server) { admits(s, n) }", "val f = t.server::admits", "val f = WriteTicket::issuedBy"))
            .forEach { assertTrue(TICKET_USE.containsMatchIn(code(it)), it) }
    }

    private fun upgrades(files: Map<String, String>): List<String> = files.flatMap { (file, text) ->
        UPGRADE.findAll(code(text)).map { "$file: ${it.value.trim()}" }.toList()
    }

    private fun offenders(files: Map<String, String>): List<String> = files.flatMap { (file, text) ->
        WRITE.findAll(code(text)).map { "$file: ${it.value.trim()}" }.toList()
    }

    private companion object {
        const val WRITE_ADAPTER =
            "data-talos-writes/src/jvmMain/kotlin/io/github/johnnycube/poctos/data/talos/writes/TalosMachineWrites.kt"

        /**
         * The adapter's window is a constructor parameter without a default: the gateway hands in the graph's one window,
         * and nothing builds a second one on the side (review of 9 December 2026).
         */
        val BOUND_TO_THE_GRAPHS_WINDOW = Regex("""\n\s*private val window: WriteWindow,\n""")

        /**
         * The comparison of the endpoints and CA the gateway reports for the client with the ticket's confirmed cluster,
         * and the refusal that names it (A2 review L6).
         */
        val SERVER_CHECK = Regex(
            """if \(!ticket\.server\.admits\(connected\.endpoints, connected\.caFingerprint\)\) """ +
                """return WriteResult\.NotSent\(NotSentReason\.SERVER_CHANGED\)""",
        )

        /** A ticket taken or asked: what only the adapter does. The same names as pock8s's (A2 review L8). */
        val TICKET_USE = Regex(
            """(\.|::)\s*($TICKET_CALLS)\b|(?<![\w.:])($TICKET_CALLS)\s*\(|\bserver\s*(\.|::)\s*admits\b|(?<![\w.:])admits\s*\(""",
        )

        /** What a ticket answers or hands out; as a call, a bare call in a scope function, or a reference (N3). */
        const val TICKET_CALLS = "takeSend|claim|claimForTests|issuedBy|stillAllowed|sessionHolds"

        const val NAMES = "reboot|shutdown|upgrade"

        /** A member call or reference (`.name`, `::name`), or a bare call (`name(`, `name {`) as inside `with`. */
        val WRITE = Regex("""(\.|::)\s*($NAMES)\b|(?<![\w.:])($NAMES)\s*[({]""")

        /** The library's upgrade as a call or a reference, in any shape [WRITE] knows. */
        val UPGRADE = Regex("""(\.|::)\s*upgrade\b|(?<![\w.:])upgrade\s*[({]""")

        /** A whole call of the library's reboot or shutdown, with its arguments up to the first closing parenthesis. */
        val WRITE_CALL = Regex("""\bclient\.(reboot|shutdown)\([^)]*\)""")

        /**
         * The code without comments, string text, backticks and function declarations, so a KDoc or `fun reboot(…)` is no
         * call; the code inside a string's templates stays ([KotlinSource]).
         */
        fun code(source: String): String = KotlinSource.code(source)
            .replace(Regex("""\bfun\s+(<[^>]*>\s*)?([\w.]+\.)?($NAMES)\b"""), "fun declared")
    }
}
