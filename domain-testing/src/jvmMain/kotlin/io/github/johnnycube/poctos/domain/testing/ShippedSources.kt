package io.github.johnnycube.poctos.domain.testing

import java.io.File
import java.security.MessageDigest

/**
 * The files the architecture scans read: every file of the repository outside the build output, the tooling folders
 * and the test source sets, wherever it lies. Not only the main sets under `src`: a build file that adds a directory to
 * a source set would compile code from anywhere, so every file counts, and the build files may not add one. The build
 * logic is read as well. The same in pock8s and poctos.
 *
 * A test source set is skipped only under its own name in a `src` directory, from a fixed list: a new set with
 * another name is scanned like main code until it is added here.
 *
 * It also knows what a module compiles, as the domain's `everyModuleChecksItsSourceFolders` sees it: the files under
 * the folders and files the root build file reports ([compiled]), their [fingerprint], which `checkSourceFolders`
 * (build-logic) writes into its report from its own input, and the generated code a main compilation may read
 * ([isGenerated]).
 */
object ShippedSources {
    /** The test source sets of the modules, as they are named today; the same names in both apps. */
    val TEST_SETS: Set<String> = setOf(
        "commonTest",
        "jvmTest",
        "desktopTest",
        "androidHostTest",
        "androidDeviceTest",
        "androidTest",
        "test",
        "testDebug",
    )

    /**
     * Output, caches and tooling: nothing in them is compiled from the repository's sources. `build` only as a
     * project's build output, beside its build or settings file: a folder named `build` elsewhere (`src/build`, a source
     * set of that name) is read like any other.
     */
    val SKIPPED_DIRECTORIES: Set<String> = setOf("build", ".gradle", ".git", ".kotlin", ".idea", "node_modules", ".notes")

    /**
     * Generated code in a module's build output that a main compilation may read, as build-logic's
     * `SourceFolderRules.GENERATED` lists it (the domain's test compares the two lists): `<set>` must be a main set.
     */
    val GENERATED: List<Regex> = listOf(
        Regex("""build/generated/compose/resourceGenerator/kotlin/(?<set>\w+)Resource(Accessors|Collectors)"""),
        Regex("""build/generated/compose/resourceGenerator/kotlin/(?<set>common)ResClass"""),
        Regex("""build/generated/sqldelight/code/\w+/(?<set>\w+)"""),
    )

    /**
     * The files under [root] outside the skipped folders, and outside the test sets unless [tests]; of every kind when
     * [extensions] is null.
     */
    fun files(root: File, extensions: Set<String>? = setOf("kt"), tests: Boolean = false): Sequence<File> = root.walkTopDown()
        .onEnter { dir -> !isSkipped(dir) && (tests || !isTestSet(dir)) }
        .filter { it.isFile && (extensions == null || it.extension in extensions) }

    /** Whether [file] is one of the [files] of [root], of any kind: no folder on its way is skipped or a test set. */
    fun isShipped(root: File, file: File): Boolean {
        val base = root.canonicalFile
        var dir = file.canonicalFile.parentFile
        while (dir != null && dir != base) {
            if (isSkipped(dir) || isTestSet(dir)) return false
            dir = dir.parentFile
        }
        return dir == base
    }

    /** Whether [file] is generated code of [module] that a main compilation may read ([GENERATED]). */
    fun isGenerated(module: File, file: File): Boolean {
        val relative = file.canonicalFile.relativeToOrNull(module.canonicalFile)?.invariantSeparatorsPath ?: return false
        return GENERATED.any { pattern ->
            val match = pattern.matchAt(relative, 0) ?: return@any false
            val set = match.groups["set"]?.value ?: return@any false
            relative.length > match.range.last + 1 && relative[match.range.last + 1] == '/' && !isTestNamed(set)
        }
    }

    /** The Kotlin and Java files under [roots], folders or files, as `checkSourceFolders` collects them: sorted, once each. */
    fun compiled(roots: Collection<File>): List<File> = roots
        .flatMap { root -> root.walkTopDown().filter { it.isFile && it.extension in COMPILED }.toList() }
        .map { it.canonicalFile }
        .distinct()
        .sortedBy { it.path }

    /** What `checkSourceFolders` writes after `compiled: ` for the same files. */
    fun fingerprint(files: List<File>): String {
        val digest = MessageDigest.getInstance("SHA-256").digest(files.joinToString("") { it.path + "\n" }.encodeToByteArray())
        return "${files.size} files, sha256 " + digest.joinToString("") { "%02x".format(it) }
    }

    /** A set named like a test, as build-logic refuses it: `test…` or anything with `Test` in it. */
    fun isTestNamed(set: String): Boolean = set.startsWith("test") || "Test" in set

    private val COMPILED = setOf("kt", "java")

    private fun isTestSet(dir: File): Boolean = dir.parentFile?.name == "src" && dir.name in TEST_SETS

    private fun isSkipped(dir: File): Boolean = when (dir.name) {
        "build" -> PROJECT_FILES.any { dir.resolveSibling(it).isFile }
        in SKIPPED_DIRECTORIES -> true
        else -> false
    }

    private val PROJECT_FILES = listOf("build.gradle.kts", "build.gradle", "settings.gradle.kts", "settings.gradle")
}
