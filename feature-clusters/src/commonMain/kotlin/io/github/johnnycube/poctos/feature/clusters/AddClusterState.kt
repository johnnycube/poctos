package io.github.johnnycube.poctos.feature.clusters

import androidx.compose.runtime.Immutable
import io.github.johnnycube.poctos.domain.model.ContextPreview
import io.github.johnnycube.poctos.domain.model.SecretValue
import io.github.johnnycube.poctos.domain.model.TalosFailure

/** The three steps of an import: hand over a talosconfig, choose contexts, review what they may do. */
enum class AddClusterStep { SOURCE, CONTEXTS, REVIEW }

/**
 * Everything the import screen draws. The preview holds the private keys of the talosconfig, so this state lives only
 * in the ViewModel's memory: nothing of it goes to saved state, and leaving the screen drops it. After process death the
 * import starts over, which is the price of never writing a key outside the vault.
 */
@Immutable
data class AddClusterState(
    val step: AddClusterStep = AddClusterStep.SOURCE,
    /** Reading the file or parsing the talosconfig. */
    val reading: Boolean = false,
    val importing: Boolean = false,
    /** Why the last talosconfig could not be read or imported. */
    val failure: TalosFailure? = null,
    /** The paste came back empty: the clipboard held no text. */
    val clipboardEmpty: Boolean = false,
    val contexts: List<ContextPreview> = emptyList(),
    /** Names of the chosen contexts, in the talosconfig's order. */
    val selected: Set<String> = emptySet(),
) {
    val chosen: List<ContextPreview> get() = contexts.filter { it.name in selected }

    /** The review warns when any chosen identity may do more than read. */
    val canContinue: Boolean get() = chosen.isNotEmpty() && chosen.all { it.importable }
}

sealed interface AddClusterIntent {
    /** The file picker or the clipboard produced text. Null: the user cancelled, or the clipboard was empty. */
    data class Loaded(val text: SecretValue?, val fromClipboard: Boolean = false) : AddClusterIntent

    /** The file could not be read (too large, gone, no permission). */
    data object LoadFailed : AddClusterIntent

    data class Toggle(val context: String) : AddClusterIntent

    data object Continue : AddClusterIntent

    data object Import : AddClusterIntent

    /** One step back inside the flow; from the first step, the shell's Back leaves the screen. */
    data object StepBack : AddClusterIntent

    data object StartOver : AddClusterIntent
}
