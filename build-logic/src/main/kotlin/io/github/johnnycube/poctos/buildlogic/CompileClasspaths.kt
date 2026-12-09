package io.github.johnnycube.poctos.buildlogic

import org.gradle.api.DefaultTask
import org.gradle.api.GradleException
import org.gradle.api.file.RegularFileProperty
import org.gradle.api.provider.ListProperty
import org.gradle.api.provider.MapProperty
import org.gradle.api.provider.Property
import org.gradle.api.tasks.Input
import org.gradle.api.tasks.OutputFile
import org.gradle.api.tasks.TaskAction
import java.io.File
import java.io.Serializable

/**
 * One component of a compilation's resolved dependency graph, by its identity: [coordinates] is the module's
 * `group:name` as Gradle resolved it, so an included build that substitutes a published module appears with the same
 * coordinates; [build] and [project] name the project when a project, of this build (`:`) or of an included one,
 * provides it, and are null for a module from a repository. [variants] and [capabilities] are what was selected.
 */
data class ResolvedModule(
    val coordinates: String,
    val build: String?,
    val project: String?,
    val variants: List<String>,
    val capabilities: List<String>,
) : Serializable {
    private companion object {
        private const val serialVersionUID = 1L
    }
}

/**
 * What one Kotlin compilation of a module compiles against, as the root build file collects it when the check runs:
 * the resolved graph of its compile classpath configuration, the files its compile task hands the compiler (what the
 * compiler really sees, whatever a build file added to the task), and its compiler arguments with every opt-in spelled
 * `-opt-in=…` (the task's options and its source sets' language settings). [main] is false for a test compilation,
 * named like a test ([CompileClasspathRules.isTestNamed]: `test`, `hostTest`, `debugUnitTest`), and true for every
 * other one: a target's `main`, a shared source set's metadata, an Android app's variants, the desktop's `dev`.
 */
data class CompilationClasspath(
    val name: String,
    val main: Boolean,
    val modules: List<ResolvedModule>,
    val files: List<String>,
    val arguments: List<String>,
) : Serializable {
    private companion object {
        private const val serialVersionUID = 1L
    }
}

/**
 * The write fence of M4-5 on what each compilation really resolves, not on what a build file declares. A module that
 * does not have the library's writes artifact on its compile classpath cannot call a write, and no `@Suppress` changes
 * that (the root build file raises a suppressed error to an error), so this is the guarantee; `checkModuleDependencies`
 * only reads declarations, and the `checkWriteFence` canary only shows that the compiler still refuses. The same in
 * pock8s and poctos.
 *
 * - The writes artifact appears in no compilation, main or test, of any module but the write channel: by module
 *   identity (`group:name` or a project named like it in any build, so a substitution by an included build counts),
 *   and by file name for a file no dependency explains.
 * - The write opt-in appears in no compiler argument of any module but the write channel.
 * - The test fixtures' opt-in appears in no main compilation: the root build file gives it to the test compilations by
 *   their own names, and this keeps it so whatever a task is named.
 * - Every file a main compilation reads from inside the repository is another module's main output (review L-new, T10):
 *   it lies in a module's build output, no folder or file of its path there is named like a test, and that module is a
 *   project dependency of the compilation, resolved without a test variant. A module's own build output counts too
 *   (a shared source set's metadata, the libraries Kotlin transformed for it, an Android app's R classes), if nothing
 *   in its path is named like a test. Compiled test classes on a main classpath, by `files(…)`, by a `fileTree`, by a
 *   jar or through the compile task, fail it.
 */
object CompileClasspathRules {
    /** A word `test` or `tests` in a file name, as in `domain-test.jar` or `helpers_tests`, but not `latest`. */
    private val TEST_WORD = Regex("""(?i)(?<![a-z])tests?(?![a-z])""")

    /** A folder or file named like a test: [SourceFolderRules.isTestNamed] or with the word `test` in it. */
    fun isTestNamed(segment: String): Boolean = SourceFolderRules.isTestNamed(segment) || TEST_WORD.containsMatchIn(segment)

