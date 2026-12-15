package io.github.johnnycube.poctos.app.clusters

import org.junit.Test
import java.io.File
import kotlin.test.assertEquals
import kotlin.test.assertTrue

/**
 * The camera frame is never stored, and nothing scanned or picked leaves memory (P2-4's acceptance). No source of the
 * scanner's package (the scanner, its decoder, the import's sources and the document reader) may name a way to keep a
 * picture or a text: no capture or video use case, no media store, no file, stream or cache, no intent data, type,
 * component, extra or clip data, no saved instance state, no bundle value, no bitmap, no clipboard (the paste lives in
 * `app/clipboard`), no network, no print or log, no toast or notification, and no exception that carries a value. A
 * change that needs one of them needs its own spec section first.
 *
 * pock8s's word list, with the gaps its reviewer named: a lazy message of `check`, `require`, `checkNotNull`,
 * `requireNotNull` or `assert`, after the call or inside it; `TODO`; `kotlin.error(`; arguments on the next line; a
 * space before the parenthesis. And the P1 review's (L1): code after a block comment, a bare `Exception(` or `Error(`,
 * writers and print streams, every app directory, an intent with an action, a URI or another intent, `bundleOf`, a
 * provider's `call`, and the log by reflection or by `java.util.logging`. Each file is read whole, without its comments,
 * so a call split over lines is seen as one. A line that starts with `*` is code unless a comment is open: a spread
 * argument (`*arrayOf(Log.d(...))`) hid the rest of its line from the first copy (P1 re-review). An intent's type,
 * component, package, selector and identifier, in the Kotlin property form and the Java setter, count as its data, and
 * so does a `ComponentName` (P1 re-review, U1 re-review).
 *
 * The stripper knows no string literal. A plain string ends on its line, and a line that starts with one is no comment,
 * but a raw string spans lines, and one of its lines that starts with a comment's opening hid the code after it (U1
 * review). So raw strings are refused in these files outright, as pock8s refuses them: none of them needs one. The U1
 * review also added the platform's own file calls (`android.system.Os`), an intent parsed from text (`Intent.parseUri`),
 * a constructor reference to an exception (`::IllegalStateException`, which takes its message where it is called), a
 * cancellation with a cause or message, loading a class or a member by name, and SQLite; its re-review reflection
 * through the lists of a class's methods and fields.
 *
 * The gaps the P2 review named: the event log (`EventLog`), a process (`exec(`, `ProcessBuilder`), lines written to a
 * path (`writeLines`, `appendLines`), an intent's category or chooser (`addCategory`, `createChooser`), an exception's
 * message by override (`override val message`, `localizedMessage`, `getMessage`, `getLocalizedMessage`, with any
 * modifiers between `override` and `val`, `var` or `fun`), a stack trace built by hand (`StackTraceElement`), and every
 * call word (`forName`, `getMethod`, `getField`, `Socket`, `URL`, `exec`, `getDir` in any case) with any whitespace
 * before its parenthesis, a line break included.
 *
 * The F2 review closed what still slipped through, as pock8s's F1 review did there: an import under another name
 * (`import … as`), a backtick anywhere (a name in backticks is a word the scan does not know), a block comment that
 * does not start its line (it could stand between a word and its parenthesis), a constructor by reflection
 * (`getConstructor`, `getDeclaredConstructor`, `newInstance(`, `.constructors`, `.declaredConstructors`) and TLS
 * sockets (`javax.net`). And its probes: an anonymous subclass of an exception (`object : …Exception`, `Error`,
 * `Throwable`), an override of `toString`, with any modifiers, the system trace (`Trace.`, androidx's `trace(`,
 * `startMethodTracing`), a heap dump (`dumpHprof`), `MethodHandles`, a web view (`WebView`, `loadUrl`), the download
 * manager, a task description (the recents' label), a provider's insert, update (by any receiver, as pock8s's) or bulk
 * insert and `contentValuesOf`, a thread and its name (`Thread(`, `Thread.ofPlatform`, `ofVirtual`, `currentThread`,
 * `.name =`, `setName`, `thread(name=…)`), a coroutine's name (`CoroutineName(`), a message's object (`Message.obj`, `.obj =`), a shortcut
 * (`ShortcutInfo`), a text spoken by the screen reader (`announceForAccessibility`) and the platform's HTTP stack
 * (`HttpEngine`). Such a word may stand only in the three exact spans of [ALLOWED_SPANS]: the picker's MIME type for
 * any type (star, slash, star, in quotes), which is the one string that holds a comment's opening, and the two
 * overrides of `toString` that say a size instead of the text.
 *
 * Examples of what it leaves to review, not a complete list: it matches words, not meaning. An exception class of the
 * code's own (`throw Oops(text)`), an alias of a forbidden name by `typealias` (`typealias L = Log`), a lazy message
 * held in a value before the check (`val m = { text }; check(ok, m)`), a member reference to a call word
 * (`Class::forName`, `Runtime::exec`), and Kotlin's own reflection (`::class.members`), which the app does not ship.
 */
