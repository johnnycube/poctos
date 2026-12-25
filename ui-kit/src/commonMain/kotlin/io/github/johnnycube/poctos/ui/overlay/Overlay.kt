package io.github.johnnycube.poctos.ui.overlay

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.focusable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.WindowInsetsSides
import androidx.compose.foundation.layout.exclude
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.ime
import androidx.compose.foundation.layout.only
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.layout.windowInsetsPadding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.Immutable
import androidx.compose.runtime.compositionLocalOf
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.focus.focusProperties
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.layout.LayoutCoordinates
import androidx.compose.ui.layout.findRootCoordinates
import androidx.compose.ui.layout.layout
import androidx.compose.ui.layout.onGloballyPositioned
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.isTraversalGroup
import androidx.compose.ui.semantics.paneTitle
import androidx.compose.ui.semantics.selectableGroup
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.semantics.traversalIndex
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.constrainHeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.offset
import io.github.johnnycube.poctos.ui.chips.IconAction
import io.github.johnnycube.poctos.ui.icons.PoctosIcons
import io.github.johnnycube.poctos.ui.keys.PANE_FIRST
import io.github.johnnycube.poctos.ui.keys.quietFocus
import io.github.johnnycube.poctos.ui.layout.LayoutClass
import io.github.johnnycube.poctos.ui.resources.Res
import io.github.johnnycube.poctos.ui.resources.overlay_close
import io.github.johnnycube.poctos.ui.theme.Dimensions
import io.github.johnnycube.poctos.ui.theme.PoctosShapes
import io.github.johnnycube.poctos.ui.theme.PoctosTheme
import org.jetbrains.compose.resources.stringResource
import kotlin.math.roundToInt

/**
 * Where a picker or the palette appears (spec, "Adaptive layout"): a bottom sheet on compact windows, a sheet anchored to
 * the dock and at most 480dp wide on medium ones, a popover under the breadcrumb or a centred dialog on expanded ones.
 */
enum class OverlayPlacement {
    BOTTOM_SHEET,
    ANCHORED_SHEET,
    POPOVER,
    DIALOG,
    ;

    /** Sheets grow upward from the thumb; popovers and dialogs read from the top. */
    val growsUpward: Boolean get() = this == BOTTOM_SHEET || this == ANCHORED_SHEET

    companion object {
        fun forPicker(layoutClass: LayoutClass): OverlayPlacement = when (layoutClass) {
            LayoutClass.COMPACT -> BOTTOM_SHEET
            LayoutClass.MEDIUM -> ANCHORED_SHEET
            LayoutClass.EXPANDED -> POPOVER
        }

        fun forPalette(layoutClass: LayoutClass): OverlayPlacement = when (layoutClass) {
            LayoutClass.COMPACT -> BOTTOM_SHEET
            LayoutClass.MEDIUM -> ANCHORED_SHEET
            LayoutClass.EXPANDED -> DIALOG
        }
    }
}

/**
 * A sheet, popover or dialog drawn in the window's own layout instead of a platform popup. That keeps one focus and
 * semantics tree (screen readers announce [title] as a pane), lets the keyboard Esc of the shell close it, and makes
 * every state screenshot-testable. The scrim closes it on tap; it is invisible to screen readers, which use the close
 * button.
 *
 * With a keyboard: it takes the focus when it opens, without a ring on any of its buttons, so the first Tab goes to its
 * close button; Tab goes round inside it, as what it covers is out of reach; Esc closes it; and a key that was already
 * held when it opened does nothing in it until it was let go. The control that
 * opened it takes the focus back with `focusAfter`. A screen reader is brought to the title.
 *
 * [bottomInset] keeps an anchored sheet above the dock; [popoverOffset] places a popover under the breadcrumb.
 *
 * [clear] is what the panel's content keeps free of, for an overlay over the whole window, whose edges the system bars and
 * the camera take part of. Empty by default: inside a pane or above the dock these are kept free already. A bottom sheet's
 * ground still reaches the lower edge. The on-screen keyboard covers the bar, so the two never add up.
 *
 * Below the title, [content] scrolls when it is taller than the panel, as at a large font size on a phone, so a
 * sheet's buttons can always be reached. It therefore must not scroll lazily itself. It stays above the on-screen
 * keyboard; where little height is left, as on a phone held sideways, the sheet takes all of it and the title scrolls
 * along ([LocalSheetRoom]).
 */
