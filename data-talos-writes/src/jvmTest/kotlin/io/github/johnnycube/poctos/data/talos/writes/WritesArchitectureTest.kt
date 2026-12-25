package io.github.johnnycube.poctos.data.talos.writes

import io.github.johnnycube.poctos.domain.testing.KotlinSource
import io.github.johnnycube.poctos.domain.testing.ShippedSources
import java.io.File
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertTrue

/**
 * The ticket's half of "only through `SendMachineWrite`" (CONTRIBUTING.md, "Writes and trust"), checked on every Kotlin
 * file of the repository outside the tests. Which code may write at all needs no scan: only this module
 * compiles against talos-kmp's writes artifact (`checkCompileClasspaths`, with the canary `checkWriteFence`), and in it
 * only `writerFor` builds a writer, always with a [TicketCheck] ([WriterBytecodeTest]). The upgrade, force and the
 * power-cycle mode are refused by the check before an attempt leaves ([TalosWriteChannelsTest]). The domain's
 * `WriteGateArchitectureTest` shows that only the window makes the tickets the channel takes, and that only the app's
 * graph builds the channel ([TalosWriteChannels]).
 */
class WritesArchitectureTest {
    private val repository = File("..").canonicalFile

    /** Every Kotlin file outside the build output and the tests, wherever it lies. */
    private val sources: Map<String, String> = ShippedSources.files(repository)
        .associate { it.relativeTo(repository).invariantSeparatorsPath to it.readText() }

    /**
     * Only the write channel uses a ticket: no other main code of the repository outside the domain and its fakes takes
     * a ticket's write or asks a ticket anything (`issuedBy`, `stillAllowed`, `server.admits`), as in pock8s. In the
     * channel, the adapter takes it and its [TicketCheck] asks it. The demo cluster's writes end in `DemoWrites`, which takes a
     * ticket by the same questions and has nothing to send to.
     */
    @Test
    fun onlyTheWriteChannelUsesATicket() {
        assertTrue(repository.resolve("settings.gradle.kts").isFile, "ran in ${File(".").absolutePath}")
        assertTrue(sources.size > 100, "scanned ${sources.size} files")
        assertTrue(sources.keys.any { it.startsWith("app-android/src/main/") }, "the app's sets are scanned too")
        val users = sources.filterKeys { it.startsWith(CHANNEL) }.filterValues { TICKET_USE.containsMatchIn(code(it)) }.keys
        assertEquals(setOf("${CHANNEL}TalosMachineWrites.kt", "${CHANNEL}TicketCheck.kt"), users)
        assertTrue(TICKET_USE.containsMatchIn(code(sources.getValue(DEMO))), "the demo asks the ticket")
        val takers = sources
            .filterKeys { !it.startsWith(CHANNEL) && it != DEMO && !it.startsWith("domain/") && !it.startsWith("domain-testing/") }
            .flatMap { (file, text) -> TICKET_USE.findAll(code(text)).map { "$file: ${it.value}" }.toList() }
        assertEquals(emptyList(), takers)
        listOf("ticket.takeSend()", "t.claim(window)", "if (ticket.issuedBy(w)) 1", "x.stillAllowed()", "t.server.admits(e, f)")
            .plus(listOf("t.claimForTests()", "with(t) { takeSend() }", "val f = t::takeSend", "t.run { stillAllowed() }"))
            .plus(listOf("with(t.server) { admits(s, n) }", "val f = t.server::admits", "val f = WriteTicket::issuedBy"))
            .forEach { assertTrue(TICKET_USE.containsMatchIn(code(it)), it) }
    }

    private companion object {
        const val CHANNEL = "data-talos-writes/src/jvmMain/kotlin/io/github/johnnycube/poctos/data/talos/writes/"

        const val DEMO = "data-demo/src/commonMain/kotlin/io/github/johnnycube/poctos/data/demo/DemoWrites.kt"

        /** A ticket taken or asked: what only the channel does. The same names as pock8s's. */
        val TICKET_USE = Regex(
            """(\.|::)\s*($TICKET_CALLS)\b|(?<![\w.:])($TICKET_CALLS)\s*\(|\bserver\s*(\.|::)\s*admits\b|(?<![\w.:])admits\s*\(""",
        )

        /** What a ticket answers or hands out; as a call, a bare call in a scope function, or a reference. */
        const val TICKET_CALLS = "takeSend|claim|claimForTests|issuedBy|stillAllowed|sessionHolds"

        /** The code without comments and string text; the code inside a string's templates stays ([KotlinSource]). */
        fun code(source: String): String = KotlinSource.code(source)
    }
}
