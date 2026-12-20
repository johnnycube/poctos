package io.github.johnnycube.poctos.domain

import java.io.ByteArrayOutputStream
import java.io.File
import java.io.PrintStream
import java.net.URLClassLoader
import java.nio.file.Files
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertTrue

/**
 * The compile-time fence around the write authority, checked by the build's own Kotlin compiler (a type
 * alias once called an internal constructor of a write ticket from another module without a diagnostic).
 *
 * Each folder under `src/jvmTest/fence` is one compilation against the domain and `domain-testing`, as another module
 * of the app would compile, with the flags of the root build file (`fence/args.txt`) and its own (`args.txt`). A line
 * that must not compile ends in `// expect: ID, …`; the test compares every error the compiler reports, by its internal
 * name, file and line, with those markers, so a shape that starts to compile fails it, and so does an error nobody
 * expected. The snippets are no Kotlin sources of the build (`.kt.txt`), so neither the build nor the scans of
 * `WriteGateArchitectureTest` read them.
 *
 * - `forgeries`: the shapes that once worked and their kin (alias, alias reference, import alias, scope function on the
 *   companion, copy, destructuring), a second authority, by constructor, by test entry or by opt-in, and a
 *   confirmation made outside `ui-kit`'s confirmation sheet.
 * - `allowed` and `fixture`: positive controls. What code outside `domain` does today compiles; a test compilation
 *   with the root build file's flags builds an authority of its own through `domain-testing`, and only through it, and
 *   makes the confirmations its cases send.
 * - `unguarded`: what the compiler lets through (suppressions of Metro's deprecated factory and of the opt-in error,
 *   and a suppression of the visibility errors not spelled in upper case, which opens a write window),
 *   which is why the architecture test forbids them and why the identity of the one authority is the guarantee.
 *
 * Runs in its own task (`capabilityFence`, part of `check`) with its own heap; the compiler is loaded in a class loader
 * of its own, so its dependencies never meet the test's.
 */
class CapabilityFenceTest {
    private val snippets = File(property("poctos.fence.snippets"))
    private val classpath = property("poctos.fence.classpath")
    private val compiler = URLClassLoader(
        property("poctos.fence.compiler").split(File.pathSeparator).map { File(it).toURI().toURL() }.toTypedArray(),
        ClassLoader.getPlatformClassLoader(),
    )

    @Test
    fun noForgeryCompiles() {
        val expected = check("forgeries")
        assertTrue(expected.size >= MIN_FORGERIES, "the corpus is there: $expected")
    }

    @Test
    fun whatCodeOutsideTheDomainDoesTodayCompiles() {
        assertEquals(emptyList(), check("allowed"))
    }

    @Test
    fun aTestCompilationBuildsAnAuthorityOfItsOwnThroughTheFixtureOnly() {
        assertEquals(1, check("fixture").size)
    }

    @Test
    fun whatTheCompilerLetsThroughIsWhatTheArchitectureTestForbids() {
        // Only the unsuppressed call fails; the suppressed ones compile, so a scan has to keep them out.
        assertEquals(1, check("unguarded").map { it.line }.distinct().size)
    }

    /** Compiles the folder [name] and checks its errors against its markers; returns the expected errors. */
    private fun check(name: String): List<Diagnostic> {
        val folder = snippets.resolve(name)
        val sources = folder.listFiles { file -> file.name.endsWith(".kt.txt") }.orEmpty().sortedBy { it.name }
        assertTrue(sources.isNotEmpty(), "snippets in $folder")
        val work = Files.createTempDirectory("fence-$name").toFile()
        try {
            val copies = sources.map { source -> source.copyTo(work.resolve(source.name.removeSuffix(".txt"))) }
            val expected = sources.flatMap { source ->
                source.readLines().flatMapIndexed { index, line ->
                    EXPECT.find(line)?.groupValues?.get(1)?.split(',')?.map { Diagnostic(source.name, index + 1, it.trim()) }.orEmpty()
                }
            }.sorted()
            val reported = compile(copies, arguments(snippets.resolve("args.txt")) + arguments(folder.resolve("args.txt")), work)
            assertEquals(expected, reported, "the errors of $name")
            return expected
        } finally {
            work.deleteRecursively()
        }
    }

    private fun arguments(file: File): List<String> = if (file.isFile) {
        file.readLines().map {
            it.trim()
        }.filter { it.isNotEmpty() }
    } else {
        emptyList()
    }

    private fun compile(files: List<File>, flags: List<String>, work: File): List<Diagnostic> {
        val output = ByteArrayOutputStream()
        val arguments = listOf(
            "-jvm-target", "17", "-no-stdlib", "-no-reflect", "-Xrender-internal-diagnostic-names",
            "-classpath", classpath, "-d", work.resolve("out").path,
        ) + flags + files.map { it.path }
        val type = compiler.loadClass("org.jetbrains.kotlin.cli.jvm.K2JVMCompiler")
        val exec = type.getMethod("exec", PrintStream::class.java, Array<String>::class.java)
        PrintStream(output, true, Charsets.UTF_8).use { stream ->
            exec.invoke(type.getConstructor().newInstance(), stream, arguments.toTypedArray())
        }
        val text = output.toString(Charsets.UTF_8)
        return ERROR.findAll(text).map { match ->
            Diagnostic(File(match.groupValues[1]).name + ".txt", match.groupValues[2].toInt(), match.groupValues[3])
        }.toList().sorted().also { reported ->
            // Anything the compiler says about itself (a bad flag, a missing class path) is no diagnostic of a snippet.
            assertTrue(reported.isNotEmpty() || " error: " !in text, text)
        }
    }

    private data class Diagnostic(val file: String, val line: Int, val id: String) : Comparable<Diagnostic> {
        override fun compareTo(other: Diagnostic): Int = compareValuesBy(this, other, { it.file }, { it.line }, { it.id })
    }

    private companion object {
        const val MIN_FORGERIES = 34

        val EXPECT = Regex("""//\s*expect:\s*([A-Z_,\s]+)$""")

        val ERROR = Regex("""^(\S+\.kt):(\d+):\d+: error: \[([A-Z_]+)]""", RegexOption.MULTILINE)

        fun property(name: String): String = checkNotNull(System.getProperty(name)) { "$name is set by the capabilityFence task" }
    }
}
