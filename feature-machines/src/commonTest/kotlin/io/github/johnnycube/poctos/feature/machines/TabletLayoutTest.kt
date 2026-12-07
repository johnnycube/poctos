package io.github.johnnycube.poctos.feature.machines

import androidx.compose.ui.unit.dp
import io.github.johnnycube.poctos.ui.layout.LayoutClass
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertTrue

/**
 * The tablet layouts follow pock8s (owner decision Q50): a table for the member list, two columns for the machine.
 * Where poctos decides differently, the spec's sibling contract lists it ("Every number that differs"); these are its
 * numbers, so a change is read against that table.
 */
class TabletLayoutTest {
    @Test
    fun aPhoneAlwaysShowsRows() {
        assertEquals(MembersPresentation.ROWS, MembersPresentation.of(LayoutClass.COMPACT, 599.dp, 1f))
    }

    /** By the width the list gets, not by the window: beside a machine on a 1280 dp tablet the list has about 450 dp. */
    @Test
    fun theTableNeedsTheRoomOfItsColumns() {
        assertEquals(520.dp, MembersPresentation.TableMinWidth)
        assertEquals(840.dp, MembersPresentation.WideTableMinWidth)
        assertEquals(MembersPresentation.ROWS, MembersPresentation.of(LayoutClass.EXPANDED, 453.dp, 1f))
        assertEquals(MembersPresentation.ROWS, MembersPresentation.of(LayoutClass.MEDIUM, 324.dp, 1f))
        assertEquals(MembersPresentation.TABLE, MembersPresentation.of(LayoutClass.MEDIUM, 720.dp, 1f))
        assertEquals(MembersPresentation.WIDE_TABLE, MembersPresentation.of(LayoutClass.EXPANDED, 1192.dp, 1f))
    }

    /** Larger text needs wider columns: twice the size on a medium window shows the rows, which hold it. */
    @Test
    fun theRoomGrowsWithTheFontSize() {
        assertEquals(MembersPresentation.ROWS, MembersPresentation.of(LayoutClass.MEDIUM, 720.dp, 2f))
        assertEquals(MembersPresentation.TABLE, MembersPresentation.of(LayoutClass.EXPANDED, 1192.dp, 2f))
        assertEquals(MembersPresentation.TABLE, MembersPresentation.of(LayoutClass.MEDIUM, 720.dp, 0.85f))
    }

    /** The edges, exactly: 520 dp is a table and 519 dp is not; 840 dp adds the version and 839 dp does not. */
    @Test
    fun theTableStartsAtItsEdges() {
        assertEquals(MembersPresentation.ROWS, MembersPresentation.of(LayoutClass.MEDIUM, 519.dp, 1f))
        assertEquals(MembersPresentation.TABLE, MembersPresentation.of(LayoutClass.MEDIUM, 520.dp, 1f))
        assertEquals(MembersPresentation.TABLE, MembersPresentation.of(LayoutClass.EXPANDED, 839.dp, 1f))
        assertEquals(MembersPresentation.WIDE_TABLE, MembersPresentation.of(LayoutClass.EXPANDED, 840.dp, 1f))
    }

    /** 639 dp is one column, 640 dp two. */
    @Test
    fun theMachineHasTwoColumnsFrom640dp() {
        assertFalse(machineHasTwoColumns(639.dp, 1f))
        assertTrue(machineHasTwoColumns(640.dp, 1f))
    }

    /**
     * The machine beside the list on a 1280 dp tablet has about 740 dp: two columns at the default size, one from a font
     * scale of 1.3, where 640 dp grows to 832 dp. A scale below 1 never narrows the need.
     */
    @Test
    fun theMachineBesideTheListLosesItsSecondColumnWithLargerText() {
        assertTrue(machineHasTwoColumns(740.dp, 1f))
        assertFalse(machineHasTwoColumns(740.dp, 1.3f))
        assertFalse(machineHasTwoColumns(600.dp, 0.85f))
        assertEquals(MembersPresentation.TABLE, MembersPresentation.of(LayoutClass.EXPANDED, 740.dp, 1.3f))
    }

    @Test
    fun theMachineNeeds640dpForTwoColumns() {
        assertEquals(640.dp, TwoColumnsMinWidth)
    }
}
