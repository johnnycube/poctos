package io.github.johnnycube.poctos.app.clusters

import org.junit.Test
import java.io.File
import kotlin.test.assertTrue

/**
 * The camera frame is never stored (P2-4's acceptance). The scanner's sources may not name a way to keep a picture:
 * no capture or video use case, no media store, no file or stream output, no bitmap, no log. A change that needs one
 * of them needs its own spec section first.
 */
class ScannerArchitectureTest {
    private val sources = listOf("QrScanActivity.kt", "QrDecoding.kt", "TalosconfigSources.kt")
        .map { File(SOURCE_DIR, it) }

    @Test
    fun `the scanner's sources name no way to keep a frame`() {
        sources.forEach { assertTrue(it.isFile, "missing ${it.path}") }
        val found = sources.flatMap { file ->
            val code = file.readLines().filterNot { it.trimStart().let { line -> line.startsWith("*") || line.startsWith("/*") || line.startsWith("//") } }
            FORBIDDEN.filter { word -> code.any { word in it } }.map { "${file.name}: $it" }
        }
        assertTrue(found.isEmpty(), "found $found")
    }

    private companion object {
        /** The module directory is the working directory of its unit tests. */
        val SOURCE_DIR = File("src/main/kotlin/io/github/johnnycube/poctos/app/clusters")

        val FORBIDDEN = listOf(
            "ImageCapture",
            "VideoCapture",
            "Recorder",
            "MediaStore",
            "FileOutputStream",
            "openFileOutput",
            "outputStream",
            "android.graphics",
            "Bitmap.",
            "toBitmap",
            "compress(",
            "android.util.Log",
            "Log.",
            "println",
            "putExtra",
            "putString",
        )
    }
}
