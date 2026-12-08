package io.github.johnnycube.poctos.buildlogic

import org.gradle.api.DefaultTask
import org.gradle.api.GradleException
import org.gradle.api.file.RegularFileProperty
import org.gradle.api.provider.MapProperty
import org.gradle.api.provider.Property
import org.gradle.api.tasks.Input
import org.gradle.api.tasks.OutputFile
import org.gradle.api.tasks.TaskAction
import java.io.File
import java.security.MessageDigest

/**
 * Where a module's main code may come from. The architecture tests scan every Kotlin file outside the build output and
 * the test source sets (`ShippedSources` in domain-testing), so the code that ships must come from there: a build file
 * that compiled a test-named folder into a main compilation (a source set made to depend on another, a directory added
 * through the Android variant API, `source(…)` on a compile task) would ship code no scan reads, inside the module's
 * `internal`. The root build file collects what every main compilation reads, its source sets' folders and its compile
 * tasks' sources, and each Android variant's Kotlin and Java folders and compilers; this judges every Kotlin and Java
 * file in them. The same in pock8s and poctos.
 *
 * Build scripts are trusted code: a deliberately obscured one can still defeat the text rules on the build files, and
 * it could feed this check another map or replace its work, so a change to a build file needs a human review. What a
 * reviewer can rely on is the domain's `everyModuleChecksItsSourceFolders`: it runs after every check, gets this
 * build's id, the root's list of modules and the root's own copy of what each module compiles, and fails unless every
 * module's report carries this build's id, the fingerprint of the files the test collected itself, and `OK`; it also
 * judges those files itself.
 *
 * Refused: nothing read at all in a module with a Kotlin or Android plugin (a check that was fed nothing); a file
 * outside the module; a file in the build output, but the generated code of [GENERATED] for a main set; a file in a
 * folder the scans skip or that is named like one (`build`, `build-logic`, `node_modules`, any dot folder); and a file
 * under `src/<set>` whose set is named like a test (`test…`, `…Test…`), at any depth. These shapes cover every folder
 * the scans skip, which the domain's `WriteGateArchitectureTest` checks.
 */
object SourceFolderRules {
    /**
     * Generated code in the build output that a main compilation reads, by the plugin that writes it, for a main set
     * only (`<set>` is judged as a folder under `src` is; every pattern names it). Both write it from files that hold
     * no Kotlin: strings and other resources, and SQL. `ShippedSources.GENERATED` in domain-testing is the same list.
     */
    val GENERATED: List<Regex> = listOf(
        // Compose Multiplatform's resource accessors (`Res.string.…`), from composeResources.
        Regex("""build/generated/compose/resourceGenerator/kotlin/(?<set>\w+)Resource(Accessors|Collectors)"""),
        Regex("""build/generated/compose/resourceGenerator/kotlin/(?<set>common)ResClass"""),
        // SQLDelight's database and queries of data-db, from its .sq files.
        Regex("""build/generated/sqldelight/code/\w+/(?<set>\w+)"""),
    )

    /** Folder names no main code may lie in, beside the dot folders. */
    private val SKIPPED = setOf("build", "build-logic", "node_modules")

    /** What [read] breaks; [compilesCode] when the module applies a Kotlin or Android plugin, so it must read some. */
    fun violations(module: File, read: Map<String, List<String>>, compilesCode: Boolean = false): List<String> {
        val nothing = "nothing read: the check was fed no compilation".takeIf { compilesCode && read.values.all { it.isEmpty() } }
        return listOfNotNull(nothing) + read.entries.sortedBy { it.key }.flatMap { (reader, paths) ->
            compiled(paths.map(::File)).mapNotNull { file ->
                refusal(module.canonicalFile, file)?.let { "$reader compiles ${file.path}: $it" }
            }
        }.distinct()
    }

