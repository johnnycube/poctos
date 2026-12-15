package io.github.johnnycube.poctos.ui.overlay

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.focus.focusProperties
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.isTraversalGroup
import androidx.compose.ui.semantics.paneTitle
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.semantics.traversalIndex
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import io.github.johnnycube.poctos.ui.chips.IconAction
import io.github.johnnycube.poctos.ui.icons.PoctosIcons
import io.github.johnnycube.poctos.ui.keys.quietFocus
import io.github.johnnycube.poctos.ui.layout.LayoutClass
import io.github.johnnycube.poctos.ui.resources.Res
import io.github.johnnycube.poctos.ui.resources.overlay_close
import io.github.johnnycube.poctos.ui.theme.Dimensions
import io.github.johnnycube.poctos.ui.theme.PoctosShapes
import io.github.johnnycube.poctos.ui.theme.PoctosTheme
import org.jetbrains.compose.resources.stringResource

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
 * held when it opened, such as the Enter of a hold to confirm, does nothing in it until it was let go. The control that
 * opened it takes the focus back with `focusAfter`.
 *
 * [bottomInset] keeps an anchored sheet above the dock; [popoverOffset] places a popover under the breadcrumb.
 *
 * Below the title, [content] scrolls when it is taller than the panel, as at a large font size on a phone, so a
 * sheet's buttons can always be reached. It therefore must not scroll lazily itself.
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
    content: @Composable ColumnScope.() -> Unit,
) {
    val colors = PoctosTheme.colors
    val focus = rememberOverlayFocus(onDismiss)
    BoxWithConstraints(Modifier.fillMaxSize()) {
        Box(
            Modifier
                .fillMaxSize()
                .background(colors.scrim)
                // For a touch or a pointer; with a keyboard Esc does the same.
                .focusProperties { canFocus = false }
                .clickable(interactionSource = remember { MutableInteractionSource() }, indication = null, onClick = onDismiss)
                .clearAndSetSemantics {},
        )
        val maxPanelHeight = maxHeight * heightFraction
        val shape = if (placement.growsUpward) PoctosShapes.sheet else PoctosShapes.container
        val panel = when (placement) {
            OverlayPlacement.BOTTOM_SHEET -> Modifier.align(Alignment.BottomCenter).fillMaxWidth().imePadding()
            OverlayPlacement.ANCHORED_SHEET ->
                Modifier
                    .align(Alignment.BottomCenter)
                    .padding(bottom = bottomInset)
                    .widthIn(max = Dimensions.SheetMaxWidth)
                    .fillMaxWidth()
                    .imePadding()
            OverlayPlacement.POPOVER -> Modifier.align(Alignment.TopStart).padding(popoverOffset).width(Dimensions.PopoverWidth)
            OverlayPlacement.DIALOG ->
                Modifier
                    .align(Alignment.TopCenter)
                    .padding(top = maxHeight * 0.12f)
                    .widthIn(max = Dimensions.PaletteDialogWidth)
                    .fillMaxWidth()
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
                .heightIn(max = maxPanelHeight)
                .semantics {
                    paneTitle = title
                    isTraversalGroup = true
                    traversalIndex = -1f
                },
        ) {
            Column {
                Box(Modifier.quietFocus(focus.start))
                if (showTitle) {
                    Row(
                        Modifier.fillMaxWidth().padding(start = Dimensions.ScreenInset, end = 4.dp, top = 4.dp),
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        Text(title, style = MaterialTheme.typography.titleMedium, modifier = Modifier.weight(1f).semantics { heading() })
                        IconAction(PoctosIcons.Close, stringResource(Res.string.overlay_close), onDismiss, tint = colors.textMuted)
                    }
                }
                Column(Modifier.verticalScroll(rememberScrollState())) { content() }
                Box(Modifier.quietFocus(focus.end))
            }
        }
    }
}
