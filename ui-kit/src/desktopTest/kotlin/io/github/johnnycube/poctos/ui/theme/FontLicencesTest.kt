package io.github.johnnycube.poctos.ui.theme

import java.io.File
import java.nio.file.Files
import java.security.MessageDigest
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertTrue
import kotlin.test.fail

/**
 * The mono face carries glyph sets under their own licences, and the NOTICE in `ui-kit/licenses` names the licence
 * file of each set. The texts are copied unchanged from pinned sources, so the NOTICE records the SHA-256 of each; an
 * editor that trims whitespace or a hand edit would make the copy differ from the source it names. This test holds the
 * folder and the NOTICE together: every file the NOTICE names is here, every recorded sum matches, and every file here
 * is named (P2-19).
 *
 * A name counts as named when it stands on its own in the NOTICE: `requirements.txt` in `ui-kit/tools/requirements.txt`
 * or `LICENSE.txt` at the end of an address are paths elsewhere, not files of this folder.
 */
class FontLicencesTest {
    private val root: File = File(System.getProperty(ROOT_PROPERTY) ?: error("$ROOT_PROPERTY is not set; run the test through Gradle"))
    private val folder = File(root, LICENCE_DIR)
    private val notice: String by lazy { File(folder, NOTICE).readText() }

    @Test
    fun everyLicenceFileTheNoticeNamesIsHereWithItsRecordedSum() {
        val problems = problems(notice, folder, otherFiles = emptySet())
        if (problems.isNotEmpty()) fail("ui-kit/licenses and $NOTICE disagree:\n" + problems.joinToString("\n"))
    }

    @Test
    fun theNoticeRecordsTheSumOfTheNerdFontsLicenceAndOfEveryMitSet() {
        val missing = MIT_TEXTS + PROJECT_TEXTS - recordedSums(notice).keys
        assertTrue(missing.isEmpty(), "No SHA-256 recorded in $NOTICE for $missing")
    }

    /** The standard texts too (CC BY, Apache, Unlicense, both OFL files): every byte is held. */
    @Test
    fun everyTextInTheFolderHasARecordedSum() {
        val texts = folder.listFiles { file -> file.isFile && file.name != NOTICE }.orEmpty().map { it.name }.toSet()
        val missing = texts - recordedSums(notice).keys
        assertTrue(missing.isEmpty(), "No SHA-256 recorded in $NOTICE for $missing")
    }

    @Test
    fun theApacheTextIsTheRepositoriesOwnLicenceByteForByte() {
        assertEquals(File(root, "LICENSE").readBytes().toList(), File(folder, "Apache-2.0.txt").readBytes().toList())
    }

    /**
     * Git and editors leave the texts as they are: no line-end conversion on checkout, no
     * trimmed spaces and no added final newline. Otherwise a fresh clone on another system fails the sums above.
     */
    @Test
    fun gitAndEditorsKeepTheTextsByteForByte() {
        val attributes = File(root, ".gitattributes").takeIf { it.isFile }?.readLines().orEmpty().map { it.trim() }
        assertTrue("$LICENCE_DIR/** -text" in attributes, ".gitattributes must mark $LICENCE_DIR/** as -text")
        val editorConfig = File(root, ".editorconfig").readText()
        val section = editorConfig.substringAfter("[$LICENCE_DIR/**]", missingDelimiterValue = "").substringBefore("\n[")
        listOf("trim_trailing_whitespace = false", "end_of_line = unset", "insert_final_newline = unset").forEach {
            assertTrue(it in section, ".editorconfig [$LICENCE_DIR/**] lacks '$it'")
        }
    }

    /**
     * The MIT licence asks for the copyright notice with the permission notice. A file without one is a sign that it
     * came from the wrong project: Nerd Fonts v3.4.0 takes its Devicons from devicons/devicon, whose file has the line,
     * not from vorillaz/devicons, whose file has none.
     */
    @Test
    fun everyMitTextCarriesItsCopyrightLine() {
        val without = MIT_TEXTS.filterNot { name -> File(folder, name).readLines().any { it.trimStart().startsWith("Copyright") } }
        assertTrue(without.isEmpty(), "No copyright line in $without")
    }

