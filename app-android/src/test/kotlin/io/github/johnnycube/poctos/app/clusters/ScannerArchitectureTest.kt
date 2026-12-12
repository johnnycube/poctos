package io.github.johnnycube.poctos.app.clusters

import org.junit.Test
import java.io.File
import kotlin.test.assertEquals
import kotlin.test.assertTrue

/**
 * The camera frame is never stored, and nothing scanned or picked leaves memory (P2-4's acceptance). No source of the
 * scanner's package (the scanner, its decoder, the import's sources and the document reader) may name a way to keep a
 * picture or a text: no capture or video use case, no media store, no file, stream or cache, no intent data, extra or
 * clip data, no saved instance state, no bundle value, no bitmap, no clipboard (the paste lives in `app/clipboard`), no
 * network, no print or log, no toast or notification, and no exception that carries a value. A change that needs one of
 * them needs its own spec section first.
 *
 * pock8s's word list, with the gaps its reviewer named: a lazy message of `check`, `require`, `checkNotNull`,
 * `requireNotNull` or `assert`, `TODO(` with its message, `kotlin.error(`, and arguments on the next line. Each file is
 * read whole, without its comment lines, so a call split over lines is seen as one.
 */
class ScannerArchitectureTest {
    @Test
    fun `the scanner's package names no way to keep a frame or a text`() {
        val sources = SOURCE_DIR.listFiles { file -> file.extension == "kt" }.orEmpty().toList()
        val names = sources.map { it.name }
        assertTrue(
            names.containsAll(listOf("QrScanActivity.kt", "QrDecoding.kt", "TalosconfigSources.kt", "DocumentReader.kt")),
            "scanned $names",
        )
        val found = sources.flatMap { file -> forbiddenIn(codeOf(file.readText())).map { "${file.name}: $it" } }
        assertEquals(emptyList(), found)
    }

    /** An exception that carries no value is allowed, and so is a lambda after a call that is no check. */
    @Test
    fun `an exception without a value is allowed`() {
        listOf(
            "override fun loadClass(name: String?, resolve: Boolean): Class<*> = throw ClassNotFoundException()",
            "} catch (_: SecurityException) {",
            "fun onError(code: Int) = Unit",
            "if (width <= 0) throw IllegalArgumentException()",
            "check(ready)\nif (done) {\n    finish()\n}",
            "requireNotNull(host)\nlaunch {\n}",
        ).forEach { allowed -> assertEquals(emptyList(), forbiddenIn(allowed), allowed) }
    }

    @Test
    fun `the scan sees the plants of the reviews`() {
        listOf(
            "java.io.File(cacheDir, \"frame\").writeBytes(data)",
            "File(filesDir, \"scan\").appendBytes(data)",
            "file.appendText(text)",
            "startActivity(Intent().setData(uri))",
            "val intent = Intent(this, Other::class.java).apply { data = uri }",
            "intent.data = Uri.parse(text)",
            "intent.clipData = ClipData.newPlainText(\"k\", text)",
            "intent.setClipData(clip)",
            "intent.putExtra(\"k\", text)",
            "intent.replaceExtras(bundle)",
            "bundle.putCharSequence(\"t\", text)",
            "outState.putByteArray(\"f\", frame)",
            "clipboard.setPrimaryClip(clip)",
            "getSystemService(ClipboardManager::class.java)",
            "java.net.Socket(host, 443)",
            "URL(\"https://example.com\").openConnection()",
            "print(text)",
            "System.err.println(text)",
            "Log.d(\"scan\", text)",
            "java.nio.file.Files.write(path, data)",
            "image.toBitmap().compress(format, 100, out)",
            "contentResolver.openOutputStream(uri)?.write(bytes)",
            "val out: OutputStream = stream",
            "Toast.makeText(this, text, Toast.LENGTH_LONG).show()",
            "NotificationCompat.Builder(this, channel).setContentText(text)",
            "notificationManager.notify(1, Notification.Builder(this, channel).build())",
            "contentResolver.openFileDescriptor(uri, \"w\")",
            "contentResolver.insert(uri, ContentValues().apply { put(\"t\", text) })",
            // An exception built with a value, the breach the review planted, in every form named since.
            "throw IllegalStateException(text)",
            "throw IllegalArgumentException(\"bad: \$text\")",
            "throw Throwable(decoded.text)",
            "throw IllegalStateException(\n    decoded.text,\n)",
            "throw IOException(\n\"closed\")",
            "error(text)",
            "kotlin.error(text)",
            "throw AssertionError(text)",
            "check(decoded != null) { \"no code in \$frame\" }",
            "require(width > 0 && rowStride >= width) { \"bad frame geometry\" }",
            "checkNotNull(scanned) { text }",
            "requireNotNull(host) {\n    text\n}",
            "assert(ready) { text }",
            "check(\n    a(b(c)),\n) { text }",
            "TODO(\"read \$text\")",
            "TODO()",
        ).forEach { plant -> assertTrue(forbiddenIn(codeOf(plant)).isNotEmpty(), plant) }
    }

