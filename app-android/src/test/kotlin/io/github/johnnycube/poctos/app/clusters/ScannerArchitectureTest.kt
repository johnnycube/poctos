package io.github.johnnycube.poctos.app.clusters

import org.junit.Test
import java.io.File
import kotlin.test.assertTrue

/**
 * The camera frame is never stored, and nothing scanned leaves memory (P2-4's acceptance). No source of the import's
 * package may name a way to keep a picture or a text: no capture or video use case, no media store, no file, stream
 * or cache, no intent data or extra, no saved instance state, no bitmap, no print or log. A change that needs one of
 * them needs its own spec section first.
 */
class ScannerArchitectureTest {
    @Test
    fun `the import's sources name no way to keep a frame or a text`() {
        val sources = SOURCE_DIR.listFiles { file -> file.extension == "kt" }.orEmpty().toList()
        assertTrue(sources.map { it.name }.containsAll(listOf("QrScanActivity.kt", "QrDecoding.kt", "TalosconfigSources.kt")), "scanned $sources")
        val found = sources.flatMap { file ->
            val code = file.readLines().filterNot { it.trimStart().let { line -> line.startsWith("*") || line.startsWith("/*") || line.startsWith("//") } }
            FORBIDDEN.filter { word -> code.any { word in it } }.map { "${file.name}: $it" }
        }
        assertTrue(found.isEmpty(), "found $found")
    }

    @Test
    fun `the scan sees the plants of the review`() {
        listOf(
            "java.io.File(cacheDir, \"frame\").writeBytes(data)",
            "startActivity(Intent().setData(uri))",
            "bundle.putCharSequence(\"t\", text)",
            "print(text)",
            "System.err.println(text)",
            "java.nio.file.Files.write(path, data)",
        ).forEach { plant -> assertTrue(FORBIDDEN.any { it in plant }, plant) }
    }

    private companion object {
        /** The module directory is the working directory of its unit tests. */
        val SOURCE_DIR = File("src/main/kotlin/io/github/johnnycube/poctos/app/clusters")

        val FORBIDDEN = listOf(
            "ImageCapture", "VideoCapture", "Recorder", "MediaStore",
            "FileOutputStream", "openFileOutput", "outputStream", "writeBytes", "writeText", "Files.", "cacheDir", "filesDir",
            "android.graphics", "Bitmap.", "toBitmap", "compress(",
            "putExtra", "setData", "onSaveInstanceState", "putString", "putCharSequence", "putSerializable", "putParcelable",
            "android.util.Log", "Log.", "print(", "println", "System.",
        )
    }
}
