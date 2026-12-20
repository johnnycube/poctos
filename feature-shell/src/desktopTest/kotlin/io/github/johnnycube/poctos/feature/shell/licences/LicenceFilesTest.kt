package io.github.johnnycube.poctos.feature.shell.licences

import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertTrue

/** The real index and the real texts, as the screen reads them. The build holds the index against the classpath. */
class LicenceFilesTest {
    @Test
    fun theIndexParsesAndHasBouncyCastleWireAndTheTalosProtocolDefinitions() {
        val ids = LicenceFiles.entries.map { it.id }
        assertEquals(ids.distinct(), ids)
        listOf("bouncycastle", "wire", "talos-protos", "talos-kmp", "sqlcipher", "okhttp", "zxing").forEach {
            assertTrue(it in ids, "$it is not in the index")
        }
        assertEquals("Mozilla Public License 2.0", LicenceFiles.entry("talos-protos").licence)
        assertEquals(LicenceGroup.PROTOCOL, LicenceFiles.entry("talos-protos").group)
    }

    /** Every NOTICE opens from the screen, and the app's is the root file, the library's the sibling's. */
    @Test
    fun everyNoticeOpensFromTheScreenAndTheCopiesEqualTheirOriginals() {
        val named = LicenceFiles.entries.flatMap { it.texts }.filter { it.endsWith("-NOTICE.txt") }
        assertTrue(
            named.containsAll(listOf("poctos-NOTICE.txt", "talos-kmp-NOTICE.txt", "JetBrainsMonoNerdFont-NOTICE.txt")),
            named.toString(),
        )
        named.forEach { assertTrue(LicenceFiles.files.any { file -> file.name == it }, "$it is not a bundled file") }
        fun bytes(name: String) = LicenceFiles.files.first { it.name == name }.readBytes().toList()
        assertEquals(java.io.File("../NOTICE").readBytes().toList(), bytes("poctos-NOTICE.txt"))
        assertEquals(java.io.File("../../talos-kmp/NOTICE").readBytes().toList(), bytes("talos-kmp-NOTICE.txt"))
        assertEquals(java.io.File("../LICENSE").readBytes().toList(), bytes("Apache-2.0.txt"))
    }

    @Test
    fun theAppEntryComesFirstAndTheLibrariesNameWhatTheyCarry() {
        assertEquals(LicenceGroup.APP, LicenceFiles.entries.first().group)
        assertEquals(
            "talos-kmp",
            LicenceFiles.entries.first {
                it.group == LicenceGroup.LIBRARIES
            }.id,
            "The library of this project comes first",
        )
        assertTrue("MPL-2.0.txt" in LicenceFiles.entry("okhttp").texts)
        assertTrue("Public Suffix List" in LicenceFiles.entry("okhttp").note)
        assertTrue("LibTomCrypt" in LicenceFiles.entry("sqlcipher").note)
        assertTrue("Apache-2.0.txt" in LicenceFiles.entry("sqlcipher").texts, "SQLCipher has code of Android in it")
        assertEquals(listOf("libyuv-BSD-3-Clause.txt"), LicenceFiles.entry("libyuv").texts)
        assertTrue("Sidero Labs" in LicenceFiles.entry("talos-protos").note && "status.proto" in LicenceFiles.entry("talos-protos").note)
    }

    @Test
    fun everyTextOfEveryEntryIsAFileAndNoFileIsLeftOut() {
        val names = LicenceFiles.files.map { it.name }
        assertEquals(names.distinct(), names, "A name is in both licence folders")
        val named = LicenceFiles.entries.flatMap { it.texts }.toSet()
        assertEquals(emptySet(), named - names.toSet(), "Texts named by the index and not in the folders")
        assertEquals(emptySet(), names.toSet() - named - "index.json", "Files in the folders that no entry opens")
    }

    @Test
    fun everyFontAndGlyphSetOfTheNoticeHasAnEntryWithItsText() {
        val notice = LicenceFiles.files.first { it.name == "JetBrainsMonoNerdFont-NOTICE.txt" }.readText()
        val sets = notice.lines().dropWhile { !it.startsWith("  Set ") }.drop(1).takeWhile { it.isNotBlank() }
            .filter { it.startsWith("  ") && !it.startsWith("   ") }.map { it.trim().split(Regex(" {2,}")).first() }
        assertTrue(sets.size >= 13, "Glyph sets read from the notice: $sets")
        val glyphs = LicenceFiles.entries.filter { it.group == LicenceGroup.GLYPHS }.map { it.name }
        sets.forEach { set ->
            assertTrue(glyphs.any { it.startsWith(set.substringBefore(",")) || set.startsWith(it) }, "No entry for $set in $glyphs")
        }
        assertEquals(sets.size, glyphs.size)
    }

    /** The screen sets the paragraphs again, but shows every word of every text, in order. */
    @Test
    fun theScreenShowsEveryWordOfEveryTextInOrder() {
        LicenceFiles.files.filter { it.name != "index.json" }.forEach { file ->
            val shown = LicenceBlocks.of(file.readText()).joinToString(" ") { it.text }
            assertEquals(
                file.readText().split(Regex("\\s+")).filter {
                    it.isNotEmpty()
                },
                shown.split(Regex("\\s+")).filter { it.isNotEmpty() },
                file.name,
            )
        }
    }
}
