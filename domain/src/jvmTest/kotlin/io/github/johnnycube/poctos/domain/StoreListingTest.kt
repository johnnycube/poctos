package io.github.johnnycube.poctos.domain

import java.io.DataInputStream
import java.io.File
import javax.imageio.ImageIO
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertTrue

/**
 * The texts and pictures of a store listing (`fastlane/metadata/android/en-US`) within what the stores take. A store says so only at
 * the upload, after the release was tagged.
 */
class StoreListingTest {
    private val listing = File("../fastlane/metadata/android/en-US").also { assertTrue(it.isDirectory, "ran in ${File("").absolutePath}") }
    private val images = listing.resolve("images")

    /** What a PNG says of itself: the width, the height, the bits of a channel and the kind of its colours. */
    private data class Png(val width: Int, val height: Int, val bits: Int, val colours: Int)

    private fun png(file: File): Png = DataInputStream(file.inputStream()).use { data ->
        // The signature and the head of the first chunk.
        data.skipNBytes(16)
        Png(data.readInt(), data.readInt(), data.readUnsignedByte(), data.readUnsignedByte())
    }

    private fun pictures(folder: String): List<File> =
        images.resolve(folder).listFiles().orEmpty().sortedBy { it.nameWithoutExtension.toInt() }

    @Test
    fun `the texts are not longer than a store takes`() {
        mapOf("title.txt" to 30, "short_description.txt" to 80, "full_description.txt" to 4000).forEach { (name, most) ->
            val text = listing.resolve(name).readText().trim()
            assertTrue(text.length in 1..most, "$name: ${text.length}")
        }
    }

    @Test
    fun `the pictures have the sizes the stores ask for`() {
        assertEquals(Png(512, 512, 8, RGBA), png(images.resolve("icon.png")))
        assertEquals(Png(1024, 500, 8, RGB), png(images.resolve("featureGraphic.png")), "without transparency")
        mapOf("phoneScreenshots" to (1080 to 1920), "tenInchScreenshots" to (2560 to 1440)).forEach { (folder, size) ->
            val files = pictures(folder)
            assertEquals((1..files.size).map { "$it.png" }, files.map { it.name })
            assertTrue(files.size in 4..8, "$folder: ${files.size}")
            files.forEach {
                assertEquals(Png(size.first, size.second, 8, RGB), png(it), "$it")
                assertTrue(it.length() <= 8_000_000, "$it: ${it.length()} bytes")
            }
        }
    }

    /** Google Play rounds the corners itself, and shows its own background through whatever is transparent. */
    @Test
    fun `the icon fills its whole square`() {
        val icon = ImageIO.read(images.resolve("icon.png"))
        val clear = (0 until icon.height).sumOf { y -> (0 until icon.width).count { x -> icon.getRGB(x, y) ushr 24 != 0xFF } }
        assertEquals(0, clear, "transparent pixels")
    }

    /** Who cannot see the pictures gets a sentence for each. */
    @Test
    fun `every picture has a description of at most 140 characters`() {
        val lines = images.resolve("alt-texts.txt").readLines().filter(String::isNotBlank)
        val texts = lines.associate { it.substringBefore(": ") to it.substringAfter(": ") }
        assertEquals(lines.size, texts.size, "one line per picture")
        val files = listOf("featureGraphic.png") +
            listOf("phoneScreenshots", "tenInchScreenshots").flatMap { folder -> pictures(folder).map { "$folder/${it.name}" } }
        assertEquals(files, texts.keys.toList())
        texts.forEach { (picture, text) -> assertTrue(text.length in 1..140, "$picture: ${text.length}") }
    }

    private companion object {
        const val RGB = 2
        const val RGBA = 6
    }
}
