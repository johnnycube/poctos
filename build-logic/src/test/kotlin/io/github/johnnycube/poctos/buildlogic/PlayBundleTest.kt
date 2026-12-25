package io.github.johnnycube.poctos.buildlogic

import org.gradle.testkit.runner.BuildResult
import org.gradle.testkit.runner.GradleRunner
import org.gradle.testkit.runner.TaskOutcome
import java.io.File
import java.nio.file.Files
import java.util.jar.JarFile
import java.util.zip.ZipEntry
import java.util.zip.ZipFile
import java.util.zip.ZipOutputStream
import kotlin.test.AfterTest
import kotlin.test.Test
import kotlin.test.assertContains
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertNotNull

/** The bundle for Google Play: what it must share with the release APK, and its signature. The keys are of [TestKeys]. */
class PlayBundleTest {
    private val projectDir: File = Files.createTempDirectory("play-bundle").toFile()

    @AfterTest
    fun cleanUp() {
        projectDir.deleteRecursively()
    }

    private val apkFiles = mapOf(
        "AndroidManifest.xml" to "binary manifest", "resources.arsc" to "table", "res/-A.xml" to "binary", "classes.dex" to "one",
        "classes2.dex" to "two", "lib/arm64-v8a/liba.so" to "library", "assets/licenses/MPL-2.0.txt" to "licence",
        "assets/dexopt/baseline.prof" to "profile", "META-INF/androidx.core_core.version" to "1.0",
        "kotlin/kotlin.kotlin_builtins" to "builtins",
        "META-INF/com/android/build/gradle/app-metadata.properties" to "agp",
    )
    private val bundleFiles = mapOf(
        "BundleConfig.pb" to "config", "base/manifest/AndroidManifest.xml" to "proto manifest", "base/resources.pb" to "proto table",
        "base/native.pb" to "abis", "base/res/layout/a.xml" to "proto", "base/dex/classes.dex" to "one", "base/dex/classes2.dex" to "two",
        "base/lib/arm64-v8a/liba.so" to "library", "base/assets/licenses/MPL-2.0.txt" to "licence",
        "BUNDLE-METADATA/com.android.tools.build.profiles/baseline.prof" to "profile",
        "BUNDLE-METADATA/com.android.tools.build.obfuscation/proguard.map" to "map",
        "BUNDLE-METADATA/com.android.tools.build.gradle/app-metadata.properties" to "agp", "base/assets.pb" to "assets",
        "base/root/META-INF/com/android/build/gradle/app-metadata.properties" to "agp",
        "base/root/META-INF/androidx.core_core.version" to "1.0", "base/root/kotlin/kotlin.kotlin_builtins" to "builtins",
    )

    private fun zip(path: String, files: Map<String, String>): File {
        val file = File(projectDir, path).apply { parentFile.mkdirs() }
        ZipOutputStream(file.outputStream()).use { zip ->
            for ((name, content) in files) {
                zip.putNextEntry(ZipEntry(name))
                zip.write(content.toByteArray())
                zip.closeEntry()
            }
        }
        return file
    }

    private fun problems(bundle: Map<String, String>, apk: Map<String, String> = apkFiles): List<String> {
        val file = zip("a.aab", bundle)
        return BundleContents.problems(file) +
            BundleContents.differences(BundleContents.expected(zip("a.apk", apk)), BundleContents.digests(file))
    }

    @Test
    fun `the same code, libraries, assets and root files pass`() {
        assertEquals(emptyList(), problems(bundleFiles))
    }

    @Test
    fun `what is changed, extra or missing is named`() {
        for ((name, inApk) in mapOf(
            "base/dex/classes2.dex" to "classes2.dex",
            "base/lib/arm64-v8a/liba.so" to "lib/arm64-v8a/liba.so",
            "base/assets/licenses/MPL-2.0.txt" to "assets/licenses/MPL-2.0.txt",
            "base/root/kotlin/kotlin.kotlin_builtins" to "kotlin/kotlin.kotlin_builtins",
            "base/root/META-INF/androidx.core_core.version" to "META-INF/androidx.core_core.version",
            "BUNDLE-METADATA/com.android.tools.build.profiles/baseline.prof" to "assets/dexopt/baseline.prof",
        )) {
            assertEquals(listOf("$inApk differs from the release APK."), problems(bundleFiles + (name to "other")))
            assertEquals(listOf("$inApk is missing."), problems(bundleFiles - name))
        }
        for ((name, inApk) in mapOf(
            "base/dex/classes3.dex" to "classes3.dex",
            "base/lib/x86/libb.so" to "lib/x86/libb.so",
            "base/assets/new.txt" to "assets/new.txt",
            "base/root/new.txt" to "new.txt",
        )) {
            assertEquals(listOf("$inApk is not in the release APK."), problems(bundleFiles + (name to "new")))
        }
        assertEquals(listOf("The release APK holds no dex file."), problems(bundleFiles, apkFiles - "classes.dex" - "classes2.dex"))
    }

