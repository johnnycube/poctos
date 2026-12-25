package io.github.johnnycube.poctos.ui.input

import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.size
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.dp

/**
 * The name of a field that shows no label, for the slot of its suffix: a screen reader says it beside the typed [text]. The
 * placeholder names the empty field and goes with the first letter; a description of the field itself would be read in
 * place of what is typed.
 */
fun fieldName(name: String, text: String): @Composable () -> Unit = {
    if (text.isNotEmpty()) Spacer(Modifier.size(1.dp).semantics { contentDescription = name })
}
