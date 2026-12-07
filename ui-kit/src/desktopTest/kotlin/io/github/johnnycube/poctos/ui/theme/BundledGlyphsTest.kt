package io.github.johnnycube.poctos.ui.theme

import java.awt.Font
import java.awt.font.FontRenderContext
import java.io.File
import java.nio.ByteBuffer
import java.security.MessageDigest
import kotlin.test.Test
import kotlin.test.assertEquals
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
        assertTrue(fonts.size >= 2, "Expected Atkinson Hyperlegible Next and JetBrains Mono Nerd Font Mono in ${File(root, FONT_DIR)}")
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

    /**
     * A log line, a prompt or a TUI draws box drawing, blocks, powerline separators and Nerd Font icons from the mono
     * face (the terminal-glyphs golden). Every block the face covers completely is checked whole, in both weights; of the
     * Font Awesome and Codicons blocks, which have holes in the source too, the characters the screens and samples use.
     * Braille (spinners of some TUIs) is not in the face and falls back to a system font.
     */
    @Test
    fun theMonoFaceHasTheTerminalAndNerdFontGlyphs() {
        val mono = fonts.filterKeys { it.startsWith(MONO_PREFIX) }
        assertEquals(setOf("${MONO_PREFIX}regular.ttf", "${MONO_PREFIX}semibold.ttf"), mono.keys)
        val missing = mono.flatMap { (name, font) ->
            TERMINAL_RANGES.flatMap { (block, range) ->
                range.filterNot(font::canDisplay).map { "  $name lacks U+${it.toString(HEX).uppercase()} ($block)" }
            }
        }
        if (missing.isNotEmpty()) fail("The mono face lost glyphs a terminal draws:\n" + missing.take(40).joinToString("\n"))
    }

    /**
     * `->`, `!=` and `===` in a log line are what the machine wrote, so the mono face carries no substitution feature that
     * could draw a ligature, whatever a text style asks for. Read from the GSUB table of each file, not from a renderer.
     */
    @Test
    fun theMonoFaceHasNoLigatures() {
        val files = File(root, FONT_DIR).listFiles { file -> file.name.startsWith(MONO_PREFIX) }.orEmpty()
        assertEquals(2, files.size)
        files.forEach { file ->
            val features = substitutionFeatures(file.readBytes())
            assertTrue(features.isNotEmpty(), "${file.name}: no GSUB features read; the reader is broken")
            assertTrue(features.none { it in LIGATURE_FEATURES }, "${file.name} has ligature features: $features")
        }
    }

    /**
     * The bundled mono files are the build that `ui-kit/tools/mono_font.py` records and makes from the pinned Nerd Fonts
     * release; a font changed by hand, or built from other inputs, fails here. The sums are those of the NOTICE.
     */
    @Test
    fun theMonoFontsAreTheRecordedBuild() {
        BUILT_MONO_FONTS.forEach { (name, expected) ->
            val digest = MessageDigest.getInstance("SHA-256").digest(File(File(root, FONT_DIR), name).readBytes())
            assertEquals(expected, digest.joinToString("") { "%02x".format(it) }, "SHA-256 of $name")
        }
    }

    /**
     * The zero is the slashed one in both weights, not the dotted default of JetBrains Mono, so `0` and `O` differ by
     * more than their width. Three points on the slash, inside the counter, are ink in `0` and empty in `O`.
     */
    @Test
    fun theMonoZeroIsSlashed() {
        fonts.filterKeys { it.startsWith(MONO_PREFIX) }.forEach { (name, font) ->
            fun outline(character: String) = font.deriveFont(SAMPLE_SIZE)
                .createGlyphVector(FontRenderContext(null, true, true), character).outline
            val zero = outline("0")
            val box = zero.bounds2D
            val onTheSlash = listOf(0.35 to 0.6, 0.49 to 0.5, 0.63 to 0.4).map { (x, y) -> box.x + box.width * x to box.y + box.height * y }
            assertTrue(onTheSlash.all { (x, y) -> zero.contains(x, y) }, "$name: the zero has no slash")
            val letter = outline("O")
            assertFalse(onTheSlash.any { (x, y) -> letter.contains(x, y) }, "$name: the points are not inside the counter")
        }
    }

    /** The feature tags of an OpenType font's GSUB table: table directory, then the GSUB header's FeatureList. */
    private fun substitutionFeatures(font: ByteArray): Set<String> {
        val data = ByteBuffer.wrap(font)
        val tables = data.getShort(4).toInt() and 0xFFFF
        val gsub = (0 until tables).map { 12 + it * 16 }.firstOrNull { tag(data, it) == "GSUB" } ?: return emptySet()
        val base = data.getInt(gsub + 8)
        val featureList = base + (data.getShort(base + 6).toInt() and 0xFFFF)
        val count = data.getShort(featureList).toInt() and 0xFFFF
        return (0 until count).map { tag(data, featureList + 2 + it * 6) }.toSet()
    }

    private fun tag(data: ByteBuffer, at: Int): String = String(ByteArray(4) { data.get(at + it) }, Charsets.US_ASCII)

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
        const val MONO_PREFIX = "jetbrains_mono_nf_"
        const val SAMPLE_SIZE = 200f
        val BUILT_MONO_FONTS = mapOf(
            "${MONO_PREFIX}regular.ttf" to "369c3ff3fd70b84dfe9f7f6b908cfe5f1e62d0298c885967adecaebf9bd974ce",
            "${MONO_PREFIX}semibold.ttf" to "9a393e7f2fd3fa6305e3791044caf975eb34caed277e52be1ee4a2d537a5a2a6",
        )
        val LIGATURE_FEATURES = setOf("liga", "calt", "clig", "dlig", "rlig")
        val TERMINAL_RANGES: Map<String, List<Int>> = mapOf(
            "box drawing" to (0x2500..0x257F).toList(),
            "block elements" to (0x2580..0x259F).toList(),
            "IEC power symbols" to (0x23FB..0x23FE).toList() + 0x2B58,
            "Pomicons" to (0xE000..0xE00A).toList(),
            "Powerline" to (0xE0A0..0xE0A3).toList() + (0xE0B0..0xE0B3).toList(),
            "Powerline Extra" to (0xE0B4..0xE0D7).toList() - setOf(0xE0C9, 0xE0CB, 0xE0D3, 0xE0D5),
            "Font Awesome Extension" to (0xE200..0xE2A9).toList(),
            "Weather Icons" to (0xE300..0xE3E3).toList(),
            "Seti-UI" to (0xE5FA..0xE6B7).toList(),
            "Devicons" to (0xE700..0xE8EF).toList(),
            "Font Logos" to (0xF300..0xF381).toList(),
            "Octicons" to (0xF400..0xF533).toList(),
            "Material Design Icons" to (0xF0001..0xF1AF0).toList(),
            "Font Awesome, used" to listOf(0xF00C, 0xF013, 0xF017, 0xF023, 0xF071, 0xF07B, 0xF120, 0xF17C, 0xF233, 0xF2DB),
            "Codicons, used" to listOf(0xEA60, 0xEB99),
            "prompt and table marks" to listOf(0x276F, 0x2713, 0x2717, 0x25B2, 0x25BC),
        )
        val SYSTEM_FAMILY = Regex("""\bFontFamily\.(Default|SansSerif|Serif|Monospace|Cursive)\b""")
    }
}
