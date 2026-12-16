package io.github.johnnycube.poctos.ui.testing

import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.State
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.neverEqualPolicy
import androidx.compose.runtime.referentialEqualityPolicy
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.LocalSaveableStateRegistry
import androidx.compose.runtime.saveable.SaveableStateRegistry
import androidx.compose.runtime.setValue
import androidx.compose.runtime.snapshots.SnapshotMutableState
import androidx.compose.runtime.structuralEqualityPolicy
import androidx.compose.ui.test.ComposeUiTest
import androidx.compose.ui.test.ExperimentalTestApi
import java.io.Serializable

/**
 * Emulates what rotation, resizing and split screen do to a composition: save every `rememberSaveable`, dispose the
 * content, compose it again from the saved values. The skiko `StateRestorationTester` of Compose Multiplatform 1.13
 * throws `NotImplementedError` on save, so desktop tests use this instead.
 *
 * Only values Android could put in a `Bundle` are accepted (primitives, strings, enums and other `Serializable`
 * values, lists of those). A value that would crash a real Activity on rotation fails here as well.
 */
@OptIn(ExperimentalTestApi::class)
class RecreationTester(private val test: ComposeUiTest) {
    private var shown by mutableStateOf(true)
    private var saved: Map<String, List<Any?>>? = null
    private var registry: SaveableStateRegistry? = null
    private val builtInPolicies = listOf(structuralEqualityPolicy<Any?>(), referentialEqualityPolicy(), neverEqualPolicy())

    fun setContent(content: @Composable () -> Unit) {
        test.setContent {
            if (shown) {
                val current = remember { SaveableStateRegistry(saved, ::canBeSaved) }
                registry = current
                CompositionLocalProvider(LocalSaveableStateRegistry provides current) { content() }
            }
        }
    }

    /** What would be written to the saved state now, as text: for a test that says what must never be in it. */
    fun savedText(): String = test.runOnIdle { text(checkNotNull(registry) { "setContent first" }.performSave()) }

    private fun text(value: Any?): String = when (value) {
        is Map<*, *> -> value.entries.joinToString { "${it.key}=${text(it.value)}" }
        is Iterable<*> -> value.joinToString(prefix = "[", postfix = "]") { text(it) }
        is State<*> -> text(value.value)
        else -> value.toString()
    }

    /**
     * Saves, disposes and recomposes the content. Returns after the new composition is idle. [between] changes what the new
     * window finds, after everything was saved.
     */
    fun recreate(between: () -> Unit = {}) {
        test.runOnIdle {
            saved = checkNotNull(registry) { "setContent first" }.performSave()
            shown = false
        }
        test.waitForIdle()
        test.runOnIdle {
            between()
            shown = true
        }
        test.waitForIdle()
    }

    private fun canBeSaved(value: Any): Boolean = when (value) {
        // Android saves a snapshot state by its value, as long as its policy is one of the built-in ones.
        is SnapshotMutableState<*> -> value.policy in builtInPolicies && value.value.let { it == null || canBeSaved(it) }
        is List<*> -> value.all { it == null || canBeSaved(it) }
        else -> value is Serializable
    }
}
