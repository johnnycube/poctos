package io.github.johnnycube.poctos.buildlogic

import java.io.File
import java.nio.file.Files
import java.util.zip.ZipEntry
import java.util.zip.ZipOutputStream
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFailsWith

class ApkLicencesTest {
    private val licences = mapOf("A-MIT.txt" to "a\n".toByteArray(), "B-OFL.txt" to "b\r\n".toByteArray())

    @Test
    fun `an APK with every text unchanged under assets licenses passes`() {
        val apk = apk("assets/licenses/A-MIT.txt" to "a\n", "assets/licenses/B-OFL.txt" to "b\r\n", "classes.dex" to "dex")
        assertEquals(emptyList<String>(), ApkLicences.problems(ApkLicences.entries(apk), licences))
    }

    @Test
    fun `a missing, a changed and an unknown text are each reported`() {
        val apk = apk("assets/licenses/B-OFL.txt" to "b\n", "assets/licenses/C-MIT.txt" to "c\n")
        assertEquals(
            listOf(
                "assets/licenses/A-MIT.txt is missing.",
                "assets/licenses/B-OFL.txt differs from its source in ui-kit/licenses or app-android/licenses.",
                "assets/licenses/C-MIT.txt is not in ui-kit/licenses or app-android/licenses.",
            ),
            ApkLicences.problems(ApkLicences.entries(apk), licences),
        )
    }

    @Test
    fun `no texts at all is a failure, not a pass`() {
        assertEquals(listOf("ui-kit/licenses and app-android/licenses hold no licence text."), ApkLicences.problems(emptyMap(), emptyMap()))
    }

    @Test
    fun `the copy task lays the texts out under licenses byte for byte`() {
        val source = Files.createTempDirectory("licences").toFile()
        val target = Files.createTempDirectory("assets").toFile()
        try {
            licences.forEach { (name, bytes) -> File(source, name).writeBytes(bytes) }
            File(target, "licenses/Stale.txt").apply { parentFile.mkdirs() }.writeText("old")
            ApkLicences.copy(listOf(source), target)
            assertEquals(licences.keys, File(target, "licenses").list()!!.toSet())
            licences.forEach { (name, bytes) -> assertEquals(bytes.toList(), File(target, "licenses/$name").readBytes().toList()) }
        } finally {
            source.deleteRecursively()
            target.deleteRecursively()
        }
    }

    @Test
    fun `texts of two folders are laid out together and a name in both is refused`() {
        val first = Files.createTempDirectory("fonts").toFile()
        val second = Files.createTempDirectory("libs").toFile()
        try {
            File(first, "A-MIT.txt").writeText("a")
            File(second, "B-MPL.txt").writeText("b")
            assertEquals(setOf("A-MIT.txt", "B-MPL.txt"), ApkLicences.texts(listOf(first, second)).keys)
            File(second, "A-MIT.txt").writeText("other")
            val refused = assertFailsWith<IllegalArgumentException> { ApkLicences.texts(listOf(first, second)) }
            assertEquals(true, refused.message!!.contains("A-MIT.txt is in two licence folders"))
        } finally {
            first.deleteRecursively()
            second.deleteRecursively()
        }
    }

    private fun apk(vararg files: Pair<String, String>): File {
        val file = Files.createTempFile("test", ".apk").toFile().apply { deleteOnExit() }
        ZipOutputStream(file.outputStream()).use { zip ->
            files.forEach { (name, text) ->
                zip.putNextEntry(ZipEntry(name))
                zip.write(text.toByteArray())
                zip.closeEntry()
            }
        }
        return file
    }
}
