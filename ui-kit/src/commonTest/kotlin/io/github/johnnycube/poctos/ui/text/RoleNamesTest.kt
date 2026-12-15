package io.github.johnnycube.poctos.ui.text

import io.github.johnnycube.poctos.domain.model.TalosRole
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertTrue

class RoleNamesTest {
    private fun shown(vararg names: String) = roleNames(names.toList()).shown

    @Test
    fun theRolesOfTalosStayAsTheyAre() {
        assertEquals(listOf("os:reader", "os:content-library:writer"), shown("os:reader", "os:content-library:writer"))
        assertEquals(RoleNames(emptyList(), 0), roleNames(emptyList()))
    }

    /** An organization is free text: one that turns the direction, breaks the line or never ends stays a name. */
    @Test
    fun aNameCannotChangeTheSentenceAroundIt() {
        assertEquals(listOf("os:reader", "os:‹U+202E›nimda‹U+000A›"), shown("os:reader", "os:\u202Enimda\n"))
        assertEquals(listOf("x".repeat(64) + "…"), shown("x".repeat(5000)))
    }

    /** P2-32: one name that reads as two, as the end of the list or as a mark of poctos's own stands in quotes. */
    @Test
    fun aNameWithACommaIsToldFromTwoNames() {
        assertEquals(listOf("“custom, os:admin”"), shown("custom, os:admin"))
        assertEquals(listOf("“a and 3 more”"), shown("a and 3 more"))
        assertEquals(listOf("“a…”", "“b (2)”"), shown("a…", "b (2)"))
        assertEquals(listOf("“a‹U+201D›, ‹U+201C›b”"), shown("a”, “b"))
        assertEquals(listOf("“‹U+2039›U+202E‹U+203A›”"), shown("‹U+202E›"))
    }

    /** P2-32: a blank that nobody sees is marked; one between two words is a blank. */
    @Test
    fun blanksAreMarked() {
        assertEquals(listOf("‹U+0020›os:admin", "os:admin‹U+0020›", "‹U+2800›"), shown(" os:admin", "os:admin ", "\u2800"))
        assertEquals(listOf("“my team”", "my‹U+0020 ×2›team"), shown("my team", "my  team"))
        assertEquals(listOf("a‹U+00A0›b", "a‹U+2800›b", "a‹U+FE0F›b", "a‹U+3000›b"), shown("a\u00A0b", "a\u2800b", "a\uFE0Fb", "a\u3000b"))
    }

    /** Review L3: the role stands there however many blanks come before it; their number is said, not drawn. */
    @Test
    fun blanksNeverPushARoleOutOfItsName() {
        assertEquals(listOf("‹U+0020 ×70›os:admin"), shown(" ".repeat(70) + "os:admin"))
        val mixed = " \t".repeat(5000)
        assertEquals(listOf("‹U+0020… ×10000›os:admin‹U+0020… ×10000›"), shown(mixed + "os:admin" + mixed))
        assertEquals(listOf("a‹U+2800… ×3›b"), shown("a\u2800 \u2800b"))
    }

    @Test
    fun signsThatAreNotSeenAreMarkedOutsideTheFirstPlaneToo() {
        assertEquals(
            listOf("a‹U+1D173›b", "a‹U+1BCA0›b", "a‹U+E0041›b", "a‹U+E0FFF›b", "a\uD83D\uDE00b"),
            shown("a\uD834\uDD73b", "a\uD82F\uDCA0b", "a\uDB40\uDC41b", "a\uDB43\uDFFFb", "a\uD83D\uDE00b"),
        )
    }

    /** Review L3: eight names of marks alone gave 4,090 characters. No certificate gets more than this. */
    @Test
    fun theWholeTextHasACap() {
        val marks = List(8) { "\u2800".repeat(it + 1) + "a\u2800".repeat(1000) }
        val padded = TalosRole.entries.map { " \t".repeat(100_000) + it.wire + " \t".repeat(100_000) }
        val (shown, more) = roleNames(marks + padded)
        assertEquals(0, more)
        TalosRole.entries.forEachIndexed { at, role ->
            assertEquals("‹U+0020… ×200000›${role.wire}‹U+0020… ×200000›", shown[at], "whole, both marks included")
        }
        val length = shown.joinToString(", ").length
        assertTrue(length <= 1300, "$length characters")
    }

    @Test
    fun namesAlikeInTheirFirst64CharactersAreNumbered() {
        val long = "os:" + "x".repeat(61)
        assertEquals(listOf("$long…", "$long… (2)", "$long… (3)", long), shown(long + "a", long + "b", long + "c", long))
    }

    /** P2-32: thousands of names do not fill the screen, and never hide a role that gives rights, wherever it stands. */
    @Test
    fun theListIsCappedAndNoRoleThatGivesRightsIsLeftOut() {
        val many = List(1000) { "name$it" } + listOf("os:future", "os:admin", " os:operator")
        val (shown, more) = roleNames(many)
        assertEquals(listOf("os:admin", "‹U+0020›os:operator", "os:future"), shown.take(3))
        assertEquals(2 + 8, shown.size)
        assertEquals(1001 - 8, more)
        assertTrue(roleNames(List(8) { "name$it" }).more == 0)
    }
}
