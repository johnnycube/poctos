package io.github.johnnycube.poctos.buildlogic

import org.gradle.api.DefaultTask
import org.gradle.api.GradleException
import org.gradle.api.file.ConfigurableFileCollection
import org.gradle.api.file.DirectoryProperty
import org.gradle.api.file.RegularFileProperty
import org.gradle.api.provider.ListProperty
import org.gradle.api.provider.Property
import org.gradle.api.tasks.Classpath
import org.gradle.api.tasks.Input
import org.gradle.api.tasks.InputFiles
import org.gradle.api.tasks.Internal
import org.gradle.api.tasks.OutputFile
import org.gradle.api.tasks.PathSensitive
import org.gradle.api.tasks.PathSensitivity
import org.gradle.api.tasks.TaskAction
import org.gradle.process.ExecOperations
import java.io.ByteArrayOutputStream
import java.io.File
import javax.inject.Inject

/** One compiler error by the file it is in, its line and its internal name (`MISSING_DEPENDENCY_CLASS`). */
data class FenceDiagnostic(val file: String, val line: Int, val id: String) : Comparable<FenceDiagnostic> {
    override fun compareTo(other: FenceDiagnostic): Int = compareValuesBy(this, other, { it.file }, { it.line }, { it.id })

    override fun toString(): String = "$file:$line $id"
}

/**
 * How the write fence's canary reads its snippets and the compiler's answer. A snippet line that must not compile ends
 * in `// expect: ID, …`; a snippet without such a line must compile cleanly (a positive control), unless its corpus
 * must fail (a gateway's, a feature's), where it is refused: it would pass as a control. Each
 * snippet is compiled on its own. The compiler, run with `-Xrender-internal-diagnostic-names`, reports
 * `file:line:col: error: [ID] message`; the canary requires exactly the expected errors, so a typo or a missing import
 * that fails for another reason fails the canary instead of passing as a fence. It also requires the exit code to match
 * (zero and class files for a positive control, not zero for a snippet that expects errors) and refuses an exception
 * or an internal error in the output, so a compiler that crashed does not pass as one that refused.
 */
object FenceDiagnostics {
    private val EXPECT = Regex("""//\s*expect:\s*([A-Z_,\s]+)$""")

    private val ERROR = Regex("""^(?:e:\s*)?(?:file://)?(\S+?\.kt):(\d+):\d+:?\s+(?:error:\s+)?\[([A-Z_]+)\]""", RegexOption.MULTILINE)

    private val VERSION = Regex("""kotlinc-jvm\s+(\S+)""")

    /** The compiler crashed rather than refused: a stack trace, an exception, an internal error. */
    private val CRASH = Regex("""(?im)^\s*at\s+[\w$.]+\(|exception:|exception in thread|internal error""")

    /** The errors the snippet [text], compiled as [file], expects. */
    fun expected(file: String, text: String): List<FenceDiagnostic> = text.lines().flatMapIndexed { index, line ->
        EXPECT.find(line.trimEnd())?.groupValues?.get(1)?.split(',')?.map { it.trim() }?.filter { it.isNotEmpty() }
            ?.map { FenceDiagnostic(file, index + 1, it) }.orEmpty()
    }.sorted()

    /** The errors in the compiler's [output], by file name. */
    fun reported(output: String): List<FenceDiagnostic> = ERROR.findAll(output).map { match ->
        FenceDiagnostic(File(match.groupValues[1]).name, match.groupValues[2].toInt(), match.groupValues[3])
    }.toList().sorted()

    /** The compiler version that `-version` printed, or null. */
    fun version(output: String): String? = VERSION.find(output)?.groupValues?.get(1)

    /**
     * What differs between [expected] and the compiler's [output]: missing and unexpected errors, and an error the
     * compiler gave about itself (a bad flag, a missing class path) that names no snippet line. Empty when they agree.
     */
    fun differences(expected: List<FenceDiagnostic>, output: String): List<String> {
        val reported = reported(output)
        val missing = expected.toMutableList().apply { reported.forEach { remove(it) } }
        val unexpected = reported.toMutableList().apply { expected.forEach { remove(it) } }
        val unparsed = output.lines().filter { line ->
            (line.contains(" error: ") || line.startsWith("error: ") || line.startsWith("e: ")) && ERROR.find(line) == null
        }
        return missing.map { "expected, but the compiler did not report it: $it" } +
            unexpected.map { "reported, but not expected: $it" } +
            unparsed.map { "the compiler failed outside the snippets: $it" }
    }

