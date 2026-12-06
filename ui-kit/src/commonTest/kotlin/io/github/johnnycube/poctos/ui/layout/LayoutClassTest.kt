package io.github.johnnycube.poctos.ui.layout

import androidx.compose.ui.unit.dp
import kotlin.test.Test
import kotlin.test.assertEquals

class LayoutClassTest {
    @Test
    fun followsTheMaterialWidthBreakpoints() {
        assertEquals(LayoutClass.COMPACT, LayoutClass.fromWidth(0.dp))
        assertEquals(LayoutClass.COMPACT, LayoutClass.fromWidth(599.dp))
        assertEquals(LayoutClass.MEDIUM, LayoutClass.fromWidth(600.dp))
        assertEquals(LayoutClass.MEDIUM, LayoutClass.fromWidth(839.dp))
        assertEquals(LayoutClass.EXPANDED, LayoutClass.fromWidth(840.dp))
        assertEquals(LayoutClass.EXPANDED, LayoutClass.fromWidth(2560.dp))
    }

    @Test
    fun onlyExpandedSwapsTheDockForTheRail() {
        assertEquals(listOf(true, true, false), LayoutClass.entries.map { it.usesDock })
        assertEquals(listOf(false, true, true), LayoutClass.entries.map { it.showsListAndDetail })
    }
}