    /** Why [file] may not be compiled into the main code of [module], or null. */
    fun refusal(module: File, file: File): String? {
        val relative = file.absoluteFile.normalize().relativeToOrNull(module.absoluteFile.normalize())?.invariantSeparatorsPath
        if (relative == null || relative == ".." || relative.startsWith("../")) return "outside the module"
        val parts = relative.split('/')
        if (parts.first() == "build") {
            val generated = GENERATED.firstNotNullOfOrNull { pattern ->
                pattern.matchAt(relative, 0)?.takeIf { relative.length == it.range.last + 1 || relative[it.range.last + 1] == '/' }
            }
            return when {
                generated == null -> "in the build output"
                generated.groups["set"]?.value?.let(::isTestNamed) == true -> "in a test source set's generated code"
                else -> null
            }
        }
        if (parts.any { it in SKIPPED || it.startsWith(".") }) return "in a folder the scans skip"
        val inTestSet = parts.indices.any { it + 2 < parts.size && parts[it] == "src" && isTestNamed(parts[it + 1]) }
        if (inTestSet) return "in a test source set's folder"
        return null
    }

    /** The Kotlin and Java files under [roots], folders or files: sorted, once each, as `ShippedSources.compiled`. */
    fun compiled(roots: Collection<File>): List<File> = roots
        .flatMap { root -> root.walkTopDown().filter { it.isFile && it.extension in setOf("kt", "java") }.toList() }
        .map { it.canonicalFile }
        .distinct()
        .sortedBy { it.path }

    /** The count and SHA-256 of the paths of [files], one per line; `ShippedSources.fingerprint` computes the same. */
    fun fingerprint(files: List<File>): String {
        val digest = MessageDigest.getInstance("SHA-256").digest(files.joinToString("") { it.path + "\n" }.encodeToByteArray())
        return "${files.size} files, sha256 " + digest.joinToString("") { "%02x".format(it) }
    }

    /** `test…` or anything with `Test` in it: `commonTest`, `testFixtures`, `sneakTestFixtures`, `testDebug`. */
    fun isTestNamed(set: String): Boolean = set.startsWith("test") || "Test" in set
}

/**
 * Fails when a main compilation of this module reads code from where [SourceFolderRules] refuses it. Registered and fed
 * by the root build file only; its report is `build-id`, what each reader reads, `compiled:` with the
 * [SourceFolderRules.fingerprint] of every file judged, and `OK` or one `VIOLATION` line per refusal.
 */
abstract class CheckSourceFolders : DefaultTask() {
    /** The id of this build, new in every build, so the check runs every time and its report names the build. */
    @get:Input
    abstract val buildId: Property<String>

    @get:Input
    abstract val moduleDirectory: Property<String>

    /** True when the module applies a Kotlin or Android plugin: it compiles code, so it must read some. */
    @get:Input
    abstract val compilesCode: Property<Boolean>

    /**
     * What each main compilation or variant reads, by its name: absolute paths of folders and files, resolved when the
     * task runs. Two kinds: the folders of its source sets (or the variant's Kotlin and Java folders) and the files its
     * compile tasks actually compile, which also holds what `source(…)` on a compile task added.
     */
    @get:Input
    abstract val read: MapProperty<String, List<String>>

    @get:OutputFile
    abstract val report: RegularFileProperty

    @TaskAction
    fun check() {
        val read = read.get()
        val violations = SourceFolderRules.violations(File(moduleDirectory.get()), read, compilesCode.get())
        val compiled = SourceFolderRules.compiled(read.values.flatten().map(::File))
        val reportFile = report.get().asFile
        reportFile.parentFile.mkdirs()
        reportFile.writeText(
            "build-id: ${buildId.get()}\n" +
                read.entries.sortedBy { it.key }
                    .joinToString("") { (reader, paths) -> "$reader\n" + paths.distinct().sorted().joinToString("") { "  $it\n" } } +
                "compiled: ${SourceFolderRules.fingerprint(compiled)}\n" +
                violations.joinToString("") { "VIOLATION $it\n" }.ifEmpty { "$REPORT_OK\n" },
        )
        if (violations.isNotEmpty()) {
            throw GradleException(
                "Main code from a folder the architecture scans do not read (WriteGateArchitectureTest):\n" +
                    violations.joinToString(separator = "\n") { "  - $it" },
            )
        }
    }

    companion object {
        /** The last line of a passing report; the domain's `everyModuleChecksItsSourceFolders` asserts it. */
        const val REPORT_OK = "OK"
    }
}