    /**
     * Everything wrong with one snippet's run: [differences], a crash, and an exit code or class output that does not
     * fit what the snippet is. [exitCode] is the compiler's, [classFiles] how many class files it wrote; [mustFail]
     * says the snippet's corpus holds no positive control.
     */
    fun verdict(
        snippet: String,
        expected: List<FenceDiagnostic>,
        output: String,
        exitCode: Int,
        classFiles: Int,
        mustFail: Boolean = false,
    ): List<String> {
        val crash = CRASH.find(output)?.let { listOf("$snippet: the compiler crashed: ${it.value.trim()}") }.orEmpty()
        val exit = when {
            mustFail && expected.isEmpty() ->
                listOf("$snippet expects no error, but its corpus must fail: every snippet names its errors")
            expected.isEmpty() && exitCode != 0 -> listOf("$snippet is a positive control, but the compiler exited with $exitCode")
            expected.isEmpty() && classFiles == 0 -> listOf("$snippet is a positive control, but the compiler wrote no class file")
            expected.isNotEmpty() && exitCode == 0 -> listOf("$snippet expects errors, but the compiler exited with 0")
            else -> emptyList()
        }
        return crash + exit + differences(expected, output)
    }
}

/**
 * The canary of the write fence: it compiles the module's snippets with the build's own Kotlin
 * compiler against exactly the module's view, its resolved main compile classpath and class output and the arguments
 * its compile task gets, and requires the errors each snippet expects. `checkCompileClasspaths` is the guarantee; this
 * shows that the compiler still refuses what it must refuse, so a Kotlin upgrade or a build change that
 * weakens the fence is seen at once.
 *
 * A task of its own, part of `check`, that runs the compiler in a JVM of its own with its own heap ([HEAP]): the
 * compiler does not fit the test executor's default heap.
 * The compiler is a configuration of its own, pinned to the catalog's Kotlin version, and the task fails when that is
 * not the version of the Kotlin Gradle plugin or when the compiler reports another. The snippets are files of the
 * build logic with a non-Kotlin extension (`.snippet`), copied to a work folder as `.kt`, so no module gets a source
 * folder and the scans do not read them. The task spells none of the compiler flags the architecture test guards: it
 * gets the module's own compiler arguments from the root build file and adds `-Xrender-internal-diagnostic-names`.
 *
 * Its report is `build-id`, the compiler version, the snippets with the compiler's answer to each (its exit code and the
 * errors it reported by line, or the class files it wrote) and `OK`; the domain's `WriteFenceReportsTest` asserts it
 * for every gateway.
 *
 * The confirmation fence runs the same canary as `checkConfirmationFence`, on its own
 * corpus (`confirmationFence/<module>`): the shapes that would make a `Confirmation` outside the confirmation sheet
 * must not compile in a feature, and their twins must compile in `ui-kit`, whose build file opts in to the
 * constructors.
 */
abstract class CheckWriteFence : DefaultTask() {
    @get:Inject
    abstract val processes: ExecOperations

    /** `kotlin-compiler-embeddable` at the catalog's version, from the root build file's own configuration. */
    @get:Classpath
    abstract val compiler: ConfigurableFileCollection

    @get:Input
    abstract val buildId: Property<String>

    /** Which fence this canary shows, for its failure: `write fence` or `confirmation fence`. */
    @get:Input
    abstract val title: Property<String>

    /**
     * Whether every snippet must fail, as a gateway's and a feature's do: one without `// expect:` is then refused, not
     * taken for a positive control. False for the corpora of controls, the write channel's and
     * `ui-kit`'s; set by the root build file and written to the report, which `WriteFenceReportsTest` reads.
     */
    @get:Input
    abstract val mustFail: Property<Boolean>

    /** `kotlin` of the version catalog, which the compiler configuration resolves. */
    @get:Input
    abstract val catalogVersion: Property<String>

    /** The version of the Kotlin Gradle plugin that compiles the build. */
    @get:Input
    abstract val pluginVersion: Property<String>

    /** The module's snippets (`*.snippet`); none yet. */
    @get:InputFiles
    @get:PathSensitive(PathSensitivity.NAME_ONLY)
    abstract val snippets: ConfigurableFileCollection

