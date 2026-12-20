package io.github.johnnycube.poctos.buildlogic

import java.io.File
import java.nio.file.Files
import java.util.zip.ZipEntry
import java.util.zip.ZipOutputStream
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertTrue

class SameCodeTest {
    private val directory: File = Files.createTempDirectory("same-code").toFile().apply { deleteOnExit() }

    private fun apk(name: String, vararg entries: Pair<String, String>): Map<String, String> {
        val file = File(directory, name).apply { deleteOnExit() }
        ZipOutputStream(file.outputStream()).use { zip ->
            for ((entry, content) in entries) {
                zip.putNextEntry(ZipEntry(entry))
                zip.write(content.toByteArray())
                zip.closeEntry()
            }
        }
        return SameCode.digests(file)
    }

    @Test
    fun `everything counts but the manifest, the resource table and the signature`() {
        val digests = apk(
            "a.apk",
            "classes.dex" to "one",
            "classes2.dex" to "two",
            "lib/arm64-v8a/libsqlcipher.so" to "native",
            "res/ab.xml" to "layout",
            "assets/dexopt/baseline.prof" to "profile",
            "kotlin/kotlin.kotlin_builtins" to "builtins",
            "AndroidManifest.xml" to "debuggable",
            "resources.arsc" to "the app's name",
            "META-INF/CERT.RSA" to "signature",
            "META-INF/com/android/build/gradle/app-metadata.properties" to "version",
        )
        assertEquals(
            setOf(
                "classes.dex",
                "classes2.dex",
                "lib/arm64-v8a/libsqlcipher.so",
                "res/ab.xml",
                "assets/dexopt/baseline.prof",
                "kotlin/kotlin.kotlin_builtins",
            ),
            digests.keys,
        )
    }

    @Test
    fun `the same files under another manifest and signature are the same code`() {
        val release = apk("release.apk", "classes.dex" to "one", "lib/x86_64/a.so" to "two", "AndroidManifest.xml" to "release")
        val minified = apk(
            "minified.apk",
            "AndroidManifest.xml" to "debuggable",
            "lib/x86_64/a.so" to "two",
            "classes.dex" to "one",
            "META-INF/CERT.SF" to "debug key",
        )
        assertEquals(emptyList(), SameCode.differences(release, minified))
    }

    @Test
    fun `a changed, a missing and an added file are named`() {
        val release = apk("release.apk", "classes.dex" to "one", "lib/x86_64/a.so" to "two")
        assertEquals(
            listOf(
                "assets/extra.bin is not in the release APK.",
                "classes.dex differs from the release APK.",
                "lib/x86_64/a.so is missing.",
            ),
            SameCode.differences(release, apk("minified.apk", "classes.dex" to "other", "assets/extra.bin" to "three")),
        )
    }

    @Test
    fun `a release without code proves nothing`() {
        assertEquals(listOf("The release APK holds no dex file."), SameCode.differences(emptyMap(), emptyMap()))
        assertEquals(
            listOf("The release APK holds no dex file."),
            SameCode.differences(mapOf("res/a.xml" to "1"), mapOf("res/a.xml" to "1")),
        )
    }

    private val manifest = """
        <?xml version="1.0" encoding="utf-8"?>
        <manifest xmlns:android="http://schemas.android.com/apk/res/android"
            xmlns:tools="http://schemas.android.com/tools">
            <!-- Why. -->
            <application
                android:debuggable="true"
                tools:ignore="HardcodedDebugMode" />
        </manifest>
    """.trimIndent()

    private val strings = """
        <?xml version="1.0" encoding="utf-8"?>
        <resources>
            <!-- Why. -->
            <string name="app_name">poctos minified</string>
        </resources>
    """.trimIndent()

    private fun sources(vararg files: Pair<String, String>): File = Files.createTempDirectory(
        directory.toPath(),
        "minified",
    ).toFile().also {
        for ((path, content) in files) File(it, path).apply { parentFile.mkdirs() }.writeText(content)
    }

