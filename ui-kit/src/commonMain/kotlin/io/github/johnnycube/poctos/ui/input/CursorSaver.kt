package io.github.johnnycube.poctos.ui.input

import androidx.compose.runtime.saveable.Saver
import androidx.compose.runtime.saveable.listSaver
import androidx.compose.ui.text.TextRange
import androidx.compose.ui.text.input.TextFieldValue

/**
 * For a field whose text somebody else keeps: saves where the cursor stands and no text, so the next letter goes there after a
 * turn too. [text] is what the field starts with in the new window.
 */
fun cursorSaver(text: String): Saver<TextFieldValue, Any> = listSaver(
    save = { listOf(it.selection.start, it.selection.end) },
    restore = { (start, end) -> TextFieldValue(text, TextRange(start, end)) },
)

/** A field that starts with [text] and the cursor behind it. */
fun cursorAtEnd(text: String): TextFieldValue = TextFieldValue(text, TextRange(text.length))
