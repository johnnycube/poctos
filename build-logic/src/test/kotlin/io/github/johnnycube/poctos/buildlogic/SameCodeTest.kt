package io.github.johnnycube.poctos.buildlogic

import java.io.File
import java.nio.file.Files
import java.util.zip.ZipEntry
import java.util.zip.ZipOutputStream
import kotlin.test.Test
import kotlin.test.assertEquals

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
        return SameCode.dexDigests(file)
    }

    @Test
    fun `only dex files count`() {
        val digests = apk("a.apk", "classes.dex" to "one", "classes2.dex" to "two", "AndroidManifest.xml" to "x", "assets/classes.dex" to "y")
        assertEquals(setOf("classes.dex", "classes2.dex"), digests.keys)
    }

    @Test
    fun `the same dex files in another package are the same code`() {
        val release = apk("release.apk", "classes.dex" to "one", "classes2.dex" to "two", "AndroidManifest.xml" to "release")
        val minified = apk("minified.apk", "AndroidManifest.xml" to "debuggable", "classes2.dex" to "two", "classes.dex" to "one")
        assertEquals(emptyList(), SameCode.differences(release, minified))
    }

    @Test
    fun `a changed, a missing and an added dex file are named`() {
        val release = apk("release.apk", "classes.dex" to "one", "classes2.dex" to "two")
        assertEquals(
            listOf("classes.dex differs from the release APK.", "classes2.dex is missing.", "classes3.dex is not in the release APK."),
            SameCode.differences(release, apk("minified.apk", "classes.dex" to "other", "classes3.dex" to "three")),
        )
    }

    @Test
    fun `a release without code proves nothing`() {
        assertEquals(listOf("The release APK holds no dex file."), SameCode.differences(emptyMap(), emptyMap()))
    }
}
