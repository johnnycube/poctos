package io.github.johnnycube.poctos.feature.shell.about

import androidx.compose.ui.test.ExperimentalTestApi
import io.github.johnnycube.poctos.domain.model.WebLink
import io.github.johnnycube.poctos.ui.testing.ScreenshotMatrix
import io.github.johnnycube.poctos.ui.testing.ScreenshotSize
import io.github.johnnycube.poctos.ui.testing.ScreenshotTheme
import io.github.johnnycube.poctos.ui.testing.ScreenshotVariant
import java.io.File
import kotlin.test.Test
import kotlin.test.assertContains
import kotlin.test.assertEquals

/**
 * The About text is one text in several places (owner, 15 December 2026): the app's screen, the website's About page, and
 * its line on Sidero Labs also in the website's footer and the README. What the screen draws is compared with the files,
 * word for word and in order, so a change in one place alone fails. Gradle runs a test in its module's directory.
 */
@OptIn(ExperimentalTestApi::class)
class AboutTextTest {
    private val independent = "poctos is an independent project and is not affiliated with Sidero Labs."
    private val source = File("../site/content/about.md").readText()
    private val title = Regex("(?m)^title: (.+)$").find(source.substringBefore("\n---\n"))?.groupValues?.get(1)
    private val page = source.substringAfter("\n---\n")

    /** Headings, paragraphs, the quote and list items, each as one line of plain text. */
    private fun plain(markdown: String): List<String> = markdown.replace("\n- ", "\n\n- ").split(Regex("\n\\s*\n"))
        .map { block ->
            block.trim().replace(Regex("\\s*\n\\s*"), " ")
                .removePrefix("## ").removePrefix("> ").removePrefix("- ")
                .replace("**", "")
                .replace(Regex("\\[([^\\]]*)\\]\\([^)]*\\)"), "$1")
        }
        .filter { it.isNotEmpty() }

    @Test
    fun theWebsitesPageHasTheWordsOfTheScreenInItsOrder() {
        val version = "version-of-the-build"
        ScreenshotMatrix.render(ScreenshotVariant(ScreenshotSize.COMPACT, ScreenshotTheme.DARK), content = { AboutScreen(AboutState(version), {}) }) {
            // The page's title is in its front matter; the version and the way to the licences are the app's alone.
            val screen = textsInOrder()
            assertEquals(screen.first(), title)
            assertEquals("Licences", screen.last())
            assertEquals(screen.drop(1).dropLast(1) - version, plain(page))
        }
    }

    @Test
    fun theWebsitesLinksAreTheAppsInTheSameOrder() {
        val links = Regex("\\[([^\\]]*)\\]\\(([^)]*)\\)").findAll(page).map { it.groupValues[1] to it.groupValues[2] }.toList()
        assertEquals(WebLink.entries.map { it.address to it.url }, links)
    }

    /** The line is set apart on the page as its disclaimer, and stands on every page of the website and in the README. */
    @Test
    fun theLineOnSideroLabsIsTheSameEverywhere() {
        assertContains(page, "\n> $independent\n")
        assertContains(File("../site/layouts/_partials/custom/footer.html").readText(), "<p>$independent</p>")
        assertContains(File("../README.md").readText(), "\n$independent\n")
    }
}
