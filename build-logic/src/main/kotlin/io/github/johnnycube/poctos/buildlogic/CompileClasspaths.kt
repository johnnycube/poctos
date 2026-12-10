package io.github.johnnycube.poctos.buildlogic

import org.gradle.api.DefaultTask
import org.gradle.api.GradleException
import org.gradle.api.file.RegularFileProperty
import org.gradle.api.provider.ListProperty
import org.gradle.api.provider.MapProperty
import org.gradle.api.provider.Property
import org.gradle.api.provider.SetProperty
import org.gradle.api.tasks.Input
import org.gradle.api.tasks.OutputFile
import org.gradle.api.tasks.TaskAction
import java.io.File
import java.io.Serializable
import java.util.zip.ZipFile

/**
 * One component of a compilation's resolved dependency graph, by its identity: [coordinates] is the module's
 * `group:name` as Gradle resolved it, so an included build that substitutes a published module appears with the same
 * coordinates; [build] and [project] name the project when a project, of this build (`:`) or of an included one,
 * provides it, and are null for a module from a repository. [variants] and [capabilities] are what was selected, and
 * [requested] what the dependents asked for (`group:name:version`), which a substitution by a renamed project keeps.
 */
data class ResolvedModule(
    val coordinates: String,
    val build: String?,
    val project: String?,
    val variants: List<String>,
    val capabilities: List<String>,
    val requested: List<String> = emptyList(),
) : Serializable {
    private companion object {
        private const val serialVersionUID = 2L
    }
}

/**
 * One file the compile classpath configuration resolved, with what it is the artifact of: [component] is `group:name`
 * of a module, the build and path of a project (`:` `:domain`, `:talos-kmp` `:talos-kmp-client`), or empty for a file
 * that no component explains (a `files(…)` dependency); [project] and [build] are set for a project. [variant] is the
 * variant it was selected from.
 */
data class ResolvedArtifact(
    val file: String,
    val component: String,
    val build: String?,
    val project: String?,
    val variant: String,
) : Serializable {
    private companion object {
        private const val serialVersionUID = 1L
    }
}

/**
 * What one Kotlin compilation of a module compiles against, as the root build file collects it when the check runs:
 * the resolved graph of its compile classpath configuration and its resolved artifacts, the files its compile task
 * hands the compiler (what the compiler really sees, whatever a build file added to the task), and its compiler
 * arguments with every opt-in spelled `-opt-in=…` (the task's options and its source sets' language settings).
 * [main] is false for a test compilation, named like a test ([CompileClasspathRules.isTestNamed]: `test`, `hostTest`,
 * `debugUnitTest`), and true for every other one: a target's `main`, a shared source set's metadata, an Android app's
 * variants, the desktop's `dev`.
 */
data class CompilationClasspath(
    val name: String,
    val main: Boolean,
    val modules: List<ResolvedModule>,
    val files: List<String>,
    val arguments: List<String>,
    val artifacts: List<ResolvedArtifact> = emptyList(),
) : Serializable {
    private companion object {
        private const val serialVersionUID = 2L
    }
}

/**
 * What the build gives every compilation, from the root build file: the flag that raises a suppressed error to an error
 * ([suppressionFlag]; the fence relies on it), each module's main output (the class folders of its compilations that
 * are not tests, [mainOutputs], and the archives its targets' own tasks pack from them, [mainArchives]), the variants a
 * main compilation may resolve from a project ([mainVariants]), and the folders of the platforms the compilers bring
 * ([platformRoots]: the Kotlin/Native distribution, the Android SDK's platforms and build tools).
 */
data class FenceContext(
    val repository: File,
    val modules: Map<String, File>,
    val writesModule: String,
    val writeMarker: String,
    val fixtureMarker: String,
    /** The domain's marker on the constructors of a confirmation (M4-7), by its qualified name. */
    val confirmationMarker: String,
    /** The one module whose main compilations may enable [confirmationMarker]: the confirmation sheet's, `ui-kit`. */
    val confirmationModule: String,
    val suppressionFlag: String,
    val mainOutputs: Map<String, List<File>> = emptyMap(),
    /** The jars and AARs each module's main targets pack (a target's own artifact task, an AAR bundle not named like a test). */
    val mainArchives: Map<String, List<File>> = emptyMap(),
    val platformRoots: List<File> = emptyList(),
    /** The api and runtime elements of every target of the build that is not a test: what a project may serve a main compilation. */
    val mainVariants: Set<String> = emptySet(),
    /** Whether a jar, a klib or a class folder holds the library's writes package, by its content. */
    val holdsWrites: (File) -> Boolean = { false },
)

