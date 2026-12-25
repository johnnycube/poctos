package io.github.johnnycube.poctos.buildlogic

import org.gradle.testkit.runner.GradleRunner
import org.gradle.testkit.runner.TaskOutcome
import java.io.File
import java.nio.file.Files
import java.util.zip.ZipEntry
import java.util.zip.ZipOutputStream
import kotlin.test.AfterTest
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertTrue

/**
 * Runs `verifyMinifiedIsRelease`'s task on a small build with Gradle TestKit: the same APK twice, so only the sources
 * decide. [SameCodeTest] holds what each check says; this test holds that the task asks them, `src/release` included
 * (a task that left out the release-source check once failed no test).
 */
class VerifySameCodeTest {
    private val projectDir: File = Files.createTempDirectory("verify-same-code").toFile()

    @AfterTest
    fun cleanUp() {
        projectDir.deleteRecursively()
    }

    private fun write(path: String, content: String) {
        File(projectDir, path).apply { parentFile.mkdirs() }.writeText(content)
    }

    private fun apk(path: String) {
        val file = File(projectDir, path).apply { parentFile.mkdirs() }
        ZipOutputStream(file.outputStream()).use { zip ->
            zip.putNextEntry(ZipEntry("classes.dex"))
            zip.write("dex".toByteArray())
            zip.closeEntry()
        }
    }

    private fun setUp(vararg releaseSources: String) {
        write("settings.gradle.kts", "")
        write(
            "build.gradle.kts",
            """
            import io.github.johnnycube.poctos.buildlogic.VerifySameCode

            plugins { id("poctos.module-dependencies") }
            tasks.register<VerifySameCode>("verifyMinifiedIsRelease") {
                releaseApk.set(layout.projectDirectory.dir("apk/release"))
                minifiedApk.set(layout.projectDirectory.dir("apk/minified"))
                minifiedSources.set(layout.projectDirectory.dir("src/minified"))
                releaseSources.set(layout.projectDirectory.dir("src/release"))
                report.set(layout.buildDirectory.file("report.txt"))
            }
            """.trimIndent(),
        )
        apk("apk/release/app-release.apk")
        apk("apk/minified/app-minified.apk")
        File(projectDir, "src/minified").mkdirs()
        for (path in releaseSources) write("src/release/$path", "<x/>\n")
    }

    private fun runner() = GradleRunner.create()
        .withProjectDir(projectDir)
        .withPluginClasspath()
        .withArguments("verifyMinifiedIsRelease", "--stacktrace")

    @Test
    fun `the same APK and no src-release pass`() {
        setUp()

        val result = runner().build()

        assertEquals(TaskOutcome.SUCCESS, result.task(":verifyMinifiedIsRelease")?.outcome)
        assertEquals("OK", File(projectDir, "build/report.txt").readText().trim())
    }

    @Test
    fun `a file in src-release fails the task`() {
        setUp("AndroidManifest.xml", "kotlin/io/x/ReleaseOnly.kt")

        val result = runner().buildAndFail()

        assertEquals(TaskOutcome.FAILED, result.task(":verifyMinifiedIsRelease")?.outcome)
        assertTrue("src/release/AndroidManifest.xml is in the release build alone" in result.output, result.output)
        assertTrue("src/release/kotlin/io/x/ReleaseOnly.kt is in the release build alone" in result.output, result.output)
    }
}
