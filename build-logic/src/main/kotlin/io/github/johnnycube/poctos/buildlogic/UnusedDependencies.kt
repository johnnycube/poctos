package io.github.johnnycube.poctos.buildlogic

import org.gradle.api.DefaultTask
import org.gradle.api.GradleException
import org.gradle.api.artifacts.Configuration
import org.gradle.api.artifacts.FileCollectionDependency
import org.gradle.api.artifacts.component.ComponentIdentifier
import org.gradle.api.artifacts.result.ResolvedComponentResult
import org.gradle.api.artifacts.result.ResolvedDependencyResult
import org.gradle.api.attributes.Attribute
import org.gradle.api.file.ConfigurableFileCollection
import org.gradle.api.file.RegularFileProperty
import org.gradle.api.provider.MapProperty
import org.gradle.api.provider.SetProperty
import org.gradle.api.tasks.CacheableTask
import org.gradle.api.tasks.Classpath
import org.gradle.api.tasks.Input
import org.gradle.api.tasks.Internal
import org.gradle.api.tasks.OutputFile
import org.gradle.api.tasks.TaskAction
import org.gradle.process.ExecOperations
import java.io.ByteArrayOutputStream
import java.io.File
import java.util.zip.ZipFile
import javax.inject.Inject

/** Reads which jars the classes of a module name, and which of the dependencies that its build file declares are not among them. */
object DependencyUse {
    private val CLASSES_JAR = Attribute.of("artifactType", String::class.java)

    /** What every module gets without asking, and what a module declares for its platform alone. */
    private const val KOTLIN = "org.jetbrains.kotlin:"
    private val R_CLASS = Regex("""(^|/)R(\$\w+)?\.class$""")
    private const val EMPTY_ZIP = 22L

    /**
     * The files of each dependency that the module of [classpath] declares, by `group:artifact`. A multiplatform library has no
     * classes of its own, and neither has one that JetBrains publishes in place of the one of AndroidX: what it leads to has.
     */
    fun declared(classpath: Configuration, android: Boolean): Map<String, List<String>> {
        val incoming = classpath.incoming
        val view = if (android) {
            incoming.artifactView {
                attributes { attribute(CLASSES_JAR, "android-classes-jar") }
            }
        } else {
            incoming.artifactView { }
        }
        val files = view.artifacts.artifacts.groupBy({ it.id.componentIdentifier }, { it.file.absolutePath })
        val root = incoming.resolutionResult.root
        return root.needs().filterNot { it == root }.associate { component ->
            component.moduleVersion!!.let { "${it.group}:${it.name}" } to component.codeFiles(files, mutableSetOf())
        }.filterKeys { !it.startsWith(KOTLIN) }
    }

    /** The files of this component with classes in them, or else those of its namesake that it leads to, or else of all it leads to. */
    private fun ResolvedComponentResult.codeFiles(
        files: Map<ComponentIdentifier, List<String>>,
        seen: MutableSet<ComponentIdentifier>,
    ): List<String> {
        if (!seen.add(id)) return emptyList()
        val own = files[id].orEmpty().filter { holdsClasses(File(it)) }
        if (own.isNotEmpty()) return own
        val name = moduleVersion!!.name
        val (namesakes, others) = needs().partition {
            it.moduleVersion!!.name in
                setOf(name, "$name-android", "$name-jvm", name.removeSuffix("-android"))
        }
        return namesakes.flatMap { it.codeFiles(files, seen) }.ifEmpty { others.flatMap { it.codeFiles(files, seen) } }
    }

    /** Classes other than the `R` that Android makes for every library. Also true for the output of a module that is not built yet. */
    internal fun holdsClasses(file: File): Boolean {
        if (!file.isFile) return true
        // Android leaves a library without classes as a zip file without entries, which Java does not open.
        if (file.length() <= EMPTY_ZIP) return false
        return ZipFile(file).use { zip ->
            zip.entries().asSequence().any { it.name.endsWith(".class") && !R_CLASS.containsMatchIn(it.name) }
        }
    }

    private fun ResolvedComponentResult.needs() =
        dependencies.filterNot { it.isConstraint }.filterIsInstance<ResolvedDependencyResult>().map { it.selected }.distinct()

    /** The files that a build file names by their path, which have no name of a library to check: none is allowed. */
    fun nameless(classpath: Configuration): List<String> =
        classpath.allDependencies.filterIsInstance<FileCollectionDependency>().flatMap { it.files }.map { it.name }.sorted()

    /** The files that the classes name, from what `jdeps -s` prints of them. */
    fun targets(jdeps: String): Set<String> = jdeps.lines().map { it.substringAfter(" -> ", "").trim() }.filter { it.isNotEmpty() }.toSet()

    /**
     * One line per declared dependency that is not [used] and not [accepted], and per accepted one that need not be. An accepted
     * one may end in `*`, for a name with the operating system in it.
     */
    fun problems(declared: Map<String, List<String>>, used: Set<String>, accepted: Set<String>): List<String> {
        val unused = declared.filterValues { files -> files.none { it in used } }.keys
        fun String.accepts(name: String) = if (endsWith('*')) name.startsWith(dropLast(1)) else name == this
        return unused.filterNot { name -> accepted.any { it.accepts(name) } }.sorted().map { "$it is declared and not used." } +
            accepted.filterNot { pattern ->
                unused.any { pattern.accepts(it) }
            }.sorted().map { "$it is accepted as unused, but it is used or no longer declared: take it off the list." }
    }
}

/** Fails if the main code of a module names no class of a library or module that its build file declares ([DependencyUse]). */
@CacheableTask
abstract class CheckUnusedDependencies : DefaultTask() {
    @get:Classpath
    abstract val compiled: ConfigurableFileCollection

    @get:Classpath
    abstract val classpath: ConfigurableFileCollection

    /** [DependencyUse.declared]; the files are those of [classpath]. */
    @get:Internal
    abstract val declared: MapProperty<String, List<String>>

    /** The names alone, for the cache. */
    @get:Input
    abstract val names: SetProperty<String>

    /** [DependencyUse.nameless]: has to be empty. */
    @get:Input
    abstract val nameless: SetProperty<String>

    /** Declared, not named by a class, and needed all the same; the root build file has the reasons. */
    @get:Input
    abstract val accepted: SetProperty<String>

    @get:OutputFile
    abstract val report: RegularFileProperty

    @get:Inject
    abstract val processes: ExecOperations

    @TaskAction
    fun check() {
        val folders = compiled.files.filter { it.exists() }
        if (folders.isEmpty()) throw GradleException("There are no classes to read in ${compiled.files}.")
        val printed = ByteArrayOutputStream()
        processes.exec {
            commandLine("${System.getProperty("java.home")}/bin/jdeps", "-J-Xmx512m")
            args("--multi-release", "17", "-s", "-cp", classpath.asPath)
            args(folders)
            standardOutput = printed
        }
        val used = DependencyUse.targets(printed.toString())
        val problems = DependencyUse.problems(declared.get(), used, accepted.get()) +
            nameless.get().map { "$it is a file, not a library or module: take it from a repository." }
        val file = report.get().asFile
        file.parentFile.mkdirs()
        file.writeText(problems.joinToString("\n", postfix = "\n").ifBlank { "OK: ${declared.get().size} dependencies\n" })
        if (problems.isNotEmpty()) throw GradleException("Dependencies of $path:\n" + problems.joinToString("\n") { "  - $it" })
    }
}