@Composable
fun Overlay(
    title: String,
    placement: OverlayPlacement,
    onDismiss: () -> Unit,
    modifier: Modifier = Modifier,
    bottomInset: Dp = 0.dp,
    popoverOffset: PaddingValues = PaddingValues(0.dp),
    heightFraction: Float = 0.7f,
    showTitle: Boolean = true,
    clear: WindowInsets = WindowInsets(),
    content: @Composable ColumnScope.() -> Unit,
) {
    val colors = PoctosTheme.colors
    val focus = rememberOverlayFocus(onDismiss)
    val titleFocus = remember(focus) { focus.title.modifier() }
    BoxWithConstraints(Modifier.fillMaxSize()) {
        Box(
            Modifier
                .fillMaxSize()
                .background(colors.scrim)
                // For a touch or a pointer; with a keyboard Esc does the same.
                .focusProperties { canFocus = false }
                .coversWithoutAName()
                .clickable(interactionSource = remember { MutableInteractionSource() }, indication = null, onClick = onDismiss),
        )
        val whole = maxHeight
        val kept = clear.exclude(WindowInsets.ime)
        val keptHeight = with(LocalDensity.current) { (kept.getTop(this) + kept.getBottom(this)).toDp() }
        BoxWithConstraints(Modifier.fillMaxSize().aboveKeyboard()) {
            val free = maxHeight - keptHeight
            val low = free < LowRoom * LocalDensity.current.fontScale.coerceAtLeast(1f)
            val shape = if (placement.growsUpward) PoctosShapes.sheet else PoctosShapes.container
            val panel = when (placement) {
                OverlayPlacement.BOTTOM_SHEET ->
                    Modifier.align(Alignment.BottomCenter).windowInsetsPadding(kept.only(WindowInsetsSides.Top)).fillMaxWidth()
                OverlayPlacement.ANCHORED_SHEET ->
                    Modifier
                        .align(Alignment.BottomCenter)
                        .windowInsetsPadding(kept)
                        .padding(bottom = bottomInset)
                        .widthIn(max = Dimensions.SheetMaxWidth)
                        .fillMaxWidth()
                OverlayPlacement.POPOVER ->
                    Modifier
                        .align(Alignment.TopStart)
                        .windowInsetsPadding(kept)
                        .padding(popoverOffset)
                        .width(Dimensions.PopoverWidth)
                OverlayPlacement.DIALOG ->
                    Modifier
                        .align(Alignment.TopCenter)
                        .windowInsetsPadding(kept)
                        .padding(top = if (low) 0.dp else (whole * 0.12f - kept.top()).coerceAtLeast(0.dp))
                        .widthIn(max = Dimensions.PaletteDialogWidth)
                        .fillMaxWidth()
            }
            // The sheet's own ground lies under the bar; what is on it does not.
            val inside = if (placement == OverlayPlacement.BOTTOM_SHEET) {
                Modifier.windowInsetsPadding(kept.only(WindowInsetsSides.Horizontal + WindowInsetsSides.Bottom))
            } else {
                Modifier
            }
            val titleRow: @Composable () -> Unit = {
                Row(
                    Modifier.fillMaxWidth().padding(start = Dimensions.ScreenInset, end = 4.dp, top = 4.dp),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    Text(
                        title,
                        style = MaterialTheme.typography.titleMedium,
                        modifier = Modifier.weight(1f).semantics { heading() }.then(titleFocus).focusable(),
                    )
                    IconAction(PoctosIcons.Close, stringResource(Res.string.overlay_close), onDismiss, tint = colors.textMuted)
                }
            }
            Surface(
                shape = shape,
                color = colors.raised,
                contentColor = colors.text,
                border = BorderStroke(1.dp, colors.line),
                shadowElevation = 12.dp,
                modifier = modifier
                    .then(panel)
                    .overlayFocus(focus)
                    .heightIn(max = if (low) maxHeight else whole * heightFraction)
                    .semantics {
                        paneTitle = title
                        isTraversalGroup = true
                        traversalIndex = OVERLAY_FIRST
                    },
            ) {
                CompositionLocalProvider(LocalSheetRoom provides SheetRoom(free, low)) {
                    Column(inside) {
                        Box(Modifier.quietFocus(focus.start))
                        if (showTitle && !low) titleRow()
                        // The content keeps its place here however the room changes: a field in it keeps the focus.
                        Column(Modifier.verticalScroll(rememberScrollState())) {
                            if (showTitle && low) titleRow()
                            content()
                        }
                        Box(Modifier.quietFocus(focus.end))
                    }
                }
            }
        }
    }
}

