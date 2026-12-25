package io.github.johnnycube.poctos.buildlogic

import jdk.security.jarsigner.JarSigner
import org.gradle.api.DefaultTask
import org.gradle.api.GradleException
import org.gradle.api.file.DirectoryProperty
import org.gradle.api.file.RegularFileProperty
import org.gradle.api.provider.Property
import org.gradle.api.tasks.CacheableTask
import org.gradle.api.tasks.Input
import org.gradle.api.tasks.InputDirectory
import org.gradle.api.tasks.InputFile
import org.gradle.api.tasks.Internal
import org.gradle.api.tasks.OutputDirectory
import org.gradle.api.tasks.OutputFile
import org.gradle.api.tasks.PathSensitive
import org.gradle.api.tasks.PathSensitivity
import org.gradle.api.tasks.TaskAction
import org.gradle.api.tasks.UntrackedTask
import java.io.File
import java.security.KeyStore
import java.security.MessageDigest
import java.util.zip.ZipFile

/**
 * The app bundle for Google Play holds the code of the release APK (docs/RELEASING.md, "Publish on Google Play"): the dex files,
 * the native libraries, the assets, the baseline profile and the files of the root with `META-INF`, byte for byte. Not compared are
 * the manifest and the resources, which have another form in a bundle, and what only a bundle has, such as its own description
 * and the map of R8 ([OWN_FORM]).
 */
object BundleContents {
    /** One line per file of [bundle] that has no place in an unsigned bundle of one module. */
    fun problems(bundle: File): List<String> {
        val names = names(bundle)
        // Two folders of a bundle become the root of the APK: digests() would keep only one of two files of the same name.
        val twice = names.mapNotNull(::place).groupingBy { it }.eachCount().filterValues { it > 1 }.keys
        return names.filter { place(it) == null && !OWN_FORM.matches(it) }.map { name ->
            if (SIGNATURE.matches(name)) "$name: the bundle is signed already." else "$name is no known part of the bundle."
        } + twice.map { "$it is in the bundle twice." }
    }

    /** The SHA-256 of every compared file of [bundle], by its name in an APK. */
    fun digests(bundle: File): Map<String, String> = ZipFile(bundle).use { zip ->
        zip.entries().asSequence().filter { !it.isDirectory }.mapNotNull { entry ->
            place(entry.name)?.let { it to sha256(zip.getInputStream(entry).use { input -> input.readBytes() }) }
        }.toMap()
    }

    /** The files of [apk] that have to be in the bundle too, by name. */
    fun expected(apk: File): Map<String, String> = SameCode.digests(apk, withMetadata = true).filterKeys { !it.startsWith("res/") }

    /** One line per file that the bundle lacks, adds or holds with other content; empty when the code is the same. */
    fun differences(apk: Map<String, String>, bundle: Map<String, String>): List<String> = SameCode.differences(apk, bundle)

    /** Where the file [name] of the bundle lies in an APK; null when it has another form there. */
    private fun place(name: String): String? = PLACES.firstNotNullOfOrNull { (inBundle, inApk) ->
        if (name.startsWith(inBundle)) inApk + name.removePrefix(inBundle) else null
    }

    private fun names(bundle: File): List<String> =
        ZipFile(bundle).use { zip -> zip.entries().asSequence().filter { !it.isDirectory }.map { it.name }.toList() }

    fun sha256(content: ByteArray): String =
        MessageDigest.getInstance("SHA-256").digest(content).joinToString("") { "%02x".format(it) }

    /** The folders of the one module, `base`, and of the baseline profiles, with their places in an APK. */
    private val PLACES = listOf(
        "base/dex/" to "",
        "base/lib/" to "lib/",
        "base/assets/" to "assets/",
        "base/root/" to "",
        "BUNDLE-METADATA/com.android.tools.build.profiles/" to "assets/dexopt/",
    )
    private val OWN_FORM = Regex(
        "BundleConfig\\.pb|BUNDLE-METADATA/.*|base/manifest/AndroidManifest\\.xml|base/(resources|native|assets)\\.pb|base/res/.*",
    )
    private val SIGNATURE = Regex("META-INF/.*\\.(SF|RSA|DSA|EC)|META-INF/MANIFEST\\.MF")
}

