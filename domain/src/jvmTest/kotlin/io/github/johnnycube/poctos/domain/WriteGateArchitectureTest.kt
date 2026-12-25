package io.github.johnnycube.poctos.domain

import io.github.johnnycube.poctos.domain.testing.KotlinSource
import io.github.johnnycube.poctos.domain.testing.ShippedSources
import java.io.File
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertTrue
import kotlin.test.fail

/**
 * The domain's half of "only through `SendMachineWrite`" (CONTRIBUTING.md, "Writes and trust"), checked on the sources.
 *
 * The guarantee is the app's one write authority: every ticket names the window that minted it, and the gateway refuses
 * a ticket of any other window (`WriteTicket.claim`; `data-talos`'s adapter holds the graph's window). The compiler keeps
 * the rest outside `domain` away as defence in depth: the constructors of tickets, open windows, the window and the write
 * use cases are private (an internal one is reachable through a type alias), `WriteWindow.open` and `ticket` are
 * internal, and the test-only factories sit behind an internal opt-in marker. [noModuleSuppressesTheVisibilityChecks]
 * and [onlyTheTestFixturesOptIntoASecondWriteAuthority] make sure no module talks the compiler out of that, Metro's
 * generated factory included. This test keeps the inside narrow, so a later use case cannot mint a ticket, open a
 * window or reach the write port on the side.
 * `data-talos` has the other half: only its write adapter calls the library's writes, and only with a ticket.
 *
 * The rules match names, not call shapes: a constructor reference (`::WriteTicket`), an alias (`val port =
 * session.writes`), a scope function (`with(session) { writes }`) or a member reference count like a call. The scan
 * reads the code as the compiler does ([KotlinSource]): the code inside a string template counts, backticks do not
 * hide a name, and the domain has no import or type aliases that could rename one. It reads every file that ships
 * ([ShippedSources]), and the build files may put no other file into main code ([noBuildFileAddsASourceFolder], and
 * [SourceFolderReportsTest] in a task of its own).
 *
 * The rules outside the domain, their names and their shapes are the same in pock8s and poctos; only the domain's own
 * (who mints, who asks), the names of its types and the lists of today's legitimate uses differ.
 */
class WriteGateArchitectureTest {
    private val module = File(".")

    /** Every Kotlin file of the module outside its tests, by its path in the domain's package (`port/Sessions.kt`). */
    private val sources: Map<String, String> = ShippedSources.files(module.canonicalFile)
        .associate { file ->
            val path = file.relativeTo(module.canonicalFile).invariantSeparatorsPath
            path.replace(DOMAIN_ROOT, "") to code(file.readText())
        }

    private fun filesMatching(pattern: Regex): Set<String> = sources.filterValues { pattern.containsMatchIn(it) }.keys

    @Test
    fun theSourcesAreThere() {
        assertTrue(sources.size > MIN_SOURCES, "ran in ${module.absolutePath}")
    }

    // The domain's own rules: who mints tickets, who asks for them, and who spends a confirmation.

    @Test
    fun onlyTheWindowMintsTickets() {
        // A call or a constructor reference; the type in a signature or an import does not count. The constructors are
        // private, so only the type's own factory calls one, and only the window calls the factories.
        val home = mapOf("WriteTicket" to "write/WriteTicket.kt", "OpenWindow" to "write/WriteWindow.kt")
        for ((type, file) in home) {
            assertEquals(setOf(file), filesMatching(mints(type)), type)
            assertEquals(setOf("write/WriteWindow.kt"), filesMatching(issues(type)), type)
        }
    }

    @Test
    fun onlyTheSendingUseCaseAsksTheWindowForATicket() {
        val windowHolders = filesMatching(Regex("""\bWriteWindow\b""")) - "write/WriteWindow.kt"
        val asking = windowHolders.filter { Regex("""\bticket\b""").containsMatchIn(sources.getValue(it)) }.toSet()
        assertEquals(setOf("usecase/write/SendMachineWrite.kt"), asking)
    }

    @Test
    fun onlyTheSendingUseCaseSpendsAConfirmation() {
        // The window spends the confirmation it minted a ticket for; the use case one it refuses for an unknown outcome.
        val spending = setOf("write/WriteDecisions.kt", "write/WriteWindow.kt", "usecase/write/SendMachineWrite.kt")
        assertEquals(spending, filesMatching(Regex("""\bspend\b""")))
    }

    // The rules both apps share.

    @Test
    fun onlyOpenWriteWindowOpensAWindow() {
        // A window holder that names `open` in any form: a call, a reference, an alias's call.
        val windowHolders = filesMatching(Regex("""\bWriteWindow\b""")) - WINDOW
        val opening = windowHolders.filter { OPENS.containsMatchIn(sources.getValue(it)) }.toSet()
        assertEquals(WINDOW_OPENERS, opening)
    }

    @Test
    fun onlyTheWriteUseCasesReachTheWritePort() {
        // `writes` is the session's write port: only the write use cases touch it.
        assertEquals(WRITE_PORT_USERS, filesMatching(WRITE_PORT))
        assertEquals(WRITE_PORT_TYPE_NAMERS, filesMatching(Regex("""\b$WRITE_PORT_TYPE\b""")))
    }

    @Test
    fun everyFunctionOfTheWritePortTakesATicket() {
        val (file, start, end) = WRITE_PORT_DECLARATION
        val port = sources[file] ?: fail("$file is gone")
        val writePort = port.substringAfter(start).substringBefore(end)
        val functions = Regex("""fun\s+\w+\(([^)]*)\)""").findAll(writePort).map { it.groupValues[1] }.toList()
        assertTrue(functions.isNotEmpty())
        functions.forEach { parameters ->
            assertTrue("WriteTicket" in parameters, "$WRITE_PORT_TYPE function without a ticket: ($parameters)")
        }
    }

    /** An alias would rename a ticket, a window or the port, and the rules above match names. The domain has none. */
    @Test
    fun theDomainRenamesNothing() {
        assertEquals(emptySet(), filesMatching(ALIAS))
    }

    /** The shapes that slipped past earlier scans: a call in a string template, a backticked name, a reference. */
    @Test
    fun theMintScanSeesEveryShape() {
        val ticket = "WriteTicket(cluster, request, false, mark, window, 0L, null)"
        listOf(
            "fun a() = \"\${$ticket}\"",
            "fun a() = `WriteTicket`(cluster, request, false, mark, window, 0L, null)",
            "val a = ::`WriteTicket`",
            "val a = ::WriteTicket",
            "fun a() = \"\"\"\n    a \${\"b \${\n        $ticket\n    } c\"} d\n\"\"\"",
            "fun a() = run { $ticket }",
        ).forEach { assertTrue(mints("WriteTicket").containsMatchIn(code(it)), it) }
        // A type in a signature, an import, a comment and plain string contents are no mint.
        listOf("fun a(t: WriteTicket) = t", "import a.WriteTicket", "// WriteTicket(a)\nval a = \"WriteTicket(a)\"")
            .forEach { assertFalse(mints("WriteTicket").containsMatchIn(code(it)), it) }
        listOf(
            "fun a() = WriteTicket.issue(cluster, write, mark, this, 0L, 1L)",
            "fun a() = WriteTicket . `issue`(cluster, write, mark, this, 0L, 1L)",
            "fun a() = WriteTicket.Companion.issue(cluster, write, mark, this, 0L, 1L)",
            "val a = WriteTicket::issue",
            "val a = WriteTicket.Companion::issue",
            "fun a() = with(WriteTicket) { issue(cluster, write, mark, this, 0L, 1L) }",
            "fun a() = WriteTicket.run { issue(cluster, write, mark, this, 0L, 1L) }",
            "val factory = WriteTicket.Companion",
            "import io.github.johnnycube.$APP.domain.write.WriteTicket.Companion.issueTicket",
            "fun a(w: WriteWindow) = with(WriteTicket) { w.issueTicket(cluster, write, mark, 0L, 1L) }",
            "val a = WriteTicket::issueTicket",
        ).forEach { assertTrue(issues("WriteTicket").containsMatchIn(code(it)), it) }
        listOf("fun issue(a: Int) = a", "fun a(t: WriteTicket) = t.claim(window)", "val p = verifier.issue(purpose)")
            .forEach { assertFalse(issues("WriteTicket").containsMatchIn(code(it)), it) }
    }

    /** A rule that needs a receiver misses a scope function's bare call. */
    @Test
    fun theOpenScanSeesEveryShape() {
        listOf(
            "fun a(window: WriteWindow) = window.open(cluster, epoch)",
            "val go = window::open",
            "fun a(window: WriteWindow) = with(window) { ::open }",
            "fun a(window: WriteWindow) = with(window) { open(cluster, epoch) }",
            "fun a(window: WriteWindow) = window.run { open(cluster, epoch) }",
            "fun a(window: WriteWindow) = window.apply { open (cluster, epoch) }",
            "fun WriteWindow.a() = open(cluster, epoch)",
            "fun a(window: WriteWindow) = window.`open`(cluster, epoch)",
            "fun a(window: WriteWindow) = \"\${window.open(cluster, epoch)}\"",
        ).forEach { assertTrue(OPENS.containsMatchIn(code(it)), it) }
        // A declaration, the sessions' own `open` and a local `val open` are not a window opened.
        listOf(
            "fun open(cluster: ClusterId) = Unit",
            "sessions.open(cluster)",
            "val go = sessions::open",
            "val open = current(cluster)",
            "suspend fun a() = sessions.open(cluster).also { window.isOpen(cluster) }",
        ).forEach { assertFalse(OPENS.containsMatchIn(code(it)), it) }
    }

    @Test
    fun theWritePortScanSeesEveryShape() {
        listOf(
            "suspend fun a(session: ClusterSession) = session.run { writes.send(ticket) }",
            "suspend fun a(session: ClusterSession) = \"\${session.writes.send(ticket)}\"",
            "fun a(session: ClusterSession) = with(session) { \"\$writes\" }",
            "fun a(session: ClusterSession) = session.`writes`",
            "val port = session.writes",
            "fun a(writes: Any) = \"\$writes\"",
        ).forEach { assertTrue(WRITE_PORT.containsMatchIn(code(it)), it) }
        listOf("override val writes = port", "/** session.writes */ val text = \"no writes\"")
            .forEach { assertFalse(WRITE_PORT.containsMatchIn(code(it)), it) }
    }

    @Test
    fun theAliasScanSeesEveryShape() {
        listOf(
            "import io.github.johnnycube.$APP.domain.WriteTicket as Pass",
            "import io.github.johnnycube.$APP.domain.WriteTicket   as   Pass",
            "typealias Pass = io.github.johnnycube.$APP.domain.WriteTicket",
            "internal typealias Pass = WriteTicket",
            "typealias/**/Pass = WriteTicket",
        ).forEach { assertTrue(ALIAS.containsMatchIn(code(it)), it) }
        listOf("import io.github.johnnycube.$APP.domain.WriteTicket", "val alias = \"typealias A = B\"")
            .forEach { assertFalse(ALIAS.containsMatchIn(code(it)), it) }
    }

    /**
     * `@Suppress("INVISIBLE_REFERENCE")` and its kin let any module call an internal constructor, a ticket's included.
     * The compiler stops them itself only when they are spelled in upper case: every Kotlin compilation raises
     * `ERROR_SUPPRESSION` to an error (root build file), and it sees through a name split over a concatenation or kept
     * in a constant, but it matches a suppressed name ignoring case and raises `ERROR_SUPPRESSION` only for the exact
     * upper-case spelling, so `@Suppress("invisible_reference")` compiles. This test refuses every
     * other spelling and matches its deny-list ignoring case. It keeps that flag in
     * place, keeps the flags that undo it or open a module to another (friend paths) out of the repository, tests and
     * build files included, and asks every `@Suppress` to name its warnings in plain literals, so a reader sees what is
     * suppressed. Every `Suppress` in the code is `@Suppress(` or `@file:Suppress(` with plain literals: the bracket
     * form `@[Suppress(…)]`, a use-site target, a qualified or a referenced `Suppress` hides its arguments from a reader,
     * and a constant built by concatenation can name an opt-in error. The compiler backs this only for
     * the visibility errors; an opt-in error stays the scan's.
     */
    @Test
    fun noModuleSuppressesTheVisibilityChecks() {
        val repository = module.canonicalFile.parentFile
        assertTrue(repository.resolve("settings.gradle.kts").isFile, "ran in ${module.absolutePath}")
        val rootBuild = repository.resolve("build.gradle.kts")
        assertTrue(ERROR_SUPPRESSION_IS_AN_ERROR in rootBuild.readText(), "the root build file must raise ERROR_SUPPRESSION")
        val self = module.canonicalFile.resolve("src/jvmTest/kotlin/io/github/johnnycube/$APP/domain/WriteGateArchitectureTest.kt")
        val offenders = ShippedSources.files(repository, setOf("kt", "kts", "properties"), tests = true)
            .filter { it != self }
            .filter { file ->
                val text = file.readText().let { if (file == rootBuild) it.replaceFirst(ERROR_SUPPRESSION_IS_AN_ERROR, "") else it }
                suppressesVisibility(text)
            }
            .map { it.relativeTo(repository).invariantSeparatorsPath }
            .toList()
        assertEquals(emptyList(), offenders)
    }