    @Test
    fun `another module, an unknown part, a signature and a file with two sources are problems`() {
        for (name in listOf("feature/dex/classes.dex", "base/new/file", "new.txt", "META-INF/services/a")) {
            assertEquals(listOf("$name is no known part of the bundle."), problems(bundleFiles + (name to "new")))
        }
        for (name in listOf("META-INF/MANIFEST.MF", "META-INF/POCTOS.SF", "META-INF/POCTOS.EC", "META-INF/POCTOS.RSA")) {
            assertEquals(listOf("$name: the bundle is signed already."), problems(bundleFiles + (name to "signature")))
        }
        assertContains(problems(bundleFiles + ("base/root/classes.dex" to "other")), "classes.dex is in the bundle twice.")
    }

    private fun build(vararg arguments: String, key: File = TestKeys.upload, fails: Boolean = false): BuildResult {
        File(projectDir, "settings.gradle.kts").writeText("")
        File(projectDir, "build.gradle.kts").writeText(
            """
            import io.github.johnnycube.poctos.buildlogic.PlayBundle
            import io.github.johnnycube.poctos.buildlogic.ReleaseSigning
            import io.github.johnnycube.poctos.buildlogic.VerifyBundleIsRelease

            plugins { id("poctos.module-dependencies") }
            val verify = tasks.register<VerifyBundleIsRelease>("verifyBundleIsRelease") {
                releaseApk.set(layout.projectDirectory.dir("apk"))
                bundle.set(layout.projectDirectory.file("app.aab"))
                report.set(layout.buildDirectory.file("report.txt"))
            }
            tasks.register<PlayBundle>("playBundle") {
                dependsOn(verify)
                unsignedBundle.set(layout.projectDirectory.file("app.aab"))
                fileName.set("poctos-1.2.3.aab")
                if (!providers.gradleProperty("nokey").isPresent) {
                    key.set(ReleaseSigning.Key(ReleaseSigning.Use.PLAY_UPLOAD, file("${key.path}"), "${TestKeys.PASSWORD}", "poctos-upload"))
                }
                outputDir.set(layout.buildDirectory.dir("outputs/play"))
            }
            """.trimIndent(),
        )
        val runner = GradleRunner.create().withProjectDir(projectDir).withPluginClasspath()
            .withArguments("--build-cache", "--info", *arguments)
        return if (fails) runner.buildAndFail() else runner.build()
    }

    private val signed get() = File(projectDir, "build/outputs/play/poctos-1.2.3.aab")

    @Test
    fun `playBundle signs every file of the bundle with the upload key and changes none`() {
        zip("apk/app-release-unsigned.apk", apkFiles)
        val unsigned = zip("app.aab", bundleFiles)

        val result = build("playBundle")

        assertEquals(TaskOutcome.SUCCESS, result.task(":playBundle")?.outcome)
        assertEquals("OK\n", File(projectDir, "build/report.txt").readText())
        val certificate = TestKeys.entry(TestKeys.upload).certificate
        JarFile(signed, true).use { jar ->
            val entries = jar.entries().asSequence().toList()
            for (entry in entries) jar.getInputStream(entry).use { it.readBytes() }
            assertEquals(bundleFiles.keys, entries.filterNot { it.name.startsWith("META-INF/") }.map { it.name }.toSet())
            for (entry in entries.filterNot { it.name.startsWith("META-INF/") }) {
                val signer = assertNotNull(entry.codeSigners, "${entry.name} is not signed").single()
                assertEquals(certificate, signer.signerCertPath.certificates.first())
            }
            assertEquals(
                setOf("META-INF/MANIFEST.MF", "META-INF/UPLOAD.SF", "META-INF/UPLOAD.RSA"),
                entries.map { it.name }.filter { it.startsWith("META-INF/") }.toSet(),
            )
            assertContains(jar.getInputStream(jar.getEntry("META-INF/MANIFEST.MF")).reader().readText(), "SHA-256-Digest")
        }
        assertEquals(BundleContents.digests(unsigned), BundleContents.digests(signed))
        val sum = File(signed.path + ".sha256").readText()
        assertEquals("${BundleContents.sha256(signed.readBytes())}  poctos-1.2.3.aab\n", sum)
    }