@Composable
private fun WindowInsets.top(): Dp = with(LocalDensity.current) { getTop(this).toDp() }

/** The height an [Overlay] has above the on-screen keyboard; [low] where its title and content share one scroll. */
@Immutable
data class SheetRoom(val height: Dp, val low: Boolean)

/** For content that arranges itself by the room it has; not low outside an [Overlay]. */
val LocalSheetRoom = compositionLocalOf { SheetRoom(Dp.Infinity, low = false) }

/** Below this, at the normal font size, a sheet takes the whole height and its title scrolls with its content. */
private val LowRoom = 320.dp

/** Before the panes, which a screen reader goes through in their own order ([PANE_FIRST]). */
private const val OVERLAY_FIRST = 2 * PANE_FIRST

/**
 * The scrim is in front of everything, so a screen reader cannot get behind it, and says nothing itself. First in the
 * chain, as it takes away only the semantics of what comes after it: behind `clickable`, its tap stayed and was read as
 * an unnamed button. Without any semantics the scrim would cover nothing for a screen reader, and what is behind the
 * sheet would be read; an empty group counts as something and has nothing to say.
 */
private fun Modifier.coversWithoutAName(): Modifier = clearAndSetSemantics { selectableGroup() }

/**
 * Leaves out what the on-screen keyboard covers of this place, which may end above the window's lower edge: the dock is
 * below it, and the keyboard covers that first.
 *
 * Not `recalculateWindowInsets().imePadding()`: that measures what is inside only while it is placed, and a sheet whose
 * content grew later kept its old top and stood below the edge with its buttons (`OverlayPlaceTest`).
 */
@Composable
private fun Modifier.aboveKeyboard(): Modifier {
    val keyboard = WindowInsets.ime
    var below by remember { mutableIntStateOf(0) }
    return onGloballyPositioned { below = it.heightBelow() }.layout { measurable, constraints ->
        val open = keyboard.getBottom(this)
        val covered = (open - below).coerceAtLeast(0)
        val inside = measurable.measure(constraints.offset(vertical = -covered))
        layout(inside.width, constraints.constrainHeight(inside.height + covered)) {
            // What is below this place is known for the measuring only after the first frame, for the placing at once: a sheet
            // that opens over an open keyboard would stand a dock's height too high for that frame.
            val coveredHere = coordinates?.let { (open - it.heightBelow()).coerceAtLeast(0) } ?: covered
            inside.place(0, covered - coveredHere)
        }
    }
}

/** From the lower edge of this place to the window's. */
private fun LayoutCoordinates.heightBelow(): Int {
    val root = findRootCoordinates()
    val end = root.localPositionOf(this, Offset(0f, size.height.toFloat())).y
    return (root.size.height - end.roundToInt()).coerceAtLeast(0)
}
