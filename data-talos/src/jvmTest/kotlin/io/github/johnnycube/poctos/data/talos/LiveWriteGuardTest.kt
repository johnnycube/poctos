package io.github.johnnycube.poctos.data.talos

import io.github.johnnycube.poctos.domain.model.ClusterId
import io.github.johnnycube.poctos.domain.model.ContextCredentials
import io.github.johnnycube.poctos.domain.model.ContextPreview
import io.github.johnnycube.poctos.domain.model.SecretValue
import io.github.johnnycube.poctos.domain.model.TalosRole
import io.github.johnnycube.poctos.domain.model.TalosRoles
import io.github.johnnycube.poctos.domain.model.TalosVersion
import io.github.johnnycube.poctos.domain.model.VaultSecret
import io.github.johnnycube.poctos.domain.port.ClusterSession
import io.github.johnnycube.poctos.domain.port.ClusterSessionFactory
import io.github.johnnycube.poctos.domain.port.ClusterSessions
import io.github.johnnycube.poctos.domain.testing.FakeClusterSession
import io.github.johnnycube.poctos.domain.testing.KotlinSource
import java.io.File
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertNotNull
import kotlin.test.assertNull
import kotlin.test.assertTrue

/**
 * The live write test runs only where Talos refuses every write before it acts. The rule: never
 * reboot a real machine, at most Talos in docker. So every node must run in docker on Talos 1.12 or
 * newer, and there is no option, environment variable or property that lifts it. A live cluster comes only from
 * [LiveCluster], the one test source that reads the environment, and it hands out sessions with writes only after it
 * asked [LiveWriteGuard] on the cluster's own answers and got a yes. The one other way to a write is [LiveVmCluster]'s, to the
 * worker of two virtual machines made for the run, each write behind [VmPairGuard] (`VmPairGuardTest`); the rules for it
 * are here.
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

    /**
     * Only [LiveCluster] reads the environment, of every source of the repository but the build
     * scripts, so a test gets a live cluster from it or not at all. A scan for "reads the environment and writes" missed
     * a second function, a helper in another file and calls it did not know, and a scan of the test source sets alone
     * missed a helper in a test-support module's main set; this one asks nothing of what the test does next.
     */
    @Test
    fun onlyTheLiveClusterReadsTheEnvironment() {
        assertEquals(setOf(LIVE_CLUSTER), environmentReaders(sources(repository())))
    }

    /**
     * System properties are set by the build, but `-D` could carry a path too: only the tests listed may read them, and
     * none of those connects to a cluster.
     */
    @Test
    fun onlyKnownTestsReadSystemPropertiesAndNoneConnects() {
        val sources = sources(repository())
        assertEquals(emptySet(), propertyReaders(sources) - PROPERTY_READERS)
        assertEquals(emptyList(), PROPERTY_READERS.filter { CONNECTS.containsMatchIn(KotlinSource.code(sources.getValue(it))) })
    }

    /**
     * A talosconfig needs no environment to be read, a fixed path will do. So outside the gateway, the app and
     * [LiveCluster], only the tests listed name what imports a talosconfig or connects to a cluster, and each of them
     * works against `FakeApid` or the test PKI, or is the shrunk gateway's probe, which writes nothing.
     */
    @Test
    fun onlyTheListedTestsConnect() {
        val sources = sources(repository())
        assertEquals(CONNECTING_TESTS + CLIENT_FAKES, connectors(sources))
        // The write channel's test names the client's type for a fake of its own, and builds no real one.
        for (path in CLIENT_FAKES) {
            assertTrue(
                !Regex(
                    """\b(TalosClients|TalosSessionFactory|TalosconfigImport)\b""",
                ).containsMatchIn(KotlinSource.code(sources.getValue(path))),
                path,
            )
        }
        for (path in CONNECTING_TESTS) {
            val code = KotlinSource.code(sources.getValue(path))
            if (path == MINIFIED_PROBE) {
                assertTrue(!Regex("""\b(reboot|shutdown|upgrade)\b""").containsMatchIn(code), "$path writes")
            } else {
                assertTrue(Regex("""\b(FakeApid|TestPki)\b""").containsMatchIn(code), "$path works against no fake apid")
            }
        }
    }

    /** The helper asks the guard on the versions it read itself, and hands out sessions with writes only after its yes. */
    @Test
    fun theLiveClusterAsksTheGuardOnWhatItWillWriteTo() {
        assertEquals(emptyList(), liveClusterProblems(File("..").canonicalFile.resolve(LIVE_CLUSTER).readText()))
    }

    /** A read-only live cluster hands out reads only, and neither entry hands out what would connect another way. */
    @Test
    fun theLiveClusterHandsOutNoWayAroundTheGuard() {
        val read = LiveCluster.Read("x", TalosRoles(setOf(TalosRole.ADMIN)), emptyList(), null, FakeClusterSession(ClusterId("x")))
        assertFalse(read.api is ClusterSession, "the reads are not the session")
        val forbidden = listOf(
            ClusterSession::class.java,
            ClusterSessions::class.java,
            ClusterSessionFactory::class.java,
            ContextCredentials::class.java,
            ContextPreview::class.java,
            SecretValue::class.java,
            VaultSecret::class.java,
        )
        val types = listOf(
            LiveCluster::class.java,
            LiveCluster.Read::class.java,
            LiveCluster.Write::class.java,
            LiveCluster.Vm::class.java,
            LiveVmCluster::class.java,
            LiveVmCluster.App::class.java,
        )
        for (type in types) {
            // The compiler's synthetic accessors for lambdas cannot be called from Kotlin source.
            for (method in type.methods.filterNot { it.isSynthetic }) {
                val leak = forbidden.firstOrNull { it.isAssignableFrom(method.returnType) }
                assertNull(leak, "${type.simpleName}.${method.name} returns ${leak?.simpleName}")
            }
        }
    }

    /** poctos's own writes to a machine that carries them out: from one test, to one cluster, each through its guard. */
    @Test
    fun theOnlyWriteThatIsCarriedOutGoesThroughTheGuardOfTheTwoMachines() {
        val sources = sources(repository())
        assertEquals(emptyList(), vmWriteProblems(sources))
        val cluster = sources.getValue(LIVE_VM_CLUSTER)
        val guard = sources.getValue(VM_PAIR_GUARD)
        fun changed(path: String, from: String, to: String): Map<String, String> {
            assertTrue(from in sources.getValue(path), from)
            return sources + (path to sources.getValue(path).replace(from, to))
        }
        val ways = mapOf(
            "a session without the guard" to changed(LIVE_VM_CLUSTER, "Outcome.Success(GuardedSession(made.value))", "made"),
            "a second gateway" to
                changed(
                    LIVE_VM_CLUSTER,
                    "        private val planWrite",
                    "        val other = TalosSessionFactory(x, y)\n        private val planWrite",
                ),
            "the channel taken past the guard" to
                changed(LIVE_VM_CLUSTER, "channel = session.writes", "channel = session.writes.also { it.send(ticket) }"),
            "a session that keeps its own write port" to
                changed(LIVE_VM_CLUSTER, "override val writes = VmPairWrites(", "val guarded = VmPairWrites("),
            "another target than the confirmed one" to
                changed(LIVE_VM_CLUSTER, "ConfirmedMachine(target, action)", "ConfirmedMachine(run().worker, action)"),
            "a write of the client" to changed(LIVE_VM_CLUSTER, "answer { talos.hostname(node) }", "answer { talos.reboot(node) }"),
            "a send before the judgement" to
                changed(VM_PAIR_GUARD, "        val refusals = judge(", "        channel.send(ticket)\n        val refusals = judge("),
            "a judgement nobody heeds" to changed(VM_PAIR_GUARD, "if (refusals.isNotEmpty()) {", "if (false) {"),
            "another test that gets the machines" to
                (sources + ("data-talos/src/jvmTest/kotlin/Other.kt" to "suspend fun go() = LiveCluster.vmWrite().app(file, endpoints)")),
            "another source that makes them" to
                (sources + ("data-talos/src/jvmTest/kotlin/Other.kt" to "val c = LiveVmCluster(dir, credentials)")),
            "a guard that reads what could lift it" to (sources + (VM_PAIR_GUARD to "$guard\nval lifted = System.getProperty(\"x\")")),
            "a guard that is not asked" to (sources + (LIVE_VM_CLUSTER to cluster.replace("VmPairWrites(", "OtherWrites("))),
            "facts the cluster did not answer" to
                changed(LIVE_VM_CLUSTER, "hostname = answer { talos.hostname(node) },", "hostname = run().worker.hostname,"),
            "facts of another maker" to changed(LIVE_VM_CLUSTER, "ask = ::ask,", "ask = { run, _ -> recorded(run) },"),
            "facts from another endpoint" to
                changed(LIVE_VM_CLUSTER, "client(checkNotNull(server.endpoints), ", "client(setOf(\"127.0.0.1:${"$"}{run.port}\"), "),
            "a port that is no relay's" to
                changed(
                    LIVE_VM_CLUSTER,
                    "doors = { relays.map { it.port }.toSet() }",
                    "doors = { relays.map { it.port }.toSet() + 50000 }",
                ),
            "a relay to somewhere else" to changed(LIVE_VM_CLUSTER, "Relay(run().port)", "Relay(50000)"),
            "a relay that leaves this computer" to changed(RELAY, "Socket(\"127.0.0.1\", target)", "Socket(\"192.168.10.10\", target)"),
            "a process that is what the run file says" to
                changed(LIVE_VM_CLUSTER, "File(\"/proc/${"$"}pid/cmdline\")", "File(\"/var/tmp/${"$"}pid/cmdline\")"),
            "another run file" to changed(LIVE_VM_CLUSTER, "resolve(\"run.properties\")", "resolve(\"mine.properties\")"),
            "a talosconfig nobody judged" to
                changed(LIVE_CLUSTER, "check(problem == null) { \"not the operator of", "println(problem) ; run { \"not the operator of"),
        )
        for ((way, changed) in ways) assertTrue(vmWriteProblems(changed).isNotEmpty(), way)
    }

    /** The throwaway machine is read through this computer's loopback, with a certificate that may only read. */
    @Test
    fun theMachineOfTheVmScriptIsReadWithItsReaderAlone() {
        val endpoint = listOf("127.0.0.1:36059")
        val node = listOf("127.0.0.1")
        val reader = TalosRoles(setOf(TalosRole.READER))
        assertNull(LiveCluster.vmProblem(endpoint, node, reader))
        for (wrong in listOf(
            emptyList(),
            listOf("192.168.10.10:50000"),
            listOf("localhost:36059"),
            listOf("127.0.0.1.example.org:50000"),
            endpoint + "10.5.0.2:50000",
        )) {
            assertNotNull(LiveCluster.vmProblem(wrong, node, reader), "$wrong")
        }
        for (wrong in listOf(
            emptyList(),
            listOf("10.0.2.15"),
            node + "192.168.10.10",
        )) {
            assertNotNull(LiveCluster.vmProblem(endpoint, wrong, reader), "$wrong")
        }
        for (wrong in listOf(emptySet(), setOf(TalosRole.OPERATOR), setOf(TalosRole.READER, TalosRole.ADMIN))) {
            assertNotNull(LiveCluster.vmProblem(endpoint, node, TalosRoles(wrong)), "$wrong")
        }
        // It is asked before anything is read from the machine.
        val code = KotlinSource.code(File("..").canonicalFile.resolve(LIVE_CLUSTER).readText())
        assertTrue(
            Regex(
                """val problem = vmProblem\(context\.endpoints, context\.nodes, context\.roles\)\s*check\(problem == null\)[^}]*}\s*return Vm\(""",
            )
                .containsMatchIn(code),
        )
    }

    /** The scans above, on the shapes that got past an earlier scan, and on ways to name the environment. */
    @Test
    fun theRulesCatchTheWaysAround() {
        val elsewhere = "data-talos/src/jvmTest/kotlin/io/github/johnnycube/poctos/data/talos/"
        val shapes = mapOf(
            // (a) A second function in the guarded test that reads the environment and writes.
            "${elsewhere}LiveTalosWritesTest.kt" to """
                class LiveTalosWritesTest {
                    @Test fun guarded() = runBlocking { val live = LiveCluster.write() }
                    private suspend fun unguarded(client: TalosClient) {
                        val path = System.getenv("X").orEmpty()
                        client.reboot(path)
                    }
                }
            """,
            // (b) The environment read in a helper, the write in another file.
            "${elsewhere}ReviewProbeLiveConfig.kt" to """internal object C { val path: String get() = System.getenv("X").orEmpty() }""",
            // (c) A write the earlier scan did not know, through `with`.
            "${elsewhere}ReviewProbeWith.kt" to
                """suspend fun go(client: TalosClient) { val p = System.getenv("X"); with(client) { reboot(p) } }""",
            "${elsewhere}Imported.kt" to "import java.lang.System.getenv\nfun p() = getenv(\"X\")",
            "${elsewhere}Reference.kt" to "val read = System::getenv",
            "${elsewhere}Spelled.kt" to "val p = java.lang.System.`getenv`(\"X\")",
            "${elsewhere}Process.kt" to "val p = ProcessBuilder().environment()[\"X\"]",
        )
        // (d) The environment read in a test-support module's main set, or the debug app's, outside every test source set.
        val support = mapOf(
            "domain-testing/src/jvmMain/kotlin/io/github/johnnycube/poctos/domain/testing/ReviewProbeEnv.kt" to
                """object ReviewProbeEnv { fun path(): String = System.getenv("X").orEmpty() }""",
            "app-android/src/debug/kotlin/io/github/johnnycube/poctos/app/Debug.kt" to """val p = System.getenv("X")""",
        )
        assertEquals(shapes.keys + support.keys, environmentReaders(shapes + support))
        assertEquals(emptySet(), environmentReaders(mapOf("data-talos/build.gradle.kts" to """val p = System.getenv("X")""")))
        // (e) A talosconfig from a fixed path, no environment at all; a client handed in and written through `with`.
        val gateway = "data-talos/src/jvmMain/kotlin/io/github/johnnycube/poctos/data/talos/TalosSessions.kt"
        val connecting = mapOf(
            "${elsewhere}ReviewProbeD.kt" to """
                suspend fun viaFile() {
                    val text = File("/nonexistent/review-probe/talosconfig").readText()
                    TalosconfigImport(Clock.System, Dispatchers.IO).read(TalosconfigText(SecretValue(text)))
                }
            """,
            "${elsewhere}Handed.kt" to """suspend fun go(client: TalosClient) { with(client) { reboot("10.5.0.2") } }""",
            "${elsewhere}Factory.kt" to "val f = TalosSessionFactory(Dispatchers.IO)",
            "${elsewhere}Clients.kt" to "val c = TalosClients.create(endpoints)",
            gateway to "class TalosSessionFactory",
        )
        assertEquals(connecting.keys - gateway, connectors(connecting))
        val properties = mapOf(
            "${elsewhere}Home.kt" to """val p = File(System.getProperty("user.home"), "x")""",
            "${elsewhere}Number.kt" to """val n = Integer.getInteger("x")""",
            "${elsewhere}All.kt" to """val all = System.getProperties()""",
        )
        assertEquals(properties.keys, propertyReaders(properties))

        val helper = File("..").canonicalFile.resolve(LIVE_CLUSTER).readText()
        fun changed(from: String, to: String): String {
            assertTrue(from in helper, from)
            return helper.replace(from, to)
        }
        val ways = mapOf(
            "a guard input of its own" to
                changed("LiveWriteGuard.refusal(versions)", "LiveWriteGuard.refusal(mapOf(\"x\" to Fixtures.version()))"),
            "versions not read from the cluster" to
                changed("associateWith { (session.version(it)", "associateWith { (Outcome.Success(Fixtures.version())"),
            "no yes required" to changed("assumeTrue(\"no write sent: \$refusal\", refusal == null)", "println(refusal)"),
            "a second way in" to
                changed("    private suspend fun context(", "    fun raw() = System.getenv(\"Y\")\n\n    private suspend fun context("),
            "sessions before the yes" to changed(
                "            val refusal = LiveWriteGuard",
                "            Guarded(cluster, repository, sessions, members)\n            val refusal = LiveWriteGuard",
            ),
        )
        for ((way, text) in ways) assertTrue(liveClusterProblems(text).isNotEmpty(), way)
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

    /**
     * What is wrong with the way to a write that is carried out: one test asks for the two machines, one source makes their
     * sessions, every session's write port is [VmPairWrites], which hands a ticket on once, after its judgement said nothing;
     * and the target the guard judges is the one the send was called for.
     */
    private fun vmWriteProblems(sources: Map<String, String>): List<String> {
        val code = sources.filterKeys { !isBuildScript(it) && it != GUARD_TEST }.mapValues { KotlinSource.code(it.value) }
        val problems = mutableListOf<String>()
        fun users(of: String) = code.filterValues { Regex(of).containsMatchIn(it) }.keys
        if (users("""\bvmWrite\s*\(""") != setOf(LIVE_CLUSTER, LIVE_VM_TEST)) problems += "the machines are asked for elsewhere"
        if (users("""(?<!class )\bLiveVmCluster\s*\(""") != setOf(LIVE_CLUSTER)) problems += "the machines' cluster is made elsewhere"
        val cluster = code.getValue(LIVE_VM_CLUSTER)
        fun once(what: String, pattern: String) {
            if (Regex(pattern).findAll(cluster).count() != 1) problems += "$what other than once"
        }
        once("a gateway is built", """\bTalosSessionFactory\(""")
        once("sessions are built", """\bDefaultClusterSessions\(""")
        once("the gateway's session is used", """gateway\.create\(""")
        once("the session is handed out guarded", """is Outcome\.Success -> Outcome\.Success\(GuardedSession\(made\.value\)\)""")
        once("the write port is the guard's", """override val writes = VmPairWrites\(\s*channel = session\.writes,""")
        once("a session's write port is named", """\.writes\b(?!\.TalosWriteChannels)""")
        once("a write is sent", """\bsendWrite\(""")
        once(
            "the judged target is the sent one",
            """ConfirmedMachine\(target, action\)\)\s*\{\s*sendWrite\(ClusterId\(id\), target, action,""",
        )
        if (Regex("""\.\s*(reboot|shutdown|writer)\s*\(""").containsMatchIn(cluster)) problems += "the client writes"
        val guard = code.getValue(VM_PAIR_GUARD)
        if (Regex("""\bchannel\.send\(""").findAll(guard).count() != 1) problems += "a ticket is handed on other than once"
        val judged = """val refusals = judge\([^\n]*\)\s*if \(refusals\.isNotEmpty\(\)\) \{\s*refused \+= refusals\s*""" +
            """return WriteResult\.NotSent\([^\n]*\)\s*}\s*onLeaving\(\)\s*return channel\.send\(ticket\)"""
        if (!Regex(judged).containsMatchIn(guard)) problems += "a ticket is handed on without its judgement"
        for ((path, text) in VM_INPUTS) {
            val pinned = KotlinSource.withoutComments(text).spaced()
            if (KotlinSource.withoutComments(sources.getValue(path)).spaced().windowed(pinned.length).count { it == pinned } != 1) {
                problems += "an input of the guard is not the reviewed one: ${pinned.take(60)}"
            }
        }
        Regex("""\bSystem\s*\.|\bFile\s*\(|\breadText\b""").find(guard)?.let { problems += "the guard uses ${it.value}" }
        return problems
    }

    private fun String.spaced(): String = trim().replace(Regex("""\s+"""), " ")

    private fun repository(): File = File("..").canonicalFile.also {
        assertTrue(it.resolve("settings.gradle.kts").isFile, "ran in ${File(".").absolutePath}")
    }

    /** Every Kotlin and Java source of the repository: main, test and support sets and build scripts alike. */
    private fun sources(repository: File): Map<String, String> = repository.walkTopDown()
        .onEnter { it.name != "build" && !it.name.startsWith(".") }
        .filter { it.isFile && it.extension in setOf("kt", "kts", "java") }
        .associate { it.relativeTo(repository).invariantSeparatorsPath to it.readText() }

    /** The build scripts and build-logic: they pass the live variables on to the test JVM and read the release key's. */
    private fun isBuildScript(path: String): Boolean = path.endsWith(".gradle.kts") || path.startsWith("build-logic/")

    private fun environmentReaders(sources: Map<String, String>): Set<String> =
        sources.filter { (path, text) -> !isBuildScript(path) && ENVIRONMENT.containsMatchIn(KotlinSource.code(text)) }.keys

    private fun propertyReaders(sources: Map<String, String>): Set<String> =
        sources.filter { (path, text) -> !isBuildScript(path) && PROPERTIES.containsMatchIn(KotlinSource.code(text)) }.keys

    /** The sources that name what imports a talosconfig or connects, but for the gateway's, the app's and [LiveCluster]. */
    private fun connectors(sources: Map<String, String>): Set<String> = sources.filter { (path, text) ->
        PRODUCTION.none { path.startsWith(it) } && path != LIVE_CLUSTER && path != LIVE_VM_CLUSTER && !isBuildScript(path) &&
            CONNECTING.containsMatchIn(KotlinSource.code(text))
    }.keys

    /**
     * What is wrong with [text] as [LiveCluster]: the environment read once; the guard asked once, on `versions`, which
     * the helper reads from the cluster's own `Version` answers; its yes required before the one place that hands out
     * sessions with writes.
     */
    private fun liveClusterProblems(text: String): List<String> {
        val code = KotlinSource.code(text)
        val problems = mutableListOf<String>()
        if (ENVIRONMENT.findAll(code).count() != 1) problems += "the environment is read other than once"
        val guards = Regex("""LiveWriteGuard\.refusal\(""").findAll(code).toList()
        if (guards.size != 1) return problems + "the guard is asked other than once"
        val guard = guards.single().range.last + 1
        if (!Regex("""\s*versions\s*\)""").matchesAt(code, guard)) problems += "the guard is not asked on the versions read"
        if (!Regex(
                """\bversions\s*=\s*members\.map\s*\{\s*it\.node\s*}\s*\.distinct\(\)\s*\.associateWith\s*\{\s*\(\s*session\.version\(it\)""",
            )
                .containsMatchIn(code)
        ) {
            problems += "the versions are not the cluster's own answers"
        }
        val required = Regex("""assumeTrue\([^)]*refusal\s*==\s*null\s*\)""").find(code, guard)?.range?.first
        val handedOut = Regex("""(?<!class )\bGuarded\(""").findAll(code).toList()
        when {
            required == null -> problems += "the guard's yes is not required"
            handedOut.size != 1 -> problems += "sessions with writes are handed out other than once"
            handedOut.single().range.first < required -> problems += "sessions with writes are handed out before the yes"
        }
        if (Regex("""\bDefaultClusterSessions\(""").findAll(code).count() != 1) problems += "sessions are built other than once"
        return problems
    }

    private companion object {
        const val LIVE_CLUSTER = "data-talos/src/jvmTest/kotlin/io/github/johnnycube/poctos/data/talos/LiveCluster.kt"

        /** The two machines whose worker really reboots, their guard and the one test on them; the rules are in [vmWriteProblems]. */
        const val LIVE_VM_CLUSTER = "data-talos/src/jvmTest/kotlin/io/github/johnnycube/poctos/data/talos/LiveVmCluster.kt"
        const val VM_PAIR_GUARD = "data-talos/src/jvmTest/kotlin/io/github/johnnycube/poctos/data/talos/VmPairGuard.kt"
        const val LIVE_VM_TEST = "data-talos/src/jvmTest/kotlin/io/github/johnnycube/poctos/data/talos/LiveVmWriteTest.kt"
        const val RELAY = "data-talos/src/jvmTest/kotlin/io/github/johnnycube/poctos/data/talos/Relay.kt"

        private const val D = "$"
        private const val Q = "\"\"\""

        /**
         * What feeds [VmPairGuard], word for word: the run file, the ports of the relays and where those lead, the processes, the
         * cluster's own answers to questions asked where the ticket points, and the talosconfig's check. Each is there once. Who
         * changes one changes it here too, and asks whether the guard still judges what is there.
         */
        private val VM_INPUTS = listOf(
            LIVE_VM_CLUSTER to """
                fun run(): VmPair = VmPair.parse(directory.resolve("run.properties").readText(), directory.path)
                """,
            LIVE_VM_CLUSTER to """
                fun relay(): Relay = Relay(run().port).also { relays += it }
                """,
            LIVE_VM_CLUSTER to """
                private fun client(endpoints: Set<String>, caPem: String): TalosClient = TalosClients.create(
                    endpoints.map(TalosEndpoint::parse),
                    caPem,
                    TalosIdentity.Pem(credentials.certificatePem, credentials.privateKeyPem.reveal()),
                )
                """,
            LIVE_VM_CLUSTER to """
                private suspend fun ask(run: VmPair, server: ConfirmedServer): VmPairFacts =
                    client(checkNotNull(server.endpoints), checkNotNull(server.caPem)).use { talos ->
                        coroutineScope {
                            val members = async { answer { talos.clusterMembers(VmPairGuard.CONTROL_PLANE) } }
                            val etcd = async { answer { talos.etcdMembers(VmPairGuard.CONTROL_PLANE) } }
                            val controlPlane = async { machine(talos, VmPairGuard.CONTROL_PLANE) }
                            val worker = async { machine(talos, run.worker.address) }
                            VmPairFacts(members.await(), etcd.await(), controlPlane.await(), worker.await())
                        }
                    }
                """,
            LIVE_VM_CLUSTER to """
                private suspend fun machine(talos: TalosClient, node: String) = VmPairFacts.Machine(
                    hostname = answer { talos.hostname(node) },
                    uuid = answer {
                        val spec = talos.resource("hardware", "SystemInformations.hardware.talos.dev", "systeminformation", node).yamlSpec
                        Regex($Q(?m)^uuid: (\S+)${D}$Q).findAll(spec).singleOrNull()?.groupValues?.get(1)
                    },
                    version = answer { talos.version(node) },
                )
                """,
            LIVE_VM_CLUSTER to """
                private suspend fun <T> answer(read: suspend () -> T): T? = try {
                    read()
                } catch (_: TalosException) {
                    null
                }
                """,
            LIVE_VM_CLUSTER to """
                override val writes = VmPairWrites(
                    channel = session.writes,
                    runFile = ::run,
                    doors = { relays.map { it.port }.toSet() },
                    process = { pid ->
                        runCatching { File("/proc/${D}pid/cmdline").readText().split('\u0000').filter { it.isNotEmpty() } }.getOrNull()
                    },
                    ask = ::ask,
                    refused = refused,
                    onLeaving = { onLeaving() },
                )
                """,
            LIVE_CLUSTER to """
                suspend fun vmWrite(): LiveVmCluster {
                    var made: File? = null
                    val context = context(VM_WRITE_VARIABLE) { directory ->
                        made = directory.absoluteFile
                        directory.resolve("operator")
                    }
                    val problem = LiveVmCluster.problem(context.endpoints, context.nodes, context.roles)
                    check(problem == null) { "not the operator of two throwaway machines: ${D}problem" }
                    return LiveVmCluster(checkNotNull(made), checkNotNull(context.credentials))
                }
                """,
            RELAY to """
                Socket("127.0.0.1", target)
                """,
        )

        const val GUARD_TEST = "data-talos/src/jvmTest/kotlin/io/github/johnnycube/poctos/data/talos/LiveWriteGuardTest.kt"

        /** The tests that read the system properties the build sets for them; none connects to a cluster. */
        val PROPERTY_READERS = setOf(
            // The shrunk gateway's class path and java.home, to run it in a JVM of its own against FakeApid.
            "data-talos/src/jvmTest/kotlin/io/github/johnnycube/poctos/data/talos/MinifiedGatewayTest.kt",
            // The build's id, the modules and the folders they compile, to read the source folder reports.
            "domain/src/jvmTest/kotlin/io/github/johnnycube/poctos/domain/SourceFolderReportsTest.kt",
            // The Kotlin compiler, the class path and the snippets of the capabilityFence task, to compile the forgeries.
            "domain/src/jvmTest/kotlin/io/github/johnnycube/poctos/domain/CapabilityFenceTest.kt",
            // The build's id, the modules and their compilations, to read the write fence's reports.
            "domain/src/jvmTest/kotlin/io/github/johnnycube/poctos/domain/WriteFenceReportsTest.kt",
            // The write channel's ABI dump, which its bytecode test reads.
            "data-talos-writes/src/jvmTest/kotlin/io/github/johnnycube/poctos/data/talos/writes/WriterBytecodeTest.kt",
            // The repository root, for the bundled fonts.
            "ui-kit/src/desktopTest/kotlin/io/github/johnnycube/poctos/ui/theme/BundledGlyphsTest.kt",
            "ui-kit/src/desktopTest/kotlin/io/github/johnnycube/poctos/ui/theme/FontLicencesTest.kt",
        )

        /** Any read of the environment: `System.getenv` however it is named, imported or referenced, a process's, Gradle's. */
        val ENVIRONMENT = Regex("""\bgetenv\b|\benvironment\s*\(|\bProcessEnvironment\b|\benvironmentVariable\b""")

        val PROPERTIES = Regex("""\bgetPropert(y|ies)\b|\b(Integer|Long)\s*\.\s*get(Integer|Long)\b|\bBoolean\s*\.\s*getBoolean\b""")

        /** What imports a talosconfig or connects to a cluster: the import, the gateway's factory, the library's client. */
        val CONNECTING = Regex("""\b(TalosconfigImport|TalosSessionFactory|TalosClients?)\b""")

        /** Where the gateway and the app build sessions for real. */
        val PRODUCTION = listOf("data-talos/src/jvmMain/", "data-talos-writes/src/jvmMain/", "app-android/src/main/")

        /** The write channel's test, whose client is a fake that records its calls. */
        val CLIENT_FAKES = setOf(
            "data-talos-writes/src/jvmTest/kotlin/io/github/johnnycube/poctos/data/talos/writes/TalosWriteChannelsTest.kt",
        )

        const val MINIFIED_PROBE = "data-talos/src/jvmTest/kotlin/io/github/johnnycube/poctos/data/talos/MinifiedProbe.kt"

        /** The gateway's tests against `FakeApid` and the test PKI, and the probe of the shrunk gateway. */
        val CONNECTING_TESTS = setOf(
            "data-talos/src/jvmTest/kotlin/io/github/johnnycube/poctos/data/talos/KubernetesAddressTest.kt",
            "data-talos/src/jvmTest/kotlin/io/github/johnnycube/poctos/data/talos/TalosIdentityTest.kt",
            "data-talos/src/jvmTest/kotlin/io/github/johnnycube/poctos/data/talos/TalosLogTest.kt",
            "data-talos/src/jvmTest/kotlin/io/github/johnnycube/poctos/data/talos/TalosResourcesTest.kt",
            "data-talos/src/jvmTest/kotlin/io/github/johnnycube/poctos/data/talos/TalosSessionTest.kt",
            "data-talos/src/jvmTest/kotlin/io/github/johnnycube/poctos/data/talos/TalosWritesTest.kt",
            "data-talos/src/jvmTest/kotlin/io/github/johnnycube/poctos/data/talos/BrokenCertificatesTest.kt",
            "data-talos/src/jvmTest/kotlin/io/github/johnnycube/poctos/data/talos/TalosconfigImportTest.kt",
            MINIFIED_PROBE,
        )

        /** What connects to a cluster: the gateway's factory, the library's client, the import of a talosconfig, the sessions. */
        val CONNECTS = Regex("""\b(TalosSessionFactory|TalosClients?|TalosconfigImport|DefaultClusterSessions|LiveCluster)\b""")
    }
}