    @Test
    fun theSuppressionScanSeesEveryShape() {
        listOf(
            "@file:Suppress(\"INVISIBLE_REFERENCE\")",
            "@file:Suppress(\"INVISIBLE_\" + \"REFERENCE\", \"INVISIBLE_\" + \"MEMBER\")",
            "@file:Suppress(\"INVISIBLE\" + \"_REFERENCE\")",
            "@Suppress(\"INVI\" + \"SIBLE_MEMBER\") fun a() = Unit",
            "@Suppress(HIDE)\nconst val HIDE = \"INVIS\" + \"IBLE_REFERENCE\"",
            "@Suppress(Names.HIDDEN) fun a() = Unit",
            "@get:kotlin.Suppress(\n    \"DEPRECATION\",\n    \"\${\"INVISIBLE\"}_MEMBER\",\n)",
            "@Suppress(\"INVISIBLE_MEMBER\", \"DEPRECATION\")",
            "import kotlin.Suppress as Quiet",
            "typealias Quiet = kotlin.Suppress",
            "freeCompilerArgs.add(\"-Xfriend-paths=../domain\")",
            "freeCompilerArgs.add(\"-Xwarning-level=ERROR_SUPPRESSION:warning\")",
            "freeCompilerArgs.add(\"-Xdont-warn-on-error-suppression\")",
            "freeCompilerArgs.add(\"-Xsuppress-warning=ERROR_SUPPRESSION\")",
            // Metro's factory reaches a private constructor behind an error-level deprecation.
            "@Suppress(\"DEPRECATION_ERROR\") fun a(w: WriteWindow) = SendMachineWrite.MetroFactory.newInstance(c, s, w, l, n, k, i)",
            "@file:Suppress(\"DEPRECATION\", \"DEPRECATION_ERROR\")",
            "val f = SendMachineWrite.MetroFactory",
            "val f = SendMachineWrite . MetroFactory . Companion",
            "@Suppress(\"OPT_IN_USAGE_ERROR\") fun a(w: WriteWindow) = OpenWriteWindow.forTests(w)",
            "@Suppress(\"OPT_IN_USAGE_FUTURE_ERROR\")",
            // Every opt-in error the compiler lets a suppression open, whatever the marker.
            "@Suppress(\"OPT_IN_USAGE\")",
            "@Suppress(\"OPT_IN_OVERRIDE_ERROR\") override fun a() = Unit",
            "@Suppress(\"OPT_IN_TO_INHERITANCE_ERROR\") class A : B",
            "@file:Suppress(\"MagicNumber\", \"OPT_IN_USAGE_ERROR\")",
            // The bracket form, with a constant built by concatenation, hid a second write authority.
            "@[Suppress(QUIET)] fun a(w: WriteWindow) = WriteWindow.forTests(w)\nconst val QUIET = \"OPT_\" + \"IN_USAGE_ERROR\"",
            "@file:[Suppress(QUIET_TOO)]\nconst val QUIET_TOO = \"OPT_\" + \"IN_USAGE_ERROR\"",
            "@[Suppress(\"DEPRECATION\")]",
            "@[Deprecated(\"x\") Suppress(\"DEPRECATION\")]",
            "@get:Suppress(\"DEPRECATION\")",
            "@kotlin.Suppress(\"DEPRECATION\")",
            "val quiet = Suppress::class",
            "@Suppress (QUIET) fun a() = Unit",
            // Backticks hid the annotation from the rule on its arguments.
            "@`Suppress`(QT) fun a(w: WriteWindow) = WriteWindow.forTests(w)\nconst val QT = \"OPT_\" + \"IN_USAGE_ERROR\"",
            "@file:`Suppress`(QF)\nconst val QF = \"OPT_\" + \"IN_USAGE_ERROR\"",
            "@`Suppress`(\"DEPRECATION\")",
            "@file:`Suppress`(\"MagicNumber\")",
            "@`kotlin`.Suppress(\"DEPRECATION\")",
            "import kotlin.`Suppress` as Quiet",
            "val s = \"\${`Suppress`::class}\"",
            // The compiler matches a suppressed name ignoring case and raises ERROR_SUPPRESSION
            // only for the upper-case spelling; every other spelling compiled.
            "@file:Suppress(\"invisible_member\", \"invisible_reference\")",
            "@file:Suppress(\"Invisible_Reference\")",
            "@Suppress(\"invisible_reference\") fun a() = Unit",
            "@Suppress(\"DEPRECATION\", \"invisible_member\")",
            "@Suppress(\"opt_in_usage_error\") fun a() = Unit",
            "@Suppress(\"Opt_In_Usage_Error\") fun a() = Unit",
            "@file:Suppress(\"opt_in_usage_error\")",
            "@Suppress(\"deprecation_error\") fun a() = Unit",
            "@file:Suppress(\"MagicNumber\", \"opt_in_usage_error\")",
            "@[Suppress(\"opt_in_usage_error\")] fun a() = Unit",
            "@file:[Suppress(\"invisible_reference\")]",
            "@get:Suppress(\"opt_in_usage_error\")",
            "@Suppress(\"\u0131nv\u0131s\u0131ble_reference\") fun a() = Unit",
            "@Suppress(\"missing_dependency_class\") fun a() = Unit",
            "@Suppress(\"unchecked_cast\")",
            "@Suppress(\"Deprecation\")",
            "@Suppress(\"magicNumber\")",
            "@Suppress(\"swallowedException\")",
            "@Suppress(\"SwallowedException\", \"opt_in_usage_error\")",
            "@Suppress(\"\"\"DEPRECATION\"\"\")",
            "@Suppress(\"\\u0049NVISIBLE_REFERENCE\")",
            "freeCompilerArgs.add(\"-xwarning-level=error_suppression:warning\")",
            "val f = WriteGate.metroFactory",
        ).forEach { assertTrue(suppressesVisibility(it), it) }
        listOf(
            "@Suppress(\"DEPRECATION\")",
            "@Suppress(\"MagicNumber\", \"CyclomaticComplexMethod\",)",
            "@file:Suppress(\"MagicNumber\")",
            "@Suppress(\"SuspendFunSwallowedCancellation\")",
            "catch (@Suppress(\"SwallowedException\") e: Exception)",
            "@Suppress(\"UNCHECKED_CAST\", \"JVM_DEFAULT_IN_JVM6_TARGET\")",
            "val invisible = true",
            "enum class ChoiceError { OPT_IN_MISSING }",
            "// Suppress the warning with @[Suppress(X)]",
            "/* @`Suppress`(QT) in a comment */ val a = 1",
            "fun noModuleSuppressesTheVisibilityChecks() = Unit",
        ).forEach { assertFalse(suppressesVisibility(it), it) }
    }

    /**
     * The test-only factories of the write authority sit behind an internal opt-in marker in `domain`
     * (`SecondWriteAuthority`), and the fixture that uses them behind one in `domain-testing` (`WriteAuthorityFixture`).
     * Only a compiler flag opts in, as no other module can name an internal marker. This test keeps the flags where they
     * are: `domain-testing`'s build file for the first, the root build file, for test compilations, for the second. A
     * flag anywhere else would hand main code a second write authority, or a ticket without a permit, should
     * `domain-testing` ever come onto its classpath; build-logic keeps it out of every build of the app.
     */
    @Test
    fun onlyTheTestFixturesOptIntoASecondWriteAuthority() {
        val repository = module.canonicalFile.parentFile
        val flags = ShippedSources.files(repository, setOf("kts", "properties"), tests = true).flatMap { file ->
            file.readLines().map { it.trim() }.filter { OPT_IN.containsMatchIn(it) && it != COMPOSE_TEST_API }
                .map { "${file.relativeTo(repository).invariantSeparatorsPath}: $it" }
        }.toList()
        assertSameLines(OPT_IN_FLAGS, flags)
        val naming = ShippedSources.files(repository, setOf("kt", "kts", "properties"), tests = true)
            .filter { MARKERS.containsMatchIn(it.readText()) }
            .map { it.relativeTo(repository).invariantSeparatorsPath }
            .filterNot { path ->
                MARKER_HOMES.any { path.startsWith(it) } ||
                    path == "domain/src/jvmTest/kotlin/io/github/johnnycube/$APP/domain/WriteGateArchitectureTest.kt"
            }
            .toList()
        assertEquals(emptyList(), naming)
    }

    /**
     * The constructors of every `Confirmation`, and what fills its typed text, need the domain's internal marker
     * `ConfirmationMaker`. No source
     * outside `domain` can name it, so only a compiler flag opts in: `ui-kit`'s build file for the confirmation sheet,
     * and the root build file for the test compilations ([OPT_IN_FLAGS] pins both lines; `checkCompileClasspaths`
     * refuses the flag in any other main compilation). Inside `domain`, only the file that declares it names it, so no
     * domain code opts in with an annotation either.
     */
    @Test
    fun onlyTheConfirmationSheetsModuleOptsIntoMakingConfirmations() {
        val repository = module.canonicalFile.parentFile
        val naming = ShippedSources.files(repository, setOf("kt", "kts", "properties"), tests = true)
            .filter { CONFIRMATION_MARKER_NAMED.containsMatchIn(it.readText()) }
            .map { it.relativeTo(repository).invariantSeparatorsPath }
            .filterNot {
                it in CONFIRMATION_MARKER_HOMES ||
                    it == "domain/src/jvmTest/kotlin/io/github/johnnycube/$APP/domain/WriteGateArchitectureTest.kt"
            }
            .toSet()
        assertEquals(emptySet(), naming)
        CONFIRMATION_MARKER_HOMES.forEach { home ->
            assertTrue(CONFIRMATION_MARKER_NAMED.containsMatchIn(repository.resolve(home).readText()), "$home names the marker")
        }
    }

    @Test
    fun theOptInScanSeesEveryShape() {
        listOf(
            "compilerOptions.freeCompilerArgs.add(\"-opt-in=io.github.johnnycube.$APP.domain.write.SecondWriteAuthority\")",
            "freeCompilerArgs += listOf(\"-Xopt-in=\" + marker)",
            "compilerOptions { optIn.add(marker) }",
            "languageSettings.optIn(\"io.github.johnnycube.$APP.domain.testing.\" + \"WriteAuthorityFixture\")",
            "kotlin.compiler.OPTIN=x",
        ).forEach { assertTrue(OPT_IN.containsMatchIn(it), it) }
        listOf("val option = 1", "// a plain line").forEach { assertFalse(OPT_IN.containsMatchIn(it), it) }
    }

    /**
     * The write fence: the library's write marker is enabled only by the write channel's build file, never named
     * in a source, so no `@OptIn` anywhere can stand in for it. The root build file names it for `checkCompileClasspaths`,
     * which keeps it out of every other module's compiler arguments. The marker is a second wall; the guarantee is the
     * compile classpath.
     */
    @Test
    fun onlyTheWriteChannelNamesTheWriteMarker() {
        val repository = module.canonicalFile.parentFile
        val naming = ShippedSources.files(repository, setOf("kt", "kts", "properties"), tests = true)
            .filter { Regex("""\b$WRITE_MARKER\b""").containsMatchIn(it.readText()) }
            .map { it.relativeTo(repository).invariantSeparatorsPath }
            .filterNot {
                it in WRITE_MARKER_HOMES ||
                    it == "domain/src/jvmTest/kotlin/io/github/johnnycube/$APP/domain/WriteGateArchitectureTest.kt"
            }
            .toList()
        assertEquals(emptyList(), naming)
        assertTrue(WRITE_MARKER in repository.resolve("build.gradle.kts").readText(), "the root build file hands the marker to the check")
    }

    /**
     * The app's graph builds the gateway and the write channel, each with the graph's one write window, and nothing else
     * does: a second gateway or a second channel built with a second window would send that
     * window's tickets. Outside the modules that declare them ([GATEWAY_TYPES]), only the graph names [GATEWAY] or
     * [WRITE_CHANNEL] other than as a type: a call of its factory or constructor, a reference, the companion held as a
     * value, `?.`, an `if`, a scope function or an alias all count. The graph's
     * one line that builds each is the only such use.
     */
    @Test
    fun onlyTheGraphBuildsTheGateway() {
        val repository = module.canonicalFile.parentFile
        val building = GATEWAY_TYPES.flatMap { (type, homes) ->
            mainSources(repository, except = homes).flatMap { file ->
                val text = valueView(file.readText())
                lines(text, usedAsValue(text, type)).map { "${file.relativeTo(repository).invariantSeparatorsPath}: $it" }
            }.toList()
        }
        assertSameLines(GATEWAY_BUILDERS, building)
    }

    /**
     * The demo cluster is no weaker way to write: no step between the screen and the end of a write knows that it is the demo. Read are
     * the domain's writes, the confirmation sheet, the view model behind the write screens, and the module with the vault and the
     * prompt, which makes the proof for a window. What is said of the demo, a screen says; what happens to a write there,
     * `DemoWrites` decides, behind the ticket.
     */
    @Test
    fun noStepOfAWriteKnowsTheDemo() {
        val steps = sources.filterKeys { it.startsWith("write/") || it.startsWith("usecase/write/") }
        assertTrue(steps.size > 10, "scanned ${steps.keys}")
        val repository = module.canonicalFile.parentFile
        val prompt = repository.resolve(REAUTHENTICATION).walkTopDown().filter { it.extension == "kt" }.toList()
        assertTrue(prompt.any { "ReauthProofVerifier" in it.readText() }, "scanned $prompt")
        val outside = (listOf(CONFIRMATION_SHEET, WRITE_VIEW_MODEL).map(repository::resolve) + prompt)
            .associate { it.relativeTo(repository).invariantSeparatorsPath to code(it.readText()) }
        assertEquals(emptySet(), (steps + outside).filterValues(DEMO::containsMatchIn).keys)
        listOf("if (cluster.isDemo) return", "ClusterId.DEMO", "demo", "isDemoCluster(id)")
            .forEach { assertTrue(DEMO.containsMatchIn(it), it) }
    }

    @Test
    fun theGatewayScanSeesEveryShape() {
        fun built(source: String): Boolean = valueView(source).let { code -> GATEWAY_TYPES.keys.any { usedAsValue(code, it).any() } }
        listOf(
            "val g = $GATEWAY.$GATEWAY_FACTORY(ports, keys, guard)",
            "val g = $GATEWAY . Companion . $GATEWAY_FACTORY(ports, keys, guard)",
            "val make = $GATEWAY::$GATEWAY_FACTORY",
            "val make = ::$GATEWAY",
            "val g = $GATEWAY(context, guard)",
            "val g = with($GATEWAY) { $GATEWAY_FACTORY(ports, keys, guard) }",
            "val g = $GATEWAY.run { $GATEWAY_FACTORY(ports, keys, guard) }",
            "import io.github.johnnycube.$APP.data.$GATEWAY as G",
            "typealias G = io.github.johnnycube.$APP.data.$GATEWAY",
            "val g = \"\${$GATEWAY.$GATEWAY_FACTORY(ports, keys, guard)}\"",
            // The companion held as a value, then called.
            "private val factory = $GATEWAY\nfun a() = factory.$GATEWAY_FACTORY(ports, keys, guard)",
            "val factories = listOf($GATEWAY, other)",
            "fun a() = use($GATEWAY)",
            "fun a(): Any {\n    return $GATEWAY\n}",
            "val pick = { $GATEWAY }",
            // A safe call, an `if` and a scope function before the factory.
            "val g = $GATEWAY?.$GATEWAY_FACTORY(ports, keys, guard)",
            "val pick = if (true) $GATEWAY else $GATEWAY\nfun a() = pick.$GATEWAY_FACTORY(ports, keys, guard)",
            "val g = $GATEWAY.takeIf { true }!!.$GATEWAY_FACTORY(ports, keys, guard)",
            "val g = x ?: $GATEWAY",
            "when (x) { $GATEWAY -> Unit }",
            "val c: $GATEWAY.Companion = TODO()",
            "val k = $GATEWAY::class",
            "import io.github.johnnycube.$APP.data.$GATEWAY.Companion",
            "val g = io.github.johnnycube.$APP.data.$GATEWAY.$GATEWAY_FACTORY(ports, keys, guard)",
            "val g = $GATEWAY\n    .$GATEWAY_FACTORY(ports, keys, guard)",
            // A comparison before the companion is no type argument list, and a
            // backticked infix function named like a type keyword is a call.
            "val g = Pair(1 < 2, $GATEWAY).second.$GATEWAY_FACTORY(ports, keys, guard)",
            "val g = listOf(1 <$GATEWAY)",
            "infix fun Any.`as`(x: Any) = x\nval g = 1 `as` $GATEWAY",
            "infix fun Any.`is`(x: Any) = x\nval g = 1 `is` $GATEWAY",
            "infix fun Any.`as?`(x: Any) = x\nval g = 1 `as?` $GATEWAY",
            // A capitalised name before the comparison, a backticked name that only contains a keyword, and
            // a comparison chain whose operands read like types.
            "val g = Pair(Int.MAX_VALUE < 2, $GATEWAY).second.$GATEWAY_FACTORY(ports, keys, guard)",
            "infix fun Any.`-as`(x: Any) = x\nval g = 1 `-as` $GATEWAY",
            "infix fun Any.`as x`(x: Any) = x\nval g = 1 `as x` $GATEWAY",
            "val g = listOf(Int.MAX_VALUE < Int.MIN_VALUE, $GATEWAY, Int.MIN_VALUE > Int.MAX_VALUE)",
            "fun a(A: Int, B: Int) = listOf(A < B, $GATEWAY, B > A)",
            "val g = `$GATEWAY`.$GATEWAY_FACTORY(ports, keys, guard)",
            // A backtick in a string or a character literal opens no name.
            "val g = Pair(\"`\", $GATEWAY).second.$GATEWAY_FACTORY(ports, keys, guard).also { \"`\" }",
            "val g = Pair('`', $GATEWAY).second.$GATEWAY_FACTORY(ports, keys, guard).also { '`' }",
            "val g = Pair(\"\"\"`\"\"\", $GATEWAY).second.$GATEWAY_FACTORY(ports, keys, guard).also { \"`\" }",
            "val g = Pair(\"`\", $WRITE_CHANNEL).second.forTests(g).also { \"`\" }",
            "val g = Pair('`', $WRITE_CHANNEL).second.forTests(g).also { '`' }",
        ).forEach { assertTrue(built(it), it) }
        listOf(
            "fun a(gateway: $GATEWAY) = gateway.sessionFactory",
            "import io.github.johnnycube.$APP.data.$GATEWAY",
            "val $GATEWAY_FACTORY = 1",
            "val g: $GATEWAY = graph.gateway",
            "fun a(g: $GATEWAY, x: Int) = g",
            "val gs: List<$GATEWAY> = emptyList()",
            "fun a(): $GATEWAY? = null",
            "fun a(x: Any) = if (x is $GATEWAY) 1 else if (x !is $GATEWAY) 2 else 3",
            "val g = x as? $GATEWAY",
            "val m: Map<String, $GATEWAY> = emptyMap()",
            "val f: (Int) -> List<$GATEWAY> = { emptyList() }",
            "fun a(g: io.github.johnnycube.$APP.data.$GATEWAY) = g",
            "class A(private val gateway: $GATEWAY)",
            "fun provide$GATEWAY() = Unit",
        ).forEach { assertFalse(built(it), it) }
    }

