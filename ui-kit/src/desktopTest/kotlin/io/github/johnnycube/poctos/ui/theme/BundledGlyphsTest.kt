package io.github.johnnycube.poctos.ui.theme

import java.awt.Font
import java.io.File
import kotlin.test.Test
import kotlin.test.assertFalse
import kotlin.test.assertTrue
import kotlin.test.fail

/**
 * Every character the app's own UI draws must be in every bundled font. A character the fonts lack makes Skia fall back
 * to a system font, and system fonts differ per operating system: the glyph changes shape from one machine to the next
 * and goldens recorded on Fedora fail on the Ubuntu CI runner. The `⟨U+XXXX⟩` escape markers and the triangles of the
 * sort and fold controls did exactly that before they became `‹U+XXXX›` and vector icons.
 *
 * The test reads every `.kt` and `.xml` file under `src/commonMain` of ui-kit and the `feature-*` modules (Kotlin
 * sources and the `composeResources` strings) and checks each non-ASCII character against each TTF in ui-kit's
 * `composeResources/font`, with `java.awt.Font.canDisplay` on the loaded file, so only the font's own cmap answers.
 * Choices that keep it simple and deterministic:
 * - Whole files are scanned, comments included. Telling comments from string literals needs a Kotlin lexer, and
 *   keeping KDoc within the fonts costs nothing. Test sources are not scanned; their samples never reach a screen.
 * - Kotlin `\uXXXX` escapes and XML character references are decoded first, so an escape cannot slip a character past.
 * - Invisible format characters (Unicode category Cf, such as the bidi isolates U+2068 and U+2069 that wrap untrusted
 *   text) pass: they draw nothing, so no font is asked for a glyph.
 *
 * Text from a cluster is out of reach by nature: `UntrustedText` shows a Hebrew pod name in whatever font has the
 * glyphs. That is why screenshot samples keep to characters the bundled fonts cover.
 *
 * Gradle passes the repository root as the system property `poctos.rootDir` and declares the scanned files as inputs of
 * the test task (ui-kit's `build.gradle.kts`), so a new character in any feature module reruns this test.
 */
class BundledGlyphsTest {
    private val root: File = File(System.getProperty(ROOT_PROPERTY) ?: error("$ROOT_PROPERTY is not set; run the test through Gradle"))

    private val fonts: Map<String, Font> by lazy {
        val files = File(root, FONT_DIR).listFiles { file -> file.extension == "ttf" }.orEmpty().sortedBy { it.name }
        files.associate { it.name to Font.createFont(Font.TRUETYPE_FONT, it) }
    }

    @Test
    fun everyCharacterTheUiDrawsIsInEveryBundledFont() {
        assertTrue(fonts.size >= 2, "Expected the Atkinson Hyperlegible Next and Mono fonts in ${File(root, FONT_DIR)}")
        val sources = uiModules().flatMap { module ->
            File(module, "src/commonMain").walk().filter { it.isFile && it.extension in SCANNED_EXTENSIONS }.toList()
        }.sortedBy { it.path }
        assertTrue(sources.any { it.extension == "kt" } && sources.any { it.extension == "xml" }, "No UI sources found under $root")

        val usages = sortedMapOf<Int, MutableSet<String>>()
        sources.forEach { file ->
            val path = file.relativeTo(root).invariantSeparatorsPath
            decodeEscapes(file.readText()).codePoints().filter(::needsGlyph).forEach { usages.getOrPut(it) { sortedSetOf() } += path }
        }
        assertTrue(usages.isNotEmpty(), "The scan found no non-ASCII character at all; the scanner is broken")

        val missing = usages.mapNotNull { (codePoint, files) ->
            val lacking = fonts.filterValues { !it.canDisplay(codePoint) }.keys
            if (lacking.isEmpty()) null else describe(codePoint, lacking, files)
        }
        if (missing.isNotEmpty()) {
            fail(
                "Characters missing from the bundled fonts. Skia draws them in a system font, which differs per OS and " +
                    "breaks the screenshot goldens elsewhere. Use a covered character or a PoctosIcons vector instead.\n" +
                    missing.joinToString("\n"),
            )
        }
    }

