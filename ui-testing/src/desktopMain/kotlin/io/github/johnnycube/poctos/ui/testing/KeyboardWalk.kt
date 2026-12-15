package io.github.johnnycube.poctos.ui.testing

import androidx.compose.ui.input.key.Key
import androidx.compose.ui.semantics.SemanticsNode
import androidx.compose.ui.semantics.SemanticsProperties
import androidx.compose.ui.semantics.getOrNull
import androidx.compose.ui.test.ComposeUiTest
import androidx.compose.ui.test.ExperimentalTestApi
import androidx.compose.ui.test.SemanticsMatcher
import androidx.compose.ui.test.onRoot
import androidx.compose.ui.test.performKeyInput
import androidx.compose.ui.test.pressKey
import androidx.compose.ui.test.withKeyDown

/** Presses one key as a keyboard does, and waits for what it did. */
@OptIn(ExperimentalTestApi::class)
fun ComposeUiTest.press(key: Key, ctrl: Boolean = false, shift: Boolean = false) {
    onRoot().performKeyInput {
        when {
            ctrl -> withKeyDown(Key.CtrlLeft) { pressKey(key) }
            shift -> withKeyDown(Key.ShiftLeft) { pressKey(key) }
            else -> pressKey(key)
        }
    }
    waitForIdle()
}

/**
 * The control that has the keyboard focus: its test tag, or else what it says. Null while the focus is on nothing that
 * is a control: the start of a pane, or a list that is only read.
 */
@OptIn(ExperimentalTestApi::class)
fun ComposeUiTest.focusedControl(): String? = focusedNode()?.name()

@OptIn(ExperimentalTestApi::class)
private fun ComposeUiTest.focusedNode(): SemanticsNode? =
    onAllNodes(SemanticsMatcher.expectValue(SemanticsProperties.Focused, true)).fetchSemanticsNodes().lastOrNull()

/** A link inside a text has no name of its own: it is called after the row it stands in. */
private fun SemanticsNode.name(): String = config.getOrNull(SemanticsProperties.TestTag)
    ?: config.getOrNull(SemanticsProperties.ContentDescription)?.joinToString()
    ?: config.getOrNull(SemanticsProperties.Text)?.joinToString { it.text }
    ?: generateSequence(parent) { it.parent }.firstNotNullOfOrNull { it.config.getOrNull(SemanticsProperties.TestTag) }
    ?: NAMELESS

/**
 * Every control that Tab reaches, in the order it reaches them, from where the focus is until it comes round to one again
 * ([back]: with Shift, the other way). Compared with the controls of a screen in reading order it shows one that is out of
 * reach, one in the wrong place, and a place that Tab cannot leave, where the walk ends early.
 */
@OptIn(ExperimentalTestApi::class)
fun ComposeUiTest.walkByTab(back: Boolean = false, max: Int = 80): List<String> {
    val seen = mutableListOf<String>()
    val nodes = mutableSetOf<Int>()
    var silent = 0
    repeat(max) {
        press(Key.Tab, shift = back)
        val at = focusedNode()
        if (at == null) {
            silent++
            check(silent < MAX_SILENT) { "the focus is lost after $seen" }
        } else {
            silent = 0
            if (!nodes.add(at.id)) return seen
            seen += at.name()
        }
    }
    error("no end after $max presses: $seen")
}

/** What [walkByTab] calls a control without a tag or a word, such as text that can be selected. */
const val NAMELESS: String = "nameless"

private const val MAX_SILENT = 3
