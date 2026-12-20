package io.github.johnnycube.poctos.buildlogic

import org.gradle.testkit.runner.GradleRunner
import org.gradle.testkit.runner.TaskOutcome
import java.io.File
import java.nio.file.Files
import java.util.zip.ZipEntry
import java.util.zip.ZipOutputStream
import kotlin.test.AfterTest
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertTrue

/**
 * Runs `checkCompileClasspaths` on a small build with Gradle TestKit: the writes artifact, provided by an
 * included build that substitutes its published coordinates, is found by its identity in the resolved graph, also when
 * a renamed project substitutes it, and by content in a renamed jar; and a main classpath that reads a jar packed from
 * test output or a folder outside the build is refused, as neither is a resolved artifact or a module's main output.
 * Plain `java-library` modules feed the task the way the root build file feeds it from each Kotlin compilation, so the
 * task and the resolution are the real ones; the Kotlin wiring is shown on the app itself (`.notes/`). The same in
 * pock8s and poctos.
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

    private fun setUp(dataTalos: String, writes: String = "", domain: String = "", substitution: String = "") {
        write(
            "settings.gradle.kts",
            """
            include(":domain", ":data-talos", ":data-talos-writes")
            includeBuild("../library") $substitution
            """,
        )
        write("../library/settings.gradle.kts", """include(":talos-kmp-writes", ":w")""")
        listOf("talos-kmp-writes", "w").forEach {
            write(
                "../library/$it/build.gradle.kts",
                """
                plugins { `java-library` }
                group = "io.github.johnnycube"
                version = "0.3.0"
                """,
            )
        }
        write(
            "build.gradle.kts",
            """
            import io.github.johnnycube.poctos.buildlogic.CheckCompileClasspaths
            import io.github.johnnycube.poctos.buildlogic.CompilationClasspath
            import io.github.johnnycube.poctos.buildlogic.ResolvedArtifact
            import io.github.johnnycube.poctos.buildlogic.ResolvedModule
            import org.gradle.api.artifacts.component.ModuleComponentIdentifier
            import org.gradle.api.artifacts.component.ProjectComponentIdentifier

            plugins { id("poctos.module-dependencies") }
            val folders = subprojects.associate { it.name to it.projectDir.absolutePath }
            val mainClasses = sortedMapOf<String, FileCollection>()
            val mainJars = sortedMapOf<String, Provider<RegularFile>>()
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
                    writesPackage.set("lib.writes")
                    fixtureMarker.set("app.testing.FixtureMarker")
                    confirmationMarker.set("app.guard.ConfirmationMarker")
                    confirmationModule.set("ui-kit")
                    suppressionFlag.set("-Xsome-level=QUIET:error")
                    mainOutputs.set(provider { mainClasses.mapValues { (_, files) -> files.files.map { it.absolutePath } } })
                    mainArchives.set(provider { mainJars.mapValues { (_, file) -> listOf(file.get().asFile.absolutePath) } })
                    platformRoots.set(emptyList())
                    mainVariants.set(setOf("apiElements", "runtimeElements"))
                    report.set(layout.buildDirectory.file("reports/compile-classpaths.txt"))
                }
                afterEvaluate {
                    mainClasses[module.name] = the<SourceSetContainer>()["main"].output.classesDirs
                    mainJars[module.name] = tasks.named<Jar>("jar").flatMap { it.archiveFile }
                    listOf("compileClasspath" to true, "testCompileClasspath" to false).forEach { (name, main) ->
                        val configuration = configurations.getByName(name)
                        check.configure {
                            dependsOn(configuration)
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
                                            component.dependents.map { it.requested.displayName },
                                        )
                                    }
                                    val artifacts = configuration.incoming.artifactView { isLenient = true }.artifacts.artifacts.map { artifact ->
                                        val id = artifact.id.componentIdentifier
                                        val project = id as? ProjectComponentIdentifier
                                        ResolvedArtifact(
                                            artifact.file.absolutePath,
                                            when (id) {
                                                is ModuleComponentIdentifier -> "${'$'}{id.group}:${'$'}{id.module}"
                                                is ProjectComponentIdentifier -> "${'$'}{id.build.buildPath} ${'$'}{id.projectPath}"
                                                else -> ""
                                            },
                                            project?.build?.buildPath, project?.projectPath, artifact.variant.displayName,
                                        )
                                    }
                                    CompilationClasspath(
                                        name, main, graph, configuration.files.map { it.absolutePath }, listOf("-Xsome-level=QUIET:error"), artifacts,
                                    )
                                },
                            )
                        }
                    }
                }
            }
            """,
        )
        write("domain/build.gradle.kts", domain)
        write("domain/src/main/java/app/Domain.java", "package app; public class Domain {}")
        write("domain/src/test/java/app/Helper.java", "package app; public class Helper {}")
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
            "(io.github.johnnycube:talos-kmp-writes, project :talos-kmp-writes of build :library"
        assertTrue(expected in result.output, result.output)
    }

    @Test
    fun `a renamed project that substitutes the writes artifact fails by what was requested`() {
        setUp(
            dataTalos = """testImplementation("io.github.johnnycube:talos-kmp-writes:0.3.0")""",
            substitution = """{ dependencySubstitution {
                substitute(module("io.github.johnnycube:talos-kmp-writes")).using(project(":w")) } }""",
        )

        val result = runner("checkCompileClasspaths").buildAndFail()

        assertEquals(TaskOutcome.FAILED, result.task(":data-talos:checkCompileClasspaths")?.outcome)
        val expected = "testCompileClasspath resolves the writes artifact " +
            "(io.github.johnnycube:w, project :w of build :library, requested as io.github.johnnycube:talos-kmp-writes:0.3.0)"
        assertTrue(expected in result.output, result.output)
    }

    @Test
    fun `a renamed jar that holds the writes package fails by its content`() {
        setUp(dataTalos = """testImplementation(files("../tools.jar"))""")
        ZipOutputStream(File(projectDir, "tools.jar").outputStream()).use { zip ->
            zip.putNextEntry(ZipEntry("lib/writes/Writer.class"))
            zip.closeEntry()
        }

        val result = runner("checkCompileClasspaths").buildAndFail()

        val jar = File(projectDir, "tools.jar").canonicalFile.path
        assertTrue("testCompileClasspath compiles against $jar, which holds the library's writes" in result.output, result.output)
    }

    @Test
    fun `a jar packed from test output or a folder outside the build on a main classpath fails`() {
        val outside = File(folder, "elsewhere/test-classes").apply { mkdirs() }
        setUp(
            domain = """tasks.register<Jar>("helpersJar") {
                from(project.the<SourceSetContainer>()["test"].output); archiveFileName.set("domain-helpers.jar") }""",
            dataTalos = """
                implementation(project(":domain"))
                compileOnly(files("../domain/build/libs/domain-helpers.jar").builtBy(":domain:helpersJar"))
                compileOnly(files("${outside.invariantSeparatorsPath}"))
            """,
        )

        val result = runner("checkCompileClasspaths").buildAndFail()

        assertEquals(TaskOutcome.FAILED, result.task(":data-talos:checkCompileClasspaths")?.outcome, result.output)
        val helpers = File(projectDir, "domain/build/libs/domain-helpers.jar").canonicalFile.path
        val why = "which is no resolved artifact and no main output of a module it depends on"
        assertTrue("compileClasspath compiles against $helpers, $why" in result.output, result.output)
        assertTrue("compileClasspath compiles against ${outside.canonicalFile.path}, $why" in result.output, result.output)
        // The same files on a test classpath are a test reading test output.
        assertTrue("testCompileClasspath compiles against" !in result.output, result.output)
    }
}