    /**
     * The same drift comes from asking for one of Compose's generic families (Monospace, SansSerif, Serif, Cursive,
     * Default): they resolve to whatever the operating system installs. A test fixture's stand-in detail pane once set its
     * title in the generic monospace family and failed on CI only. Every source set is scanned, tests included, because
     * fixtures render into goldens too. Text takes its family from `PoctosTheme.type` or `MaterialTheme.typography`.
     */
    @Test
    fun noUiCodeAsksForASystemFontFamily() {
        val modules = root
            .listFiles { file -> file.isDirectory && (file.name in setOf("ui-kit", "ui-testing") || file.name.startsWith("feature-")) }
            .orEmpty()
        val sources = modules.flatMap { module -> File(module, "src").walk().filter { it.isFile && it.extension == "kt" }.toList() }
        assertTrue(sources.size > 20, "No UI sources found under $root")
        val offenders = sources.flatMap { file ->
            file.readLines().mapIndexedNotNull { index, line ->
                if (SYSTEM_FAMILY.containsMatchIn(line)) "  ${file.relativeTo(root).invariantSeparatorsPath}:${index + 1}" else null
            }
        }.sorted()
        if (offenders.isNotEmpty()) {
            fail(
                "A generic font family renders in a system font, which differs per OS. Use a bundled family instead:\n" +
                    offenders.joinToString("\n"),
            )
        }
    }

    /** Proves the check can fail: a script the fonts do not cover is reported, the characters the UI relies on are not. */
    @Test
    fun theFontCheckTellsCoveredFromMissingCharacters() {
        assertTrue(fonts.isNotEmpty())
        fonts.forEach { (name, font) ->
            assertFalse(font.canDisplay(0x65E5), "$name claims to have U+65E5, a CJK character")
            listOf('a', '‹', '›', '…', '·', '×').forEach { assertTrue(font.canDisplay(it), "$name lacks '$it'") }
        }
    }

    private fun uiModules(): List<File> = root
        .listFiles { file -> file.isDirectory && (file.name == "ui-kit" || file.name.startsWith("feature-")) }
        .orEmpty()
        .sortedBy { it.name }

    private fun needsGlyph(codePoint: Int): Boolean = codePoint > ASCII_MAX && Character.getType(codePoint) != Character.FORMAT.toInt()

    private fun describe(codePoint: Int, fonts: Set<String>, files: Set<String>): String {
        val label = "U+" + codePoint.toString(HEX).uppercase().padStart(4, '0')
        return "  '${String(Character.toChars(codePoint))}' $label ${Character.getName(codePoint)}, missing in ${fonts.joinToString()}\n" +
            files.joinToString("\n") { "      $it" }
    }

    private fun decodeEscapes(text: String): String = text
        .replace(KOTLIN_ESCAPE) { it.groupValues[1].toInt(HEX).toChar().toString() }
        .replace(XML_HEX_REFERENCE) { String(Character.toChars(it.groupValues[1].toInt(HEX))) }
        .replace(XML_DECIMAL_REFERENCE) { String(Character.toChars(it.groupValues[1].toInt())) }

    private companion object {
        const val ROOT_PROPERTY = "poctos.rootDir"
        const val FONT_DIR = "ui-kit/src/commonMain/composeResources/font"
        const val ASCII_MAX = 0x7F
        const val HEX = 16
        val SCANNED_EXTENSIONS = setOf("kt", "xml")
        val KOTLIN_ESCAPE = Regex("""\\u([0-9A-Fa-f]{4})""")
        val XML_HEX_REFERENCE = Regex("""&#x([0-9A-Fa-f]{1,6});""")
        val XML_DECIMAL_REFERENCE = Regex("""&#([0-9]{1,7});""")
        val SYSTEM_FAMILY = Regex("""\bFontFamily\.(Default|SansSerif|Serif|Monospace|Cursive)\b""")
    }
}
