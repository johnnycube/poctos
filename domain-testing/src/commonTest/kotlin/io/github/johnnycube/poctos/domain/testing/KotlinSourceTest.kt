package io.github.johnnycube.poctos.domain.testing

import kotlin.test.Test
import kotlin.test.assertEquals

/** What the architecture scans see of a source: the code the compiler runs, nothing that only talks about it. */
class KotlinSourceTest {
    private fun code(source: String) = KotlinSource.code(source)

    @Test
    fun commentsAndStringContentsGo() {
        assertEquals("val a = \"\" ", code("val a = \"client.reboot(node)\" // client.reboot(node)"))
        assertEquals("val a =  1", code("val a = /* one /* nested */ client.reboot(node) */1"))
        assertEquals("val a = \"\"", code("val a = \"\"\"client.reboot(\"node\")\"\"\""))
        assertEquals("val a = \"\" + 1", code("val a = \"say \\\"client.reboot()\\\"\" + 1"))
    }

    @Test
    fun theCodeOfATemplateStays() {
        assertEquals("val a = \"\" client.reboot(node) ", code("val a = \"gone: \${client.reboot(node)}\""))
        assertEquals("val a = \"\" writes ", code("val a = \"port: \$writes\""))
        assertEquals("val a = \"\" writes ", code("val a = \"port: \$`writes`\""))
        assertEquals("val a = \"\" session.writes ", code("val a = \"\"\"\${session.writes}\"\"\""))
        // A template that holds a string that holds a template, and a lambda's braces inside one.
        assertEquals("\"\" f(\"\" ticket ) ", code("\"\${f(\"\${ticket}\")}\""))
        assertEquals("\"\" list.map { it.reboot() } ", code("\"\${list.map { it.reboot() }}\""))
    }

    @Test
    fun backticksGo() {
        assertEquals("client.reboot(node); ::WriteTicket", code("client.`reboot`(node); ::`WriteTicket`"))
    }

    @Test
    fun aQuoteInACharacterLiteralOpensNoString() {
        assertEquals("val q = ' '; client.reboot(node)", code("val q = '\"'; client.reboot(node)"))
        assertEquals("val q = ' '; client.reboot(node)", code("val q = '\\''; client.reboot(node)"))
    }

    @Test
    fun aRawStringEndsAtTheLastQuoteOfItsClosingRun() {
        assertEquals("val a = \"\"; client.reboot(node)", code("val a = \"\"\"say \"\"\"\"; client.reboot(node)"))
    }

    @Test
    fun lineBreaksOutsideCommentsStay() {
        assertEquals("import a.b\n\nval c = 1\n", code("import a.b\n// note\nval c = 1\n"))
    }

    /** A block comment parts the words around it, as it does for the compiler, and keeps the lines it held. */
    @Test
    fun aBlockCommentLeavesASpaceAndItsLineBreaks() {
        assertEquals("expect class Held", code("expect/* c */class Held"))
        assertEquals("public actual typealias K", code("public/**/actual/**/typealias K"))
        assertEquals("typealias K = Confirmation", code("typealias/**/K = Confirmation"))
        assertEquals("a \n\nb\nc", code("a/* one\n/* two\n */ */b\nc"))
        assertEquals("expect class Held", KotlinSource.withoutComments("expect/* c */class Held"))
        val source = "import a.b\n/**\n * KDoc\n */\nval c = 1 /* x\n y */ + 2\nval d = 3\n"
        assertEquals(source.lines().size, code(source).lines().size)
        assertEquals("val d = 3", code(source).lines()[6])
    }

    @Test
    fun withoutCommentsKeepsTheStrings() {
        assertEquals(
            "kotlin { sourceSets.create(\"sneakTest\") } \nval c = '\"'   \nval t = \"${'$'}{a /* b */}\"",
            KotlinSource.withoutComments(
                "kotlin { sourceSets.create(\"sneakTest\") } // no\nval c = '\"' /* \"x\" */ \nval t = \"${'$'}{a /* b */}\"",
            ),
        )
        assertEquals("val s = \"open", KotlinSource.withoutComments("val s = \"open"))
    }

    /** A2 confirmation pass N1: names outside literals are renamed; a backtick inside a literal is no name. */
    @Test
    fun valueCodeRenamesBacktickedNamesOutsideLiterals() {
        assertEquals("val g = 1 backticked X", KotlinSource.valueCode("val g = 1 `-as` X"))
        assertEquals("val g = 1 backticked X", KotlinSource.valueCode("val g = 1 `as` X"))
        assertEquals("val g = X.a", KotlinSource.valueCode("val g = `X`.a"))
        assertEquals("val g = Pair(\"\", X).also { \"\" }", KotlinSource.valueCode("val g = Pair(\"`\", X).also { \"`\" }"))
        assertEquals("val g = Pair(' ', X).also { ' ' }", KotlinSource.valueCode("val g = Pair('`', X).also { '`' }"))
        assertEquals("val g = \"\" backticked ", KotlinSource.valueCode("val g = \"${'$'}`-as`\""))
        assertEquals("val g = 1 as X", KotlinSource.code("val g = 1 `as` X"), "code keeps the name")
    }
}
