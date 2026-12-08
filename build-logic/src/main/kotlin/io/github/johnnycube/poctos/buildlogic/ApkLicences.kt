package io.github.johnnycube.poctos.buildlogic

import org.gradle.api.DefaultTask
import org.gradle.api.GradleException
import org.gradle.api.file.ConfigurableFileCollection
import org.gradle.api.file.DirectoryProperty
import org.gradle.api.file.RegularFileProperty
import org.gradle.api.tasks.CacheableTask
import org.gradle.api.tasks.InputDirectory
import org.gradle.api.tasks.InputFiles
import org.gradle.api.tasks.OutputDirectory
import org.gradle.api.tasks.OutputFile
import org.gradle.api.tasks.PathSensitive
import org.gradle.api.tasks.PathSensitivity
import org.gradle.api.tasks.TaskAction
import java.io.File
import java.util.zip.ZipFile

/**
 * The licence texts travel in the APK (P2-19, P2-20): every file of the folders in [SOURCES] is packaged unchanged as an
 * Android asset under `licenses/`, where the in-app licence screen reads them (Q49). `ui-kit/licenses` holds the texts of
 * the fonts and their glyph sets, `app-android/licenses` those of the libraries and the Talos protocol definitions, and
 * the index that the screen lists. The repository stays the source; the APK gets a byte-for-byte copy, and the release
 * APK is checked for it.
 */
object ApkLicences {
    const val SOURCE = "ui-kit/licenses"
    const val LIBRARY_SOURCE = "app-android/licenses"
    val SOURCES = listOf(SOURCE, LIBRARY_SOURCE)
    const val ASSET_DIR = "licenses"
    private const val APK_PREFIX = "assets/$ASSET_DIR/"

    /** Every file of [sources] by name. A name in two folders would let one hide the other, so it is an error. */
    fun texts(sources: List<File>): Map<String, ByteArray> {
        val texts = linkedMapOf<String, ByteArray>()
        sources.forEach { folder ->
            folder.listFiles { file -> file.isFile }.orEmpty().sortedBy { it.name }.forEach { file ->
                require(file.name !in texts) { "${file.name} is in two licence folders: ${SOURCES.joinToString(", ")}." }
                texts[file.name] = file.readBytes()
            }
        }
        return texts
    }

    /** Replaces `licenses/` under [assetsRoot] with a byte-for-byte copy of every file in [sources]. */
    fun copy(sources: List<File>, assetsRoot: File) {
        val target = File(assetsRoot, ASSET_DIR)
        target.deleteRecursively()
        target.mkdirs()
        texts(sources).forEach { (name, bytes) -> File(target, name).writeBytes(bytes) }
    }

    /** The licence texts packaged in [apk], by their entry name. */
    fun entries(apk: File): Map<String, ByteArray> = ZipFile(apk).use { zip ->
        zip.entries().asSequence()
            .filter { !it.isDirectory && it.name.startsWith(APK_PREFIX) }
            .associate { entry -> entry.name to zip.getInputStream(entry).use { it.readBytes() } }
    }

    /** One line per text that the APK lacks, holds changed, or holds without a source; empty when they agree. */
    fun problems(packaged: Map<String, ByteArray>, licences: Map<String, ByteArray>): List<String> {
        if (licences.isEmpty()) return listOf("${SOURCES.joinToString(" and ")} hold no licence text.")
        val expected = licences.mapKeys { (name, _) -> APK_PREFIX + name }
        return (expected.keys + packaged.keys).sorted().mapNotNull { entry ->
            val name = entry.removePrefix(APK_PREFIX)
            when {
                entry !in packaged -> "$entry is missing."
                entry !in expected -> "$entry is not in ${SOURCES.joinToString(" or ")}."
                !packaged.getValue(entry).contentEquals(expected.getValue(entry)) -> "$entry differs from its source in ${SOURCES.joinToString(" or ")}."
                else -> null
            }
        }
    }
}

/** Lays out the licence folders as the asset folder `licenses/`; registered as a generated assets source of every variant. */
@CacheableTask
abstract class LicenceAssets : DefaultTask() {
    @get:InputFiles
    @get:PathSensitive(PathSensitivity.RELATIVE)
    abstract val licences: ConfigurableFileCollection

    @get:OutputDirectory
    abstract val outputDir: DirectoryProperty

    @TaskAction
    fun copy() = ApkLicences.copy(licences.files.toList(), outputDir.get().asFile)
}

/**
 * Fails the build unless each APK of a variant's APK directory holds every licence text of the licence folders,
 * unchanged, under `assets/licenses/`.
 */
@CacheableTask
abstract class VerifyApkLicences : DefaultTask() {
    @get:InputDirectory
    @get:PathSensitive(PathSensitivity.NONE)
    abstract val apkDirectory: DirectoryProperty

    @get:InputFiles
    @get:PathSensitive(PathSensitivity.RELATIVE)
    abstract val licences: ConfigurableFileCollection

    @get:OutputFile
    abstract val report: RegularFileProperty

    @TaskAction
    fun verify() {
        val texts = ApkLicences.texts(licences.files.toList())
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