    /**
     * What [compilations] of the module [module] break. [modules] maps every module of the build to its folder, and
     * [repository] is the root folder. The writes artifact and the write opt-in belong to [writesModule] alone.
     */
    fun violations(
        module: String,
        repository: File,
        modules: Map<String, File>,
        compilations: List<CompilationClasspath>,
        writesModule: String,
        writeMarker: String,
        fixtureMarker: String,
    ): List<String> = compilations.sortedBy { it.name }.flatMap { compilation ->
        val channel = if (module == writesModule) emptyList() else writesViolations(compilation, writeMarker)
        val fixture = compilation.arguments.filter { compilation.main && fixtureMarker in it }
            .map { "${compilation.name} is a main compilation with the test fixtures' opt-in: $it" }
        val output = if (compilation.main) outputViolations(module, repository, modules, compilation) else emptyList()
        channel + fixture + output
    }.distinct()

    private fun writesViolations(compilation: CompilationClasspath, writeMarker: String): List<String> {
        val resolved = compilation.modules.filter { isWritesModule(it) }
            .map { "${compilation.name} resolves the writes artifact (${describe(it)}): only the write channel may" }
        val files = compilation.files.map(::File).filter { file -> ModuleDependencyRules.isWritesArtifact(file.name) || isWritesProjectOutput(file) }
            .map { "${compilation.name} compiles against ${it.path}, the writes artifact: only the write channel may" }
        val marker = compilation.arguments.filter { writeMarker in it }
            .map { "${compilation.name} opts in to the writes ($it): only the write channel may" }
        return resolved + files + marker
    }

    private fun isWritesModule(module: ResolvedModule): Boolean =
        ModuleDependencyRules.isWritesArtifact(module.coordinates.substringAfter(':')) ||
            module.project?.substringAfterLast(':')?.let(ModuleDependencyRules::isWritesArtifact) == true

    /** A file of the writes artifact's own project folder, in whatever build it lies (`…/talos-kmp-writes/build/…`). */
    private fun isWritesProjectOutput(file: File): Boolean =
        file.invariantSeparatorsPath.split('/').zipWithNext().any { (folder, next) -> next == "build" && ModuleDependencyRules.isWritesArtifact(folder) }

    private fun describe(module: ResolvedModule): String =
        listOfNotNull(module.coordinates.ifEmpty { null }, module.project?.let { "project $it of build ${module.build}" }).joinToString(", ")

    private fun outputViolations(module: String, repository: File, modules: Map<String, File>, compilation: CompilationClasspath): List<String> {
        val root = repository.absoluteFile.normalize()
        val folders = modules.mapValues { it.value.absoluteFile.normalize() }
        // Projects of this build the compilation depends on, by name, and those it resolved with a test variant.
        val ofThisBuild = compilation.modules.filter { it.build == ":" && it.project != null }
        val dependedOn = ofThisBuild.mapNotNull { it.project?.substringAfterLast(':') }.toSet()
        val testVariants = ofThisBuild.filter { resolved ->
            val name = resolved.project!!.substringAfterLast(':')
            resolved.variants.any { variant -> variant.split(':', ' ', '\'').any(::isTestNamed) } ||
                resolved.capabilities.any { capability -> capability.substringAfter(':') != name }
        }.map { "${compilation.name} resolves ${it.project} as ${it.variants.joinToString()} (${it.capabilities.joinToString()}): not its main variant" }
        val files = compilation.files.map { File(it).absoluteFile.normalize() }.mapNotNull { file ->
            val inRepository = file.relativeToOrNull(root)?.invariantSeparatorsPath
            if (inRepository == null || inRepository == ".." || inRepository.startsWith("../")) return@mapNotNull null
            val owner = folders.entries
                .filter { (_, folder) -> file.startsWith(folder) }
                .maxByOrNull { (_, folder) -> folder.path.length }
            val why = when {
                owner == null -> "in the repository, but in no module"
                else -> {
                    val (name, folder) = owner
                    val relative = file.relativeTo(folder).invariantSeparatorsPath
                    when {
                        !relative.startsWith("build/") -> "in $name, but not in its build output"
                        relative.split('/').drop(1).any(::isTestNamed) -> "test output of $name"
                        name != module && name !in dependedOn -> "the output of $name, which the compilation does not depend on"
                        else -> null
                    }
                }
            }
            why?.let { "${compilation.name} compiles against ${file.path}: $it" }
        }
        return testVariants + files
    }
}