    /** The module's resolved main compile classpath and its class output. */
    @get:Classpath
    abstract val moduleClasspath: ConfigurableFileCollection

    /** The arguments of the module's main compile task, copied by the root build file. */
    @get:Input
    abstract val compilerArguments: ListProperty<String>

    @get:Internal
    abstract val workDirectory: DirectoryProperty

    @get:OutputFile
    abstract val report: RegularFileProperty

    @TaskAction
    fun check() {
        val problems = mutableListOf<String>()
        if (catalogVersion.get() != pluginVersion.get()) {
            problems += "the compiler is pinned to ${catalogVersion.get()}, but the Kotlin Gradle plugin is ${pluginVersion.get()}"
        }
        val (versionOutput, versionExit) = compile(listOf("-version"))
        val version = FenceDiagnostics.version(versionOutput)
        if (versionExit != 0) problems += "the compiler's -version exited with $versionExit"
        if (version != catalogVersion.get()) problems += "the compiler reports version $version, not ${catalogVersion.get()}"
        val sources = snippets.files.filter { it.isFile && it.extension == "snippet" }.sortedBy { it.name }
        val work = workDirectory.get().asFile.apply { deleteRecursively() }
        val answers = mutableMapOf<String, String>()
        if (problems.isEmpty()) {
            sources.forEach { source ->
                val copy = source.copyTo(
                    work.resolve("${source.nameWithoutExtension}/src/${source.nameWithoutExtension}.kt"),
                    overwrite = true,
                )
                val out = work.resolve("${source.nameWithoutExtension}/out")
                val expected = FenceDiagnostics.expected(copy.name, source.readText())
                val (output, exitCode) = compile(
                    compilerArguments.get() + listOf(
                        "-Xrender-internal-diagnostic-names",
                        "-no-stdlib",
                        "-no-reflect",
                        "-classpath",
                        moduleClasspath.files.joinToString(File.pathSeparator) { it.path },
                        "-d",
                        out.path,
                        copy.path,
                    ),
                )
                val classFiles = out.walkTopDown().count { it.isFile && it.extension == "class" }
                problems += FenceDiagnostics.verdict(source.name, expected, output, exitCode, classFiles, mustFail.get())
                val reported = FenceDiagnostics.reported(output)
                answers[source.name] = "exit $exitCode, " +
                    if (reported.isEmpty()) "$classFiles class files" else reported.joinToString { "line ${it.line} ${it.id}" }
            }
        }
        work.deleteRecursively()
        val reportFile = report.get().asFile
        reportFile.parentFile.mkdirs()
        reportFile.writeText(
            "build-id: ${buildId.get()}\n" +
                "compiler: $version\n" +
                "snippets: ${sources.size}\n" +
                "must fail: ${mustFail.get()}\n" +
                sources.joinToString("") { "  ${it.name}: ${answers[it.name] ?: "not compiled"}\n" } +
                problems.joinToString("") { "VIOLATION $it\n" }.ifEmpty { "$REPORT_OK\n" },
        )
        if (problems.isNotEmpty()) {
            throw GradleException(
                "The ${title.get()}'s canary failed (build-logic WriteFence.kt):\n" + problems.joinToString("\n") {
                    "  - $it"
                },
            )
        }
    }

    /** Runs the compiler once with [arguments] in a JVM of its own and returns what it printed and its exit code. */
    private fun compile(arguments: List<String>): Pair<String, Int> {
        val output = ByteArrayOutputStream()
        val result = processes.javaexec {
            classpath(compiler)
            mainClass.set(COMPILER)
            maxHeapSize = HEAP
            args(arguments)
            standardOutput = output
            errorOutput = output
            isIgnoreExitValue = true
        }
        return output.toString(Charsets.UTF_8) to result.exitValue
    }

    companion object {
        /** The last line of a passing report; the domain's `WriteFenceReportsTest` asserts it. */
        const val REPORT_OK = "OK"

        /** The main class of `kotlin-compiler-embeddable`'s JVM compiler. */
        const val COMPILER = "org.jetbrains.kotlin.cli.jvm.K2JVMCompiler"

        /** The compiler's heap, beside the build's: enough for a handful of snippets against one module's classpath. */
        const val HEAP = "1g"
    }
}
