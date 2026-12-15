package io.github.johnnycube.poctos.feature.logs

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.text.selection.SelectionContainer
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import io.github.johnnycube.poctos.feature.logs.resources.Res
import io.github.johnnycube.poctos.feature.logs.resources.logs_copy_line
import io.github.johnnycube.poctos.feature.logs.resources.logs_line_cut
import io.github.johnnycube.poctos.feature.logs.resources.logs_line_title
import io.github.johnnycube.poctos.ui.chips.SecondaryButton
import io.github.johnnycube.poctos.ui.chips.focusRing
import io.github.johnnycube.poctos.ui.layout.LocalLayoutClass
import io.github.johnnycube.poctos.ui.overlay.Overlay
import io.github.johnnycube.poctos.ui.overlay.OverlayPlacement
import io.github.johnnycube.poctos.ui.text.UntrustedText
import io.github.johnnycube.poctos.ui.theme.Dimensions
import io.github.johnnycube.poctos.ui.theme.PoctosShapes
import io.github.johnnycube.poctos.ui.theme.PoctosTheme
import org.jetbrains.compose.resources.stringResource

const val LINE_SHEET_TAG = "log-line-sheet"

/** The longest line the gateway passes on is 16 KiB of UTF-8, at most as many characters. */
private const val LINE_LENGTH = 16 * 1024

/**
 * One line in full, as pock8s's line sheet: a bottom sheet on compact windows, a centred popover on wider ones, since a
 * line is read rather than picked. The text is selectable for partial copies, as in pock8s (Q63, decided by the owner
 * on 8 December 2026). A selection's Copy goes through the app's clipboard as Copy line does: sensitive, taken off the
 * clipboard after a minute and at a lock, without the marks `UntrustedText` draws and without terminal control
 * characters; its menu offers Copy and Select all only (Q59). `LineSheetCopyTest` in app-android holds it to that.
 */
@Composable
internal fun LineSheet(row: LogRow.Line, onIntent: (LogsIntent) -> Unit, onCopy: (String) -> Boolean) {
    val line = row.line
    Overlay(
        title = stringResource(Res.string.logs_line_title),
        placement = OverlayPlacement.forPalette(LocalLayoutClass.current),
        onDismiss = { onIntent(LogsIntent.CloseLine) },
        heightFraction = 0.85f,
        modifier = Modifier.testTag(LINE_SHEET_TAG),
    ) {
        Column(
            // The overlay scrolls its content itself.
            Modifier.padding(start = Dimensions.ScreenInset, end = Dimensions.ScreenInset, top = 4.dp, bottom = Dimensions.ScreenInset),
            verticalArrangement = Arrangement.spacedBy(14.dp),
        ) {
            // The selection is a stop for the keyboard of its own: ringed, so the focus is never out of sight.
            SelectionContainer(Modifier.focusRing(PoctosTheme.colors.accent, PoctosShapes.control)) {
                UntrustedText(
                    line.text,
                    style = PoctosTheme.type.terminal,
                    maxLength = LINE_LENGTH,
                    maxLines = Int.MAX_VALUE,
                    overflow = TextOverflow.Clip,
                )
            }
            if (line.truncated) {
                Text(
                    stringResource(Res.string.logs_line_cut),
                    style = MaterialTheme.typography.bodySmall,
                    color = PoctosTheme.colors.textMuted,
                )
            }
            SecondaryButton(onClick = {
                val copied = onCopy(LogCopy.clean(line.text))
                onIntent(LogsIntent.Copied(1, 1, refused = !copied))
            }) { Text(stringResource(Res.string.logs_copy_line)) }
        }
    }
}
