package io.github.johnnycube.poctos.ui.text

import androidx.compose.animation.animateContentSize
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.padding
import androidx.compose.material3.LocalTextStyle
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.material3.minimumInteractiveComponentSize
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import io.github.johnnycube.poctos.ui.chips.actionUnderline
import io.github.johnnycube.poctos.ui.chips.focusRing
import io.github.johnnycube.poctos.ui.resources.Res
import io.github.johnnycube.poctos.ui.resources.text_show_all
import io.github.johnnycube.poctos.ui.resources.text_show_less
import io.github.johnnycube.poctos.ui.theme.PoctosShapes
import io.github.johnnycube.poctos.ui.theme.PoctosTheme
import org.jetbrains.compose.resources.stringResource

const val EXPANDABLE_TEXT_TAG = "expandable-text"

/** Long enough for any real controller message: "Show all" must show all of it, not another cut. */
const val EXPANDABLE_MAX_LENGTH: Int = 4096

/**
 * Text from a cluster that can be longer than its row: a condition message, an event, an annotation. It shows
 * [collapsedLines] lines; when they cut the text off, "Show all" opens the rest in place and "Show less" folds it again.
 * A text that fits gets no button. Only the button toggles, never the text, because many rows that hold such a text are
 * tappable themselves (an event opens its object). Screen readers always hear the whole text, folded or not.
 */
@Composable
fun ExpandableUntrustedText(
    value: String,
    collapsedLines: Int,
    modifier: Modifier = Modifier,
    style: TextStyle = LocalTextStyle.current,
    color: Color = Color.Unspecified,
    maxLength: Int = EXPANDABLE_MAX_LENGTH,
    initiallyExpanded: Boolean = false,
) {
    var expanded by rememberSaveable(value) { mutableStateOf(initiallyExpanded) }
    // Measured only while folded: unfolded text never overflows, and the button must stay to fold it again.
    var cutOff by remember(value, collapsedLines) { mutableStateOf(false) }
    Column(modifier) {
        UntrustedText(
            value,
            Modifier.testTag(EXPANDABLE_TEXT_TAG).animateContentSize(),
            style = style,
            color = color,
            maxLength = maxLength,
            maxLines = if (expanded) Int.MAX_VALUE else collapsedLines,
            overflow = TextOverflow.Ellipsis,
            allowLineBreaks = true,
            onTextLayout = { if (!expanded) cutOff = it.hasVisualOverflow },
        )
        if (expanded || cutOff) {
            // A plain label rather than a TextButton, whose minimum width centres a short label away from the text's edge.
            Text(
                stringResource(if (expanded) Res.string.text_show_less else Res.string.text_show_all),
                Modifier
                    .minimumInteractiveComponentSize()
                    .focusRing(PoctosTheme.colors.accent, PoctosShapes.control, outset = 0.dp)
                    .clickable(role = Role.Button) { expanded = !expanded }
                    .padding(vertical = 4.dp)
                    .actionUnderline(PoctosTheme.colors.accent),
                style = MaterialTheme.typography.labelMedium,
                color = PoctosTheme.colors.accent,
            )
        }
    }
}