    @Test
    fun `the minified sources may hold the debuggable flag and the app's name`() {
        assertEquals(
            emptyList(),
            SameCode.ownSourceProblems(sources("AndroidManifest.xml" to manifest, "res/values/strings.xml" to strings)),
        )
        assertEquals(emptyList(), SameCode.ownSourceProblems(sources()))
    }

    /** The manifest and the resource table are not compared, so nothing may reach them unseen. */
    @Test
    fun `any other file among the minified sources is named`() {
        val problems = SameCode.ownSourceProblems(
            sources(
                "AndroidManifest.xml" to manifest,
                "res/values/strings.xml" to strings,
                "res/values/bools.xml" to "<resources><bool name=\"strict\">false</bool></resources>",
                "res/xml/network_security_config.xml" to "<network-security-config/>",
            ),
        )

        assertEquals(2, problems.size, problems.toString())
        assertTrue(problems[0].startsWith("src/minified/res/values/bools.xml "), problems[0])
        assertTrue(problems[1].startsWith("src/minified/res/xml/network_security_config.xml "), problems[1])
    }

    @Test
    fun `a manifest that says more than debuggable is named`() {
        val more = listOf(
            manifest.replace("android:debuggable=\"true\"", "android:debuggable=\"true\" android:usesCleartextTraffic=\"true\""),
            manifest.replace("</manifest>", "<uses-permission android:name=\"android.permission.READ_LOGS\" /></manifest>"),
            manifest.replace(
                "tools:ignore=\"HardcodedDebugMode\" />",
                ">\n<activity android:name=\".Extra\" android:exported=\"true\" /></application>",
            ),
            manifest.replace("<manifest ", "<manifest android:sharedUserId=\"a.b\" "),
            // The manifest merger takes orders from this namespace: it would drop what the release manifest sets.
            manifest.replace("tools:ignore=\"HardcodedDebugMode\"", "tools:remove=\"android:networkSecurityConfig\""),
            "not XML",
        )
        for (text in more) {
            val problems = SameCode.ownSourceProblems(sources("AndroidManifest.xml" to text, "res/values/strings.xml" to strings))
            assertEquals(1, problems.size, text)
            assertTrue(problems.single().startsWith("src/minified/AndroidManifest.xml "), problems.single())
        }
    }

    @Test
    fun `a resource file that holds more than the app's name is named`() {
        val more = listOf(
            strings.replace("</resources>", "<bool name=\"strict\">false</bool></resources>"),
            strings.replace("app_name", "lock_software_keys"),
            strings.replace("poctos minified", "poctos"),
        )
        for (text in more) {
            val problems = SameCode.ownSourceProblems(sources("AndroidManifest.xml" to manifest, "res/values/strings.xml" to text))
            assertEquals(1, problems.size, text)
            assertTrue(problems.single().startsWith("src/minified/res/values/strings.xml "), problems.single())
        }
    }

    /**
     * The minified build compiles only `src/release/kotlin`. A manifest or a resource there would reach the release APK
     * alone, into the two files the comparison leaves out, and the minified check would prove an app without it.
     */
    @Test
    fun `the release sources hold nothing outside src-release-kotlin`() {
        assertEquals(emptyList(), SameCode.releaseSourceProblems(sources("kotlin/io/x/ReleaseOnly.kt" to "package io.x")))
        assertEquals(emptyList(), SameCode.releaseSourceProblems(sources()))
        val problems = SameCode.releaseSourceProblems(
            sources(
                "kotlin/io/x/ReleaseOnly.kt" to "package io.x",
                "AndroidManifest.xml" to manifest,
                "res/values/bools.xml" to "<resources><bool name=\"strict\">false</bool></resources>",
                "resources/x.properties" to "a=b",
                "kotlinx/Y.kt" to "package y",
            ),
        )
        assertEquals(4, problems.size, problems.toString())
        assertEquals(
            listOf("AndroidManifest.xml", "kotlinx/Y.kt", "res/values/bools.xml", "resources/x.properties"),
            problems.map { it.removePrefix("src/release/").substringBefore(" ") },
        )
    }
}
