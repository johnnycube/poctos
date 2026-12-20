package io.github.johnnycube.poctos.feature.shell.licences

import io.github.johnnycube.poctos.domain.testing.FakeLicenceTexts
import io.github.johnnycube.poctos.domain.usecase.licence.ReadLicenceFile
import kotlinx.coroutines.test.runTest
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertNull
import kotlin.test.assertTrue

class LicenceCatalogueTest {
    private val index = """
        {"version": 1, "entries": [
          {"id": "wire", "group": "libraries", "name": "Wire", "licence": "Apache License 2.0", "note": "gRPC.", "texts": ["Apache-2.0.txt"], "modules": ["com.squareup.wire:*"]},
          {"id": "atkinson", "group": "fonts", "name": "Atkinson", "licence": "OFL", "texts": ["A-OFL.txt"]},
          {"id": "bc", "group": "libraries", "name": "Bouncy Castle", "licence": "MIT", "texts": ["BC.txt", "NOTICE.txt"]}
        ]}
    """.trimIndent()

    @Test
    fun theIndexIsReadWithItsTextsAndGroupedInTheOrderOfTheScreen() {
        val entries = LicenceCatalogue.parse(index)!!
        assertEquals(listOf("wire", "atkinson", "bc"), entries.map { it.id })
        assertEquals(listOf("BC.txt", "NOTICE.txt"), entries[2].texts)
        assertEquals("", entries[1].note)
        assertEquals(
            listOf(LicenceGroup.FONTS to listOf("atkinson"), LicenceGroup.LIBRARIES to listOf("wire", "bc")),
            LicenceCatalogue.sections(entries).map { it.group to it.entries.map { entry -> entry.id } },
        )
    }

    @Test
    fun anIndexThatIsBrokenIsNotAnIndex() {
        assertNull(LicenceCatalogue.parse("not json"))
        assertNull(LicenceCatalogue.parse("{}"))
        assertNull(LicenceCatalogue.parse("""{"entries": [{"id": "x"}]}"""))
        assertNull(
            LicenceCatalogue.parse("""{"entries": [{"id": "x", "group": "other", "name": "X", "licence": "L", "texts": ["a.txt"]}]}"""),
        )
        assertNull(LicenceCatalogue.parse("""{"entries": [{"id": "x", "group": "fonts", "name": "X", "licence": "L", "texts": []}]}"""))
    }

    @Test
    fun anEntryCannotNameAFileOutsideTheFolder() {
        val escaping = """{"entries": [{"id": "x", "group": "fonts", "name": "X", "licence": "L", "texts": ["../databases/vault.db"]}]}"""
        assertNull(LicenceCatalogue.parse(escaping))
        assertTrue(LicenceCatalogue.isPlainFileName("JetBrainsMonoNerdFont-NOTICE.txt"))
        listOf("", ".hidden", "a/b.txt", "..", "a b.txt", "a\\b.txt").forEach { assertFalse(LicenceCatalogue.isPlainFileName(it), it) }
    }

    @Test
    fun aTextThatIsMissingIsNullInsteadOfAFailure() = runTest {
        val catalogue = LicenceCatalogue(ReadLicenceFile(FakeLicenceTexts(mutableMapOf("index.json" to index, "BC.txt" to "MIT"))))
        val bc = catalogue.entries()!!.first { it.id == "bc" }
        assertEquals(listOf(LicenceBody("BC.txt", "MIT"), LicenceBody("NOTICE.txt", null)), catalogue.bodies(bc))
    }

    @Test
    fun aPackageWithoutAnIndexHasNoEntries() = runTest {
        assertNull(LicenceCatalogue(ReadLicenceFile(FakeLicenceTexts())).entries())
    }
}
