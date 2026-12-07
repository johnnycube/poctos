package io.github.johnnycube.poctos.feature.machines

import androidx.compose.ui.unit.dp
import io.github.johnnycube.poctos.ui.layout.LayoutClass
import kotlin.test.Test
import kotlin.test.assertEquals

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

    @Test
    fun theMachineNeeds640dpForTwoColumns() {
        assertEquals(640.dp, TwoColumnsMinWidth)
    }
}