/**
 * Fails when a compilation of this module breaks [CompileClasspathRules]. Registered and fed by the root build file in
 * every module and part of `check`; it runs after every compile classpath it judges is built. Its report is `build-id`,
 * one `compilation` line per compilation judged, and `OK` or one `VIOLATION` line per break; the domain's
 * `WriteFenceReportsTest` asserts that every module's report is of this build, judged the compilations the root build
 * file knows and says `OK`.
 */
abstract class CheckCompileClasspaths : DefaultTask() {
    /** The id of this build, new in every build, so the check runs every time and its report names the build. */
    @get:Input
    abstract val buildId: Property<String>

    @get:Input
    abstract val moduleName: Property<String>

    @get:Input
    abstract val repository: Property<String>

    /** Every module of the build by name, with its absolute folder. */
    @get:Input
    abstract val modules: MapProperty<String, String>

    @get:Input
    abstract val compilations: ListProperty<CompilationClasspath>

    @get:Input
    abstract val writesModule: Property<String>

    /** The library's write marker, by its qualified name. */
    @get:Input
    abstract val writeMarker: Property<String>

    /** The marker of the test fixtures' second write authority, by its qualified name. */
    @get:Input
    abstract val fixtureMarker: Property<String>

    @get:OutputFile
    abstract val report: RegularFileProperty

    @TaskAction
    fun check() {
        val compilations = compilations.get()
        val violations = CompileClasspathRules.violations(
            module = moduleName.get(),
            repository = File(repository.get()),
            modules = modules.get().mapValues { File(it.value) },
            compilations = compilations,
            writesModule = writesModule.get(),
            writeMarker = writeMarker.get(),
            fixtureMarker = fixtureMarker.get(),
        )
        val reportFile = report.get().asFile
        reportFile.parentFile.mkdirs()
        reportFile.writeText(
            "build-id: ${buildId.get()}\n" +
                compilations.sortedBy { it.name }.joinToString("") { compilation ->
                    "compilation ${compilation.name} (${if (compilation.main) "main" else "test"}): " +
                        "${compilation.modules.size} modules, ${compilation.files.size} files\n"
                } +
                violations.joinToString("") { "VIOLATION $it\n" }.ifEmpty { "$REPORT_OK\n" },
        )
        if (violations.isNotEmpty()) {
            throw GradleException(
                "The write fence's compile classpath rule is broken (M4-5, build-logic CompileClasspaths.kt):\n" +
                    violations.joinToString(separator = "\n") { "  - $it" },
            )
        }
    }

    companion object {
        /** The last line of a passing report; the domain's `WriteFenceReportsTest` asserts it. */
        const val REPORT_OK = "OK"
    }
}

/**
 * Gateways build for the JVM alone (M4-5 design, 6.5): the classpath fence does not hold on Kotlin/Native, where a
 * library's implementation dependencies reach the consumer (E3), so a gateway with another target could call a write.
 * Android consumes the JVM artifact. The root build file asks this for every target of a gateway and fails the build.
 */
object GatewayTargetRules {
    /** The platform types a gateway may have: the JVM and the shared metadata of its source sets. */
    private val ALLOWED = setOf("jvm", "common")

    /** Why [module], of [kind], may not have the target [target] of the platform type [platformType], or null. */
    fun violation(module: String, kind: ModuleKind?, target: String, platformType: String): String? =
        if (kind in ModuleKind.GATEWAYS && platformType !in ALLOWED) {
            "$module is a gateway and builds for the JVM only, but declares the target '$target' ($platformType): " +
                "the write fence is the compile classpath, which does not hold there (M4-5)."
        } else {
            null
        }
}