class ScannerArchitectureTest {
    @Test
    fun `the scanner's package names no way to keep a frame or a text`() {
        val sources = SOURCE_DIR.walkTopDown().filter { file -> file.extension == "kt" }.toList()
        val names = sources.map { it.name }
        assertTrue(
            names.containsAll(listOf("QrScanActivity.kt", "QrDecoding.kt", "TalosconfigSources.kt", "DocumentReader.kt")),
            "scanned $names",
        )
        val found = sources.flatMap { file -> forbiddenIn(codeOf(file.readText())).map { "${file.name}: $it" } }
        assertEquals(emptyList(), found)
    }

    /**
     * An exception that carries no value is allowed, and so is a lambda after a call that is no check, and the false hits
     * the P1 review named that could be narrowed without opening a way out. A constant message (`IOException("closed")`)
     * stays forbidden: the scan is the only guard, a constant becomes a template in one edit, and the code needs none.
     */
    @Test
    fun `an exception without a value is allowed`() {
        listOf(
            "override fun loadClass(name: String?, resolve: Boolean): Class<*> = throw ClassNotFoundException()",
            "} catch (_: SecurityException) {",
            "fun onError(code: Int) = Unit",
            "if (width <= 0) throw IllegalArgumentException()",
            "check(ready)\nif (done) {\n    finish()\n}",
            "requireNotNull(host)\nlaunch {\n}",
            // The false hits the review named, narrowed where that opens nothing.
            "val f = fingerprint(cert)",
            "val t = decompress(bytes)",
            "val data = plane.buffer",
            "val action = intent.action",
            "if (data == null) return",
            "val t = System.nanoTime()",
            "val now = System.currentTimeMillis()",
            "ActionLog.record()",
            // The scanner's own intent: its component and nothing else.
            "launcher.launch(Intent(application, QrScanActivity::class.java))",
            "intent?.takeIf { it.action == Intent.ACTION_VIEW }",
            // The scanner's choice of an analysis size.
            "val selector = analysisResolution()",
            "/** A KDoc line that names Log.d(text). */",
            "/**\n * A KDoc block that names Toast.makeText(text)\n * and System.out.\n */",
            "    // A comment that names Toast and System.out.",
            // A product of two numbers at the start of a line is code, and harmless.
            "val size = width\n    * height",
            // A plain cancel, and the picker's MIME type, the one string with a comment's opening in it.
            "pendingScan?.cancel()",
            "launcher.launch(arrayOf(\"*/*\"))",
            // The two overrides of toString that say a size, never the text; a comparison of a name.
            "override fun toString(): String = \"Text(\${text.length} chars)\"",
            "override fun toString(): String = \"Bytes(\${bytes.size})\"",
            "val same = it.name == other",
            // The scanner's camera provider and its analysis thread: no process and no exec.
            "val future = ProcessCameraProvider.getInstance(this)",
            "analysis = Executors.newSingleThreadExecutor()",
            "executor.execute(task)",
        ).forEach { allowed -> assertEquals(emptyList(), forbiddenIn(codeOf(allowed)), allowed) }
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
            // The P1 review's gaps (L1).
            "/* x */ android.util.Log.d(\"scan\", text)",
            "/* x\n   y */ Log.d(\"scan\", text)",
            " * end of a KDoc */ Log.d(\"scan\", text)",
            "throw Exception(text)",
            "throw Error(text)",
            "e.addSuppressed(Exception(text))",
            "check(ok, lazyMessage = { text })",
            "require(ok, { text })",
            "checkNotNull(x, lazyMessage = {\n    text\n})",
            "throw IllegalStateException (text)",
            "throw Throwable (text)",
            "error (text)",
            "TODO (\"x \$text\")",
            "java.io.FileWriter(f).use { it.write(text) }",
            "f.bufferedWriter().use { it.write(text) }",
            "f.printWriter().use { it.write(text) }",
            "java.io.PrintStream(f).append(text)",
            "File(getExternalFilesDir(null), \"x\")",
            "File(externalCacheDir, \"x\")",
            "File(noBackupFilesDir, \"x\")",
            "File(codeCacheDir, \"x\")",
            "File(dataDir, \"x\")",
            "getDir(\"scan\", 0)",
            "setResult(RESULT_OK, Intent(text))",
            "Intent(Intent.ACTION_VIEW, Uri.parse(text))",
            "Intent(intent)",
            "Intent(this, Other::class.java).putExtra(\"k\", text)",
            "intent.action = text",
            "intent.setAction(text)",
            "intent.setIdentifier(text)",
            "setIntent(Intent())",
            "outState.putAll(bundleOf(\"k\" to text))",
            "persistableBundleOf(\"k\" to text)",
            "val b = Bundle(1)",
            "contentResolver.call(uri, \"m\", text, null)",
            "resolver . call(uri, \"m\", text, null)",
            "java.util.logging.Logger.getLogger(\"s\").info(text)",
            "Class.forName(\"android.util.L\" + \"og\").getMethod(\"d\")",
            "java.nio.channels.FileChannel.open(path)",
            "val p = ::println",
            "listOf(text).forEach(::print)",
            "out.print(text)",
            "bitmap.compress(format, 100, out)",
            "val log = Log::d",
            "System.out.write(bytes)",
            "java.lang.System.err.print(text)",
            "System.setProperty(\"k\", text)",
            // The P1 re-review: a spread argument at the start of a line hid the rest of it, and an intent's type,
            // component, package and selector carry text as its data does.
            "listOf(\n    *arrayOf(Log.d(\"scan\", text)),\n)",
            "  * arrayOf(android.util.Log.d(\"scan\", text))",
            "intent.type = text",
            "intent.setType(text)",
            "intent.setTypeAndNormalize(text)",
            "intent.component = name",
            "intent.setComponent(name)",
            "intent.setPackage(text)",
            "intent.selector = other",
            "intent.setSelector(other)",
            "intent.identifier = text",
            // The U1 review: a raw string whose line starts a comment hid the code after it, and the ways out it named.
            "val s = \"\"\"\n/* x\n\"\"\"\nLog.d(\"scan\", text)",
            "val s = \"\"\"\n/*\n\"\"\"\nprintln(text)",
            "val q = \"\"\"plain\"\"\"",
            "android.system.Os.write(fd, bytes, 0, bytes.size)",
            "Os.open(path, OsConstants.O_WRONLY, 0)",
            "Os . open(path, 0, 0)",
            "Intent.parseUri(text, 0)",
            "Intent.parseIntent(resources, parser, attrs)",
            "text.let(::IllegalStateException)",
            "val fail = :: IllegalArgumentException",
            "listOf(text).map(::Throwable)",
            "scope.cancel(text)",
            "job.cancel(\"scan \$text\")",
            "currentCoroutineContext().cancel (cause)",
            "classLoader.loadClass(text)",
            "Other::class.java.getDeclaredMethod(\"d\")",
            "Other::class.java.getDeclaredField(\"f\")",
            "db.execSQL(\"insert into t values ('\$text')\")",
            "SQLiteDatabase.openOrCreateDatabase(file, null)",
            // The U1 re-review: a component by name, and reflection through a class's lists of members.
            "ComponentName(packageName, text)",
            "ComponentName.unflattenFromString(text)",
            "intent.setClassName(packageName, text)",
            "Other::class.java.methods.first { it.name == \"d\" }",
            "Other::class.java . declaredMethods",
            "Other::class.java.getMethods()",
            "Other::class.java.fields",
            "Other::class.java.getField(\"f\")",
            // The P2 review: the event log, a process, lines written to a path, an intent's category or chooser, an
            // exception's message by override, a stack trace built by hand, and the call words with a space before `(`.
            "android.util.EventLog.writeEvent(0, text)",
            "EventLog.writeEvent(1, text)",
            "Runtime.getRuntime().exec(text)",
            "Runtime.getRuntime().exec (arrayOf(text))",
            "ProcessBuilder(text).start()",
            "kotlin.io.path.Path(p).writeLines(listOf(text))",
            "path.appendLines(listOf(text))",
            "Intent().apply { addCategory(text) }",
            "Intent.createChooser(intent, text)",
            "throw object : IllegalStateException() { override val message: String = text }",
            "object : Throwable() {\n    override val message get() = text\n}",
            "class Oops : Exception() { override fun getLocalizedMessage() = text }",
            "StackTraceElement(text, \"m\", null, 1)",
            "Class.forName (\"android.util.\" + \"Lo\" + \"g\").getMethod (\"d\", String::class.java, String::class.java)",
            "Class.forName\n    (\"android.util.\" + \"Log\")",
            "Other::class.java.getMethod (\"d\")",
            "Other::class.java.getField (\"f\")",
            "Socket (host, 443)",
            "ServerSocket (0)",
            "URL (text).openStream()",
            "getDir (\"scan\", 0)",
            "GETDIR (\"scan\", 0)",
            // The F2 review, as pock8s's F1 review: an import under another name, a backtick around a call word, a
            // comment between a word and its parenthesis or after code, a constructor by reflection, TLS sockets.
            "import android.content.ComponentName as CN\nCN(packageName, text)",
            "import android.util.Log as L",
            "Class.`forName`(\"android.util.\" + \"Log\").`getMethod`(\"d\", String::class.java).invoke(null, \"t\", text)",
            "Runtime.getRuntime().`exec`(text)",
            "Class.forName/* x */(\"android.util.\" + \"Log\").getMethod/**/(\"d\")",
            "val ok = true /* a comment after code */",
            "/* a comment */ val c = 1 /* and another */",
            "\"/* not a comment\"",
            "Other::class.java.getDeclaredConstructor(String::class.java).newInstance(text)",
            "Other::class.java.getConstructor(String::class.java)",
            "Other::class.java.newInstance ()",
            "Other::class.java.declaredConstructors",
            "Other::class.java.constructors",
            "javax.net.ssl.SSLSocketFactory.getDefault()",
            // The F2 review's probes: an anonymous exception, toString, the trace, a heap dump, method handles, a web
            // view, the download manager, the recents' label, a provider's insert, a thread's name.
            "val e = object : RuntimeException() {}",
            "throw object: Error() {}",
            "object : Throwable() { }",
            "override fun toString() = text",
            "override fun toString(): String = \"x \$text\"",
            "android.os.Trace.beginSection(text)",
            "Trace . setCounter(text, 1)",
            "android.os.Debug.dumpHprofData(path)",
            "java.lang.invoke.MethodHandles.lookup()",
            "WebView(this).settings",
            "view.loadUrl(text)",
            "getSystemService(DownloadManager::class.java)",
            "setTaskDescription(ActivityManager.TaskDescription(text))",
            "contentValuesOf(\"t\" to text)",
            "contentResolver.insert(uri, values)",
            "resolver . update(uri, values, null, null)",
            "contentResolver.bulkInsert(uri, rows)",
            "Thread.currentThread().name = text",
            "Thread.currentThread().setName(text)",
            "thread(start = true, name = text) { }",
            "thread.setName(text)",
            "Thread(text).start()",
            "val e = object : java.lang.IllegalStateException() {}",
            "override final val message: String get() = text",
            "rows.insert(values)",
            // pock8s's word list has any receiver's update, not only a resolver's: one held in another name.
            "val r = contentResolver\nr.update(uri, values, null, null)",
            "rows . update(values, null, null)",
            // The re-review's probes: toString with a modifier, a coroutine's name, androidx's trace, a shortcut, the
            // screen reader, the platform's HTTP stack, method tracing, the thread builders, a message's object.
            "override final fun toString() = text",
            "override open fun toString(): String = text",
            // An allowed toString that the same or the next non-blank line continues.
            "override fun toString(): String = \"Text(\${text.length} chars)\"\n    .plus(text)",
            "override fun toString(): String = \"Bytes(\${bytes.size})\"\n\n    ?.plus(text)",
            "override fun toString(): String = \"Bytes(\${bytes.size})\"\n    ?: text",
            "override fun toString(): String = \"Text(\${text.length} chars)\" + text",
            "override fun toString(): String = \"Bytes(\${bytes.size}) \$text\"",
            "launch(CoroutineName(text)) { }",
            "trace(text) { decode() }",
            "androidx.tracing.trace (text) { }",
            "ShortcutInfo.Builder(this, text)",
            "view.announceForAccessibility(text)",
            "HttpEngine.Builder(this).build()",
            "android.os.Debug.startMethodTracing(text)",
            "Thread.ofPlatform().name(text).start { }",
            "Thread.ofVirtual().start { }",
            "Message.obtain(handler, 1).obj = text",
            "message . obj = text",
        ).forEach { plant -> assertTrue(forbiddenIn(codeOf(plant)).isNotEmpty(), plant) }
    }

    /** [codeOf] and [forbiddenIn] read `app/clipboard` too (`ClipboardArchitectureTest`). */
    internal companion object {
        /**
         * The file without its comments, joined: a call may span lines. A line that starts a comment is dropped up to the end
         * of that comment, and what follows the comment on its last line is kept, so code after `/* x */` is scanned too. A
         * comment at the end of a line of code stays: it can add a false hit, never hide code. No branch for a line that
         * starts with `*`: outside a comment such a line is code (a spread argument), and inside one the open comment drops
         * it anyway. pock8s's stripper is the same.
         */
        internal fun codeOf(text: String): String {
            val kept = mutableListOf<String>()
            var inComment = false
            for (line in text.lines()) {
                val trimmed = line.trimStart()
                when {
                    inComment || trimmed.startsWith("/*") -> {
                        val from = if (inComment) 0 else line.indexOf("/*") + 2
                        val end = line.indexOf("*/", from)
                        inComment = end < 0
                        if (end >= 0) kept += line.substring(end + 2)
                    }
                    trimmed.startsWith("//") -> Unit
                    else -> kept += line
                }
            }
            return kept.joinToString("\n")
        }

        internal fun forbiddenIn(text: String): List<String> {
            val code = ALLOWED_SPANS.fold(text) { kept, span -> span.replace(kept, " ") }
            return FORBIDDEN.filter { it in code } +
                FORBIDDEN_ANY_CASE.filter { code.contains(it, ignoreCase = true) } +
                FORBIDDEN_PATTERNS.filter { it.containsMatchIn(code) }.map { it.pattern }
        }

        /** The module directory is the working directory of its unit tests. */
        val SOURCE_DIR = File("src/main/kotlin/io/github/johnnycube/poctos/app/clusters")

        /**
         * The end of an allowed line whose expression the next line does not continue: Kotlin carries a call on to a
         * line that starts with `.`, `?.`, `?:`, `&&`, `||` or `as`, so the toString spans are not blanked before one.
         * pock8s's words.
         */
        private const val LINE_ENDS = """$(?!\s*(?:\.|\?\.|\?:|&&|\|\||as\b))"""

        /**
         * The three spans a forbidden word may stand in, each exactly, blanked before the scan: the picker's MIME type
         * for any type (star, slash, star, in quotes), which is the one string that holds a comment's opening; and the
         * two overrides of `toString` that say a size instead of the text they hold (`QrDecoding.kt`, `DocumentReader.kt`).
         * Any other comment's opening after code and any other `toString` is refused, and so is one of the two that the
         * same or the next line continues.
         */
        val ALLOWED_SPANS = listOf(
            Regex(Regex.escape("\"*/*\"")),
            Regex(Regex.escape("override fun toString(): String = \"Text(\${text.length} chars)\"") + LINE_ENDS, RegexOption.MULTILINE),
            Regex(Regex.escape("override fun toString(): String = \"Bytes(\${bytes.size})\"") + LINE_ENDS, RegexOption.MULTILINE),
        )

        val FORBIDDEN = listOf(
            // Pictures and media.
            "ImageCapture", "VideoCapture", "Recorder", "MediaStore", "android.graphics", "Bitmap.", "toBitmap",
            // Files and streams out.
            "FileOutputStream", "openFileOutput", "writeBytes", "writeText", "appendBytes", "appendText", "writeLines", "appendLines",
            "Files.", "RandomAccessFile", "FileChannel",
            // Intents: data, extras, clip data, action, type, component, package, selector and the identifier, in the
            // Java and the Kotlin property forms, and a component by name.
            "putExtra", "replaceExtras", "setData", "clipData", "ClipData", "setAction", "setIdentifier", "setIntent",
            "setType", "setComponent", "setPackage", "setSelector", "setClass", "ComponentName", "addCategory", "createChooser",
            // Saved state and bundles.
            "onSaveInstanceState", "putString", "putCharSequence", "putSerializable", "putParcelable", "putByteArray", "putCharArray",
            // The clipboard.
            "ClipboardManager", "setPrimaryClip",
            // The network (its constructors are patterns below).
            "java.net", "javax.net", "okhttp", "HttpURLConnection",
            // Print and log, also by reflection (the calls by name are patterns below), the event log and a stack trace.
            "android.util.Log", "println", "::print", "printStackTrace", "java.util.logging", "Logger.", "EventLog", "noteSlowCall",
            "StackTraceElement", "getMethods", "getDeclaredMethod", "getFields", "getDeclaredField", "getConstructor",
            "getDeclaredConstructor", "dumpHprof", "MethodHandles",
            // A process of its own.
            "ProcessBuilder",
            // The platform's own file calls, an intent parsed from text, and a database.
            "android.system", "parseUri", "parseIntent", "execSQL", "SQLite",
            // A raw string, which the comment stripper cannot read (see the class's KDoc); a backtick, which turns any
            // word into a name the scan does not know (`forName`); a comment that does not start its line, which may stand
            // between a word and its parenthesis (only a line that starts with one is stripped).
            "\"\"\"", "`", "/*",
            // Shown or kept outside the app's window: toasts, notifications, the media store's and providers' writes, a
            // web view, the download manager, the recents' label.
            "Toast", "Notification", "openFileDescriptor", "ContentValues", "contentValuesOf", "WebView", "loadUrl",
            "DownloadManager", "TaskDescription", "bulkInsert", "ShortcutInfo", "announceForAccessibility", "HttpEngine",
            // A coroutine's name, method tracing and a thread built by the platform's builders, which a trace or a crash
            // report shows (androidx's trace( and a message's object are patterns below).
            "CoroutineName", "startMethodTracing", "ofPlatform", "ofVirtual",
            // A thread's name or the thread itself, which a crash report and the trace show (also patterns below).
            "setName", "currentThread",
        )

        /**
         * Any spelling: `OutputStream`, `openOutputStream`, `outputStream`; every writer and print stream (`FileWriter`,
         * `bufferedWriter`, `printWriter`, `PrintStream`); every app directory (`filesDir`, `getExternalFilesDir`,
         * `noBackupFilesDir`, `cacheDir`, `externalCacheDir`, `codeCacheDir`, `dataDir`, and `getDir` among the patterns);
         * `bundleOf` and its kin.
         */
        val FORBIDDEN_ANY_CASE = listOf(
            "outputstream", "writer", "printstream", "filesdir", "cachedir", "datadir", "bundleof",
        )

        /** Calls with at most two levels of parentheses inside, the forms a condition takes. */
        private const val ARGUMENTS = """\((?:[^()]|\((?:[^()]|\([^()]*\))*\))*\)"""

        /** What may stand inside an argument list before a lambda in it: no brace, parentheses two levels deep. */
        private const val BEFORE_LAMBDA = """\((?:[^(){}]|\((?:[^()]|\([^()]*\))*\))*\{"""

        private const val CHECKS = """\b(check|require|checkNotNull|requireNotNull|assert)\s*"""

        /** Not a declaration of a local of that name (`val data = plane`): an assignment to a property, as in `apply { }`. */
        private const val ASSIGNED = """(?<!\w)(?<!val )(?<!var )"""

        val FORBIDDEN_PATTERNS = listOf(
            // An exception or error built with a value, which would carry it into a log or a crash report: also a bare
            // Exception( or Error(, and with a space before the parenthesis.
            Regex("""\b(?:[A-Z]\w*)?(?:Exception|Error)\s*\(\s*[^)\s]"""),
            Regex("""\bThrowable\s*\(\s*[^)\s]"""),
            // error() and kotlin.error(), but not onError( or a name that ends in error.
            Regex("""(?<!\w)error\s*\("""),
            // Kotlin's TODO throws with the message it was given; none ships.
            Regex("""\bTODO\s*\("""),
            // A lazy message, whose text becomes the exception's message: after the call, or inside it, named or not.
            Regex(CHECKS + ARGUMENTS + """\s*\{"""),
            Regex(CHECKS + BEFORE_LAMBDA),
            // An intent that carries anything but its own component: an action, a URI, a copy of another intent.
            Regex("""\bIntent\s*\((?!\s*(?:application|this|context)\s*,\s*\w+::class\.java\s*\))\s*[^)\s]"""),
            Regex(ASSIGNED + """(?:data|action|type|component|selector|identifier)\s*=(?!=)"""),
            Regex("""\bBundle\s*\("""),
            // A provider's own method, which takes any text as its argument.
            Regex("""\.\s*call\s*\("""),
            // Print, a bitmap's compress and the log, but not fingerprint(, decompress( or ActionLog.
            Regex("""(?<!\w)print\s*\("""),
            Regex("""(?<!\w)compress\s*\("""),
            Regex("""(?<!\w)Log\s*(?:\.|::)"""),
            // android.system.Os by its short name.
            Regex("""(?<!\w)Os\s*\."""),
            // A constructor reference to an exception or error: it takes its message where it is called.
            Regex("""::\s*(?:[A-Z]\w*)?(?:Exception|Error|Throwable)\b"""),
            // A cancellation with a cause or a message, which becomes the exception's.
            Regex("""(?<!\w)cancel\s*\(\s*[^)\s]"""),
            // Loading a class by name; the declaration of a class loader that loads nothing is no call.
            Regex("""(?<!fun )(?<!\w)loadClass\s*\("""),
            // The call words, with any whitespace before the parenthesis, a line break included: a class or a member by
            // name, a socket, a URL, a process, an app directory in any case.
            Regex("""(?:forName|getMethod|getField|Socket|URL)\s*\("""),
            Regex("""(?<!\w)(?:exec|newInstance)\s*\("""),
            Regex("""(?i)getdir\s*\("""),
            // A class's lists of methods, fields and constructors, the reflection that names no member.
            Regex("""\.\s*(?:declared)?(?:methods|fields|constructors|Methods|Fields|Constructors)\b"""),
            // An import under another name: the alias is a word the scan does not know.
            Regex("""(?m)^\s*import\s+\S+\s+as\b"""),
            // An anonymous subclass of an exception, which may carry a value in a member of its own; any override of
            // toString, which a log prints (the two that say a size are ALLOWED_SPANS).
            Regex("""\bobject\s*:\s*(?:[\w.]*\.)?\w*(?:Exception|Error|Throwable)\b"""),
            Regex("""\boverride\s+(?:\w+\s+)*fun\s+toString\b"""),
            // The system trace, which a trace file keeps; a provider's own writes; a thread's name, which a crash report
            // and the trace show.
            Regex("""(?<!\w)Trace\s*\."""),
            Regex("""(?i)resolver\s*\.\s*(?:insert|update|bulkInsert)\s*\("""),
            Regex("""\.\s*insert\s*\("""),
            Regex("""\.\s*update\s*\("""),
            Regex("""\.\s*name\s*=(?!=)"""),
            Regex("""\bThread\s*\("""),
            Regex("""(?<!\w)trace\s*\("""),
            Regex("""\.\s*obj\b"""),
            Regex("""\bthread\s*\((?:[^()]|\([^()]*\))*\bname\s*="""),
            // An exception's message by override, which a log or a crash report prints as a constructor's would.
            Regex("""\boverride\s+(?:\w+\s+)*(?:val|var|fun)\s+(?:message|localizedMessage|getMessage|getLocalizedMessage)\b"""),
            // System.out, System.err and the rest of System, but not its clocks.
            Regex("""\bSystem\s*\.(?!\s*(?:nanoTime|currentTimeMillis)\s*\(\s*\))"""),
        )
    }
}