/**
 * The write fence of M4-5 on what each compilation really resolves, not on what a build file declares. A module that
 * does not have the library's writes artifact on its compile classpath cannot call a write, and no `@Suppress` changes
 * that, as long as every compilation raises a suppressed error to an error; so this is the guarantee. The flag sees
 * only the upper-case spelling of a name, which the compiler matches ignoring case (review of M4-7, H1): a lower-case
 * `missing_dependency_class` compiles, so the domain's `WriteGateArchitectureTest` refuses every other spelling. Even
 * then the compiler's back end fails on a call to a class that is not on the classpath; only passing on a value whose
 * type is missing, as `Any`, gets through.
 * `checkModuleDependencies` only reads declarations, and the `checkWriteFence` canary only shows that the compiler still
 * refuses. The same in pock8s and poctos.
 *
 * - Every compilation gets the flag that raises a suppressed error to an error, and no other argument of its option;
 *   every other argument is an opt-in or one of [ARGUMENTS] (or starts like one of [ARGUMENT_PREFIXES]), so nothing
 *   lowers it.
 * - The writes artifact appears in no compilation, main or test, of any module but the write channel: by module
 *   identity (`group:name` or a project named like it in any build, so a substitution by an included build counts), by
 *   what the dependents requested (a substitution by a renamed project), and by content: any jar, klib or class folder
 *   on the compiler's path that holds the library's writes package, whatever the file is named.
 * - The write opt-in appears in no compiler argument of any module but the write channel.
 * - The test fixtures' opt-in appears in no main compilation.
 * - The confirmation opt-in (M4-7) appears in no main compilation of any module but the confirmation sheet's (`ui-kit`):
 *   only the sheet makes a `Confirmation`. Test compilations get it from the root build file.
 * - A main compilation resolves a project, of this build or an included one, only from one of the build's main
 *   variants ([FenceContext.mainVariants]: the api and runtime elements of its targets that are not tests) and only
 *   with the project's own capability (`group:name`): a custom variant, or one with another capability, fails.
 * - Every file a main compilation reads is explained (review M3, T10), wherever it lies: a resolved artifact of a
 *   module or of a project of an included build from a main variant, or what Gradle's transforms made of one (the root
 *   build file resolves the Android classes view too); the main output of the module itself or of a project of this
 *   build it depends on (the class folders of their compilations that are not tests, the archives their main targets'
 *   own tasks pack, and the Android library jars of [ANDROID_OUTPUTS] of a variant not named like a test); the module's
 *   own Kotlin metadata transforms and Android R classes of a variant; or a platform's library ([isPlatformFile]: the
 *   Kotlin/Native distribution's platform libraries and standard library, an SDK platform's `android.jar`, the build
 *   tools' lambda stubs).
 *   A project of this build explains nothing by being resolved: an extra artifact its build file adds to a main variant
 *   (test output, A1 review pass 3) is no main output.
 *   Gradle's caches explain nothing by themselves: a `files(…)` dependency is not explained wherever it lies, and
 *   neither is a jar a build file packed from test output or a folder outside the build.
 */
object CompileClasspathRules {
    /** A word `test` or `tests` in a name, as in `domain-test.jar` or `helpers_tests`, but not `latest`. */
    private val TEST_WORD = Regex("""(?i)(?<![a-z])tests?(?![a-z])""")

    /** A compilation, a variant or a set named like a test: [SourceFolderRules.isTestNamed] or with the word `test` in it. */
    fun isTestNamed(segment: String): Boolean = SourceFolderRules.isTestNamed(segment) || TEST_WORD.containsMatchIn(segment)

    /**
     * Compiler arguments the build uses today besides the suppression flag and opt-ins. Any other one fails, so a flag
     * that lowers the suppression flag, or one that warns less, cannot slip in; a new one is added here in a reviewed
     * commit.
     */
    val ARGUMENTS = setOf(
        "-Xallow-unstable-dependencies",
        "-Xuse-inline-scopes-numbers",
        "-P",
        "plugin:androidx.compose.compiler.plugins.kotlin:generateFunctionKeyMetaAnnotations=true",
    )

    /** Arguments known by their start: the order of the compiler plugins the build applies. */
    val ARGUMENT_PREFIXES = listOf("-Xcompiler-plugin-order=")

    /** The Android library outputs, under `build/intermediates/<kind>/<variant>/`, that hold a module's main classes. */
    val ANDROID_OUTPUTS = setOf(
        "compile_library_classes_jar", "runtime_library_classes_jar", "runtime_library_classes_dir", "full_jar",
        "aar_main_jar", "compile_r_class_jar", "compile_and_runtime_not_namespaced_r_class_jar",
    )

