package io.github.johnnycube.poctos.feature.machines

import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.testTag
import io.github.johnnycube.poctos.feature.machines.resources.Res
import io.github.johnnycube.poctos.feature.machines.resources.members_none_open
import io.github.johnnycube.poctos.feature.machines.resources.members_none_open_title
import io.github.johnnycube.poctos.feature.machines.resources.members_nothing_to_open_empty
import io.github.johnnycube.poctos.feature.machines.resources.members_nothing_to_open_failed
import io.github.johnnycube.poctos.feature.machines.resources.members_nothing_to_open_title
import io.github.johnnycube.poctos.ui.empty.EmptyPane
import io.github.johnnycube.poctos.ui.icons.PoctosIcons
import org.jetbrains.compose.resources.stringResource

object MachinePlaceholderTags {
    const val ROOT = "machine-placeholder"
}

/**
 * The pane beside the member list while no machine is open, on medium and expanded windows (Q117), as pock8s's list
 * keeps its detail pane. It says what opens there, and while the list has no machine to choose, why not: the list's
 * own message beside it has the details. It never shows a machine of its own.
 */
@Composable
fun MachinePlaceholder(state: MembersState, modifier: Modifier = Modifier) {
    val nothingToOpen = !state.loading && state.rows.isEmpty()
    EmptyPane(
        icon = PoctosIcons.Node,
        title = stringResource(if (nothingToOpen) Res.string.members_nothing_to_open_title else Res.string.members_none_open_title),
        body = stringResource(
            when {
                !nothingToOpen -> Res.string.members_none_open
                state.failure != null -> Res.string.members_nothing_to_open_failed
                else -> Res.string.members_nothing_to_open_empty
            },
        ),
        modifier = modifier.testTag(MachinePlaceholderTags.ROOT),
    )
}
