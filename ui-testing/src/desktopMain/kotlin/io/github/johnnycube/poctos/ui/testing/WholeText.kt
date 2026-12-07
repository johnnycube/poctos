package io.github.johnnycube.poctos.ui.testing

import androidx.compose.ui.semantics.SemanticsProperties
import androidx.compose.ui.semantics.getOrNull
import androidx.compose.ui.test.SemanticsMatcher
import androidx.compose.ui.test.SemanticsNodeInteractionsProvider
import io.github.johnnycube.poctos.ui.text.UntrustedTextCut
import kotlin.test.fail

/**
 * Fails unless every one of [texts] is drawn by an `UntrustedText` that its line limit does not cut: the whole name is
 * on screen, wrapped if need be. A text that is not found fails too, so a renamed sample cannot pass by accident.
 */
fun SemanticsNodeInteractionsProvider.assertWhole(vararg texts: String) = assertWhole(texts.toList()) { shown, text -> shown == text }

/** As [assertWhole], for texts made by the app around a value, found by a part of them. */
fun SemanticsNodeInteractionsProvider.assertWholeContaining(vararg parts: String) =
    assertWhole(parts.toList()) { shown, part -> part in shown }

private fun SemanticsNodeInteractionsProvider.assertWhole(texts: List<String>, matches: (String, String) -> Boolean) {
    val drawn = onAllNodes(SemanticsMatcher.keyIsDefined(UntrustedTextCut), useUnmergedTree = true).fetchSemanticsNodes()
        .map { node -> node.config.getOrNull(SemanticsProperties.Text).orEmpty().joinToString("") to node.config[UntrustedTextCut] }
    val problems = texts.mapNotNull { text ->
        val found = drawn.filter { (shown, _) -> matches(shown, text) }
        when {
            found.isEmpty() -> "  \"$text\" is not drawn by an UntrustedText"
            found.any { (_, cut) -> cut } -> "  \"$text\" is cut off"
            else -> null
        }
    }
    if (problems.isNotEmpty()) fail("Texts that must be whole:\n" + problems.joinToString("\n"))
}
