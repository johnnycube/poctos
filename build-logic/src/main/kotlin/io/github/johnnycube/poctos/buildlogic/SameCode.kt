package io.github.johnnycube.poctos.buildlogic

import org.gradle.api.DefaultTask
import org.gradle.api.GradleException
import org.gradle.api.file.DirectoryProperty
import org.gradle.api.file.RegularFileProperty
import org.gradle.api.tasks.CacheableTask
import org.gradle.api.tasks.InputDirectory
import org.gradle.api.tasks.OutputFile
import org.gradle.api.tasks.PathSensitive
import org.gradle.api.tasks.PathSensitivity
import org.gradle.api.tasks.TaskAction
import java.io.File
import java.security.MessageDigest
import java.util.zip.ZipFile

/**
 * The minified check build exists to run the release build's code where a release build cannot run, on an emulator
 * (docs/RELEASING.md, "The minified check"). That only proves something while both hold the same code, so the build
 * compares what R8 produced for them: the dex files of the two APKs, byte for byte.
 */
object SameCode {
    /** The SHA-256 of every dex file of [apk], by its name in the APK. */
    fun dexDigests(apk: File): Map<String, String> = ZipFile(apk).use { zip ->
        zip.entries().asSequence()
            .filter { DEX.matches(it.name) }
            .associate { entry ->
                val digest = MessageDigest.getInstance("SHA-256").digest(zip.getInputStream(entry).use { it.readBytes() })
                entry.name to digest.joinToString("") { "%02x".format(it) }
            }
    }

    /** One line per dex file that [other] lacks, adds or holds with other content; empty when the code is the same. */
    fun differences(release: Map<String, String>, other: Map<String, String>): List<String> {
        if (release.isEmpty()) return listOf("The release APK holds no dex file.")
        return (release.keys + other.keys).sorted().mapNotNull { name ->
            when {
                name !in other -> "$name is missing."
                name !in release -> "$name is not in the release APK."
                release[name] != other[name] -> "$name differs from the release APK."
                else -> null
            }
        }
    }

    private val DEX = Regex("classes\\d*\\.dex")
}

/** Fails unless the APKs of the minified check build hold exactly the dex files of the release APK. */
@CacheableTask
abstract class VerifySameCode : DefaultTask() {
    /** The directory the release variant's APK is built into. */
    @get:InputDirectory
    @get:PathSensitive(PathSensitivity.RELATIVE)
    abstract val releaseApk: DirectoryProperty

    @get:InputDirectory
    @get:PathSensitive(PathSensitivity.RELATIVE)
    abstract val minifiedApk: DirectoryProperty

    @get:OutputFile
    abstract val report: RegularFileProperty

    @TaskAction
    fun verify() {
        fun apks(directory: DirectoryProperty): List<File> =
            directory.get().asFile.listFiles { file -> file.extension == "apk" }.orEmpty().sortedBy { it.name }
                .ifEmpty { throw GradleException("No APK in ${directory.get().asFile}.") }

        // A signed and an unsigned release APK may lie side by side; any of them is the release code.
        val release = SameCode.dexDigests(apks(releaseApk).first())
        val problems = apks(minifiedApk).flatMap { apk ->
            SameCode.differences(release, SameCode.dexDigests(apk)).map { "${apk.name}: $it" }
        }
        val reportFile = report.get().asFile
        reportFile.parentFile.mkdirs()
        reportFile.writeText(problems.joinToString(separator = "\n", postfix = "\n").ifBlank { "OK\n" })
        if (problems.isNotEmpty()) {
            throw GradleException(
                "The minified build is not the release build's code (docs/RELEASING.md, \"The minified check\"):\n" +
                    problems.joinToString(separator = "\n") { "  - $it" },
            )
        }
    }
}
