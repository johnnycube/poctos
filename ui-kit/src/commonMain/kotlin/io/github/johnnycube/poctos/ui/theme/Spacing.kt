package io.github.johnnycube.poctos.ui.theme

import androidx.compose.ui.unit.dp

/** A 4dp grid. Extra width on tablets goes to more information, never to bigger gaps (spec, "Tablet requirements"). */
object Spacing {
    val xxs = 2.dp
    val xs = 4.dp
    val s = 8.dp
    val m = 12.dp
    val l = 16.dp
    val xl = 24.dp
    val xxl = 32.dp
}

/** Sizes that are rules, not taste. */
object Dimensions {
    /** Every tap target, at every window size (spec, "Tablet requirements"). */
    val MinTouchTarget = 48.dp

    /** The space between a screen's edge and its text: titles, rows, sections (spec, "Look: the sibling contract"). */
    val ScreenInset = 20.dp

    /** A list row of name, second line and status, so three lines fit at the normal font size (sibling contract). */
    val ListRowMinHeight = 72.dp

    /** Height of the context dock. */
    val DockHeight = 64.dp

    /** Width of the left rail on expanded windows. */
    val RailWidth = 88.dp

    /** Height of the breadcrumb bar on expanded windows. */
    val BreadcrumbHeight = 56.dp

    /** Sheets on medium windows stay at most this wide, anchored to the dock (spec, "Adaptive layout"). */
    val SheetMaxWidth = 480.dp

    /** Popover pickers under the breadcrumb on expanded windows. */
    val PopoverWidth = 400.dp

    /** The palette as a centred dialog on expanded windows. */
    val PaletteDialogWidth = 640.dp

    /** Readable line length for prose and forms on wide windows. */
    val ProseMaxWidth = 560.dp
}