    /** What [compilations] of the module [module] break, in [context]. */
    fun violations(module: String, compilations: List<CompilationClasspath>, context: FenceContext): List<String> =
        compilations.sortedBy { it.name }.flatMap { compilation ->
            val channel = if (module == context.writesModule) emptyList() else writesViolations(compilation, context)
            val fixture = compilation.arguments.filter { compilation.main && context.fixtureMarker in it }
                .map { "${compilation.name} is a main compilation with the test fixtures' opt-in: $it" }
            val confirmation = compilation.arguments
                .filter { compilation.main && module != context.confirmationModule && context.confirmationMarker in it }
                .map { "${compilation.name} opts in to making confirmations ($it): only ${context.confirmationModule}'s confirmation sheet may" }
            val output = if (compilation.main) unexplained(module, compilation, context) else emptyList()
            argumentViolations(compilation, context.suppressionFlag) + channel + fixture + confirmation + output
        }.distinct()

    private fun argumentViolations(compilation: CompilationClasspath, flag: String): List<String> {
        val option = flag.substringBefore('=')
        val missing = if (flag in compilation.arguments) emptyList() else listOf("${compilation.name} does not get $flag")
        val other = compilation.arguments.filter { it != flag && !it.startsWith("-opt-in=") && (it.startsWith(option) || !known(it)) }
            .map { "${compilation.name} gets $it, which the fence does not know: it might lower $flag" }
        return missing + other
    }

    private fun known(argument: String): Boolean =
        argument in ARGUMENTS || ARGUMENT_PREFIXES.any { prefix -> argument.startsWith(prefix) && argument.length > prefix.length }

    private fun writesViolations(compilation: CompilationClasspath, context: FenceContext): List<String> {
        val resolved = compilation.modules.filter { isWritesModule(it) }
            .map { "${compilation.name} resolves the writes artifact (${describe(it)}): only the write channel may" }
        val artifacts = compilation.artifacts.filter { ModuleDependencyRules.isWritesArtifact(it.component.substringAfterLast(':')) }
            .map { "${compilation.name} resolves the writes artifact ${it.component} as ${it.file}: only the write channel may" }
        val files = compilation.files.map(::File).filter { file ->
            ModuleDependencyRules.isWritesArtifact(file.name) || isWritesProjectOutput(file) || context.holdsWrites(file)
        }.map { "${compilation.name} compiles against ${it.path}, which holds the library's writes: only the write channel may" }
        val marker = compilation.arguments.filter { context.writeMarker in it }
            .map { "${compilation.name} opts in to the writes ($it): only the write channel may" }
        return resolved + artifacts + files + marker
    }

    private fun isWritesModule(module: ResolvedModule): Boolean =
        ModuleDependencyRules.isWritesArtifact(module.coordinates.substringAfter(':')) ||
            module.project?.substringAfterLast(':')?.let(ModuleDependencyRules::isWritesArtifact) == true ||
            module.requested.any { selector -> selector.split(':').getOrNull(1)?.let(ModuleDependencyRules::isWritesArtifact) == true }

    /** A file of the writes artifact's own project folder, in whatever build it lies (`…/talos-kmp-writes/build/…`). */
    private fun isWritesProjectOutput(file: File): Boolean =
        file.invariantSeparatorsPath.split('/').zipWithNext().any { (folder, next) -> next == "build" && ModuleDependencyRules.isWritesArtifact(folder) }

    private fun describe(module: ResolvedModule): String =
        listOfNotNull(
            module.coordinates.ifEmpty { null },
            module.project?.let { "project $it of build ${module.build}" },
            module.requested.ifEmpty { null }?.let { "requested as ${it.joinToString()}" },
        ).joinToString(", ")

