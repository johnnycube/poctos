package io.github.johnnycube.poctos.app.clipboard

import io.github.johnnycube.poctos.app.clusters.ScannerArchitectureTest
import org.junit.Test
import java.io.File
import kotlin.test.assertEquals
import kotlin.test.assertTrue

/**
 * What is copied or pasted never reaches a log (review of 0.5.1, B1p, L3): a log line or a pasted talosconfig may hold a
 * secret, and this package catches a clip Android refused, where a log call would be the natural next line. No source
 * of `app/clipboard` may name a way to keep or send a text but the clipboard itself: no print or log, no exception that
 * carries a value, no file, network, intent, notification or trace.
 *
 * The rules are the scanner's ([ScannerArchitectureTest], whose KDoc says what words cannot see), but for the few
 * spans of [ALLOWED] that put a clip on the clipboard. A change that needs another one is a decision for review.
 */
class ClipboardArchitectureTest {
    @Test
    fun `the clipboard's package names no way to keep or send a text but the clipboard`() {
        val sources = SOURCE_DIR.walkTopDown().filter { file -> file.extension == "kt" }.toList()
        val names = sources.map { it.name }
        assertTrue(
            names.containsAll(listOf("AndroidClipboardPort.kt", "PasteTalosconfig.kt", "ProvideClipboard.kt", "SensitiveClipboard.kt")),
            "scanned $names",
        )
        assertEquals(emptyList(), sources.flatMap { file -> forbiddenIn(file.readText()).map { "${file.name}: $it" } })
    }

    /** Each allowed span is still used, so the list does not outlive the code it is for. */
    @Test
    fun `every allowed span stands in the package`() {
        val code = SOURCE_DIR.walkTopDown().filter { file -> file.extension == "kt" }.joinToString("\n") { it.readText() }
        assertEquals(emptyList(), ALLOWED.filter { it !in code })
    }

    @Test
    fun `the scan sees a text on its way out`() {
        listOf(
            "Log.w(\"poctos\", \"refused: \$text\")",
            "android.util.Log.e(TAG, \"refused\", e)",
            "println(text)",
            "System.err.println(text)",
            "e.printStackTrace()",
            "java.util.logging.Logger.getLogger(\"c\").info(text)",
            "throw IllegalStateException(\"refused: \$text\")",
            "error(text)",
            "check(text.isNotEmpty()) { text }",
            "File(context.cacheDir, \"clip\").writeText(text)",
            "Toast.makeText(context, text, Toast.LENGTH_LONG).show()",
            "context.startActivity(Intent(Intent.ACTION_SEND).putExtra(\"t\", text))",
            "Trace.beginSection(text)",
            "StrictMode.noteSlowCall(text)",
            // The allowed spans allow no more than themselves.
            "putString(EXTRA_TEXT, text)",
            "manager.setPrimaryClip(ClipData.newPlainText(LABEL, text))",
            "ClipData.newPlainText(text, text)",
        ).forEach { plant -> assertTrue(forbiddenIn(plant).isNotEmpty(), plant) }
    }

    private fun forbiddenIn(text: String): List<String> =
        ScannerArchitectureTest.forbiddenIn(ALLOWED.fold(ScannerArchitectureTest.codeOf(text)) { code, span -> code.replace(span, " ") })

    private companion object {
        /** The module directory is the working directory of its unit tests. */
        val SOURCE_DIR = File("src/main/kotlin/io/github/johnnycube/poctos/app/clipboard")

        /** How this package uses the clipboard, each exactly: the service, the one clip it makes and its marker. */
        val ALLOWED = listOf(
            "import android.content.ClipData\n",
            "import android.content.ClipboardManager\n",
            "private val setClip: (ClipboardManager, ClipData) -> Unit,",
            "{ manager, clip -> manager.setPrimaryClip(clip) }",
            "getSystemService(ClipboardManager::class.java)",
            "val clip = ClipData.newPlainText(LABEL, text)\n",
            "putString(EXTRA_MARKER, marker)\n",
            "override val clipboardManager: ClipboardManager =",
            "val clip = clipEntry?.clipData\n",
        )
    }
}
