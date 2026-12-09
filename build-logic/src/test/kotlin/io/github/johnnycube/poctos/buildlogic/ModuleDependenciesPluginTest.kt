package io.github.johnnycube.poctos.buildlogic

import org.gradle.testkit.runner.GradleRunner
import org.gradle.testkit.runner.TaskOutcome
import java.io.File
import java.nio.file.Files
import kotlin.test.AfterTest
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertTrue

/**
 * Builds a small project with Gradle TestKit and shows that a deliberate layer violation fails `check`, which is the
 * acceptance test of backlog task M0-2 for the Gradle half of the rule. Plain `java-library` modules keep it fast; the
 * rule only reads declared dependencies, so the plugin type of a module does not matter.
 */
class ModuleDependenciesPluginTest {
    private val projectDir: File = Files.createTempDirectory("module-dependencies").toFile()

    @AfterTest
    fun cleanUp() {
        projectDir.deleteRecursively()
    }

    private fun write(path: String, content: String) {
        File(projectDir, path).apply { parentFile.mkdirs() }.writeText(content.trimIndent())
    }

    private fun module(name: String, dependencies: String = "") {
        write(
            "$name/build.gradle.kts",
            """
            plugins { `java-library` }
            dependencies {
            $dependencies
            }
            """,
        )
    }

    private fun setUpProject(vararg modules: String) {
        write("settings.gradle.kts", "include(${modules.joinToString { "\":$it\"" }})")
        write("build.gradle.kts", """plugins { id("poctos.module-dependencies") }""")
    }

    private fun runner(vararg arguments: String) = GradleRunner.create()
        .withProjectDir(projectDir)
        .withPluginClasspath()
        .withArguments(*arguments, "--stacktrace")

    @Test
    fun `a valid graph passes check`() {
        setUpProject("domain", "ui-kit", "feature-list", "domain-testing")
        module("domain", """testImplementation(project(":domain-testing"))""")
        module("domain-testing", """implementation(project(":domain"))""")
        module("ui-kit", """api(project(":domain"))""")
        module("feature-list", """implementation(project(":domain")); implementation(project(":ui-kit"))""")

        val result = runner("check").build()

        assertEquals(TaskOutcome.SUCCESS, result.task(":feature-list:checkModuleDependencies")?.outcome)
        assertEquals(TaskOutcome.SUCCESS, result.task(":domain:checkModuleDependencies")?.outcome)
    }

    @Test
    fun `a feature that uses an adapter fails check`() {
        setUpProject("domain", "data-talos", "feature-list")
        module("domain")
        module("data-talos", """implementation(project(":domain"))""")
        module("feature-list", """implementation(project(":data-talos"))""")

        val result = runner("check", "--continue").buildAndFail()

        assertEquals(TaskOutcome.FAILED, result.task(":feature-list:checkModuleDependencies")?.outcome)
        assertTrue(result.output.contains(":feature-list (feature) must not depend on :data-talos (data-talos)"), result.output)
    }

    @Test
    fun `talos-kmp outside data-talos fails`() {
        setUpProject("domain", "feature-list")
        module("domain")
        module("feature-list", """implementation("io.github.johnnycube:talos-kmp-client:0.1.0")""")

        val result = runner("checkModuleDependencies").buildAndFail()

        assertTrue(result.output.contains("Only data-talos and data-talos-writes may use talos-kmp"), result.output)
    }

    @Test
    fun `a module without a layer fails`() {
        setUpProject("domain", "utils")
        module("domain")
        module("utils")

        val result = runner("checkModuleDependencies").buildAndFail()

        assertTrue(result.output.contains("no layer for module name 'utils'"), result.output)
    }
}