/** Fails unless the unsigned bundle holds the code, the libraries and the assets of every release APK. */
@CacheableTask
abstract class VerifyBundleIsRelease : DefaultTask() {
    /** The directory the release variant's APK is built into. */
    @get:InputDirectory
    @get:PathSensitive(PathSensitivity.RELATIVE)
    abstract val releaseApk: DirectoryProperty

    @get:InputFile
    @get:PathSensitive(PathSensitivity.NONE)
    abstract val bundle: RegularFileProperty

    @get:OutputFile
    abstract val report: RegularFileProperty

    @TaskAction
    fun verify() {
        val directory = releaseApk.get().asFile
        val apks = directory.listFiles { file -> file.extension == "apk" }.orEmpty().sortedBy { it.name }
            .ifEmpty { throw GradleException("No APK in $directory.") }
        val file = bundle.get().asFile
        val held = BundleContents.digests(file)
        val problems = BundleContents.problems(file) + apks.flatMap { apk ->
            BundleContents.differences(BundleContents.expected(apk), held).map { "${file.name} against ${apk.name}: $it" }
        }
        val reportFile = report.get().asFile
        reportFile.parentFile.mkdirs()
        reportFile.writeText(problems.joinToString(separator = "\n", postfix = "\n").ifBlank { "OK\n" })
        if (problems.isNotEmpty()) {
            throw GradleException(
                "The bundle is not the release APK's code (docs/RELEASING.md, \"Publish on Google Play\"):\n" +
                    problems.joinToString(separator = "\n") { "  - $it" },
            )
        }
    }
}

/**
 * Signs the bundle for Google Play with the upload key ([ReleaseSigning.Use.PLAY_UPLOAD]), as `<name>` and `<name>.sha256` in
 * [outputDir]. The key is no `signingConfig` of AGP's, which would sign the APK with it too.
 */
@UntrackedTask(because = "A signed bundle must not reach the build cache, and a password must not be an input.")
abstract class PlayBundle : DefaultTask() {
    init {
        // Gradle then discards the entry of a build with this task: no later build signs with a key out of the cache. What it
        // wrote before that stays on the disk, encrypted (docs/RELEASING.md, "The upload key").
        notCompatibleWithConfigurationCache("It holds the password of the upload key, which no later build may take from the cache.")
    }

    /** The bundle as AGP builds it without a key. */
    @get:InputFile
    abstract val unsignedBundle: RegularFileProperty

    @get:Input
    abstract val fileName: Property<String>

    /** Not an input: it is in no cache key and in no record of the task's inputs. */
    @get:Internal
    abstract val key: Property<ReleaseSigning.Key>

    @get:OutputDirectory
    abstract val outputDir: DirectoryProperty

    @TaskAction
    fun sign() {
        val directory = outputDir.get().asFile
        // Whatever fails below, no earlier bundle passes for the one of this build.
        directory.listFiles().orEmpty().forEach { it.delete() }
        val signing = key.orNull?.takeIf { it.use == ReleaseSigning.Use.PLAY_UPLOAD }
            ?: throw GradleException("playBundle needs the upload key. See docs/RELEASING.md.")
        val entry = ReleaseSigning.entry(signing) ?: throw GradleException("The upload keystore ${signing.keystore} can no longer be read.")
        val input = unsignedBundle.get().asFile
        BundleContents.problems(input).ifEmpty { null }?.let { throw GradleException("Not signed: ${it.joinToString(" ")}") }
        val signed = File(directory, fileName.get())
        sign(input, signed, entry)
        File(directory, "${signed.name}.sha256").writeText("${BundleContents.sha256(signed.readBytes())}  ${signed.name}\n")
    }

    companion object {
        /** Writes [bundle] to [signed] with a JAR signature by [entry], the kind Google Play takes for a bundle. */
        fun sign(bundle: File, signed: File, entry: KeyStore.PrivateKeyEntry) {
            val signer = JarSigner.Builder(entry)
                .digestAlgorithm("SHA-256")
                .signatureAlgorithm("SHA256withRSA")
                .signerName("UPLOAD")
                .build()
            ZipFile(bundle).use { input -> signed.outputStream().use { signer.sign(input, it) } }
        }
    }
}
