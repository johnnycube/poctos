package io.github.johnnycube.poctos.buildlogic

import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertTrue

/** How the write fence's canary reads its snippets and the compiler. The same in pock8s and poctos. */
class FenceDiagnosticsTest {
    private val snippet = """
        import io.github.johnnycube.taloskmp.client.writer
        fun a(client: TalosClient) = client.writer().delete(ref) // expect: MISSING_DEPENDENCY_CLASS, UNRESOLVED_REFERENCE
        val ok = 1
        val w = client.writer { true } // expect: MISSING_DEPENDENCY_CLASS
    """.trimIndent()

    private val expected = listOf(
        FenceDiagnostic("Direct.kt", 2, "MISSING_DEPENDENCY_CLASS"),
        FenceDiagnostic("Direct.kt", 2, "UNRESOLVED_REFERENCE"),
        FenceDiagnostic("Direct.kt", 4, "MISSING_DEPENDENCY_CLASS"),
    )

    @Test
    fun `a snippet's expectations are read by line`() {
        assertEquals(expected, FenceDiagnostics.expected("Direct.kt", snippet))
        assertEquals(emptyList(), FenceDiagnostics.expected("Control.kt", "fun a() = 1\n// a comment\n"))
    }

    @Test
    fun `the compiler's answer agrees when every expected error and no other is reported`() {
        val output = """
            /work/src/Direct.kt:2:36: error: [MISSING_DEPENDENCY_CLASS] Cannot access class 'TalosWriter'.
            /work/src/Direct.kt:2:46: error: [UNRESOLVED_REFERENCE] Unresolved reference 'delete'.
            /work/src/Direct.kt:4:16: error: [MISSING_DEPENDENCY_CLASS] Cannot access class 'SendCheck'.
        """.trimIndent()
        assertEquals(expected, FenceDiagnostics.reported(output))
        assertEquals(emptyList(), FenceDiagnostics.differences(expected, output))
        // The command line's own renderer prefixes errors and paths.
        val cli = "e: file:///work/src/Direct.kt:4:16 [MISSING_DEPENDENCY_CLASS] Cannot access class 'SendCheck'."
        assertEquals(listOf(FenceDiagnostic("Direct.kt", 4, "MISSING_DEPENDENCY_CLASS")), FenceDiagnostics.reported(cli))
    }

    @Test
    fun `a snippet that compiles, fails for another reason or makes the compiler fail is a broken fence`() {
        val compiles = ""
        assertEquals(3, FenceDiagnostics.differences(expected, compiles).size)
        val otherReason = """
            /work/src/Direct.kt:2:36: error: [MISSING_DEPENDENCY_CLASS] Cannot access class 'TalosWriter'.
            /work/src/Direct.kt:2:46: error: [UNRESOLVED_REFERENCE] Unresolved reference 'delete'.
            /work/src/Direct.kt:4:16: error: [ARGUMENT_TYPE_MISMATCH] Argument type mismatch.
        """.trimIndent()
        val differences = FenceDiagnostics.differences(expected, otherReason)
        assertEquals(2, differences.size, "$differences")
        assertTrue(differences.any { it.startsWith("reported, but not expected: Direct.kt:4 ARGUMENT_TYPE_MISMATCH") }, "$differences")
        val compilerItself = "error: source entry is not a Kotlin file: /work/src/A.txt"
        assertTrue(
            FenceDiagnostics.differences(emptyList(), compilerItself).single().startsWith("the compiler failed outside the snippets"),
        )
    }

    @Test
    fun `the compiler's version is read from its answer`() {
        assertEquals("2.5.0", FenceDiagnostics.version("info: kotlinc-jvm 2.5.0 (JRE 27.0.1+1)"))
        assertEquals(null, FenceDiagnostics.version("nothing"))
    }

    @Test
    fun `a run fits its snippet only with the right exit code, class output and no crash`() {
        val errors = """
            /work/src/Direct.kt:2:36: error: [MISSING_DEPENDENCY_CLASS] Cannot access class 'TalosWriter'.
            /work/src/Direct.kt:2:46: error: [UNRESOLVED_REFERENCE] Unresolved reference 'delete'.
            /work/src/Direct.kt:4:16: error: [MISSING_DEPENDENCY_CLASS] Cannot access class 'SendCheck'.
        """.trimIndent()
        assertEquals(emptyList(), FenceDiagnostics.verdict("Direct.snippet", expected, errors, exitCode = 1, classFiles = 0))
        assertEquals(emptyList(), FenceDiagnostics.verdict("Control.snippet", emptyList(), "", exitCode = 0, classFiles = 2))
        // A positive control that failed, or wrote nothing; a negative one the compiler accepted.
        assertEquals(1, FenceDiagnostics.verdict("Control.snippet", emptyList(), "", exitCode = 1, classFiles = 0).size)
        assertTrue(
            "wrote no class file" in FenceDiagnostics.verdict("Control.snippet", emptyList(), "", exitCode = 0, classFiles = 0).single(),
        )
        assertTrue("exited with 0" in FenceDiagnostics.verdict("Direct.snippet", expected, errors, exitCode = 0, classFiles = 0).first())
        // In a corpus that must fail, a snippet that names no error is no control, even if it
        // fails; one that names its errors passes as before.
        val compiled = FenceDiagnostics.verdict("Control.snippet", emptyList(), "", exitCode = 0, classFiles = 2, mustFail = true)
        assertTrue("must fail" in compiled.single(), compiled.toString())
        val failed = FenceDiagnostics.verdict("Control.snippet", emptyList(), "", exitCode = 1, classFiles = 0, mustFail = true)
        assertTrue(failed.any { "must fail" in it }, failed.toString())
        val named = FenceDiagnostics.verdict("Direct.snippet", expected, errors, exitCode = 1, classFiles = 0, mustFail = true)
        assertEquals(emptyList(), named)
        // A compiler that crashed after printing what was expected has not refused anything.
        val crashed = errors + "\nexception: java.lang.IllegalStateException: boom\n    at org.jetbrains.kotlin.Foo.bar(Foo.kt:1)"
        assertTrue(FenceDiagnostics.verdict("Direct.snippet", expected, crashed, exitCode = 1, classFiles = 0).single().contains("crashed"))
        val internal = errors + "\nerror: internal error: something"
        assertTrue(FenceDiagnostics.verdict("Direct.snippet", expected, internal, exitCode = 1, classFiles = 0).any { "crashed" in it })
    }
}