    /**
     * Raw HTTP or gRPC around the library: a gateway holds the credentials and has an HTTP stack on its
     * classpath, so it could build a write the library never sees. Its main code names only the packages and classes
     * of [GATEWAY_NAMES], by import or fully qualified: the app's domain and its own package, the library's packages,
     * Kotlin's, coroutines and serialization, and a few classes one by one. A request API (Ktor's `request`, OkHttp, a
     * gRPC or Wire client) is none of them. Names of the Java platform are left to [mainCodeUsesOnlyTheAllowedJavaClasses],
     * which allows no HTTP client of the JDK. This replaces the gateway's earlier rule on raw Ktor requests and the
     * protocol rules; an entry no longer used leaves the list.
     */
    @Test
    fun theGatewaysNameOnlyTheAllowedPackages() {
        val repository = module.canonicalFile.parentFile
        val scanned = mainSources(repository, except = emptySet()).filter {
            it.relativeTo(repository).invariantSeparatorsPath.substringBefore('/') in
                GATEWAY_MODULES
        }.toList()
        assertTrue(scanned.size > 2, "scanned ${scanned.size} files of the gateways")
        val named = scanned.flatMap { file ->
            gatewayNames(code(file.readText())).map {
                it to
                    file.relativeTo(repository).invariantSeparatorsPath
            }
        }
            .groupBy({ it.first }, { it.second })
        assertEquals(emptyMap(), named.filterKeys { !allowedInGateway(it) }, "names outside the gateways' list")
        assertEquals(emptyList(), GATEWAY_NAMES.filter { entry -> named.keys.none { allowedBy(entry, it) } }, "allowed, but no longer used")
    }

    @Test
    fun theGatewayNameScanSeesEveryShape() {
        listOf(
            "import io.ktor.client.request.post" to "io.ktor.client.request.post",
            "suspend fun a() = io.ktor.client.request.post(url)" to "io.ktor.client.request.post",
            "val r = io . ktor . client . request . HttpRequestBuilder()" to "io.ktor.client.request.HttpRequestBuilder",
            "import io.ktor.client.*" to "io.ktor.client.*",
            "import io.ktor.client.HttpClient as Http" to "io.ktor.client.HttpClient",
            "import io.ktor.http.HttpMethod" to "io.ktor.http.HttpMethod",
            "val c = okhttp3.OkHttpClient()" to "okhttp3.OkHttpClient",
            "import okhttp3.Request" to "okhttp3.Request",
            "import com.squareup.wire.GrpcClient" to "com.squareup.wire.GrpcClient",
            "import io.grpc.ManagedChannel" to "io.grpc.ManagedChannel",
            "val s = \"\${okhttp3.Request.Builder()}\"" to "okhttp3.Request",
            "import io.github.johnnycube.kubekmp.writes.KubeWriter" to "io.github.johnnycube.kubekmp.writes.KubeWriter",
            "import io.github.johnnycube.taloskmp.api.machine.RebootRequest" to "io.github.johnnycube.taloskmp.api.machine.RebootRequest",
            // Talos's protocol around the library: its requests and its generated machine service client.
            "import dev.talos.api.machine.UpgradeRequest" to "dev.talos.api.machine.UpgradeRequest",
            "fun a() = dev.talos.api.machine.GrpcMachineServiceClient(grpc)" to "dev.talos.api.machine.GrpcMachineServiceClient",
            "import com.squareup.wire.GrpcCall" to "com.squareup.wire.GrpcCall",
            "import org.bouncycastle.jsse.provider.BouncyCastleJsseProvider" to "org.bouncycastle.jsse.provider.BouncyCastleJsseProvider",
        ).forEach { (shape, name) ->
            assertEquals(setOf(name), gatewayNames(code(shape)), shape)
            assertFalse(allowedInGateway(name), name)
        }
        // The JDK's own HTTP client is the Java class list's: it allows none.
        assertEquals(emptySet(), gatewayNames(code("import java.net.http.HttpClient")))
        assertFalse("java.net.http.HttpClient" in ALLOWED_JAVA || "java.net.HttpURLConnection" in ALLOWED_JAVA)
        // A receiver, a string, a comment and a name without a package name nothing.
        listOf("client.list(pods)", "val s = \"io.ktor.client.request.post\"", "// okhttp3.OkHttpClient()", "val io = 1", "x.io.ktor")
            .forEach { assertEquals(emptySet(), gatewayNames(code(it)), it) }
    }

    /**
     * No main code outside the gateways names a request API, by import or fully qualified: OkHttp, Wire,
     * gRPC, Talos's protocol, Ktor's request builders and the JDK's HTTP clients. Outside the gateways nothing holds a
     * cluster's credentials, and the module rule keeps the client libraries away, but a library could still bring one of
     * them along; the gateways have their own, stricter list ([theGatewaysNameOnlyTheAllowedPackages]).
     */
    @Test
    fun noOtherMainCodeNamesARequestApi() {
        val repository = module.canonicalFile.parentFile
        val naming = mainSources(repository, except = GATEWAY_MODULES).flatMap { file ->
            requestApis(code(file.readText())).map { "${file.relativeTo(repository).invariantSeparatorsPath}: $it" }
        }.toList()
        assertEquals(emptyList(), naming)
    }

    @Test
    fun theRequestApiScanSeesEveryShape() {
        listOf(
            "import okhttp3.OkHttpClient" to "okhttp3.OkHttpClient",
            "val c = okhttp3.Request.Builder()" to "okhttp3.Request",
            "import com.squareup.wire.GrpcClient" to "com.squareup.wire.GrpcClient",
            "import io.grpc.ManagedChannel" to "io.grpc.ManagedChannel",
            "import dev.talos.api.machine.RebootRequest" to "dev.talos.api.machine.RebootRequest",
            "suspend fun a() = io.ktor.client.request.post(url)" to "io.ktor.client.request.post",
            "import io.ktor.client.request.*" to "io.ktor.client.request.*",
            "import java.net.http.HttpClient" to "java.net.http.HttpClient",
            "val c = java.net.HttpURLConnection::class" to "java.net.HttpURLConnection",
        ).forEach { (shape, name) -> assertEquals(listOf(name), requestApis(code(shape)), shape) }
        listOf("import io.ktor.client.engine.HttpClientEngine", "val s = \"okhttp3.OkHttpClient\"", "import kotlinx.coroutines.flow.Flow")
            .forEach { assertEquals(emptyList(), requestApis(code(it)), it) }
    }

    /**
     * What Kotlin imports by default from `java.lang` needs no import, so the Java class list does not see it: a
     * process (`ProcessBuilder`, `Runtime`), a thread of its own, the stack walker that hands out classes, a module
     * layer, or native code loaded by name. Kotlin's own `thread {}`, `timer` and `fixedRateTimer` start a thread too,
     * and the allowed `kotlin.` package does not tell them apart, so `kotlin.concurrent`'s are named here. No main code
     * names them, but the uses listed in [JAVA_LANG_USES].
     */
    @Test
    fun noMainCodeStartsAProcessAThreadOrNativeCode() {
        val repository = module.canonicalFile.parentFile
        val found = mainSources(repository, except = emptySet()).flatMap { file ->
            linesMatching(code(file.readText()), JAVA_LANG).map { "${file.relativeTo(repository).invariantSeparatorsPath}: $it" }
        }.toList()
        assertSameLines(JAVA_LANG_USES, found)
    }

    @Test
    fun theJavaLangScanSeesEveryShape() {
        listOf(
            "val p = ProcessBuilder(\"kubectl\", \"delete\", \"pod\", name).start()",
            "Runtime.getRuntime().exec(arrayOf(\"sh\"))",
            "val r = Runtime::getRuntime",
            "Thread { send() }.start()",
            "val t = Thread.ofVirtual()",
            "val h = ProcessHandle.current()",
            "fun a(p: Process) = p.waitFor()",
            "System.load(path)",
            "System . loadLibrary(name)",
            "val l = System::loadLibrary",
            "val w = StackWalker.getInstance()",
            "val m = ModuleLayer.boot()",
            "val g = ThreadGroup(\"x\")",
            "import kotlin.concurrent.thread",
            "fun a() = kotlin.concurrent.thread { send() }",
            "import kotlin.concurrent.fixedRateTimer",
            "import kotlin.concurrent.timer as every",
            "import kotlin.concurrent.*",
        ).forEach { assertTrue(JAVA_LANG.containsMatchIn(code(it)), it) }
        listOf("val s = \"ProcessBuilder\"", "// Thread-safe", "val threads = 2", "fun processed() = Unit", "System.currentTimeMillis()")
            .forEach { assertFalse(JAVA_LANG.containsMatchIn(code(it)), it) }
    }

    /**
     * What the user did is a `Confirmation`, and only the design system's confirmation sheet makes one, from the name
     * the user typed or (pock8s) the diff the user accepted. A feature passes it on; a feature that built a confirmation
     * itself would skip the typing.
     *
     * The compiler keeps the constructors to `ui-kit` (an internal opt-in marker that only its build file and
     * the tests enable; [onlyTheConfirmationSheetsModuleOptsIntoMakingConfirmations]). The compiler sees modules, not
     * files, and the domain's own sources can name the marker. So this scan reads all main code, the domain and the sheet's own
     * file too, and pins the one place: the button that confirms.
     */
    @Test
    fun onlyTheConfirmationSheetOfTheDesignSystemMakesConfirmations() {
        val repository = module.canonicalFile.parentFile
        assertEquals(
            listOf("$CONFIRMATION_SHEET: onClick = { onConfirm(Confirmation.Typed(text, plan.shown, plan.previousUnknown?.attempt)) },"),
            linesWith(CONFIRMATION_MADE, mainSources(repository, except = emptySet()), repository),
        )
    }

    /**
     * The same for the name the user types. Over all main code `type` is declared once and called once, by the sheet's field with
     * what its `onValueChange` got, and nothing else in the sheet sets the text of the field, which starts as what was typed.
     * Inside `TypedText` only `type` keeps a text. Calls and references of anything named `type` count, whatever they are of.
     */
    @Test
    fun onlyTheConfirmationSheetsFieldFillsTheTypedText() {
        val repository = module.canonicalFile.parentFile
        assertEquals(
            listOf(
                "$CONFIRMATION_DOMAIN: fun type(sheet: ShownWrite, text: String) {",
                "$CONFIRMATION_SHEET: typed.type(plan.shown, it.text)",
            ),
            linesWith(TYPED_TEXT_FILLED, mainSources(repository, except = emptySet()), repository),
        )
        assertEquals(
            listOf("private class Kept(val sheet: ShownWrite, val text: String)", "kept.value = Kept(sheet, text)"),
            linesWith(Regex("""\bKept\s*\("""), repository.resolve(CONFIRMATION_DOMAIN)),
        )
        val sheet = repository.resolve(CONFIRMATION_SHEET)
        assertEquals(listOf("val text = field.text", "field = it"), linesWith(Regex("""\b(text|field)\s*=(?!=)"""), sheet))
        val flat = code(sheet.readText()).replace(Regex("""\s+"""), " ")
        listOf(
            "var field by rememberSaveable(stateSaver = cursorSaver(typed.of(plan.shown))) { " +
                "mutableStateOf(cursorAtEnd(typed.of(plan.shown))) } val text = field.text",
            "value = field, onValueChange = { field = it typed.type(plan.shown, it.text) },",
        ).forEach { assertTrue(it in flat, it) }
        // What gives the field its first text passes on what it got, and saves no text.
        val start = code(repository.resolve(CURSOR_SAVER).readText()).replace(Regex("""\s+"""), " ")
        listOf(
            "save = { listOf(it.selection.start, it.selection.end) }, " +
                "restore = { (start, end) -> TextFieldValue(text, TextRange(start, end)) }, )",
            "fun cursorAtEnd(text: String): TextFieldValue = TextFieldValue(text, TextRange(text.length))",
        ).forEach { assertTrue(it in start, it) }
        listOf("t.type(s, name)", "t?.type (s, name)", "with(t) { type(s, name) }", "t::type", "TypedText::type", "t.`type`(s, name)")
            .forEach { assertTrue(TYPED_TEXT_FILLED.containsMatchIn(code(it)), it) }
        listOf("PoctosTheme.type.code", "val type = 1", "t.of(s)", "// t.type(s, name)")
            .forEach { assertFalse(TYPED_TEXT_FILLED.containsMatchIn(code(it)), it) }
    }

    /**
     * The domain can name its internal marker, so nothing but this keeps its sources from opting in. They name it three times:
     * the declaration, the constructor of the one kind, and `TypedText.type`. So no `@OptIn` of it stands in main code, nor
     * a function that carries the marker on.
     */
    @Test
    fun noMainCodeOptsIntoMakingConfirmations() {
        val repository = module.canonicalFile.parentFile
        val marker = Regex("""\bConfirmationMaker\b""")
        assertEquals(
            listOf(
                "$CONFIRMATION_DOMAIN: internal annotation class ConfirmationMaker",
                "$CONFIRMATION_DOMAIN: class Typed @ConfirmationMaker constructor(",
                "$CONFIRMATION_DOMAIN: @ConfirmationMaker",
            ),
            linesWith(marker, mainSources(repository, except = emptySet()), repository),
        )
        val flat = code(repository.resolve(CONFIRMATION_DOMAIN).readText()).replace(Regex("""\s+"""), " ")
        assertTrue("@ConfirmationMaker fun type(sheet: ShownWrite, text: String) {" in flat)
    }

    /** The line of every match of [what] in the code of [files], with the file it is in. */
    private fun linesWith(what: Regex, files: Sequence<File>, repository: File): List<String> =
        files.sortedBy { it.path }.flatMap { file ->
            linesWith(what, file).map { "${file.relativeTo(repository).invariantSeparatorsPath}: $it" }
        }.toList()

    private fun linesWith(what: Regex, file: File): List<String> = code(file.readText()).let { code ->
        what.findAll(code).map { match ->
            val end = code.indexOf('\n', match.range.first).let { if (it < 0) code.length else it }
            code.substring(code.lastIndexOf('\n', match.range.first) + 1, end).trim()
        }.toList()
    }

