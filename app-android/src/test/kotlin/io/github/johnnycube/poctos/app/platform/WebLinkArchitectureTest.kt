package io.github.johnnycube.poctos.app.platform

import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import java.io.File
import kotlin.test.assertEquals
import kotlin.test.assertTrue

/**
 * The app has one way to the web: `AndroidWebBrowser`, which takes a `WebLink`, one of five fixed addresses (spec, "About
 * and its links"; `OpenWebLinkTest` holds the list). No other main code, Kotlin or Java, may name a way to open or to
 * request an address, nor one of the author's or GitHub's, and only the listed files start an activity at all. These
 * are word lists over the sources, not a proof: a way under a name they lack, an alias or reflection is left to review.
 */
class WebLinkArchitectureTest {
    @get:Rule
    val plants = TemporaryFolder()

    private val ways = Regex(
        "ACTION_VIEW|ACTION_DEFAULT|ACTION_WEB_SEARCH|CATEGORY_APP_BROWSER|android\\.intent\\.action\\.(?:VIEW|WEB_SEARCH)|" +
            "parseUri|\\bUri\\.parse|\\btoUri\\(|UriHandler|openUri|LinkAnnotation\\.Url|UrlAnnotation|" +
            "URLSpan|Linkify|CustomTabs|WebView|fromHtml|" +
            "\\bURL\\(|openConnection|URLConnection|openStream|DownloadManager|OkHttpClient|HttpClient\\b|Request\\.Builder",
    )
    private val starts = Regex("(?i)startActivit|startIntentSender|PendingIntent")
    private val addresses = Regex("https?://[^\\s\"]*(?:johanneskueber\\.com|github\\.com)")

    /** The Kotlin and Java files of every module's source sets but the tests'. */
    private fun sources(root: File): List<File> = root.listFiles { file -> file.isDirectory && file.name != "build-logic" }.orEmpty()
        .flatMap { module -> module.resolve("src").listFiles().orEmpty().toList() }
        .filter { it.isDirectory && !it.name.contains("test", ignoreCase = true) }
        .flatMap { set -> set.walkTopDown().filter { it.extension == "kt" || it.extension == "java" }.toList() }

    private fun isComment(line: String): Boolean = line.startsWith("*") || line.startsWith("//") || line.startsWith("/*")

    /** The files whose code matches [pattern]: whole-line comments are left out, code behind a block comment is not. */
    private fun naming(pattern: Regex, sources: List<File> = sources(File("..").canonicalFile)): Set<String> = sources.filter { file ->
        file.readLines().map { it.replace(Regex("/\\*.*?\\*/"), "").trim() }.any { !isComment(it) && pattern.containsMatchIn(it) }
    }.map { it.name }.toSet()

    @Test
    fun `only the browser adapter names a way to open a web address`() {
        assertTrue(sources(File("..").canonicalFile).size > 100, "the sources are read")
        assertEquals(setOf("AndroidWebBrowser.kt"), naming(ways))
    }

    /** The scanner, pock8s, the app's page in the system settings, and the browser. */
    @Test
    fun `only these start an activity`() {
        assertEquals(setOf("TalosconfigSources.kt", "AndroidPock8sApp.kt", "AppSettings.kt", "AndroidWebBrowser.kt"), naming(starts))
    }

    @Test
    fun `only the list of links names an address`() {
        assertEquals(setOf("WebLink.kt"), naming(addresses))
    }

    private fun plant(name: String, code: String, set: String = "main"): List<File> {
        val module = plants.newFolder()
        module.resolve("feature/src/$set/$name").apply { parentFile.mkdirs() }.writeText(code)
        return sources(module)
    }

    @Test
    fun `the ways are found`() {
        listOf(
            "startActivity(Intent(Intent.ACTION_VIEW, uri))",
            "val i = Intent(\"android.intent.action.VIEW\")",
            "val i = Intent.parseUri(\"https://example.com\", 0)",
            "val i = Intent(Intent.ACTION_DEFAULT, uri)",
            "val i = Intent().setData(Uri.parse(text))",
            "val i = Intent().setData(text.toUri())",
            "URL(text).openConnection()",
            "val c = java.net.URL(text)",
            "LocalUriHandler.current.openUri(url)",
            "withLink(LinkAnnotation.Url(url)) { }",
            "/* a comment */ view.context.startActivity(Intent(Intent.ACTION_VIEW, uri))",
        ).forEach { code -> assertEquals(setOf("Plant.kt"), naming(ways, plant("Plant.kt", code)), code) }
    }

    @Test
    fun `a Java file is read and a start without a listed way is found`() {
        assertEquals(setOf("Plant.java"), naming(ways, plant("Plant.java", "context.startActivity(new Intent(Intent.ACTION_VIEW, uri));")))
        assertEquals(setOf("Plant.kt"), naming(starts, plant("Plant.kt", "context.startActivity(intent)")))
    }

    @Test
    fun `a comment and a test are no way`() {
        assertEquals(emptySet(), naming(ways, plant("Plant.kt", "/**\n * ACTION_VIEW\n */\n// openUri\nval a = 1")))
        assertTrue(plant("Plant.kt", "ACTION_VIEW", set = "desktopTest").isEmpty())
    }
}
