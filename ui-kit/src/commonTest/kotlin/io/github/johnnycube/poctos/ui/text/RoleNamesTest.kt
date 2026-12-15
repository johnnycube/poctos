package io.github.johnnycube.poctos.ui.text

import kotlin.test.Test
import kotlin.test.assertEquals

class RoleNamesTest {
    @Test
    fun theRolesOfTalosStayAsTheyAre() {
        assertEquals("os:reader, os:content-library:writer", roleNamesText(listOf("os:reader", "os:content-library:writer")))
        assertEquals("", roleNamesText(emptyList()))
    }

    /** An organization is free text: one that turns the direction, breaks the line or never ends stays a name. */
    @Test
    fun aNameCannotChangeTheSentenceAroundIt() {
        assertEquals("os:reader, os:‹U+202E›nimda‹U+000A›", roleNamesText(listOf("os:reader", "os:\u202Enimda\n")))
        assertEquals("x".repeat(64) + "…", roleNamesText(listOf("x".repeat(5000))))
    }
}