    @Test
    fun theConfirmationScanSeesEveryShape() {
        val made = CONFIRMATIONS.split('|').first()
        listOf(
            "fun a() = Confirmation.$made()",
            "fun a() = Confirmation.`$made`()",
            "fun a() = \"\${confirm(Confirmation.$made())}\"",
            "val make = Confirmation::$made",
            "import io.github.johnnycube.$APP.domain.Confirmation.$made",
            "import io.github.johnnycube.$APP.domain.Confirmation as Ok\nfun a() = Unit",
            "fun a() = Ok.$made()",
            "fun a() = with(Confirmation) { $made() }",
            "fun a() = Confirmation.run { $made() }",
            "typealias Answer = io.github.johnnycube.$APP.domain.Confirmation",
            "typealias/**/K = Confirmation",
            "fun a() = \"\${io.github.johnnycube.$APP.domain.Confirmation.$made()}\"",
        ).forEach { assertTrue(CONFIRMATION_MADE.containsMatchIn(code(it)), it) }
        CONFIRMATIONS.split('|').forEach { name -> assertTrue(CONFIRMATION_MADE.containsMatchIn(code("val a = Confirmation.$name")), name) }
        listOf("/** Confirmation.$made() */\nfun a(c: Confirmation) = \"$made(\"", "fun a(c: Confirmation) = onConfirm(c)")
            .forEach { assertFalse(CONFIRMATION_MADE.containsMatchIn(code(it)), it) }
    }

    /**
     * An `expect` class whose `actual` is a type alias of a kind of confirmation makes one without the marker: common
     * code calls the expected constructor, which carries no opt-in, and the alias's target is checked only where it is
     * declared (`expect class Held(held: Boolean)` and `actual typealias Held = Confirmation.Held`
     * compiled in a feature, with no suppression). The same would hold for any other opt-in on a constructor. Main
     * code outside `domain` declares nothing `expect` or `actual` but the declarations of [PLATFORM_DECLARATIONS]. The
     * scan looks for the modifier itself, not for the declaration after it: a list of what may stand in between missed
     * annotations with nested arguments and the `@[…]` form, so whatever follows the
     * modifier, other modifiers in any order, annotations, line breaks, the modifier is found ([platformDeclarations]).
     */
    @Test
    fun noMainCodeOutsideTheDomainAliasesAnExpectedClass() {
        val repository = module.canonicalFile.parentFile
        val found = mainSources(repository, except = setOf("domain"))
            .flatMap { file ->
                val path = file.relativeTo(repository).invariantSeparatorsPath
                platformDeclarations(code(file.readText())).map { "$path: $it" }
            }
            .toList()
        assertEquals(PLATFORM_DECLARATIONS.sorted(), found.sorted())
    }

    @Test
    fun theExpectedClassScanSeesEveryShape() {
        mapOf(
            "expect class Held(held: Boolean)" to "expect class Held",
            "internal expect class Held" to "expect class Held",
            "expect  open class Held" to "expect class Held",
            "expect abstract class Held" to "expect class Held",
            "expect value class Held(val held: Boolean)" to "expect class Held",
            "expect interface Held" to "expect interface Held",
            "expect sealed interface Held" to "expect interface Held",
            "expect fun interface Held" to "expect interface Held",
            "expect object Held" to "expect object Held",
            "expect enum class Held" to "expect class Held",
            "expect annotation class Held" to "expect class Held",
            "expect /* x */ class Held" to "expect class Held",
            "expect\nclass Held" to "expect class Held",
            "actual typealias Held = Confirmation.Sheet" to "actual typealias Held",
            "public actual typealias Held = Confirmation.Sheet" to "actual typealias Held",
            "actual internal typealias Held = Confirmation.Sheet" to "actual typealias Held",
            "actual @Deprecated(\"x\") typealias Held = Confirmation.Sheet" to "actual typealias Held",
            "actual\ntypealias Held = Confirmation.Sheet" to "actual typealias Held",
            "actual typealias `Held` = Confirmation.Sheet" to "actual typealias Held",
            // Annotations with nested arguments and the bracket form, before or after the modifier.
            "expect @Deprecated(\"x\", ReplaceWith(\"y\")) class HeldC(held: Boolean)" to "expect class HeldC",
            "actual @[Deprecated(\"x\")] typealias HeldD = Confirmation.Sheet" to "actual typealias HeldD",
            "actual@[Deprecated(\"x\") JvmSuppressWildcards] typealias HeldD = Confirmation.Sheet" to "actual typealias HeldD",
            // A block comment parts two words as a space does.
            "expect/* c */class HeldE(held: Boolean)" to "expect class HeldE",
            "actual/**/typealias HeldF = Confirmation.Sheet" to "actual typealias HeldF",
            "public/**/actual typealias Held = Confirmation.Sheet" to "actual typealias Held",
            "actual/* a\n b */internal/**/fun/**/held() = 1" to "actual fun held",
            "actual @Deprecated(\"x\", ReplaceWith(\"y(z)\", \"a.b\")) @JvmName(\"h\") fun held() = 1" to "actual fun held",
            "@Deprecated(\"x\") actual typealias Held = Confirmation.Sheet" to "actual typealias Held",
            "expect @Suppress(\"X\") /* c */\n    class Held" to "expect class Held",
            // Modifiers in any order, on lines of their own.
            "public final actual class Held" to "actual class Held",
            "actual public final class Held" to "actual class Held",
            "internal\nexpect\nfun\n<T> held(): T" to "expect fun held",
            "actual internal inline fun <T> held(): T = TODO()" to "actual fun held",
            // Every kind of declaration, not only a class or an alias.
            "expect fun Held.asConfirmation(): Confirmation" to "expect fun Held.asConfirmation",
            "actual fun Held.asConfirmation(): Confirmation = this" to "actual fun Held.asConfirmation",
            "internal actual class DriverLock" to "actual class DriverLock",
            "actual val platform: String = \"jvm\"" to "actual val platform",
            "expect var platform: String" to "expect var platform",
            "actual object Held" to "actual object Held",
            "actual enum class Held { A }" to "actual class Held",
            "actual constructor()" to "actual constructor",
            "actual companion object" to "actual object",
            // Found even where the declaration after it cannot be read.
            "actual @Deprecated(\"x\" typealias Held = Confirmation.Sheet" to "actual ?",
        ).forEach { (shape, seen) -> assertEquals(listOf(seen), platformDeclarations(code(shape)), shape) }
        assertEquals(
            listOf("expect class A", "expect fun b", "actual typealias C"),
            platformDeclarations(code("expect class A\nexpect fun b()\nactual typealias C = D")),
        )
        listOf(
            "typealias Held = Boolean",
            "val expect = 1\nclass Held",
            "fun expect(a: Int) = a\nobject Held",
            "fun f(actual: Int, expect: Int) = actual + expect",
            "val ok = compareAndSet(expect = false, update = true)",
            "val ok = actual == filter.value",
            "val ok = actual != filter.value",
            "val blank = plan.actual.isBlank()",
            "val held = if (ok) actual else expected",
            "val held = actual in all || actual is Held || actual as? Held != null",
            "val r = ::actual",
            "val n = run actual@{ return@actual 1 }",
            "val expected = 1\nval actually = 2\nclass Held",
            "// expect class Held",
            "/* actual typealias Held = Confirmation.Sheet */",
            "val a = \"actual typealias Held\"",
            "val a = \"\"\"\nexpect class Held\n\"\"\"",
            "val a = \"\$actual\"\nclass Held",
            "val a = \"\${expect}\"\nclass Held",
        ).forEach { assertEquals(emptyList(), platformDeclarations(code(it)), it) }
    }

    /**
     * Reflection gets past every text scan and past `internal` too: an internal member is public in the bytecode under
     * a mangled name, so `WriteWindow::class.java.methods.first { … }` opens a window and a nested class's constructor
     * builds a held confirmation, from strings no scan reads. So does a getter taken as a function reference
     * (`Class<*>::getMethods`), a `ServiceLoader` with a provider file naming a nested class, a JavaBeans `Expression`
     * or the `Introspector`'s method descriptors, a script engine, deserialisation, and a class loader. No shipped
     * source reflects today, the build logic's included, and none may; nor may Java sources, as Java does not see
     * `internal` at all. [mainCodeUsesOnlyTheAllowedJavaClasses] ends the list: a Java class main code does not use
     * today needs a change of this test first.
     */
    @Test
    fun noMainCodeReflects() {
        val repository = module.canonicalFile.parentFile
        val scanned = mainSources(repository, except = emptySet(), extensions = setOf("kt", "java")).toList()
        val reflecting = scanned
            .filter { it.extension == "java" || REFLECTION.containsMatchIn(code(it.readText())) }
            .map { it.relativeTo(repository).invariantSeparatorsPath }
        val paths = scanned.map { it.relativeTo(repository).invariantSeparatorsPath }
        assertTrue(paths.any { it.startsWith("app-android/src/main/") }, "the app is scanned")
        assertTrue(paths.any { it.startsWith("build-logic/src/main/") }, "the build logic is scanned")
        assertTrue(paths.none { "/src/commonTest/" in it || it.startsWith("build-logic/src/test/") }, "tests are not")
        assertEquals(emptyList(), reflecting)
    }

    @Test
    fun theReflectionScanSeesEveryWayIn() {
        val shapes = listOf(
            // A class by name, a member list by call, by property or by getter reference, a new instance.
            "val c = Class.forName(\"io.github.johnnycube.$APP.domain.WriteTicket\")",
            "val f = Class<*>::forName",
            "val f = ::forName",
            "val c = loader.loadClass(\"x\")",
            "val c = Thread.currentThread().contextClassLoader",
            "val c = WriteWindow::class.java.classLoader",
            "val l = ClassLoader.getSystemClassLoader()",
            "WriteWindow::class.java.methods.first { it.name.startsWith(\"op\" + \"en\") && it.parameterCount == 2 }.invoke(w, c, e)",
            "Confirmation::class.java.classes.first { it.simpleName == \"He\" + \"ld\" }.constructors.first().newInstance(null)",
            "val k = WriteTicket::class.java.declaredConstructors.single()",
            "val m = type.declaredMethods",
            "val f = type.getDeclaredFields()",
            "val c = ticket.javaClass.getDeclaredMethod(\"claim\")",
            "val c = window.javaClass.methods.first { it.name.startsWith(\"open\") }",
            "val c = WriteTicket::class.java.constructors.first()",
            "val c = WriteTicket::class.constructors.first()",
            "val c = WriteWindow::class.members.first()",
            "val c = WriteTicket::class.java.getConstructor()",
            "val c = Confirmation::class.java\n    .classes",
            "val n = Confirmation::class.nestedClasses",
            "val n = type.classes",
            "val n = type.getClasses()",
            "val m = type.getMethods()",
            "val f = type.getField(\"x\")",
            "val f = type.fields",
            "val n = type.getDeclaredClasses",
            "val m = type.getMethod",
            "val i = WriteTicket::class.java.newInstance()",
            "fun a(c: Class<*>) = with(c) { newInstance() }",
            "val o = Confirmation::class.objectInstance",
            "fun a() = with(Confirmation::class) { sealedSubclasses }",
            "val listing = Class<*>::getMethods",
            "val listing = Class<*>::getDeclaredConstructors",
            "val listing = Class<*>::getFields",
            "val listing = Class<*>::getClasses",
            "val listing = KClass<*>::nestedClasses",
            "val listing = Class<*>::methods",
            "val listing = KClass<*>::members",
            "val listing = KClass<*>::declaredMemberFunctions",
            "val m = ::methods",
            "val m = Type::declaredMethods",
            "val m = WriteWindow::class.let(KClass<*>::members)",
            "val g = java.lang.Class::getDeclaredConstructors",
            // Access overrides, method handles, Unsafe, the reflective packages.
            "fun a(c: java.lang.reflect.Constructor<*>) = c.apply { isAccessible = true }",
            "fun a(m: Method) { m.setAccessible(true) }",
            "constructor.isAccessible = true",
            "import java.lang.reflect.Method",
            "import java . lang . reflect . Method",
            "import kotlin.reflect.full.primaryConstructor",
            "import kotlin.reflect.jvm.isAccessible",
            "import kotlin.reflect.KClass",
            "import kotlin.reflect.KProperty1",
            "val t = kotlin.reflect.typeOf<WriteWindow>()",
            "import kotlin.jvm.internal.Reflection",
            "val k = kotlin.jvm.internal.Reflection.getOrCreateKotlinClass(c)",
            "import java.lang.invoke.MethodHandles",
            "val l = MethodHandles.lookup()",
            "val h: VarHandle = x",
            "val u = sun.misc.Unsafe::class",
            "val u = theUnsafe as Unsafe",
            "import jdk.internal.misc.Unsafe",
            // Class and KClass as a type, a cast or a kept class object.
            "fun a(type: Class<*>) = type",
            "fun a(type: KClass<out Any>) = type",
            "fun a(k: Class<out Any>) = k",
            "val t: Class = x",
            "val t: KClass = x",
            "fun a(c: Any) = (c as Class<*>)",
            "fun a(c: Any) = c as? KClass<*>",
            "val t = x.javaClass",
            "val t = Confirmation::class.java.kotlin",
            "fun a(c: Class<*>) = c.kotlin.members",
            "val k = WriteWindow::class",
            "val k = WriteWindow::class.java",
            "fun a() = with(WriteWindow::class.java) { methods.first() }",
            "fun a() = (WriteWindow::class).members",
            "fun a() = (WriteWindow::class.java).fields",
            "fun a() = listOf(WriteWindow::class.java).first().getMethod(\"open\")",
            "val f = window.javaClass.fields",
            "fun a() = WriteWindow::class.let { it.members }",
            // A provider named in a resource file, loaded by its interface.
            "val s = ServiceLoader.load(Confirmation::class.java).first()",
            "import java.util.ServiceLoader",
            // JavaBeans, scripting and deserialisation build or call by name too.
            "val e = java.beans.Expression(Redemption.Granted::class.java, \"new\", arrayOf(ticket)).value",
            "import java.beans.Introspector",
            "val found = Introspector.getBeanInfo(type).methodDescriptors",
            "val found = info.methodDescriptors",
            "fun a(d: MethodDescriptor) = d",
            "fun a(d: PropertyDescriptor) = d",
            "val p = info.propertyDescriptors",
            "fun a(i: BeanInfo) = i",
            "import javax.script.ScriptEngineManager",
            "val e = ScriptEngineManager().getEngineByName(\"js\")",
            "import java.io.ObjectInputStream",
            "val o = ObjectInputStream(input).readObject()",
        )
        shapes.forEach { assertTrue(REFLECTION.containsMatchIn(code(it)), it) }
        // What shipped code does today, in pock8s and poctos: a class for a service, a key spec, an intent or a task, a
        // factory, annotations, a class's name, a JSON helper named fields, members of a cluster or of etcd, and names
        // that only look like it.
        listOf(
            "val clipboard = context.getSystemService(ClipboardManager::class.java) ?: return",
            "SecretKeyFactory.getInstance(key.algorithm, ANDROID_KEYSTORE).getKeySpec(key, KeyInfo::class.java)",
            "val checkTask = project.tasks.register(TASK_NAME, CheckModuleDependencies::class.java) {",
            "val document = DocumentBuilderFactory.newInstance().apply {",
            "val d = DocumentBuilderFactory.newInstance()",
            "@SingleIn(AppScope::class)\nfun a() = Unit",
            "data class Members(@Serializable(with = ClusterIdSerializer::class) override val cluster: ClusterId)",
            "@OptIn(ExperimentalMaterial3Api::class)",
            "@OptIn(ExperimentalFoundationApi::class)",
            "else -> failure::class.simpleName?.let(::screaming) ?: \"FAILED\"",
            "error::class.simpleName",
            "launcher.launch(Intent(application, QrScanActivity::class.java))",
            "val intent = Intent(context, MainActivity::class.java)",
            "return when (val members = session.members(node)) {",
            "listOfNotNull(version, status, etcd?.members, etcd?.status)",
            "Part(etcd.members) { members -> }",
            "val f = Objects.fields(obj.raw)",
            "content = Fixtures.fields(\"metadata\" to Fixtures.fields(\"name\" to Fixtures.text(name)))",
            "val options = informerOptions.copy(labelSelector = selectors.labels, fieldSelector = selectors.fields)",
            "startActivity(\n    Intent(this, MainActivity::class.java)\n        .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK),\n)",
            "val fields = listOf(entry).map { it.encodeToByteArray() }",
            "if (text.none(::isUnsafe)) return text",
            "UnsafeCommandItem()",
            "declaredDependencies.set(project.provider { declaredDependenciesOf(project) })",
            "val locality = parseIpv4(text)?.let(::classifyIpv4)",
            "import org.jetbrains.kotlin.gradle.dsl.JvmTarget",
            "val type = WriteTicket::class.simpleName // Class.forName",
            "sealed interface ClusterRoute : Route",
            "val kotlinVersion = 1",
            "val described = describe(bean)",
        ).forEach { assertFalse(REFLECTION.containsMatchIn(code(it)), it) }
    }