    private fun unexplained(module: String, compilation: CompilationClasspath, context: FenceContext): List<String> {
        val projects = compilation.modules.filter { it.project != null }
        val dependedOn = projects.filter { it.build == ":" }.mapNotNull { it.project?.substringAfterLast(':') }.toSet() + module
        val notMain = projects.filter { resolved ->
            resolved.variants.any { variant -> variantName(variant) !in context.mainVariants } ||
                resolved.capabilities.any { capability -> capability != resolved.coordinates }
        }.map {
            "${compilation.name} resolves ${it.project} of build ${it.build} as ${it.variants.joinToString()} " +
                "(${it.capabilities.joinToString()}): not one of its main variants with its own capability"
        }
        val artifacts = compilation.artifacts
            .filter { it.component.isNotEmpty() && (it.project == null || (it.build != ":" && variantName(it.variant) in context.mainVariants)) }
            .map { File(it.file).absoluteFile.normalize() }
        val outputs = context.mainOutputs.filterKeys { it in dependedOn }.values.flatten().map { it.absoluteFile.normalize() }
        val archives = context.mainArchives.filterKeys { it in dependedOn }.values.flatten().map { it.absoluteFile.normalize() }.toSet()
        val own = context.modules[module]?.absoluteFile?.normalize()?.resolve("build")
        val builds = context.modules.filterKeys { it in dependedOn }.values.map { it.absoluteFile.normalize().resolve("build") }
        val roots = context.platformRoots.map { it.absoluteFile.normalize() }
        val files = compilation.files.map { File(it).absoluteFile.normalize() }.filterNot { file ->
            artifacts.any { file.startsWith(it) } || outputs.any { file.startsWith(it) } || file in archives || isPlatformFile(file, roots) ||
                (own != null && isOwnBuildOutput(file, own)) || builds.any { isAndroidOutput(file, it) }
        }.map { "${compilation.name} compiles against ${it.path}, which is no resolved artifact and no main output of a module it depends on" }
        return notMain + files
    }

    /** A resolved artifact's variant as Gradle names it: `configuration ':domain:jvmApiElements'`, maybe `variant '…'` after it. */
    private val CONFIGURATION = Regex("""configuration '(?:[^']*:)?([^':]+)'""")

    /**
     * A variant's configuration name: a module's variant is named plainly, an artifact's as Gradle displays it. Anything
     * else (`project ':domain'`, which names no configuration) is no name a main variant has.
     */
    private fun variantName(variant: String): String = CONFIGURATION.find(variant)?.groupValues?.get(1) ?: variant.substringBefore(' ')

    /**
     * A library a platform brings, under one of [roots] (A1 review pass 3): in a Kotlin/Native distribution
     * (`kotlin-native-prebuilt-…`) only its platform libraries (`klib/platform/…`), what the commonizer made of them for
     * the shared Apple sets (`klib/commonized/…`) and the standard library (`klib/common/stdlib`), which every native and
     * shared native compilation reads; in an Android SDK's `platforms` only a platform's `android.jar`, and in its
     * `build-tools` only a version's `core-lambda-stubs.jar`. Anything else there explains nothing.
     */
    fun isPlatformFile(file: File, roots: List<File>): Boolean = roots.any { root ->
        val parts = if (file.startsWith(root)) file.relativeTo(root).invariantSeparatorsPath.split('/') else return@any false
        when {
            root.name.startsWith("kotlin-native-prebuilt-") -> parts.size > 2 && parts[0] == "klib" &&
                (parts[1] in NATIVE_PLATFORM_LIBRARIES || parts.take(3) == listOf("klib", "common", "stdlib"))
            root.name == "platforms" -> parts.size == 2 && parts[1] == "android.jar"
            root.name == "build-tools" -> parts.size == 2 && parts[1] == "core-lambda-stubs.jar"
            else -> false
        }
    }

    /** The folders of a Kotlin/Native distribution's `klib` that hold its platform libraries, as built and commonized. */
    private val NATIVE_PLATFORM_LIBRARIES = setOf("platform", "commonized")

    /** A main variant's Android library output ([ANDROID_OUTPUTS]) of a module, in its build folder [build]. */
    private fun isAndroidOutput(file: File, build: File): Boolean {
        if (!file.startsWith(build)) return false
        val parts = file.relativeTo(build).invariantSeparatorsPath.split('/')
        return parts.size > 3 && parts[0] == "intermediates" && parts[1] in ANDROID_OUTPUTS && !isTestNamed(parts[2])
    }

    /** The module's own Kotlin metadata transforms, and an Android app's R classes of a variant that is not a test. */
    private fun isOwnBuildOutput(file: File, build: File): Boolean {
        if (!file.startsWith(build)) return false
        val parts = file.relativeTo(build).invariantSeparatorsPath.split('/')
        return parts.first() == "kotlinTransformedMetadataLibraries" ||
            (parts.take(2) == listOf("intermediates", "compile_r_class_jar") && parts.size > 2 && !isTestNamed(parts[2]))
    }
}

/**
 * Whether a file on a compiler's path holds a package by content: a jar, a klib or a metadata jar that has an entry in
 * the package (`io/github/…/writes/` or Kotlin metadata's `package_io.github.….writes`), or a class or klib folder
 * that has it. Each file is read once per build and size, as the same libraries sit on many compilations.
 */