    /** The file without its comment lines (KDoc, block and line comments), joined: a call may span lines. */
    private fun codeOf(text: String): String = text.lines()
        .filterNot { line -> line.trimStart().let { it.startsWith("*") || it.startsWith("/*") || it.startsWith("//") } }
        .joinToString("\n")

    private fun forbiddenIn(code: String): List<String> =
        FORBIDDEN.filter { it in code } +
            FORBIDDEN_ANY_CASE.filter { code.contains(it, ignoreCase = true) } +
            FORBIDDEN_PATTERNS.filter { it.containsMatchIn(code) }.map { it.pattern }

    private companion object {
        /** The module directory is the working directory of its unit tests. */
        val SOURCE_DIR = File("src/main/kotlin/io/github/johnnycube/poctos/app/clusters")

        val FORBIDDEN = listOf(
            // Pictures and media.
            "ImageCapture", "VideoCapture", "Recorder", "MediaStore", "android.graphics", "Bitmap.", "toBitmap", "compress(",
            // Files and streams out.
            "FileOutputStream", "openFileOutput", "writeBytes", "writeText", "appendBytes", "appendText",
            "Files.", "cacheDir", "filesDir", "RandomAccessFile",
            // Intents: data, extras and clip data, in the Java and the Kotlin property forms.
            "putExtra", "replaceExtras", "setData", ".data =", "data = ", "clipData", "ClipData",
            // Saved state and bundles.
            "onSaveInstanceState", "putString", "putCharSequence", "putSerializable", "putParcelable", "putByteArray", "putCharArray",
            // The clipboard.
            "ClipboardManager", "setPrimaryClip",
            // The network.
            "java.net", "okhttp", "Socket(", "URL(", "HttpURLConnection",
            // Print and log.
            "android.util.Log", "Log.", "print(", "println", "System.", "printStackTrace",
            // Shown or kept outside the app's window: toasts, notifications, the media store's and providers' writes.
            "Toast", "Notification", "openFileDescriptor", "ContentValues",
            // Kotlin's TODO throws with the message it was given.
            "TODO(",
        )

        /** Any spelling: `OutputStream`, `openOutputStream`, `outputStream`. */
        val FORBIDDEN_ANY_CASE = listOf("outputstream")

        /** Calls with at most two levels of parentheses inside, the forms a condition takes. */
        private const val ARGUMENTS = """\((?:[^()]|\((?:[^()]|\([^()]*\))*\))*\)"""

        /** An exception or error built with a value, which would carry it into a log or a crash report. */
        val FORBIDDEN_PATTERNS = listOf(
            Regex("""\b[A-Z]\w*(Exception|Error)\(\s*[^)\s]"""),
            Regex("""\bThrowable\(\s*[^)\s]"""),
            // error() and kotlin.error(), but not onError( or a name that ends in error.
            Regex("""(?<!\w)error\("""),
            // A lazy message: its text becomes the exception's message.
            Regex("""\b(check|require|checkNotNull|requireNotNull|assert)\s*$ARGUMENTS\s*\{"""),
        )
    }
}
