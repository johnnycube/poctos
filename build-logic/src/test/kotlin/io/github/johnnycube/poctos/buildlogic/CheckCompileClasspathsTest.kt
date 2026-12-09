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
 * Runs `checkCompileClasspaths` on a small build with Gradle TestKit (M4-5): the writes artifact, provided by an
 * included build that substitutes its published coordinates, is found by its identity in the resolved graph; and a
 * test class folder added by `files(…)` to a main classpath is found by its path. Plain `java-library` modules feed the
 * task the way the root build file feeds it from each Kotlin compilation, so the task and the resolution are the real
 * ones; the Kotlin wiring is shown on the app itself (`.notes/`). The same in pock8s and poctos.
 */
class CheckCompileClasspathsTest {
    /** The app's build in `app`, and beside it, as talos-kmp beside the app, the library's build in `library`. */
    private val folder: File = Files.createTempDirectory("compile-classpaths").toFile()
    private val projectDir = File(folder, "app")

    @AfterTest
    fun cleanUp() {
        folder.deleteRecursively()
    }

    private fun write(path: String, content: String) {
        File(projectDir, path).apply { parentFile.mkdirs() }.writeText(content.trimIndent())
    }

    private fun setUp(dataTalos: String, writes: String = "") {
        write(
            "settings.gradle.kts",
            """
            include(":domain", ":data-talos", ":data-talos-writes")
            includeBuild("../library")
            """,
        )
        write("../library/settings.gradle.kts", """include(":talos-kmp-writes")""")
        write(
            "../library/talos-kmp-writes/build.gradle.kts",
            """
            plugins { `java-library` }
            group = "io.github.johnnycube"
            version = "0.3.0"
            """,
        )
        write(
            "build.gradle.kts",
            """
            import io.github.johnnycube.poctos.buildlogic.CheckCompileClasspaths
            import io.github.johnnycube.poctos.buildlogic.CompilationClasspath
            import io.github.johnnycube.poctos.buildlogic.ResolvedModule
            import org.gradle.api.artifacts.component.ProjectComponentIdentifier

            plugins { id("poctos.module-dependencies") }
            val folders = subprojects.associate { it.name to it.projectDir.absolutePath }
            subprojects {
                group = "io.github.johnnycube.app"
                apply(plugin = "java-library")
                val module = this
                val check = tasks.register<CheckCompileClasspaths>("checkCompileClasspaths") {
                    buildId.set("fixture")
                    moduleName.set(module.name)
                    repository.set(rootDir.absolutePath)
                    modules.set(folders)
                    writesModule.set("data-talos-writes")
                    writeMarker.set("lib.writes.WriteMarker")
                    fixtureMarker.set("app.testing.FixtureMarker")
                    report.set(layout.buildDirectory.file("reports/compile-classpaths.txt"))
                }
                afterEvaluate {
                    listOf("compileClasspath" to true, "testCompileClasspath" to false).forEach { (name, main) ->
                        val configuration = configurations.getByName(name)
                        check.configure {
                            compilations.add(
                                provider {
                                    val graph = configuration.incoming.resolutionResult.allComponents.filterNot {
                                        val id = it.id
                                        id is ProjectComponentIdentifier && id.build.buildPath == ":" && id.projectPath == module.path
                                    }.map { component ->
                                        val id = component.id as? ProjectComponentIdentifier
                                        ResolvedModule(
                                            component.moduleVersion?.let { "${'$'}{it.group}:${'$'}{it.name}" }.orEmpty(),
                                            id?.build?.buildPath, id?.projectPath,
                                            component.variants.map { it.displayName },
                                            component.variants.flatMap { v -> v.capabilities.map { "${'$'}{it.group}:${'$'}{it.name}" } },
                                        )
                                    }
                                    CompilationClasspath(name, main, graph, configuration.files.map { it.absolutePath }, emptyList())
                                },
                            )
                        }
                    }
                }
            }
            """,
        )
        write("domain/build.gradle.kts", "")
        write("data-talos/build.gradle.kts", "dependencies {\n$dataTalos\n}")
        write("data-talos-writes/build.gradle.kts", "dependencies {\n$writes\n}")
    }

    private fun runner(vararg arguments: String) = GradleRunner.create()
        .withProjectDir(projectDir)
        .withPluginClasspath()
        .withArguments(*arguments, "--continue", "--stacktrace")

    @Test
    fun `the channel may resolve the writes artifact, and main code reads other modules' main output`() {
        val writes = """implementation("io.github.johnnycube:talos-kmp-writes:0.3.0"); implementation(project(":domain"))"""
        setUp(dataTalos = """implementation(project(":domain"))""", writes = writes)

        val result = runner("checkCompileClasspaths").build()

        assertEquals(TaskOutcome.SUCCESS, result.task(":data-talos-writes:checkCompileClasspaths")?.outcome)
        assertEquals(TaskOutcome.SUCCESS, result.task(":data-talos:checkCompileClasspaths")?.outcome)
        val report = File(projectDir, "data-talos-writes/build/reports/compile-classpaths.txt").readLines()
        assertEquals(listOf("build-id: fixture", "OK"), listOf(report.first(), report.last()), "$report")
    }

    @Test
    fun `the writes artifact anywhere else fails, by its identity under substitution`() {
        setUp(dataTalos = """testImplementation("io.github.johnnycube:talos-kmp-writes:0.3.0")""")

        val result = runner("checkCompileClasspaths").buildAndFail()

        assertEquals(TaskOutcome.FAILED, result.task(":data-talos:checkCompileClasspaths")?.outcome)
        val expected = "testCompileClasspath resolves the writes artifact " +
            "(io.github.johnnycube:talos-kmp-writes, project :talos-kmp-writes of build :library): only the write channel may"
        assertTrue(expected in result.output, result.output)
    }

    @Test
    fun `compiled test classes on a main classpath fail`() {
        setUp(dataTalos = """implementation(project(":domain")); compileOnly(files("../domain/build/classes/java/test"))""")

        val result = runner("checkCompileClasspaths").buildAndFail()

        assertEquals(TaskOutcome.FAILED, result.task(":data-talos:checkCompileClasspaths")?.outcome)
        val folder = File(projectDir, "domain/build/classes/java/test").canonicalFile.path
        assertTrue("compileClasspath compiles against $folder: test output of domain" in result.output, result.output)
        // The same folder on a test classpath is a test reading test output.
        assertTrue("testCompileClasspath compiles against" !in result.output, result.output)
    }
}