    /**
     * The end of the reflection whack-a-mole: main code names only the Java classes it uses today ([ALLOWED_JAVA]),
     * by import or fully qualified, and nothing of `sun` or `com.sun`. Of `jdk` it is the one public class with which the
     * build logic signs a bundle. A new one, `java.beans` or `javax.script` say, fails here before any rule above has to
     * know it; a class no longer used leaves the list. The classes of `java.lang` need no import, and [REFLECTION] names
     * the reflective ones (`Class`, `ClassLoader`).
     */
    @Test
    fun mainCodeUsesOnlyTheAllowedJavaClasses() {
        val repository = module.canonicalFile.parentFile
        val used = mainSources(repository, except = emptySet())
            .flatMap { file -> javaClasses(code(file.readText())).map { it to file.relativeTo(repository).invariantSeparatorsPath } }
            .groupBy({ it.first }, { it.second })
        assertEquals(emptyMap(), used.filterKeys { it !in ALLOWED_JAVA }, "Java classes outside the allowlist")
        assertEquals(emptySet(), ALLOWED_JAVA - used.keys, "allowed, but no longer used: take them off the list")
    }

    @Test
    fun theJavaClassScanSeesEveryShape() {
        mapOf(
            "import java.beans.Introspector" to "java.beans.Introspector",
            "val e = java.beans.Expression(type, \"new\", args).value" to "java.beans.Expression",
            "val e = \"\${java.beans.Expression(type, \"new\", args).value}\"" to "java.beans.Expression",
            "import javax.script.ScriptEngineManager" to "javax.script.ScriptEngineManager",
            "import java.io.ObjectInputStream" to "java.io.ObjectInputStream",
            "import java.lang.reflect.*" to "java.lang.reflect.*",
            "val c = java . lang . Class.forName(\"x\")" to "java.lang.Class",
            "import jdk.internal.misc.Unsafe" to "jdk.internal.misc.Unsafe",
            "import sun.misc.Unsafe" to "sun.misc.Unsafe",
            "import com.sun.net.httpserver.HttpServer" to "com.sun.net.httpserver.HttpServer",
            "val m = java.util.concurrent.ConcurrentHashMap<String, String>()" to "java.util.concurrent.ConcurrentHashMap",
            "import java.util.Map.Entry" to "java.util.Map",
            "return java.io.File(path)" to "java.io.File",
            "import java.lang.invoke" to "java.lang.invoke",
        ).forEach { (shape, name) -> assertEquals(setOf(name), javaClasses(code(shape)), shape) }
        // A class object's `.java`, a comment, a string and a package that only ends in `java` name no Java class.
        listOf(
            "val k = getKeySpec(key, KeyInfo::class.java)",
            "context.getSystemService(ClipboardManager::class.java)",
            "val n = Foo::class\n    .java.simpleName",
            "// java.beans.Introspector",
            "val s = \"java.beans.Introspector\"",
            "import org.example.java.Thing",
            "val javaVersion = 17",
        ).forEach { assertEquals(emptySet(), javaClasses(code(it)), it) }
    }

    /**
     * A `META-INF/services` file names a class for `ServiceLoader`, which builds it by reflection, so a nested class
     * of `Confirmation` could be made from a resource file. `ServiceLoader` is forbidden in main code ([REFLECTION]),
     * and no shipped folder holds such a file, of a module, of the app or of the build logic. None does today; a
     * library's own come with the library.
     */
    @Test
    fun noShippedFolderRegistersAService() {
        val repository = module.canonicalFile.parentFile
        val registered = ShippedSources.files(repository, extensions = null)
            .map { it.relativeTo(repository).invariantSeparatorsPath }
            .filter { "META-INF/services/" in it }
            .toList()
        assertEquals(emptyList(), registered)
    }

    /**
     * A build file that adds a directory to a source set compiles code from anywhere into a module, inside its
     * `internal`, and the scans would not see it if it lay in a folder they skip. So no build file adds a source
     * directory, creates a source set, uses `dependsOn` (a set's or a task's), hands sources to a compilation, names a
     * set, a build type or a flavour like a test, touches a task's running (`enabled`, `onlyIf`, the task graph) or its
     * actions (`actions`, `doFirst`, `doLast`), the check, its inputs or its report, reaches another project
     * (`rootProject`, `project(":x").…`, `allprojects`, `parent`) or calls by name (`withGroovyBuilder`, `invokeMethod`,
     * `javaClass`, `getMethod`), but the uses listed in [ALLOWED_BUILD_FILE_LINES], line by line with their reasons.
     * Every `.kts` and `.gradle` file counts, settings files and the build logic's included; the build logic's Kotlin
     * and the root build file, which wires the check and is reviewed by hand, are held to the `srcDir` rule only. The
     * build files are read without comments, strings kept.
     *
     * This is the textual stopgap, and it does not chase names split over strings: build scripts are trusted code, and
     * a change to one needs a human review. The authority is `checkSourceFolders` with its tamper-evident,
     * content-hashed report ([SourceFolderReportsTest]).
     */
    @Test
    fun noBuildFileAddsASourceFolder() {
        val repository = module.canonicalFile.parentFile
        val rootBuild = repository.resolve("build.gradle.kts")
        val buildFiles = ShippedSources.files(repository, setOf("kts", "gradle"), tests = true).toList()
        assertTrue(buildFiles.size > MIN_MODULES && rootBuild in buildFiles, "read ${buildFiles.size} build files")
        val logic = ShippedSources.files(repository.resolve("build-logic"), setOf("kt"), tests = true).toList()
        assertTrue(logic.size > 5, "read ${logic.size} files of the build logic")
        fun File.named(lines: List<String>) = lines.map { "${relativeTo(repository).invariantSeparatorsPath}: $it" }
        val found = buildFiles.flatMap { file ->
            val text = file.readText()
            file.named(if (file == rootBuild) linesMatching(code(text), SOURCE_FOLDER) else addsSources(text))
        } + logic.flatMap { file -> file.named(linesMatching(code(file.readText()), SOURCE_FOLDER)) }
        assertSameLines(ALLOWED_BUILD_FILE_LINES, found)
    }

    @Test
    fun theSourceFolderScanSeesEveryWayIn() {
        listOf(
            // A directory or sources added, in many spellings.
            "kotlin { sourceSets.getByName(\"commonMain\").kotlin.srcDir(\"extra\") }",
            "sourceSets[\"main\"].java.srcDirs(\"extra\")",
            "kotlin.srcDirs += file(\"extra\")",
            "java.setSrcDirs(listOf(\"extra\"))",
            "sourceSets.named(\"main\") { java.`srcDir`(\"extra\") }",
            "kotlin.srcDir(\"\${\"extra\"}\")",
            "sourceSets.getByName(\"main\").kotlin.directories += \"extra\"",
            "tasks.withType<KotlinCompile>().configureEach { source(\"extra\") }",
            "tasks.named<KotlinCompile>(\"compileKotlinJvm\") { setSource(files(\"extra\")) }",
            "tasks.named<KotlinCompile>(\"compileKotlinJvm\") { sources.from(file(\"extra\")) }",
            "kotlin { sourceSets.jvmMain.get().kotlin.source(sourceSets.sneak.get().kotlin) }",
            "androidComponents { onVariants { it.sources.kotlin?.addStaticSourceDirectory(\"src/sneakTest/kotlin\") } }",
            "androidComponents { onVariants { it.sources.java?.addGeneratedSourceDirectory(task, Generate::outputDir) } }",
            "androidComponents { onVariants { it.sources.kotlin?.addSrcDir(\"extra\") } }",
            // A source set made or wired.
            "kotlin { sourceSets { val sneakTest by creating { dependsOn(commonMain.get()) }; jvmMain.get().dependsOn(sneakTest) } }",
            "kotlin { sourceSets { jvmMain.get().dependsOn(sneakSet) } }",
            "kotlin.sourceSets.create(\"sneak\")",
            "kotlin { sourceSets.register(\"sneak\") }",
            "kotlin { sourceSets { register(\"sneak\") } }",
            "kotlin { sourceSets.maybeCreate(\"sneak\") }",
            "kotlin { sourceSets { maybeCreate(\"sneak\") } }",
            "kotlin { sourceSets {\n    create(\"sneakTest\") } }",
            "kotlin.sourceSets.getByName(\"jvmMain\").dependsOn(kotlin.sourceSets.getByName(\"sneak\"))",
            "val hiddenSet = kotlin.sourceSets.let { all -> all.create(\"bu\" + \"ild\") }",
            "val made = kotlin.sourceSets.also { it.create(\"sneak\") }",
            "with(kotlin.sourceSets) { create(\"sneak\") }",
            "kotlin.sourceSets\n    .run { register(\"sneak\") }",
            "kotlin { val s = sourceSets\n        .create(\"sneak\" + \"Test\")\n    val wire: (KotlinSourceSet) -> Unit = s::dependsOn }",
            "val link: KotlinSourceSet.(KotlinSourceSet) -> Unit =\n    org.jetbrains.kotlin.gradle.plugin.KotlinSourceSet::dependsOn",
            // The probe as it ran, a set wired by names split over strings.
            "val everySet = kotlin.sourceSets\nval made = everySet.create(\"te\" + \"st\")\n" +
                "made.dependsOn(everySet.getByName(\"common\" + \"Main\"))",
            // A build type, flavour or set named like a test.
            "android { buildTypes { create(\"sneakTest\") { } } }",
            "android { productFlavors { register(\"freeTest\") } }",
            "kotlin.sourceSets.named(\"sneakTest\")",
            // A hand at a task's running, at the check, its inputs or its report.
            "tasks.named(\"checkSourceFolders\") { enabled = false }",
            "tasks.matching { it.name == \"check\" + \"Source\" + \"Folders\" }.configureEach { enabled = false }",
            "tasks.named(\"x\") { onlyIf { false } }",
            "tasks.named(\"x\") { setEnabled(false) }",
            "tasks.named(\"CHECKSOURCEfolders\")",
            "gradle.taskGraph.whenReady { allTasks.forEach { it.enabled = false } }",
            "tasks.withType<Task>().configureEach { if (name.endsWith(\"Folders\")) compilesCode.set(false) }",
            "file(\"build/reports/source-folders.txt\").writeText(\"OK\")",
            // The check's work replaced and its report forged, a folder added through Groovy's builder.
            "tasks.matching { it.name.endsWith(\"Folders\") }.configureEach { actions.clear() }",
            "tasks.named(\"x\") { doFirst { } }",
            "tasks.named(\"x\") { doLast { } }",
            "val id = rootProject.extra[\"sourceFoldersBuildId\"]",
            "kotlin.sourceSets.getByName(\"desktopMain\").kotlin.withGroovyBuilder { (\"src\" + \"Dir\")(\"src/sneakTest/kotlin\") }",
            "kotlin.sourceSets.getByName(\"desktopMain\").kotlin.invokeMethod(\"src\" + \"Dir\", \"src/sneakTest/kotlin\")",
            // The check fed another map through reflection.
            "val map = javaClass.getMethod(\"getRead\").invoke(this)",
            "val map = this::class.java.getMethod(\"getRead\").invoke(this)",
            // Another project reached: the domain's test or another module's check.
            "project(\":domain\").tasks.named(\"jvmTest\") { }",
            "project(\":domain\") { }",
            "allprojects { }",
            "subprojects { }",
            "parent!!.tasks",
            "findProject(\":domain\")",
            "gradle.projectsEvaluated { }",
            "gradle.includedBuild(\"x\")",
        ).forEach { shape -> assertTrue(addsSources(shape).isNotEmpty(), "not seen: $shape") }
        // What the build files do today, in pock8s and poctos.
        listOf(
            "kotlin { sourceSets { commonMain.dependencies { implementation(project(\":domain\")) } } }",
            "sourceSets { commonMain.dependencies { api(x) } }",
            "kotlin { sourceSets { matching { it.name.endsWith(\"Test\") }.configureEach { } } }",
            "kotlin { sourceSets { getByName(\"desktopTest\").dependencies { } } }",
            "// The licence texts travel in every APK. The repository keeps the one source.\nval a = 1",
            "// Gradle skips the actions of a copy task without source (the unsigned APK)\nval a = 1",
            "buildTypes { create(\"minified\") { } }",
            "sqldelight { databases { create(\"Pock8sDatabase\") { } } }",
            "sqldelight { databases { create(\"PoctosDatabase\") { } } }",
            "signingConfigs { create(\"release\") {} }",
            "val copy = tasks.register<LicenceAssets>(\"\${variant.name}LicenceAssets\") { }",
            "tasks.withType<Test>().matching { it.name == \"desktopTest\" }.configureEach { }",
            "requested = ReleaseSigning.requested(gradle.startParameter.taskNames),",
            "implementation(project(\":domain\"))",
            "val parentDir = layout.projectDirectory",
        ).forEach { assertEquals(emptyList(), addsSources(it), it) }
        assertTrue(SOURCE_FOLDER.containsMatchIn(code("subprojects { kotlin.srcDir(\"extra\") }")))
        assertFalse(SOURCE_FOLDER.containsMatchIn(code("// srcDir(\"extra\")\nval a = \"srcDir\"")))
    }

    /** What the scans read: a directory outside `src` and a set with a new name, but no test set and no output. */
    @Test
    fun theScansReadEveryDirectoryButTheTests() {
        val root = kotlin.io.path.createTempDirectory("shipped").toFile().canonicalFile
        try {
            val files = listOf(
                "mod/extra/A.kt", "mod/src/commonMain/kotlin/B.kt", "mod/src/sneakyMain/kotlin/C.kt", "mod/src/sneaky/kotlin/D.kt",
                "mod/test/E.kt", "mod/src/commonTest/kotlin/F.kt", "mod/src/jvmTest/kotlin/G.kt", "mod/build/H.kt",
                "mod/src/commonMain/build/I.kt", "mod/src/jvmMain/kotlin/J.java", "mod/src/build/kotlin/K.kt", "mod/build.gradle.kts",
                "build/L.kt", "settings.gradle.kts", "build-logic/src/main/kotlin/M.kt", "build-logic/src/test/kotlin/N.kt",
                "mod/src/sneakTest/kotlin/O.kt", "mod/.kotlin/P.kt",
            )
            files.forEach { root.resolve(it).apply { parentFile.mkdirs() }.writeText("") }
            // A project's build output is skipped, but a folder named build elsewhere is read; so is a set named like a
            // test that is not one of the test sets (checkSourceFolders refuses both).
            val read = setOf(
                "mod/extra/A.kt", "mod/src/commonMain/kotlin/B.kt", "mod/src/sneakyMain/kotlin/C.kt", "mod/src/sneaky/kotlin/D.kt",
                "mod/test/E.kt", "mod/src/commonMain/build/I.kt", "mod/src/build/kotlin/K.kt", "build-logic/src/main/kotlin/M.kt",
                "mod/src/sneakTest/kotlin/O.kt",
            )
            assertEquals(read, ShippedSources.files(root).map { it.relativeTo(root).invariantSeparatorsPath }.toSet())
            files.filter { it.endsWith(".kt") }.forEach { assertEquals(it in read, ShippedSources.isShipped(root, root.resolve(it)), it) }
            val withTests = ShippedSources.files(root, tests = true).map { it.relativeTo(root).invariantSeparatorsPath }
            assertTrue("mod/src/commonTest/kotlin/F.kt" in withTests)
        } finally {
            root.deleteRecursively()
        }
        // build-logic's checkSourceFolders refuses a main compilation's file that lies in a folder named like a test set
        // or like a skipped one, by these shapes; so it refuses at least every folder the scans skip.
        ShippedSources.TEST_SETS.forEach { assertTrue(ShippedSources.isTestNamed(it), it) }
        ShippedSources.SKIPPED_DIRECTORIES.forEach { assertTrue(it == "build" || it == "node_modules" || it.startsWith("."), it) }
    }

