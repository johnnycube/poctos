package io.github.johnnycube.poctos.app.platform

import org.junit.Test
import java.io.File
import kotlin.test.assertEquals
import kotlin.test.assertTrue

/**
 * The app has one way to the web: `AndroidWebBrowser`, which takes a `WebLink`, one of four fixed addresses (spec, "About
 * and its links"; `OpenWebLinkTest` holds the list). No other main code may name a way to open an address, nor a web
 * address under our own names or GitHub's. It matches words, so a new way under a new name is left to review.
 */
class WebLinkArchitectureTest {
    private val root = File("..").canonicalFile

    private val sources: List<File> = root.listFiles { file -> file.isDirectory && file.name != "build-logic" }.orEmpty()
        .flatMap { module -> module.resolve("src").listFiles().orEmpty().toList() }
        .filter { it.isDirectory && !it.name.contains("test", ignoreCase = true) }
        .flatMap { set -> set.walkTopDown().filter { it.extension == "kt" }.toList() }

    private val ways = Regex(
        "ACTION_VIEW|ACTION_WEB_SEARCH|CATEGORY_APP_BROWSER|android\\.intent\\.action\\.VIEW|" +
            "UriHandler|openUri|LinkAnnotation\\.Url|UrlAnnotation|URLSpan|Linkify|CustomTabs|WebView|fromHtml",
    )
    private val addresses = Regex("https?://[^\\s\"]*(?:johanneskueber\\.com|github\\.com)")

    /** The files whose code, comments left out, matches [pattern]. */
    private fun naming(pattern: Regex): Set<String> = sources.filter { file ->
        file.readLines().any { line -> !line.trim().let { it.startsWith("*") || it.startsWith("/*") || it.startsWith("//") } && pattern.containsMatchIn(line) }
    }.map { it.name }.toSet()

    @Test
    fun `only the browser adapter opens a web address`() {
        assertTrue(sources.size > 100, "the sources are read")
        assertEquals(setOf("AndroidWebBrowser.kt"), naming(ways))
    }

    @Test
    fun `only the list of links names one`() {
        assertEquals(setOf("WebLink.kt"), naming(addresses))
    }

    @Test
    fun `the ways are found`() {
        listOf(
            "startActivity(Intent(Intent.ACTION_VIEW, uri))",
            "LocalUriHandler.current.openUri(url)",
            "withLink(LinkAnnotation.Url(url)) { }",
            "Intent(\"android.intent.action.VIEW\")",
        ).forEach { assertTrue(ways.containsMatchIn(it), it) }
    }
}