    @Test
    fun `neither the signed bundle nor the password is kept or said`() {
        zip("apk/app-release-unsigned.apk", apkFiles)
        zip("app.aab", bundleFiles)
        val first = build("playBundle")
        val second = build("playBundle")

        for (result in listOf(first, second)) {
            // Signed each time: with another key the old file would pass for the new one.
            assertEquals(TaskOutcome.SUCCESS, result.task(":playBundle")?.outcome)
            assertContains(result.output, "Caching disabled for task ':playBundle'")
            assertFalse(result.output.contains(TestKeys.PASSWORD))
        }
        // The build file of this test alone names it.
        for (file in projectDir.walkTopDown().filter { it.isFile && it.name != "build.gradle.kts" }) {
            assertFalse(String(file.readBytes(), Charsets.ISO_8859_1).contains(TestKeys.PASSWORD), file.path)
        }
    }

    /** An entry would hold the task's fields, the key with its password among them, for the next build. */
    @Test
    fun `a build with the configuration cache signs again and never from an entry`() {
        zip("apk/app-release-unsigned.apk", apkFiles)
        zip("app.aab", bundleFiles)
        // An entry is stored and reused here, unless playBundle is part of the build.
        assertContains(build("verifyBundleIsRelease", "--configuration-cache").output, "Configuration cache entry stored")
        assertContains(build("verifyBundleIsRelease", "--configuration-cache").output, "Configuration cache entry reused")

        repeat(2) {
            val result = build("playBundle", "--configuration-cache")
            assertEquals(TaskOutcome.SUCCESS, result.task(":playBundle")?.outcome)
            assertContains(result.output, "Configuration cache entry discarded")
            assertFalse(Regex("Configuration cache entry (stored|reused)").containsMatchIn(result.output), result.output)
        }
    }

    @Test
    fun `nothing is signed when the bundle is not the release or there is no key`() {
        zip("apk/app-release-unsigned.apk", apkFiles)
        zip("app.aab", bundleFiles + ("base/dex/classes.dex" to "other"))
        signed.apply { parentFile.mkdirs() }.writeText("of an earlier build")

        val different = build("playBundle", fails = true)
        assertEquals(TaskOutcome.FAILED, different.task(":verifyBundleIsRelease")?.outcome)
        assertContains(different.output, "app.aab against app-release-unsigned.apk: classes.dex differs from the release APK.")

        // Without the check beside it, the task itself still takes no signed bundle.
        zip("app.aab", bundleFiles + ("META-INF/POCTOS.EC" to "signature"))
        assertContains(build("playBundle", "-x", "verifyBundleIsRelease", fails = true).output, "Not signed: META-INF/POCTOS.EC")
        assertFalse(signed.exists())

        zip("app.aab", bundleFiles)
        assertContains(build("playBundle", "-Pnokey", fails = true).output, "playBundle needs the upload key.")
        assertFalse(signed.exists())
    }

    @Test
    fun `every release APK that lies there is compared`() {
        zip("apk/app-release-unsigned.apk", apkFiles)
        zip("apk/app-release.apk", apkFiles + ("classes.dex" to "older"))
        zip("app.aab", bundleFiles)

        assertContains(build("verifyBundleIsRelease", fails = true).output, "app.aab against app-release.apk: classes.dex differs")
    }

    @Test
    fun `the bundle that JarSigner writes is a whole zip file`() {
        val unsigned = zip("app.aab", bundleFiles)
        val signed = File(projectDir, "signed.aab")
        PlayBundle.sign(unsigned, signed, TestKeys.entry(TestKeys.upload))
        ZipFile(signed).use { assertEquals(bundleFiles.size + 3, it.size()) }
    }
}
