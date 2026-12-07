package io.github.johnnycube.poctos.buildlogic

import org.gradle.api.DefaultTask
import org.gradle.api.GradleException
import org.gradle.api.file.DirectoryProperty
import org.gradle.api.file.RegularFileProperty
import org.gradle.api.tasks.CacheableTask
import org.gradle.api.tasks.InputDirectory
import org.gradle.api.tasks.OutputDirectory
import org.gradle.api.tasks.OutputFile
import org.gradle.api.tasks.PathSensitive
import org.gradle.api.tasks.PathSensitivity
import org.gradle.api.tasks.TaskAction
import java.io.File
import java.util.zip.ZipFile

/**
 * The licence texts of the bundled fonts and their glyph sets travel in the APK (P2-19): every file of `ui-kit/licenses`
 * is packaged unchanged as an Android asset under `licenses/`, where a later in-app screen reads them (Q49). The
 * repository stays the source; the APK gets a byte-for-byte copy, and the release APK is checked for it.
 */
object ApkLicences {
    const val SOURCE = "ui-kit/licenses"
    const val ASSET_DIR = "licenses"
    private const val APK_PREFIX = "assets/$ASSET_DIR/"

    /** Replaces `licenses/` under [assetsRoot] with a byte-for-byte copy of every file in [source]. */
    fun copy(source: File, assetsRoot: File) {
        val target = File(assetsRoot, ASSET_DIR)
        target.deleteRecursively()
        target.mkdirs()
        source.listFiles { file -> file.isFile }.orEmpty().forEach { it.copyTo(File(target, it.name)) }
    }

    /** The licence texts packaged in [apk], by their entry name. */
    fun entries(apk: File): Map<String, ByteArray> = ZipFile(apk).use { zip ->
        zip.entries().asSequence()
            .filter { !it.isDirectory && it.name.startsWith(APK_PREFIX) }
            .associate { entry -> entry.name to zip.getInputStream(entry).use { it.readBytes() } }
    }

    /** One line per text that the APK lacks, holds changed, or holds without a source; empty when they agree. */
    fun problems(packaged: Map<String, ByteArray>, licences: Map<String, ByteArray>): List<String> {
        if (licences.isEmpty()) return listOf("$SOURCE holds no licence text.")
        val expected = licences.mapKeys { (name, _) -> APK_PREFIX + name }
        return (expected.keys + packaged.keys).sorted().mapNotNull { entry ->
            val name = entry.removePrefix(APK_PREFIX)
            when {
                entry !in packaged -> "$entry is missing."
                entry !in expected -> "$entry is not in $SOURCE."
                !packaged.getValue(entry).contentEquals(expected.getValue(entry)) -> "$entry differs from $SOURCE/$name."
                else -> null
            }
        }
    }
}

/** Lays out `ui-kit/licenses` as the asset folder `licenses/`; registered as a generated assets source of every variant. */
@CacheableTask
abstract class LicenceAssets : DefaultTask() {
    @get:InputDirectory
    @get:PathSensitive(PathSensitivity.RELATIVE)
    abstract val licences: DirectoryProperty

    @get:OutputDirectory
    abstract val outputDir: DirectoryProperty

    @TaskAction
    fun copy() = ApkLicences.copy(licences.get().asFile, outputDir.get().asFile)
}

/**
 * Fails the build unless each APK of a variant's APK directory holds every licence text of `ui-kit/licenses`, unchanged,
 * under `assets/licenses/`.
 */
@CacheableTask
abstract class VerifyApkLicences : DefaultTask() {
    @get:InputDirectory
    @get:PathSensitive(PathSensitivity.NONE)
    abstract val apkDirectory: DirectoryProperty

    @get:InputDirectory
    @get:PathSensitive(PathSensitivity.RELATIVE)
    abstract val licences: DirectoryProperty

    @get:OutputFile
    abstract val report: RegularFileProperty

    @TaskAction
    fun verify() {
        val texts = licences.get().asFile.listFiles { file -> file.isFile }.orEmpty().associate { it.name to it.readBytes() }
        val apks = apkDirectory.get().asFile.listFiles { file -> file.extension == "apk" }.orEmpty().sortedBy { it.name }
        val problems = if (apks.isEmpty()) {
            listOf("No APK in ${apkDirectory.get().asFile}.")
        } else {
            apks.flatMap { apk -> ApkLicences.problems(ApkLicences.entries(apk), texts).map { "${apk.name}: $it" } }
        }
        val reportFile: File = report.get().asFile
        reportFile.parentFile.mkdirs()
        reportFile.writeText(problems.joinToString(separator = "\n", postfix = "\n").ifBlank { "OK: ${texts.size} licence texts\n" })
        if (problems.isNotEmpty()) {
            throw GradleException("Licence texts in the APK:\n" + problems.joinToString(separator = "\n") { "  - $it" })
        }
    }
}
