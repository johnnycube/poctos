package io.github.johnnycube.poctos.domain.testing

import java.io.File

/**
 * The files the architecture scans read: every Kotlin file of the repository outside the build output and the test
 * source sets, wherever it lies. Not only the main sets under `src`: a build file that adds a directory to a source
 * set would compile code from anywhere, so every file counts, and the build files may not add one (review R2-3).
 *
 * A test source set is skipped only under its own name in a `src` directory, from a fixed list: a new set with
 * another name is scanned like main code until it is added here.
 */
object ShippedSources {
    /** The test source sets of the modules, as they are named today. */
    val TEST_SETS: Set<String> = setOf(
        "commonTest", "jvmTest", "desktopTest", "androidHostTest", "androidDeviceTest", "androidTest", "test", "testDebug",
    )

    /**
     * Output, caches and tooling: nothing in them is compiled from the repository's sources. `build` only as a
     * project's build output, beside its build or settings file: a folder named `build` elsewhere (`src/build`, a source
     * set of that name) is read like any other (review R3-4).
     */
    val SKIPPED_DIRECTORIES: Set<String> = setOf("build", ".gradle", ".git", ".kotlin", ".idea", "node_modules", ".notes")

    /** The files under [root] outside the skipped folders and the test sets; of every kind when [extensions] is null. */
    fun files(root: File, extensions: Set<String>? = setOf("kt")): Sequence<File> = root.walkTopDown()
        .onEnter { dir -> !isSkipped(dir) && !(dir.parentFile?.name == "src" && dir.name in TEST_SETS) }
        .filter { it.isFile && (extensions == null || it.extension in extensions) }

    private fun isSkipped(dir: File): Boolean = when (dir.name) {
        "build" -> PROJECT_FILES.any { dir.resolveSibling(it).isFile }
        in SKIPPED_DIRECTORIES -> true
        else -> false
    }

    private val PROJECT_FILES = listOf("build.gradle.kts", "build.gradle", "settings.gradle.kts", "settings.gradle")
}
