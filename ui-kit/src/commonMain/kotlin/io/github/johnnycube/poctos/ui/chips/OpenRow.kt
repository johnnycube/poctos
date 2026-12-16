package io.github.johnnycube.poctos.ui.chips

import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.semantics.stateDescription
import io.github.johnnycube.poctos.ui.resources.Res
import io.github.johnnycube.poctos.ui.resources.row_open
import org.jetbrains.compose.resources.stringResource

/**
 * On a row that opens something beside its list: while that is [open], a screen reader says so after the row's name.
 * Not the `selected` semantics, which Android reads on a button as a switch: "not selected, double-tap to toggle" on
 * every row of every list. A row that is not open says nothing about it.
 */
@Composable
fun Modifier.opensBeside(open: Boolean): Modifier {
    if (!open) return this
    val state = stringResource(Res.string.row_open)
    return semantics { stateDescription = state }
}
