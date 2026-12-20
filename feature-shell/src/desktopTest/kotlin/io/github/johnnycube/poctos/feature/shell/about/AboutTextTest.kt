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
 * The About text is one text in several places: the app's screen and the website's About page. Its warning also stands on
 * the website's front page and in the README, its line that poctos is unofficial in the website's footer and in the README.
 * The website has these two only in `site/hugo.yaml`. What the screen draws is compared with the files, word for word and in
 * order, so a change in one place alone fails. Gradle runs a test in its module's directory.
 */
@OptIn(ExperimentalTestApi::class)
class AboutTextTest {
    private val website = File("../site/hugo.yaml").readText()
    private val warning = param("warning")
    private val independent = param("independent")
    private val source = File("../site/content/about.md").readText()
    private val title = Regex("(?m)^title: (.+)$").find(source.substringBefore("\n---\n"))?.groupValues?.get(1)
    private val page = source.substringAfter("\n---\n")
        .replace(Regex("\\{\\{% param \"(\\w+)\" %\\}\\}")) { param(it.groupValues[1]) }

    /** A text of the website's `params`. */
    private fun param(name: String): String =
        checkNotNull(Regex("(?m)^  $name: \"([^\"]+)\"$").find(website)) { "site/hugo.yaml has no $name" }.groupValues[1]

    /** Headings, paragraphs, quotes, GitHub's alerts (a quote under a line such as `[!WARNING]`) and list items, each as one line of plain text. */
    private fun plain(markdown: String): List<String> = markdown.replace("\n- ", "\n\n- ").split(Regex("\n\\s*\n"))
        .map { block ->
            block.trim().replace(Regex("^> \\[!\\w+\\]\n"), "").replace("\n> ", "\n").replace(Regex("\\s*\n\\s*"), " ")
                .removePrefix("## ").removePrefix("> ").removePrefix("- ")
                .replace("**", "")
                .replace(Regex("\\[([^\\]]*)\\]\\([^)]*\\)"), "$1")
        }
        .filter { it.isNotEmpty() }

    @Test
    fun theWebsitesPageHasTheWordsOfTheScreenInItsOrder() {
        val version = "version-of-the-build"
        ScreenshotMatrix.render(ScreenshotVariant(ScreenshotSize.COMPACT, ScreenshotTheme.DARK), content = {
            AboutScreen(AboutState(version), {})
        }) {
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

    /** Both are set apart on the page. The screen has them too, as the first test compares it with the whole page. */
    @Test
    fun theWarningAndTheLineThatPoctosIsUnofficialAreTheSameEverywhere() {
        assertContains(page, "\n> $warning\n")
        assertContains(page, "\n> $independent\n")
        assertContains(
            File("../site/layouts/home.html").readText(),
            "{{- with site.Params.warning }}\n          <p class=\"poc-note\">{{ . }}</p>",
        )
        assertContains(File("../site/layouts/_partials/custom/footer.html").readText(), "<p>{{ site.Params.independent }}</p>")
        val markdown = File("../README.md").readText()
        assertContains(markdown, "\n\n> [!WARNING]\n> ")
        val readme = plain(markdown)
        assertContains(readme, warning)
        assertContains(readme, independent)
    }

    /** The end of the warning, that poctos is provided as is, also stands where the licence and the security are the subject. */
    @Test
    fun thatPoctosIsProvidedAsIsStandsBesideTheLicenceAndTheSecurity() {
        val asIs = "poctos is provided as is, " + warning.substringAfter(" poctos is provided as is, ", missingDelimiterValue = "")
        assertEquals(
            "poctos is provided as is, without warranty. It is developed with the best intentions and with security in mind, " +
                "but no guarantees are given.",
            asIs,
        )
        for (file in listOf("../SECURITY.md", "../site/content/security.md", "../site/content/licences.md")) {
            assertContains(plain(File(file).readText()), asIs, file)
        }
        val strings = File("src/commonMain/composeResources/values/strings.xml").readText()
        assertContains(strings.substringAfter("<string name=\"licences_intro\">").substringBefore("</string>"), asIs)
    }
}
