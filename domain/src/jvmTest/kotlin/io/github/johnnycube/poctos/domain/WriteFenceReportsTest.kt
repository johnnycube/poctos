package io.github.johnnycube.poctos.domain

import java.io.File
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertTrue
import kotlin.test.fail

/**
 * The write fence ran in this build and passed, in every module. Build-logic's `checkCompileClasspaths` judges
 * what each Kotlin compilation of a module really compiles against (the library's writes artifact and write marker only
 * in the write channel, no test output on a main classpath, no test fixtures' marker in a main compilation), and
 * `checkWriteFence` in each gateway runs the compiler canary. The root build file wires both and runs this test after
 * all of them, in a task of its own (`checkWriteFenceReports`, part of the domain's `check`), so the domain's `jvmTest`
 * stays a fast loop. It hands the test this build's id, the root's list of modules, the gateways and, per module, the
 * compilations the root itself found.
 *
 * A check switched off, skipped or left out leaves no report of this build; a check fed fewer compilations than the
 * module has names other ones; either fails here. The same in pock8s and poctos.
 */
class WriteFenceReportsTest {
    private val repository = File("..").canonicalFile

    @Test
    fun everyModuleChecksItsCompileClasspaths() {
        val id = property("buildId")
        val modules = property("modules").split(',').filter { it.isNotEmpty() }
        assertTrue(modules.size > MIN_MODULES && "domain" in modules && "app-android" in modules, "modules: $modules")
        val bad = modules.flatMap { name ->
            val lines = report(name, "compile-classpaths.txt")
            val expected = System.getProperty("$APP.fence.compilations.$name").orEmpty().split(',').filter { it.isNotEmpty() }.sorted()
            val judged = lines.filter {
                it.startsWith("compilation ")
            }.map { it.removePrefix("compilation ").substringBefore(' ') }.sorted()
            buildList {
                when {
                    lines.firstOrNull() != "build-id: $id" -> add("$name: no report of this build")
                    judged != expected -> add("$name: judged $judged, but compiles $expected")
                    lines.last() != "OK" -> add("$name: ${lines.last()}")
                }
            }
        }
        assertEquals(emptyList(), bad)
        assertTrue(
            modules.count {
                System.getProperty("$APP.fence.compilations.$it").orEmpty().isNotEmpty()
            } > MIN_MODULES,
            "modules that compile code",
        )
    }

    /**
     * The canary compiled every snippet of its corpus, and the corpus is as large as this test says: deleting the
     * corpus, or a snippet, fails here, not only in the canary that no longer sees it. A new snippet
     * raises [SNIPPETS].
     */
    @Test
    fun everyGatewayRanTheCanary() {
        val id = property("buildId")
        val gateways = property("gateways").split(',').filter { it.isNotEmpty() }
        assertTrue(GATEWAY in gateways, "gateways: $gateways")
        assertEquals(SNIPPETS.keys, gateways.toSet(), "every gateway runs the canary, the write channel too")
        assertEquals(emptyList(), canaryProblems(id, gateways, "writeFence", "write-fence.txt", SNIPPETS))
    }

    /**
     * The confirmation fence's canary ran in the feature, whose snippets make a confirmation and must not compile,
     * and in `ui-kit`, whose twins must; its corpus is as large as this test says.
     */
    @Test
    fun everyConfirmationCanaryRan() {
        val id = property("buildId")
        val canaries = property("confirmationCanaries").split(',').filter { it.isNotEmpty() }
        assertEquals(CONFIRMATION_SNIPPETS.keys, canaries.toSet(), "a feature and the confirmation sheet's module run the canary")
        assertEquals(emptyList(), canaryProblems(id, canaries, "confirmationFence", "confirmation-fence.txt", CONFIRMATION_SNIPPETS))
    }

    private fun canaryProblems(id: String, modules: List<String>, corpusFolder: String, reportName: String, sizes: Map<String, Int>) =
        modules.mapNotNull { name ->
            val lines = report(name, reportName)
            val corpus = repository.resolve("build-logic/src/main/resources/$corpusFolder/$name")
                .listFiles { file -> file.extension == "snippet" }.orEmpty().size
            val compiled = lines.firstOrNull { it.startsWith("snippets: ") }?.removePrefix("snippets: ")?.toIntOrNull()
            val mustFail = name in MUST_FAIL
            when {
                lines.firstOrNull() != "build-id: $id" -> "$name: no canary report of this build"
                lines.last() != "OK" -> "$name: ${lines.last()}"
                "must fail: $mustFail" !in lines -> "$name: the canary did not run with must fail: $mustFail"
                compiled != corpus || corpus != sizes.getValue(name) ->
                    "$name: the canary compiled $compiled snippets of a corpus of $corpus; expected ${sizes.getValue(name)}"
                else -> null
            }
        }

    private fun report(module: String, name: String): List<String> =
        repository.resolve("$module/build/reports/$name").let { if (it.isFile) it.readLines() else emptyList() }

    private fun property(name: String): String =
        System.getProperty("$APP.fence.$name") ?: fail("$APP.fence.$name is set by the root build file; run checkWriteFenceReports")

    private companion object {
        const val APP = "poctos"
        const val GATEWAY = "data-talos"
        const val MIN_MODULES = 10

        /**
         * How many snippets each gateway's corpus holds: the gateway's negatives, each line with the errors
         * it must get, and the write channel's positive controls, which must compile.
         */
        val SNIPPETS = mapOf("data-talos" to 9, "data-talos-writes" to 3)

        /**
         * How many snippets each confirmation canary's corpus holds: the feature's six shapes must not compile,
         * `ui-kit`'s three twins must.
         */
        val CONFIRMATION_SNIPPETS = mapOf("feature-machines" to 6, "ui-kit" to 3)

        /**
         * The canaries whose every snippet must fail: the gateway's and the feature's. A snippet
         * there without `// expect:` fails the canary instead of passing as a positive control.
         */
        val MUST_FAIL = setOf(GATEWAY, "feature-machines")
    }
}
