package io.github.johnnycube.poctos.domain

import io.github.johnnycube.poctos.domain.testing.ShippedSources
import java.io.File
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertTrue
import kotlin.test.fail

/**
 * Every module's main code comes from the folders that [WriteGateArchitectureTest] scans. The test needs the reports of every
 * module and a new build id in every build, so it runs in a task of its own (`checkSourceFolderReports`, part of the domain's
 * `check`), and the domain's `jvmTest` stays a fast loop, as with [WriteFenceReportsTest].
 */
class SourceFolderReportsTest {
    private val repository = File("..").canonicalFile

    /**
     * The authority. `checkSourceFolders` of every module (build-logic, wired in the root build file) judges what its
     * main compilations read, and the root build file runs this test after all of them. It hands the test this build's
     * id, the folder of every module (`$APP.modules`, from the root's list of projects, so a module with a Groovy or
     * renamed build file counts too) and, per module that compiles code, the folders and files its main compilations
     * read (`$APP.compiled.<module>`), from the root's own providers and not from what a check was fed.
     *
     * The test collects the files under those itself and fails unless every module's report is of this build, holds
     * the fingerprint of the same files and says OK: a check switched off, skipped or left out leaves no report of this
     * build, and a check fed another map or whose work a build file replaced shows another
     * fingerprint. It also judges the files itself: each lies in its module and is read by the scans, or is the
     * generated code of a main set.
     */
    @Test
    fun everyModuleChecksItsSourceFolders() {
        val id = property("buildId")
        val modules = property("modules").split(',').filter { it.isNotEmpty() }
        assertTrue(modules.size > MIN_MODULES && "domain" in modules && "app-android" in modules, "modules: $modules")
        val shipped = ShippedSources.files(repository, setOf("kt", "java")).map { it.canonicalFile }.toSet()
        val bad = modules.flatMap { name ->
            val dir = repository.resolve(name).canonicalFile
            val report = dir.resolve("build/reports/source-folders.txt")
            val lines = if (report.isFile) report.readLines() else emptyList()
            val roots = System.getProperty("$APP.compiled.$name")?.split(File.pathSeparator)?.filter { it.isNotEmpty() }
            val compiled = ShippedSources.compiled(roots.orEmpty().map(::File))
            buildList {
                when {
                    lines.firstOrNull() != "build-id: $id" -> add("$name: no report of this build")
                    "compiled: ${ShippedSources.fingerprint(compiled)}" !in lines ->
                        add("$name: the check judged other files than the module compiles")
                    lines.last() != "OK" -> add("$name: ${lines.last()}")
                }
                if (roots != null && roots.isEmpty()) add("$name: compiles code, but nothing it reads was found")
                compiled.forEach { file ->
                    val output = file.startsWith(dir.resolve("build"))
                    when {
                        !file.startsWith(dir) -> add("$name compiles ${file.path}: outside the module")
                        output && !ShippedSources.isGenerated(dir, file) -> add("$name compiles ${file.path}: in the build output")
                        !output && file !in shipped -> add("$name compiles ${file.path}: the scans do not read it")
                    }
                }
            }
        }
        assertEquals(emptyList(), bad)
        assertTrue(modules.count { System.getProperty("$APP.compiled.$it") != null } > MIN_MODULES, "modules that compile code")
    }

    private fun property(name: String): String =
        System.getProperty("$APP.$name") ?: fail("$APP.$name is set by the root build file; run the test through Gradle")

    private companion object {
        const val APP = "poctos"
        const val MIN_MODULES = 10
    }
}
