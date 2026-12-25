package io.github.johnnycube.poctos.ui.empty

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.semantics.LiveRegionMode
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.liveRegion
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import io.github.johnnycube.poctos.ui.text.scaledLikeText
import io.github.johnnycube.poctos.ui.theme.Dimensions
import io.github.johnnycube.poctos.ui.theme.PoctosTheme

object EmptyStateTags {
    /** The icon, title and sentence: one stop for a screen reader. */
    const val TEXT = "empty-state-text"
}

/**
 * What stands where a list or a pane has nothing to show: an icon, a short title and one sentence that says why
 * it is empty and what to do, and at most one [action] that helps, such as **Clear the filter** or **Refresh**. Never
 * dummy content, and never in place of a failure, which keeps its own block with the server's words.
 *
 * The shape is pock8s's `EmptyState`, kept the same in both apps: centred, at most 400 dp wide, the icon 40 dp in
 * the muted ink, the title in `titleMedium`, the sentence in `bodyMedium` and the muted ink (5.9:1 on the light canvas,
 * 7.2:1 on the dark one, 8.6:1 on true black). The icon says nothing a screen reader needs; the title and the sentence
 * are one stop and a heading, so TalkBack reads both together and a heading swipe finds the empty state. The action is
 * a stop of its own. [announced] makes that stop a polite live region, for a state that comes as the answer to what the
 * user did (pock8s: an apply's unknown outcome); only for the app's own words, never a machine's. As in pock8s.
 */
@Composable
fun EmptyState(
    icon: ImageVector,
    title: String,
    body: String,
    modifier: Modifier = Modifier,
    announced: Boolean = false,
    action: (@Composable () -> Unit)? = null,
) {
    val colors = PoctosTheme.colors
    Column(
        modifier.widthIn(max = EmptyStateMaxWidth).padding(horizontal = Dimensions.ScreenInset, vertical = 24.dp),
        horizontalAlignment = Alignment.CenterHorizontally,
        verticalArrangement = Arrangement.spacedBy(16.dp),
    ) {
        Column(
            Modifier.semantics(mergeDescendants = true) {
                heading()
                if (announced) liveRegion = LiveRegionMode.Polite
            }.testTag(EmptyStateTags.TEXT),
            horizontalAlignment = Alignment.CenterHorizontally,
            verticalArrangement = Arrangement.spacedBy(8.dp),
        ) {
            Icon(
                icon,
                contentDescription = null,
                tint = colors.textMuted,
                modifier = Modifier.padding(bottom = 4.dp).size(40.dp.scaledLikeText()),
            )
            Text(title, style = MaterialTheme.typography.titleMedium, color = colors.text, textAlign = TextAlign.Center)
            Text(body, style = MaterialTheme.typography.bodyMedium, color = colors.textMuted, textAlign = TextAlign.Center)
        }
        action?.invoke()
    }
}

/**
 * An [EmptyState] that takes a whole pane: centred in it while it fits, scrolled when it does not (twice the font size
 * on a phone in landscape). The scrolling also lets a pull to refresh around it start. [announced] as for [EmptyState].
 */
@Composable
fun EmptyPane(
    icon: ImageVector,
    title: String,
    body: String,
    modifier: Modifier = Modifier,
    announced: Boolean = false,
    action: (@Composable () -> Unit)? = null,
) {
    BoxWithConstraints(modifier.fillMaxSize()) {
        Column(
            Modifier.fillMaxWidth().verticalScroll(rememberScrollState()).heightIn(min = maxHeight),
            horizontalAlignment = Alignment.CenterHorizontally,
            verticalArrangement = Arrangement.Center,
        ) {
            EmptyState(icon, title, body, announced = announced, action = action)
        }
    }
}

/** Wide enough for the sentence to read in two or three lines, narrow enough that it never runs across a tablet. */
val EmptyStateMaxWidth = 400.dp