    @Test
    fun noGlyphSetIsLeftWithoutItsText() {
        assertFalse(notice.contains("not here"), "$NOTICE still marks a licence text as missing")
    }

    /** Proves the check can fail: a missing file, a changed file and a file the NOTICE does not name are each reported. */
    @Test
    fun theCheckReportsAMissingFileAChangedFileAndAnUnnamedFile() {
        val dir = Files.createTempDirectory("licences").toFile()
        try {
            File(dir, "Kept-MIT.txt").writeText("kept\n")
            File(dir, "Changed-MIT.txt").writeText("changed\n")
            File(dir, "Stray-MIT.txt").writeText("stray\n")
            val text = """
                |Sets: Kept-MIT.txt, Changed-MIT.txt, Gone-2.0.txt, and ui-kit/tools/requirements.txt elsewhere.
                |  Kept-MIT.txt        SHA-256 ${sha256("kept\n".toByteArray())}
                |    https://example.invalid/kept/LICENSE.txt
                |  Changed-MIT.txt     SHA-256 ${sha256("original\n".toByteArray())}
                |
            """.trimMargin()
            File(dir, NOTICE).writeText(text)
            val changed = sha256("changed\n".toByteArray())
            val original = sha256("original\n".toByteArray())
            assertEquals(
                listOf(
                    "  Changed-MIT.txt: SHA-256 $changed, the NOTICE records $original",
                    "  Gone-2.0.txt: named in the NOTICE, not in the folder",
                    "  Stray-MIT.txt: in the folder, not named in the NOTICE",
                ),
                problems(text, dir, otherFiles = emptySet()),
            )
        } finally {
            dir.deleteRecursively()
        }
    }

    private fun problems(notice: String, folder: File, otherFiles: Set<String>): List<String> {
        val named = namedFiles(notice)
        val present = folder.listFiles { file -> file.isFile }.orEmpty().map { it.name }.toSet() - NOTICE
        val missing = (named - present).map { "  $it: named in the NOTICE, not in the folder" }
        val unnamed = (present - named - otherFiles).map { "  $it: in the folder, not named in the NOTICE" }
        val changed = recordedSums(notice).filterKeys { it in present }.mapNotNull { (name, recorded) ->
            val actual = sha256(File(folder, name).readBytes())
            if (actual == recorded) null else "  $name: SHA-256 $actual, the NOTICE records $recorded"
        }
        return (missing + unnamed + changed).sortedBy { it.trim().substringBefore(':') }
    }

    private fun namedFiles(notice: String): Set<String> = NAMED_FILE.findAll(notice).map { it.groupValues[1] }.toSet()

    private fun recordedSums(notice: String): Map<String, String> =
        RECORDED_SUM.findAll(notice).associate { it.groupValues[1] to it.groupValues[2] }

    private fun sha256(bytes: ByteArray): String = MessageDigest.getInstance("SHA-256").digest(bytes).joinToString("") { "%02x".format(it) }

    private companion object {
        const val ROOT_PROPERTY = "poctos.rootDir"
        const val LICENCE_DIR = "ui-kit/licenses"
        const val NOTICE = "JetBrainsMonoNerdFont-NOTICE.txt"

        /** The licence files of the sets that are not MIT and whose project text is shipped beside the standard one. */
        val PROJECT_TEXTS = setOf("MaterialDesignIcons-LICENSE.txt")

        val MIT_TEXTS = setOf(
            "NerdFonts-LICENSE.txt",
            "PowerlineSymbols-MIT.txt",
            "PowerlineExtraSymbols-MIT.txt",
            "IECPowerSymbols-MIT.txt",
            "SetiUI-MIT.txt",
            "Devicons-MIT.txt",
            "Octicons-MIT.txt",
            "FontAwesomeExtension-MIT.txt",
        )
        val NAMED_FILE = Regex("""(?<![\w./-])([A-Za-z0-9][A-Za-z0-9.-]*\.txt)\b""")
        val RECORDED_SUM = Regex("""^\s+([A-Za-z0-9][A-Za-z0-9.-]*\.txt)\s+SHA-256 ([0-9a-f]{64})\s*$""", RegexOption.MULTILINE)
    }
}