object PackageContent {
    /** At most [LIMIT] answers, the oldest dropped first: a build reads a few hundred files, a daemon many builds. */
    private const val LIMIT = 4096
    private val seen = object : LinkedHashMap<String, Boolean>() {
        override fun removeEldestEntry(eldest: MutableMap.MutableEntry<String, Boolean>?): Boolean = size > LIMIT
    }

    fun holds(file: File, dotted: String): Boolean {
        val key = "${file.path}|${file.lastModified()}|${file.length()}|$dotted"
        synchronized(seen) { seen[key]?.let { return it } }
        val slashed = dotted.replace('.', '/') + "/"
        val metadata = "package_$dotted"
        val found = when {
            file.isDirectory -> file.resolve(slashed).isDirectory || file.walkTopDown().maxDepth(4).any { it.name == metadata }
            file.isFile -> runCatching { ZipFile(file).use { zip -> zip.entries().asSequence().any { slashed in it.name || metadata in it.name } } }
                .getOrDefault(false)
            else -> false
        }
        synchronized(seen) { seen[key] = found }
        return found
    }
}

/**
 * Fails when a compilation of this module breaks [CompileClasspathRules]. Registered and fed by the root build file in
 * every module and part of `check`; it runs after every compile classpath it judges is built. Its report is `build-id`,
 * one `compilation` line per compilation judged with its arguments, and `OK` or one `VIOLATION` line per break; the
 * domain's `WriteFenceReportsTest` asserts that every module's report is of this build, judged the compilations the root
 * build file knows and says `OK`.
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

    /** The library's writes package, dotted, which no other module's compiler may see. */
    @get:Input
    abstract val writesPackage: Property<String>

    /** The marker of the test fixtures' second write authority, by its qualified name. */
    @get:Input
    abstract val fixtureMarker: Property<String>

    /** The domain's marker on the constructors of a confirmation, by its qualified name. */
    @get:Input
    abstract val confirmationMarker: Property<String>

    /** The module whose main compilations may opt in to [confirmationMarker]. */
    @get:Input
    abstract val confirmationModule: Property<String>

    /** The flag every compilation must get, which raises a suppressed error to an error. */
    @get:Input
    abstract val suppressionFlag: Property<String>

    /** Every module's main output: the class folders of its compilations that are not tests. */
    @get:Input
    abstract val mainOutputs: MapProperty<String, List<String>>

    /** Every module's main archives: the jars and AARs its main targets' own tasks pack. */
    @get:Input
    abstract val mainArchives: MapProperty<String, List<String>>

    /** The folders of the platforms the compilers bring: the Kotlin/Native distribution, the Android SDK's. */
    @get:Input
    abstract val platformRoots: ListProperty<String>

    /** The api and runtime elements of every target of the build that is not a test. */
    @get:Input
    abstract val mainVariants: SetProperty<String>

    @get:OutputFile
    abstract val report: RegularFileProperty

    @TaskAction
    fun check() {
        val compilations = compilations.get()
        val dotted = writesPackage.get()
        val context = FenceContext(
            repository = File(repository.get()),
            modules = modules.get().mapValues { File(it.value) },
            writesModule = writesModule.get(),
            writeMarker = writeMarker.get(),
            fixtureMarker = fixtureMarker.get(),
            confirmationMarker = confirmationMarker.get(),
            confirmationModule = confirmationModule.get(),
            suppressionFlag = suppressionFlag.get(),
            mainOutputs = mainOutputs.get().mapValues { entry -> entry.value.map(::File) },
            mainArchives = mainArchives.get().mapValues { entry -> entry.value.map(::File) },
            platformRoots = platformRoots.get().map(::File),
            mainVariants = mainVariants.get(),
            holdsWrites = { PackageContent.holds(it, dotted) },
        )
        val violations = CompileClasspathRules.violations(moduleName.get(), compilations, context)
        val reportFile = report.get().asFile
        reportFile.parentFile.mkdirs()
        reportFile.writeText(
            "build-id: ${buildId.get()}\n" +
                compilations.sortedBy { it.name }.joinToString("") { compilation ->
                    "compilation ${compilation.name} (${if (compilation.main) "main" else "test"}): " +
                        "${compilation.modules.size} modules, ${compilation.artifacts.size} artifacts, ${compilation.files.size} files\n" +
                        "  arguments: ${compilation.arguments.joinToString(" ")}\n" +
                        "  projects: ${compilation.modules.filter { it.project != null }.joinToString(" ") { "${it.build}${it.project}=${it.variants.joinToString("+")}" }}\n" +
                        "  project artifacts: ${compilation.artifacts.filter { it.project != null }.map { it.variant }.distinct().sorted().joinToString(" | ")}\n"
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