    /** The test judges generated code as build-logic's check does: the same patterns, for main sets only. */
    @Test
    fun theTestJudgesGeneratedCodeAsTheCheckDoes() {
        val repository = module.canonicalFile.parentFile
        val check = repository.resolve("build-logic/src/main/kotlin/io/github/johnnycube/$APP/buildlogic/SourceFolders.kt").readText()
        assertEquals(ShippedSources.GENERATED.size, Regex("""Regex\(""\"build/generated/""").findAll(check).count())
        ShippedSources.GENERATED.forEach { assertTrue("Regex(\"\"\"${it.pattern}\"\"\")" in check, it.pattern) }
        val dir = File("/repo/feature-a")
        val compose = "build/generated/compose/resourceGenerator/kotlin"
        assertTrue(ShippedSources.isGenerated(dir, dir.resolve("$compose/commonMainResourceAccessors/A.kt")))
        assertTrue(ShippedSources.isGenerated(dir, dir.resolve("build/generated/sqldelight/code/Db/commonMain/a/Q.kt")))
        assertFalse(ShippedSources.isGenerated(dir, dir.resolve("build/generated/sqldelight/code/Db/commonTest/a/Q.kt")))
        assertFalse(ShippedSources.isGenerated(dir, dir.resolve("build/generated/ksp/A.kt")))
        assertFalse(ShippedSources.isGenerated(dir, dir.resolve("$compose/commonResClassSneak/A.kt")))
    }

    /** Every shipped source of the repository ([ShippedSources]), but those of the top-level directories [except]. */
    private fun mainSources(repository: File, except: Set<String>, extensions: Set<String> = setOf("kt")): Sequence<File> =
        ShippedSources.files(repository, extensions)
            .filter { it.relativeTo(repository).invariantSeparatorsPath.substringBefore('/') !in except }

