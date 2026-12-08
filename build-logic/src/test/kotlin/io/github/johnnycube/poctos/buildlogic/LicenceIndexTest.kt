package io.github.johnnycube.poctos.buildlogic

import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertTrue

class LicenceIndexTest {
    private val json = """
        {"version": 1, "entries": [
          {"id": "bouncycastle", "group": "libraries", "name": "Bouncy Castle", "texts": ["BC.txt"], "modules": ["org.bouncycastle:*"]},
          {"id": "wire", "group": "libraries", "name": "Wire", "texts": ["Apache-2.0.txt"], "modules": ["com.squareup.wire:*"]},
          {"id": "androidx", "group": "libraries", "name": "AndroidX", "texts": ["Apache-2.0.txt"], "modules": ["androidx.*:*"]},
          {"id": "talos-protos", "group": "protocol", "name": "Protos", "texts": ["MPL-2.0.txt"]},
          {"id": "talos-kmp", "group": "libraries", "name": "talos-kmp", "texts": ["Apache-2.0.txt", "talos-kmp-NOTICE.txt"], "modules": ["io.github.johnnycube:talos-kmp-api"]}
        ]}
    """.trimIndent()
    private val entries = LicenceIndex.parse(json)
    private val modules = setOf("org.bouncycastle:bcprov-jdk18on", "com.squareup.wire:wire-runtime", "androidx.core:core", "io.github.johnnycube:talos-kmp-api")
    private val texts = setOf("BC.txt", "Apache-2.0.txt", "MPL-2.0.txt", "talos-kmp-NOTICE.txt", "index.json")

    @Test
    fun `an index that covers the classpath and names every text passes`() {
        assertEquals(5, entries.size)
        assertEquals(emptyList<String>(), LicenceIndex.problems(entries, modules, texts))
    }

    @Test
    fun `a pattern covers its own group and the groups below it, not a neighbour`() {
        assertTrue(LicenceIndex.matches("androidx.*:*", "androidx:annotation"))
        assertTrue(LicenceIndex.matches("androidx.*:*", "androidx.compose.ui:ui"))
        assertFalse(LicenceIndex.matches("androidx.*:*", "androidxfake:ui"))
        assertTrue(LicenceIndex.matches("org.jetbrains:*", "org.jetbrains:annotations"))
        assertFalse(LicenceIndex.matches("org.jetbrains:*", "org.jetbrains.kotlin:kotlin-stdlib"))
        assertTrue(LicenceIndex.matches("talos-kmp:talos-kmp-api", "talos-kmp:talos-kmp-api"))
        assertFalse(LicenceIndex.matches("talos-kmp:talos-kmp-api", "talos-kmp:talos-kmp-client"))
    }

    @Test
    fun `a library without an entry, a stale pattern, a missing text and an unnamed text are each reported`() {
        val problems = LicenceIndex.problems(entries, modules + "org.new:lib" - "org.bouncycastle:bcprov-jdk18on", texts - "BC.txt" + "Orphan.txt")
        assertEquals(
            listOf(
                "Entry bouncycastle names BC.txt, which is in no licence folder.",
                "Entry bouncycastle covers org.bouncycastle:*, which no module of the release runtime classpath matches.",
                "No entry covers org.new:lib, which the release runtime classpath holds.",
                "Orphan.txt is in a licence folder and in no entry.",
            ),
            problems,
        )
    }

    @Test
    fun `Bouncy Castle, Wire and the Talos protocol definitions must be listed`() {
        val without = entries.filter { it.id == "androidx" }
        val problems = LicenceIndex.problems(without, setOf("androidx.core:core"), setOf("Apache-2.0.txt", "index.json"))
            .filter { it.endsWith("is missing.") }
        assertEquals(LicenceIndex.REQUIRED.map { "Entry $it is missing." }, problems)
    }

    @Test
    fun `an id used twice is reported`() {
        val twice = entries + entries.first()
        assertTrue("Entry id bouncycastle is used twice." in LicenceIndex.problems(twice, modules, texts))
    }

    @Test
    fun `a library entry without a module and a group the screen does not know are reported`() {
        val broken = entries.map { if (it.id == "talos-kmp") it.copy(modules = emptyList()) else it } + LicenceIndex.Entry("x", "other", listOf("MPL-2.0.txt"), emptyList())
        val problems = LicenceIndex.problems(broken, modules - "io.github.johnnycube:talos-kmp-api", texts)
        assertTrue("Library entry talos-kmp covers no module." in problems, problems.toString())
        assertTrue("Entry x is in the group other, which the screen does not know." in problems, problems.toString())
    }

    @Test
    fun `a NOTICE copy must be named and equal its original`() {
        val original = "Copyright".toByteArray()
        val named = mapOf("talos-kmp-NOTICE.txt" to original)
        assertEquals(emptyList<String>(), LicenceIndex.problems(entries, modules, texts, texts = named, notices = named))
        assertEquals(
            listOf("talos-kmp-NOTICE.txt differs from the NOTICE it copies."),
            LicenceIndex.problems(entries, modules, texts, texts = mapOf("talos-kmp-NOTICE.txt" to "old".toByteArray()), notices = named),
        )
        assertEquals(
            listOf("No entry names Other-NOTICE.txt, the copy of a NOTICE."),
            LicenceIndex.problems(entries, modules, texts, texts = named, notices = named + ("Other-NOTICE.txt" to original)),
        )
    }
}
