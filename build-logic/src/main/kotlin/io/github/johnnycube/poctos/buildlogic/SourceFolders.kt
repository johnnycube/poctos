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

/**
 * Where a module's main code may come from (review R2-3). The architecture tests scan every Kotlin file outside the
 * build output and the test source sets (`ShippedSources` in domain-testing), so the code that ships must come from
 * there: a build file that compiled a test-named folder into a main compilation (a source set made to depend on
 * another, a directory added through the Android variant API) would ship code no scan reads, inside the module's
 * `internal`. The root build file collects what every main compilation reads, its source sets' directories and its
 * compile task's sources, and the variants' Kotlin and Java directories of an Android module; this judges them.
 *
 * Build scripts are trusted code: a deliberately obscured one can still defeat the text rules on the build files, so
 * a change to a build file needs a human review. What a reviewer can rely on is this check's report: the root build
 * file gives every check the id of the build, and the domain's `WriteGateArchitectureTest` runs after all of them and
 * fails unless every module's report carries this build's id and ends in `OK`. A check switched off, skipped or left
 * out leaves no such report (review R3-3).
 *
 * Refused: nothing read at all in a module with a Kotlin or Android plugin (a check that was fed nothing); anything
 * outside the module; anything in the build output, but the generated code of [GENERATED];
 * anything in a folder named like a skipped one (`.gradle`, `.kotlin`, `node_modules`, any dot folder); and anything
 * under `src/<set>` whose set is named like a test (`…Test`, `test…`). These shapes cover every folder the scans
 * skip, which the domain's `WriteGateArchitectureTest` checks.
 */
object SourceFolderRules {
    /**
     * Generated code in the build output that a main compilation reads, by the plugin that writes it, for a main set
     * only (`<set>` is checked as a folder under `src` is; every pattern names it). Both write it from files that hold
     * no Kotlin: strings and other resources, and SQL.
     */
    val GENERATED: List<Regex> = listOf(
        // Compose Multiplatform's resource accessors (`Res.string.…`), from composeResources.
        Regex("""build/generated/compose/resourceGenerator/kotlin/(?<set>\w+)Resource(Accessors|Collectors)"""),
        Regex("""build/generated/compose/resourceGenerator/kotlin/(?<set>common)ResClass"""),
        // SQLDelight's queries of data-db, from its .sq files.
        Regex("""build/generated/sqldelight/code/\w+/(?<set>\w+)"""),
    )

    /** What [read] breaks; [compilesCode] when the module applies a Kotlin or Android plugin, so it must read some. */
    fun violations(module: File, read: Map<String, List<String>>, compilesCode: Boolean = false): List<String> {
        val nothing = "nothing read: the check was fed no compilation".takeIf { compilesCode && read.values.all { it.isEmpty() } }
        return listOfNotNull(nothing) + read.flatMap { (reader, paths) ->
            paths.mapNotNull { path -> refusal(module, File(path))?.let { "$reader reads $path: $it" } }
        }.distinct()
    }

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
        if (parts.any { it == "build" || it == "node_modules" || it.startsWith(".") }) return "in a folder the scans skip"
        if (parts.size >= 2 && parts[0] == "src" && isTestNamed(parts[1])) return "in a test source set's folder"
        return null
    }

    private fun isTestNamed(set: String): Boolean = set.endsWith("Test") || set.startsWith("test")
}

/** Fails when a main compilation of this module reads code from where [SourceFolderRules] refuses it. */
abstract class CheckSourceFolders : DefaultTask() {
    /** The id of this build, new in every build, so the check runs every time and its report names the build. */
    @get:Input
    abstract val buildId: Property<String>

    @get:Input
    abstract val moduleDirectory: Property<String>

    /** True when the module applies a Kotlin or Android plugin: it compiles code, so it must read some. */
    @get:Input
    abstract val compilesCode: Property<Boolean>

    /** What each main compilation or variant reads, by its name: absolute paths of directories and files. */
    @get:Input
    abstract val read: MapProperty<String, List<String>>

    @get:OutputFile
    abstract val report: RegularFileProperty

    @TaskAction
    fun check() {
        val read = read.get()
        val violations = SourceFolderRules.violations(File(moduleDirectory.get()), read, compilesCode.get())
        val reportFile = report.get().asFile
        reportFile.parentFile.mkdirs()
        reportFile.writeText(
            "build-id: ${buildId.get()}\n" +
                read.entries.sortedBy { it.key }
                    .joinToString("") { (reader, paths) -> "$reader\n" + paths.joinToString("") { "  $it\n" } } +
                violations.joinToString("") { "VIOLATION $it\n" }.ifEmpty { "OK\n" },
        )
        if (violations.isNotEmpty()) {
            throw GradleException(
                "Main code from a folder the architecture scans do not read (review R2-3):\n" +
                    violations.joinToString(separator = "\n") { "  - $it" },
            )
        }
    }
}