    private companion object {
        // What differs between pock8s and poctos: the app, its domain's names and today's legitimate uses.

        const val APP = "poctos"
        val DOMAIN_ROOT = Regex("""^src/[^/]+/kotlin/io/github/johnnycube/poctos/domain/""")
        const val MIN_SOURCES = 30
        const val MIN_MODULES = 10
        const val WINDOW = "write/WriteWindow.kt"
        val WINDOW_OPENERS = setOf("write/Reauthentication.kt")
        val WRITE_PORT_USERS = setOf("usecase/write/SendMachineWrite.kt")
        const val WRITE_PORT_TYPE = "MachineWrites"

        // The gate reaches the port through the session's `writes` and names its type nowhere.
        val WRITE_PORT_TYPE_NAMERS = setOf("port/Sessions.kt")
        val WRITE_PORT_DECLARATION = Triple("port/Sessions.kt", "interface MachineWrites", "\n}\n")
        const val CONFIRMATIONS = "Typed"
        const val CONFIRMATION_DOMAIN = "domain/src/commonMain/kotlin/io/github/johnnycube/$APP/domain/write/WriteDecisions.kt"
        const val CONFIRMATION_SHEET = "ui-kit/src/commonMain/kotlin/io/github/johnnycube/poctos/ui/write/WriteConfirmation.kt"

        /** Between the write screens and the use cases, and where the proof for a write window is made ([noStepOfAWriteKnowsTheDemo]). */
        const val WRITE_VIEW_MODEL =
            "feature-machines/src/commonMain/kotlin/io/github/johnnycube/poctos/feature/machines/MachineWritesViewModel.kt"
        const val REAUTHENTICATION = "data-vault/src/androidMain/kotlin"

        /** What gives the field of that sheet its first text. */
        const val CURSOR_SAVER = "ui-kit/src/commonMain/kotlin/io/github/johnnycube/poctos/ui/input/CursorSaver.kt"

        /** The Java classes main code uses today ([mainCodeUsesOnlyTheAllowedJavaClasses]), none of them reflective. */
        val ALLOWED_JAVA = setOf(
            "java.io.ByteArrayInputStream", "java.io.ByteArrayOutputStream", "java.io.DataInputStream", "java.io.DataOutputStream",
            "java.io.EOFException", "java.io.File", "java.io.FileOutputStream", "java.io.IOException", "java.io.InputStream",
            "java.io.Serializable", "java.io.StringReader", "java.io.UTFDataFormatException",
            "java.lang.ref.WeakReference",
            "java.net.InetAddress", "java.net.UnknownHostException",
            "java.nio.ByteBuffer",
            // A picked file is decoded into a buffer the import owns and zeroes, a malformed byte included.
            "java.nio.CharBuffer",
            "java.nio.channels.FileChannel",
            "java.nio.charset.CodingErrorAction",
            // A file that is missing is told from one that cannot be read, and a delete that failed is an exception.
            "java.nio.file.Files", "java.nio.file.NoSuchFileException",
            "java.nio.file.StandardOpenOption",
            "java.security.GeneralSecurityException", "java.security.Key",
            "java.security.KeyFactory", "java.security.KeyStore", "java.security.MessageDigest", "java.security.PrivateKey",
            "java.security.ProviderException", "java.security.SecureRandom", "java.security.Signature",
            "java.security.UnrecoverableKeyException",
            // The build logic measures the upload key for Google Play, which takes RSA of 2048 bits or more.
            "java.security.interfaces.RSAPublicKey",
            "java.security.spec.PKCS8EncodedKeySpec", "java.security.spec.X509EncodedKeySpec",
            "java.util.Properties", "java.util.UUID",
            // The QR scanner's analysis thread and its once-only result, as in pock8s's scanner.
            "java.util.concurrent.ExecutorService", "java.util.concurrent.Executors", "java.util.concurrent.atomic.AtomicBoolean",
            "java.util.zip.ZipFile",
            "javax.crypto.AEADBadTagException", "javax.crypto.Cipher", "javax.crypto.KeyGenerator", "javax.crypto.SecretKey",
            "javax.crypto.SecretKeyFactory",
            "javax.crypto.spec.GCMParameterSpec", "javax.crypto.spec.SecretKeySpec",
            // Gradle's injection of its services into a task of the build logic (the write fence's canary).
            "javax.inject.Inject",
            "javax.xml.XMLConstants",
            "javax.xml.parsers.DocumentBuilderFactory",
            // The build logic signs the bundle for Google Play: the JDK's public API behind the jarsigner program, which would need
            // the password in a file or on a command line. It takes a key and a zip file and names no class of anybody's.
            "jdk.security.jarsigner.JarSigner",
        )

        /** The library's write marker ([onlyTheWriteChannelNamesTheWriteMarker]). */
        const val WRITE_MARKER = "TalosWriteApi"

        /** Where [WRITE_MARKER] may be named: the root build file, for the check, and the write channel's build file. */
        val WRITE_MARKER_HOMES = setOf("build.gradle.kts", "data-talos-writes/build.gradle.kts")

        /** The gateway and its write channel, which hold the library and the credentials. */
        val GATEWAY_MODULES = setOf("data-talos", "data-talos-writes")

        /**
         * The gateway's type and its factory, which only the graph calls ([onlyTheGraphBuildsTheGateway]): the graph builds
         * the session factory with its one write window; the read-only factory is the gateway's own.
         */
        const val GATEWAY = "TalosSessionFactory"
        const val GATEWAY_FACTORY = "readOnly"

        /** The write channel's type, which only the graph builds too. */
        const val WRITE_CHANNEL = "TalosWriteChannels"

        /** Each type the graph alone builds, and the modules that declare and use it, which the scan leaves out. */
        val GATEWAY_TYPES = mapOf(GATEWAY to GATEWAY_MODULES, WRITE_CHANNEL to setOf("data-talos-writes"))

        /**
         * The graph's lines that build them: the gateway by its factory; the write channel by Metro, from its private
         * `@Inject` constructor, so the graph names it only as a type.
         */
        val GATEWAY_BUILDERS = listOf(
            "app-android/src/main/kotlin/io/github/johnnycube/poctos/app/AppGraph.kt: " +
                "fun provideTalosSessionFactory(channels: TalosWriteChannels): TalosSessionFactory = TalosSessionFactory(Dispatchers.IO, channels)",
        )

        /**
         * What the gateways' main code may name ([theGatewaysNameOnlyTheAllowedPackages]): a package by its name and a
         * dot, a class by its full name. Bouncy Castle reads the talosconfig's keys and certificates; its TLS is not here.
         */
        val GATEWAY_NAMES = listOf(
            "io.github.johnnycube.poctos.domain.", "io.github.johnnycube.poctos.data.talos.writes.",
            // Metro builds the write channel in the app's graph.
            "dev.zacsweers.metro.AppScope", "dev.zacsweers.metro.Inject", "dev.zacsweers.metro.SingleIn",
            "io.github.johnnycube.taloskmp.client.", "io.github.johnnycube.taloskmp.config.",
            // The writes artifact, which only the write channel compiles against (checkCompileClasspaths).
            "io.github.johnnycube.taloskmp.writes.",
            "kotlin.", "kotlinx.coroutines.",
            "org.bouncycastle.asn1.", "org.bouncycastle.cert.", "org.bouncycastle.jce.provider.", "org.bouncycastle.openssl.",
            "org.bouncycastle.operator.jcajce.",
        )

        /** The main code's uses of [JAVA_LANG]: SQLCipher's native library, loaded by its fixed name. */
        val JAVA_LANG_USES = listOf(
            "data-db/src/androidMain/kotlin/io/github/johnnycube/poctos/data/db/SqlCipherDatabases.kt: System.loadLibrary(\"\")",
        )

        /** The build files' own uses of what [noBuildFileAddsASourceFolder] forbids, each with its reason. */
        val ALLOWED_BUILD_FILE_LINES = listOf(
            // The project names.
            "settings.gradle.kts: rootProject.name = \"poctos\"",
            "build-logic/settings.gradle.kts: rootProject.name = \"build-logic\"",
            // The licence texts and notices of the repository and of talos-kmp, read from the root folder, become assets of
            // every variant: the one generated folder, and not a source one.
            "app-android/build.gradle.kts: val licenceSource = files(ApkLicences.SOURCES.map { rootProject.layout.projectDirectory.dir(it) })",
            "app-android/build.gradle.kts: variant.sources.assets?.addGeneratedSourceDirectory(copy, LicenceAssets::outputDir)",
            "app-android/build.gradle.kts: appNotice.set(rootProject.layout.projectDirectory.file(\"NOTICE\"))",
            // The app's verification tasks (manifest, licences, SBOM, minified build, signing) run with check, assemble and
            // releaseApk.
            "app-android/build.gradle.kts: .configureEach { dependsOn(verify) }",
            "app-android/build.gradle.kts: tasks.matching { it.name == \"check\" }.configureEach { dependsOn(verify, index, verifySbom) }",
            "app-android/build.gradle.kts: tasks.matching { it.name == \"check\" || it.name == \"assembleMinified\" }.configureEach { dependsOn(verifyMinified) }",
            "app-android/build.gradle.kts: tasks.matching { it.name == \"packageRelease\" }.configureEach { dependsOn(checkSigning) }",
            "app-android/build.gradle.kts: dependsOn(requireKey, \"verify\${variant.name.replaceFirstChar { it.uppercase() }}Manifest\")",
            "app-android/build.gradle.kts: dependsOn(\"verifyReleaseLicences\", \"verifyLicenceIndex\", \"verifySbom\")",
            // The same checks run before playBundle signs the bundle for Google Play.
            "app-android/build.gradle.kts: dependsOn(\"verifyReleaseManifest\", \"verifyReleaseLicences\", \"verifyLicenceIndex\", \"verifySbom\", \"verifyBundleIsRelease\")",
            // The signing check refuses releaseApk and playBundle without their keys, and a build that would sign the wrong
            // file, once the task graph is known, in its own actions; releaseApk's own action writes the APK's SHA-256. They
            // switch no task off and touch no task of the check.
            "app-android/build.gradle.kts: gradle.taskGraph.whenReady {",
            "app-android/build.gradle.kts: doLast { if (signingProblem != null) throw GradleException(\"\$signingProblem See docs/RELEASING.md.\") }",
            "app-android/build.gradle.kts: doLast {",
            "app-android/build.gradle.kts: doLast {",
            // MinifiedGatewayTest: R8 shrinks the gateway with the app's keep rules and fails on R8's exit code. (The
            // files the gateway's LiveWriteGuardTest reads are inputs declared by the root build file.)
            // The compile-time fence of the write authority (CapabilityFenceTest) runs in a task of its own with its own
            // heap: the compiler it loads is a configuration of its own, the class leaves jvmTest for that task, and the
            // check runs the task. It adds no source: its snippets are no Kotlin sources of the build.
            "domain/build.gradle.kts: val fenceCompiler: Configuration by configurations.creating {",
            "domain/build.gradle.kts: val jvmTestTask = tasks.named<Test>(\"jvmTest\")",
            "domain/build.gradle.kts: tasks.named(\"check\") { dependsOn(capabilityFence) }",
            "data-talos/build.gradle.kts: val rules = files(rootProject.file(\"app-android/proguard-rules.pro\"), \"src/jvmTest/r8/probe.pro\")",
            "data-talos/build.gradle.kts: doLast {",
            // The write channel's WriterBytecodeTest reads the module's ABI dump: a declared input of its
            // jvmTest, no source.
            "data-talos-writes/build.gradle.kts: tasks.named<Test>(\"jvmTest\") {",
        )

        // The same in pock8s and poctos.

        /** A directory added to a source set, in any build file, the root's included. */
        val SOURCE_FOLDER = Regex("""\b(srcDirs?|setSrcDirs)\b""")

        /**
         * Sources added anywhere: a directory to a source set or a variant, sources to a compilation, a source set made,
         * any `dependsOn`, a set, build type or flavour named like a test, a hand at a task's running, at its actions,
         * at the check, its inputs or its report, another project reached, or a call by name.
         */
        private val ADDS_SOURCES = Regex(
            listOf(
                """\b(srcDirs?|setSrcDirs|addStaticSourceDirectory|addGeneratedSourceDirectory|addSrcDir|addSources|setSource)\b|\.\s*directories\b""",
                """\bsource\s*\(|\bsources\b""",
                """\bby\s+(creating|registering)\b|\b(creating|registering)\s*\{|\bmaybeCreate\s*\(""",
                """\bsourceSets\b\s*(\.\s*)?(\{\s*)?(create|register|maybeCreate|creating)\b""",
                """\bsourceSets\b[\s\S]{0,80}?\.\s*(let|run|apply|also)\s*\{[^}]*\b(create|register|maybeCreate)\s*\(""",
                """\bwith\s*\(\s*[\w.]*\bsourceSets\b""",
                """\bdependsOn\b""",
                """\b(create|register|maybeCreate|named)\s*(<[^>]*>)?\s*\(\s*"[^"]*[tT]est[^"]*"""",
                """\b(buildTypes|productFlavors)\b[^\n]*\bTest\b""",
                """\benabled\s*=|\bsetEnabled\b|\bonlyIf\b|\btaskGraph\b""",
                """(?i:check\W*source\W*folders)|\b(compilesCode|moduleDirectory|buildId)\b|reports/source-folders""",
                """\b(actions|doFirst|doLast|withGroovyBuilder|invokeMethod|rootProject|allprojects|subprojects|findProject)\b""",
                """\b(getMethod|getDeclaredMethod|getMethods|getDeclaredMethods)\b|\bjavaClass\b""",
                """\bproject\s*\(\s*"[^"]*"\s*\)\s*[.{]|\bparent\b""",
                """\bgradle\s*\.\s*(projectsEvaluated|afterProject|beforeProject|addListener|addBuildListener|includedBuild|rootProject)\b""",
            ).joinToString("|"),
        )

        /** Inside a `sourceSets { … }` block, nothing is made and nothing depends on anything. */
        private val IN_SOURCE_SETS = Regex("""\b(create|register|maybeCreate|creating|registering|dependsOn)\b""")

        /** The lines of a build file, without its comments, that add sources ([ADDS_SOURCES], [IN_SOURCE_SETS]). */
        fun addsSources(buildFile: String): List<String> {
            val text = KotlinSource.withoutComments(buildFile)
            val blocks = Regex("""\bsourceSets\s*\{""").findAll(text).map { opening ->
                var depth = 0
                var at = opening.range.last
                do {
                    when (text[at]) {
                        '{' -> depth++
                        '}' -> depth--
                    }
                    at++
                } while (depth > 0 && at < text.length)
                opening.range.last until at
            }.toList()
            val offsets = ADDS_SOURCES.findAll(text).map { it.range.first } +
                IN_SOURCE_SETS.findAll(text).map { it.range.first }.filter { at -> blocks.any { at in it } }
            return lines(text, offsets)
        }

        /** The lines of [text] that [pattern] matches, trimmed, each once. */
        fun linesMatching(text: String, pattern: Regex): List<String> = lines(text, pattern.findAll(text).map { it.range.first })

        /** The lines at [offsets], trimmed: each line once, but two equal lines twice, so an allowed line covers one use. */
        private fun lines(text: String, offsets: Sequence<Int>): List<String> = offsets
            .map { at -> text.lastIndexOf('\n', at) + 1 }
            .distinct()
            .sorted()
            .map { start -> text.substring(start).substringBefore('\n').trim() }
            .toList()

        /** [found] holds the [allowed] lines, each as often as listed, and nothing else; the message names the difference. */
        fun assertSameLines(allowed: List<String>, found: List<String>) {
            val extra = found.toMutableList().apply { allowed.forEach { remove(it) } }
            val gone = allowed.toMutableList().apply { found.forEach { remove(it) } }
            assertEquals(emptyList(), extra, "not allowed")
            assertEquals(emptyList(), gone, "allowed, but no longer there: take them off the list")
        }

        /** See [KotlinSource]: no comments, no string contents, but the code of string templates, and no backticks. */
        fun code(source: String): String = KotlinSource.code(source)

        /** A call or a constructor reference; the type in a signature or an import does not count. */
        fun mints(type: String) = Regex("""::\s*$type\b|\b$type\s*\(""")

        /** A call or a reference of a type's internal factory, also through its companion or a scope function. */
        fun issues(type: String) = Regex(
            """\b$type\s*(\.\s*Companion\s*)?(\.|::)\s*issue\w*|\b$type\s*\.\s*Companion\b|\bwith\s*\(\s*$type\b|""" +
                """\b$type\s*\.\s*(run|let|apply|also)\b""",
        )

        /** The demo cluster by any name ([noStepOfAWriteKnowsTheDemo]). */
        val DEMO = Regex("(?i)demo")

        /**
         * A window holder that opens a window in any form: a call with or without a receiver (`with(window) { open(…) }`)
         * or a reference. Not `sessions.open` or `sessions::open`, which open a session, and not a declaration.
         */
        val OPENS = Regex("""(?<!sessions\.)(?<!fun )\bopen\s*\(|(?<!sessions)::\s*open\b""")

        /** The session's write port by name; the gateway's `override val writes` declares it. */
        val WRITE_PORT = Regex("""(?<!val )\bwrites\b""")

        val ALIAS = Regex("""^\s*import\s+\S+\s+as\s|\btypealias\s""", RegexOption.MULTILINE)

        /**
         * The `expect` and `actual` declarations of main code outside `domain` today, each as often as it occurs: the
         * database driver's lock, an `expect` class whose `actual`s are classes of their own.
         */
        val PLATFORM_DECLARATIONS = listOf(
            "data-db/src/commonMain/kotlin/io/github/johnnycube/$APP/data/db/LazySqlDriver.kt: expect class DriverLock",
            "data-db/src/androidMain/kotlin/io/github/johnnycube/$APP/data/db/DriverLock.android.kt: actual class DriverLock",
            "data-db/src/androidMain/kotlin/io/github/johnnycube/$APP/data/db/DriverLock.android.kt: actual fun withLock",
            "data-db/src/jvmMain/kotlin/io/github/johnnycube/$APP/data/db/DriverLock.jvm.kt: actual class DriverLock",
            "data-db/src/jvmMain/kotlin/io/github/johnnycube/$APP/data/db/DriverLock.jvm.kt: actual fun withLock",
        )

        /**
         * The modifier `expect` or `actual` in [code]: the word, followed by another word or an annotation, as a modifier
         * always is. Not a name: one after `.`, `::` or `@` (a label), one followed by `=`, `(`, an operator or `as`,
         * `is`, `in` or `else`, which no declaration can follow, or a template's name (`"$actual"`, which [code] leaves as
         * `"" actual `).
         */
        private val PLATFORM_MODIFIER =
            Regex("""(?<![\w.@:$])(?<!"" )\b(expect|actual)\b(?=\s*(?:@[\[\w]|[\p{L}_]))(?!\s+(?:as|is|in|else)\b)""")

        /** The keywords that start a declaration, and the name each is reported as. */
        private val DECLARATION_KEYWORDS = setOf("class", "interface", "object", "fun", "val", "var", "typealias", "constructor")

        /**
         * Every `expect` or `actual` modifier in [code] ([KotlinSource.code]), with the declaration it marks: `expect class
         * Held`, `actual fun withLock`, `actual typealias Held`. Whatever stands between the modifier and the declaration's
         * keyword is skipped: other modifiers and annotations, with nested arguments or in brackets. A modifier whose
         * declaration cannot be read is still reported, as `expect ?` or `actual ?`, so the scan never depends on reading it.
         */
        fun platformDeclarations(code: String): List<String> =
            PLATFORM_MODIFIER.findAll(code).map { "${it.value} ${declarationAfter(code, it.range.last + 1) ?: "?"}" }.toList()

        /** The keyword and name of the declaration that starts at or after [from], past modifiers and annotations. */
        private fun declarationAfter(code: String, from: Int): String? {
            var at = from
            fun skipSpace() {
                while (at < code.length && code[at].isWhitespace()) at++
            }
            fun word(): String {
                val start = at
                while (at < code.length && (code[at].isLetterOrDigit() || code[at] == '_')) at++
                return code.substring(start, at)
            }

            // Past a balanced bracket or parenthesis that starts at [at]; false if it never closes.
            fun skipBalanced(): Boolean {
                var depth = 0
                while (at < code.length) {
                    when (code[at++]) {
                        '(', '[' -> depth++
                        ')', ']' -> if (--depth == 0) return true
                    }
                }
                return false
            }
            repeat(MAX_MODIFIERS) {
                skipSpace()
                if (at >= code.length) return null
                if (code[at] == '@') {
                    at++
                    if (at < code.length && code[at] == '[') {
                        if (!skipBalanced()) return null
                    } else {
                        // A name, dotted or with a use-site target, and its arguments.
                        while (at < code.length && (code[at].isLetterOrDigit() || code[at] in "_.:")) at++
                        skipSpace()
                        if (at < code.length && code[at] == '(' && !skipBalanced()) return null
                    }
                    return@repeat
                }
                val keyword = word().ifEmpty { return null }
                if (keyword !in DECLARATION_KEYWORDS) return@repeat
                skipSpace()
                // `fun interface` is an interface.
                if (keyword == "fun" && code.startsWith("interface", at) && !code.getOrElse(at + 9) { ' ' }.isLetterOrDigit()) {
                    at += 9
                    skipSpace()
                    return "interface ${word()}".trim()
                }
                if (keyword == "constructor") return keyword
                // A function's or property's type parameters come before its receiver and name.
                if (code.startsWith("<", at)) {
                    var depth = 0
                    while (at < code.length) {
                        when (code[at++]) {
                            '<' -> depth++
                            '>' -> if (--depth == 0) break
                        }
                    }
                    skipSpace()
                }
                val start = at
                while (at < code.length && (code[at].isLetterOrDigit() || code[at] in "_.")) at++
                return "$keyword ${code.substring(start, at)}".trim()
            }
            return null
        }

        /** How many modifiers and annotations may stand before a declaration's keyword before the scan gives up reading it. */
        private const val MAX_MODIFIERS = 20

        /**
         * Whether a source makes a confirmation: `Confirmation.<kind>`, a reference, an import of one or an alias of
         * the class, or a call of anything named like a kind (`Ok.Sheet()` after `import … as Ok`, `with(Confirmation)`).
         */
        val CONFIRMATION_MADE = Regex(
            """\bConfirmation\s*\.\s*($CONFIRMATIONS)\b|::\s*($CONFIRMATIONS)\b|import\s+[\w.]*\bConfirmation\s*\.|""" +
                """import\s+[\w.]*\bConfirmation\b[\w.]*\s+as\b|typealias\s+\w+\s*=\s*[\w.]*\bConfirmation\b|""" +
                """\b($CONFIRMATIONS)\s*\(""",
        )

        val TYPED_TEXT_FILLED = Regex("""\btype\s*\(|::\s*type\b""")

        /** A dotted name with any whitespace around its dots, as the compiler reads it. */
        private fun dotted(name: String) = name.split('.').joinToString("""\s*\.\s*""")

        /**
         * Reflection, which reaches what `internal` hides; the same in pock8s and poctos:
         * - a class by name or by a class loader; its methods, constructors, fields, nested classes or instance, by
         *   property, by getter (called or as a function reference), or bare as inside `with(type) { … }`; a new
         *   instance (`DocumentBuilderFactory`'s factory method is no reflection);
         * - access overrides, method handles, `Unsafe`, `ServiceLoader`, and the packages `java.lang.reflect`,
         *   `java.lang.invoke`, `kotlin.reflect` (all of it: `KClass` and `typeOf` too), `kotlin.jvm.internal`,
         *   `sun.misc` and `jdk.internal`;
         * - JavaBeans (`java.beans`, the `Introspector`, its descriptors), scripting (`javax.script`) and
         *   deserialisation (`ObjectInputStream`), which build objects or call methods by name;
         * - a class object kept or handled: `X::class` only as an argument or for its name, `X::class.java` only as an
         *   argument, never in `with(…)`, and no `javaClass` and no `.kotlin`. A `KClass`'s `members` would otherwise
         *   need its own rule, and `members` alone names poctos's cluster and etcd members;
         * - `Class<…>` or `KClass<…>` as a type or in a cast.
         * Allowed by name, for pock8s: its JSON helpers `Objects.fields` and `Fixtures.fields` and a selector's `fields`;
         * and an `Intent(…, X::class.java)` whose flags are added after the call (`LoginLinkActivity`).
         */
        val REFLECTION = Regex(
            listOf(
                """\bClass\s*(\.|::)\s*forName\b|::\s*forName\b|\b(loadClass|defineClass)\b""",
                """\b(ClassLoader|classLoader|contextClassLoader)\b|\bServiceLoader\b""",
                """\bgetDeclared\w*|\bdeclared(Constructors?|Methods?|Fields?|Classes|Members|Functions)\b""",
                """\bget(Declared)?(Methods?|Constructors?|Fields?|Classes|DeclaredClasses)\b""",
                """::\s*(methods|constructors|classes|nestedClasses|members|declared\w*)\b""",
                """\bK?Class\s*<|:\s*K?Class\b|\bas\??\s*K?Class\b""",
                """\b(methods|constructors|classes|nestedClasses|sealedSubclasses)\b|\.\s*objectInstance\b""",
                """(?<!\b(?:Objects|Fixtures|selectors))\.\s*fields\b""",
                """(?<!DocumentBuilderFactory\.)\bnewInstance\b""",
                """\b(isAccessible|setAccessible|trySetAccessible)\b""",
                """\b${dotted("java.lang.reflect")}\b|\b${dotted("java.lang.invoke")}\b|\bMethodHandles?\b|\bVarHandle\b""",
                """\b${dotted("kotlin.reflect")}\b|\b${dotted("kotlin.jvm.internal")}\b""",
                """\b${dotted("sun.misc")}\b|\b${dotted("jdk.internal")}\b|\bUnsafe\b""",
                """\b${dotted("java.beans")}\b|\b(Introspector|BeanInfo|MethodDescriptor|PropertyDescriptor)\b""",
                """\b(methodDescriptors|propertyDescriptors)\b""",
                """\b${dotted("javax.script")}\b|\bScriptEngine\w*|\bObjectInputStream\b""",
                """\bjavaClass\b|(?<!\bimport\s[\w.]{0,200})\.\s*kotlin\b""",
                """::\s*class\b(?!\s*(\.\s*java\s*)?[,)](?!\s*\.(?!\s*addFlags\b))|\s*\.\s*(simpleName|qualifiedName)\b)""",
                """\bwith\s*\(\s*[\w.]*::\s*class\b""",
            ).joinToString("|"),
        )

        /** A name of the Java platform in code, by import or fully qualified: `java`, `javax`, `jdk`, `sun`, `com.sun`. */
        private val JAVA_NAME = Regex("""(?<!\.\s{0,20})\b(javax?|jdk|sun|com\s*\.\s*sun)((\s*\.\s*\w+)+)(\s*\.\s*\*)?""")

        /** The Java classes [code] names: each name up to its first capitalised segment, or the whole name if it has none. */
        fun javaClasses(code: String): Set<String> = JAVA_NAME.findAll(code).map { match ->
            val parts = match.value.replace(Regex("""\s+"""), "").split('.')
            val type = parts.indexOfFirst { it.first().isUpperCase() }
            (if (type < 0) parts else parts.take(type + 1)).joinToString(".")
        }.toSet()

        /**
         * Where [code] names [type] other than as a type: an allow-list of type positions, not a list of the shapes a call
         * may take. The name is a type after `:` (not `::` or `?:`), in a type argument list,
         * after `is`, `!is`, `as` or `as?`, or in an import without `as`, each time with an optional package before it and
         * nothing after it that reads it as a value (`.`, `?.`, `::`, `(`). Anything else is the companion or the
         * constructor used as a value.
         */
        fun usedAsValue(code: String, type: String): Sequence<Int> =
            Regex("""\b$type\b""").findAll(code).filterNot { isTypePosition(code, it.range) }.map { it.range.first }

        private val READ_AS_VALUE = Regex("""\s*(\?\s*\.|\.|::|\()""")
        private val PACKAGE_BEFORE = Regex("""(?:\b[a-z_]\w*\s*\.\s*)+$""")
        private val TYPE_KEYWORD = Regex("""(?<![\w!])(?:!?is|as\??)$""")
        private val IMPORT_AS = Regex("""\bas\b""")

        private fun isTypePosition(code: String, name: IntRange, depth: Int = 0): Boolean {
            if (READ_AS_VALUE.matchAt(code, name.last + 1) != null) return false
            val line = code.substring(code.lastIndexOf('\n', name.first) + 1).substringBefore('\n').trimStart()
            if (line.startsWith("import ")) return !IMPORT_AS.containsMatchIn(line)
            val start = maxOf(0, name.first - 200)
            val near = code.substring(start, name.first)
            val before = (PACKAGE_BEFORE.find(near)?.let { near.substring(0, it.range.first) } ?: near).trimEnd()
            return (before.endsWith(":") && !before.endsWith("::") && !before.endsWith("?:")) ||
                opensTypeArguments(code, start + before.length - 1, depth) ||
                TYPE_KEYWORD.containsMatchIn(before) || (before.endsWith(",") && inTypeArguments(code, start, before, depth))
        }

        /**
         * Whether the `<` at [at] opens a type argument list, not a comparison. Three things
         * must hold: a capitalised name before it (`List<`, `Map <`; a generic call with a lower-case name, `listOf<T>()`,
         * counts as a value, which keeps the scan on the strict side); that name is itself in a type position or the
         * result of a function type (`(Int) -> List<…>`), so `Int.MAX_VALUE < 2` is a comparison; and a matching `>`
         * closes the list with nothing but types in it: capitalised names with an optional package, `*`, `?`, `in` and
         * `out`, nested lists, commas and spaces. A `(`, a number or any operator before the `>` ends it as a comparison.
         */
        private fun opensTypeArguments(code: String, at: Int, depth: Int): Boolean {
            if (at < 0 || code[at] != '<' || depth > MAX_TYPE_NESTING) return false
            val owner = CAPITALISED_BEFORE.find(code.substring(maxOf(0, at - 200), at)) ?: return false
            val ownerStart = maxOf(0, at - 200) + owner.range.first
            val ownerName = Regex("""[A-Z]\w*""").matchAt(code, ownerStart) ?: return false
            val afterArrow = code.substring(maxOf(0, ownerStart - 200), ownerStart).trimEnd().endsWith("->")
            if (!afterArrow && !isTypePosition(code, ownerName.range, depth + 1)) return false
            var open = 0
            var index = at
            while (index < code.length && index < at + MAX_TYPE_ARGUMENTS) {
                val char = code[index]
                when {
                    char == '<' -> open++
                    char == '>' -> {
                        if (code[index - 1] == '-') return false
                        open--
                        if (open == 0) return typeArguments(code.substring(at + 1, index))
                    }
                    !(char.isLetterOrDigit() || char in "_ .,?*") -> return false
                }
                index++
            }
            return false
        }

        /** Whether every argument of a type argument list's text, nested lists included, reads as a type. */
        private fun typeArguments(text: String): Boolean = text.split('<', '>', ',').all { part ->
            val bare = part.trim().removeSuffix("?").trim().removePrefix("in ").removePrefix("out ").trim()
            bare.isEmpty() || bare == "*" || TYPE_NAME.matches(bare)
        }

        private val CAPITALISED_BEFORE = Regex("""\b[A-Z]\w*\s*$""")
        private val TYPE_NAME = Regex("""([a-z_]\w*\s*\.\s*)*[A-Z]\w*(\s*\.\s*[A-Z]\w*)*""")
        private const val MAX_TYPE_ARGUMENTS = 300
        private const val MAX_TYPE_NESTING = 8

        /** The code view of [usedAsValue]: [code], with the backticked names that are no plain identifier renamed. */
        fun valueView(source: String): String = KotlinSource.valueCode(source)

        /**
         * Whether [before], which starts at [start] in [code], ends in a type argument list: the nearest unclosed bracket
         * on its line is `<`, and it opens one.
         */
        private fun inTypeArguments(code: String, start: Int, before: String, depth: Int): Boolean {
            var open = 0
            var at = before.length - 1
            while (at >= 0 && before[at] != '\n') {
                val char = before[at]
                when {
                    char == '>' && at > 0 && before[at - 1] == '-' -> at--
                    char in ")]}>" -> open++
                    char in "([{<" -> if (open == 0) return opensTypeArguments(code, start + at, depth) else open--
                }
                at--
            }
            return false
        }

        /** The top-level package names a library on a gateway's classpath starts with, by import or fully qualified. */
        private val QUALIFIED =
            Regex("""(?<!\.\s{0,20})\b(io|okhttp3|okio|com|org|net|dev|kotlinx|kotlin|android|androidx)(\s*\.\s*\w+)+(\s*\.\s*\*)?""")

        private val IMPORT = Regex("""^\s*import\s+(\w+(\s*\.\s*\w+)*(\s*\.\s*\*)?)""", RegexOption.MULTILINE)

        /**
         * The names [code] uses by import or fully qualified, each up to its first capitalised segment (a class), or whole
         * (a function, a star import). Package and import lines are judged by their import only; Java's are left out.
         */
        fun gatewayNames(code: String): Set<String> {
            fun name(found: String): String {
                val parts = found.replace(Regex("""\s+"""), "").split('.').filter { it.isNotEmpty() }
                val type = parts.indexOfFirst { it.first().isUpperCase() }
                return (if (type < 0) parts else parts.take(type + 1)).joinToString(".")
            }
            val imports = IMPORT.findAll(code).map { name(it.groupValues[1]) }
            val body = code.lines().filterNot {
                it.trimStart().startsWith("import ") || it.trimStart().startsWith("package ")
            }.joinToString("\n")
            return (imports + QUALIFIED.findAll(body).map { name(it.value) })
                .filterNot { it.startsWith("java.") || it.startsWith("javax.") || it.startsWith("com.sun.") }
                .toSet()
        }

        /** The request APIs no main code outside the gateways names ([noOtherMainCodeNamesARequestApi]). */
        val REQUEST_APIS = listOf("okhttp3.", "com.squareup.wire.", "io.grpc.", "dev.talos.api.", "io.ktor.client.request.")

        private val JDK_HTTP = Regex("""\bjava\s*\.\s*net\s*\.\s*(http\s*\.\s*\w+|HttpURLConnection|HttpsURLConnection)\b""")

        fun requestApis(code: String): List<String> =
            gatewayNames(code).filter { name -> REQUEST_APIS.any { name.startsWith(it) } }.sorted() +
                JDK_HTTP.findAll(code).map { it.value.replace(Regex("""\s+"""), "") }.distinct()

        fun allowedBy(entry: String, name: String): Boolean = if (entry.endsWith('.')) name.startsWith(entry) else name == entry

        fun allowedInGateway(name: String): Boolean = GATEWAY_NAMES.any { allowedBy(it, name) }

        /** The `java.lang` names Kotlin imports by default that start a process or a thread, walk the stack or load code. */
        val JAVA_LANG = Regex(
            """\b(ProcessBuilder|ProcessHandle|Process|Runtime|Thread|ThreadGroup|StackWalker|ModuleLayer)\b|""" +
                """\bSystem\s*(\.|::)\s*(load|loadLibrary|mapLibraryName)\b|""" +
                """\bkotlin\s*\.\s*concurrent\s*\.\s*(thread|timer|fixedRateTimer|\*)""",
        )

        /** An opt-in in a build or properties file, in any spelling: `-opt-in=`, `-Xopt-in=`, `optIn`. */
        val OPT_IN = Regex("""opt-?in""", RegexOption.IGNORE_CASE)

        /** Every opt-in flag of the repository's build files, line by line ([onlyTheTestFixturesOptIntoASecondWriteAuthority]). */
        val OPT_IN_FLAGS = listOf(
            // The test fixtures' marker, for the test compilations by their own names; and the write fence reading what
            // every compilation enables, for checkCompileClasspaths and the canary.
            "build.gradle.kts: val testOptIns = listOf(\"-opt-in=\$fenceFixtureMarker\", \"-opt-in=\$fenceConfirmationMarker\")",
            "build.gradle.kts: if (isTest(compilation)) compilerOptions.freeCompilerArgs.addAll(testOptIns)",
            "build.gradle.kts: val optIns = options.optIn.get() + " +
                "compilation.allKotlinSourceSets.flatMap { it.languageSettings.optInAnnotationsInUse }",
            "build.gradle.kts: silenced + options.freeCompilerArgs.get() + optIns.map { \"-opt-in=\$it\" }",
            "domain-testing/build.gradle.kts: compilerOptions.freeCompilerArgs.add(\"-opt-in=io.github.johnnycube.$APP.domain.write.SecondWriteAuthority\")",
            // The confirmation sheet's module alone makes confirmations in main code.
            "ui-kit/build.gradle.kts: compilerOptions.freeCompilerArgs.add(\"-opt-in=io.github.johnnycube.$APP.domain.write.ConfirmationMaker\")",
            // The write channel, the one module that may write with talos-kmp.
            "data-talos-writes/build.gradle.kts: compilerOptions { optIn.add(\"io.github.johnnycube.taloskmp.writes.TalosWriteApi\") }",
            // Kotlin's ABI validation, whose dump WriterBytecodeTest reads; a build-script API, no flag.
            "data-talos-writes/build.gradle.kts: @OptIn(ExperimentalAbiValidation::class)",
        )

        /** The UI modules' test source sets opt into Compose's test API; that line is no write authority's business. */
        const val COMPOSE_TEST_API = "languageSettings.optIn(\"androidx.compose.ui.test.ExperimentalTestApi\")"

        /** The marker on the constructors of a confirmation, by name or by the root build file's constant. */
        val CONFIRMATION_MARKER_NAMED = Regex("""\bConfirmationMaker\b|\bfenceConfirmationMarker\b""")

        /**
         * Where [CONFIRMATION_MARKER_NAMED] may stand: the file that declares the marker and the confirmations, the root
         * build file (the test compilations, `checkCompileClasspaths`) and `ui-kit`'s build file.
         */
        val CONFIRMATION_MARKER_HOMES = setOf(
            "domain/src/commonMain/kotlin/io/github/johnnycube/$APP/domain/write/WriteDecisions.kt",
            "build.gradle.kts",
            "ui-kit/build.gradle.kts",
        )

        /** The two internal opt-in markers of the write authority's test-only factories, by name. */
        val MARKERS = Regex("""\b(SecondWriteAuthority|WriteAuthorityFixture)\b""")

        /** Where [MARKERS] may be named: the domain and `domain-testing` (sources and build file) and the root build file. */
        val MARKER_HOMES =
            listOf("domain/src/commonMain/", "domain-testing/src/commonMain/", "domain-testing/build.gradle.kts", "build.gradle.kts")

        /** In the root build file only, once: every Kotlin compilation fails on a suppressed error. */
        const val ERROR_SUPPRESSION_IS_AN_ERROR = "\"-Xwarning-level=ERROR_SUPPRESSION:error\""

        /**
         * Flags that suppress the visibility errors, undo [ERROR_SUPPRESSION_IS_AN_ERROR] or open a module to another; and
         * the suppressions the compiler accepts although they reach past the write authority's fences: `DEPRECATION_ERROR`
         * guards Metro's generated factory, which calls a private `@Inject` constructor (`X.MetroFactory.newInstance`),
         * and `OPT_IN_USAGE_ERROR` guards the test-only factories of the authority (`SecondWriteAuthority`). Nothing in
         * the repository suppresses either, and no source names the generated factory.
         */
        private val FORBIDDEN = Regex(
            """"INVISIBLE_[A-Z_]+"|-Xfriend-paths|friendPaths|-Xdont-warn-on-error-suppression|-Xsuppress-version-warnings""" +
                """|-Xwarning-level|ERROR_SUPPRESSION|-Xsuppress-warning""" +
                """|"DEPRECATION_ERROR"|"OPT_IN_[A-Z_]+"|\bMetroFactory\b""",
            // The compiler matches a suppressed name ignoring case: `"invisible_reference"` counts.
            RegexOption.IGNORE_CASE,
        )

        private val SUPPRESS = Regex("""@(\w+:)?(kotlin\.)?Suppress\s*\(""")

        /** Every `Suppress` of the code, and the two shapes it may take: `@Suppress(` and `@file:Suppress(`. */
        private val SUPPRESS_TOKEN = Regex("""\bSuppress\b""")
        private val PLAIN_SUPPRESS = Regex("""@(file:)?Suppress\(""")

        private val SUPPRESS_ALIAS = Regex("""import\s+kotlin\.Suppress\s+as\s|typealias\s+\w+\s*=\s*(kotlin\.)?Suppress\b""")

        /**
         * One warning's name as a plain literal, spelled as the compiler names it: upper-case ASCII letters, digits and
         * underscores, no concatenation, no constant, no template; or one of [OTHER_TOOLS_NAMES]. Kotlin 2.5 matches a
         * suppressed name ignoring case (`"invisible_reference"`, `"Opt_In_Usage_Error"`, even with a dotless `ı`) but
         * raises `ERROR_SUPPRESSION` only for the upper-case spelling, so any other spelling slipped past both the
         * compiler and a case-sensitive deny-list.
         */
        private val PLAIN_NAME = Regex("""\s*"[A-Z][A-Z0-9_]*"\s*""")

        /**
         * Names of other tools' rules, which the compiler ignores; each spelled exactly as here. None of them, in any
         * case, is the name of a compiler diagnostic: they have no underscore.
         */
        private val OTHER_TOOLS_NAMES =
            setOf(
                "MagicNumber",
                "CyclomaticComplexMethod",
                "SuspendFunSwallowedCancellation",
                "SwallowedException",
                "SuspendFunInFinallySection",
            )
                .map { "\"$it\"" }
                .toSet()

        private fun plainName(argument: String): Boolean =
            (PLAIN_NAME.matches(argument) || argument.trim() in OTHER_TOOLS_NAMES) &&
                !argument.contains("INVISIBLE", ignoreCase = true)

        /**
         * Every rule on the suppressions runs on one text: the code without comments, its backticks gone as the compiler
         * reads them, its strings kept (``@`Suppress`(X)`` hid its arguments from a rule on the raw
         * text). A backticked `Suppress` in the code is refused outright.
         */
        fun suppressesVisibility(text: String): Boolean {
            val code = KotlinSource.withoutComments(text)
            return FORBIDDEN.containsMatchIn(text) || FORBIDDEN.containsMatchIn(code) || SUPPRESS_ALIAS.containsMatchIn(code) ||
                backtickedSuppress(text) || otherSuppress(code) ||
                SUPPRESS.findAll(code).any { annotation ->
                    val arguments = argumentsAfter(code, annotation.range.last + 1) ?: return@any true
                    arguments.split(',').filter { it.isNotBlank() }.any { !plainName(it) }
                }
        }

        private val BACKTICKED_SUPPRESS = Regex("""`\s*Suppress\s*`""")
        private const val BACKTICKED_MARK = "BacktickedSuppressInTheCode"

        /** A backticked `Suppress` in the code, a string template's included, but not in a comment or a string. */
        private fun backtickedSuppress(text: String): Boolean =
            BACKTICKED_SUPPRESS.containsMatchIn(text) &&
                BACKTICKED_MARK in KotlinSource.code(text.replace(BACKTICKED_SUPPRESS, BACKTICKED_MARK))

        /** A `Suppress` in [code] that is not the start of `@Suppress(` or `@file:Suppress(`. */
        private fun otherSuppress(code: String): Boolean = SUPPRESS_TOKEN.findAll(code).any { token ->
            val start = code.lastIndexOf('@', token.range.first).takeIf { it >= 0 && token.range.first - it <= "@file:".length }
            start == null || PLAIN_SUPPRESS.matchAt(code, start)?.range?.last != token.range.last + 1
        }

        /** The text between the opening parenthesis before [from] and its closing one, or null if it never closes. */
        private fun argumentsAfter(text: String, from: Int): String? {
            var depth = 1
            for (index in from until text.length) {
                when (text[index]) {
                    '(' -> depth++
                    ')' -> if (--depth == 0) return text.substring(from, index)
                }
            }
            return null
        }
    }
}
