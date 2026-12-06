package io.github.johnnycube.poctos.feature.clusters

import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import io.github.johnnycube.poctos.domain.model.Outcome
import io.github.johnnycube.poctos.domain.model.TalosFailure
import io.github.johnnycube.poctos.domain.model.TalosconfigText
import io.github.johnnycube.poctos.domain.usecase.cluster.ImportClusters
import io.github.johnnycube.poctos.domain.usecase.cluster.PreviewTalosconfig
import io.github.johnnycube.poctos.navigation.Navigator
import io.github.johnnycube.poctos.navigation.Route
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch

/**
 * The import of a talosconfig. The text is read once and dropped; the preview with the keys stays in memory until the
 * import or until the screen goes away, never in a SavedStateHandle.
 *
 * One context is preselected: the talosconfig's current context when it can be imported, else the only importable
 * one. A single imported cluster opens straight to its machines; several go to Home.
 */
class AddClusterViewModel(
    private val preview: PreviewTalosconfig,
    private val importClusters: ImportClusters,
    private val navigator: Navigator,
    scope: CoroutineScope = CoroutineScope(SupervisorJob() + Dispatchers.Main.immediate),
) : ViewModel(scope) {
    private val mutableState = MutableStateFlow(AddClusterState())
    val state: StateFlow<AddClusterState> = mutableState.asStateFlow()

    fun onIntent(intent: AddClusterIntent) {
        when (intent) {
            is AddClusterIntent.Loaded -> load(intent)
            AddClusterIntent.LoadFailed -> mutableState.update {
                it.copy(reading = false, failure = TalosFailure.InvalidTalosconfig("the file cannot be read"))
            }
            is AddClusterIntent.Toggle -> mutableState.update { state ->
                val context = state.contexts.firstOrNull { it.name == intent.context }
                if (context == null || !context.importable) {
                    state
                } else {
                    state.copy(selected = if (intent.context in state.selected) state.selected - intent.context else state.selected + intent.context)
                }
            }
            AddClusterIntent.Continue -> mutableState.update { if (it.canContinue) it.copy(step = AddClusterStep.REVIEW) else it }
            AddClusterIntent.Import -> import()
            AddClusterIntent.StepBack -> mutableState.update {
                when (it.step) {
                    AddClusterStep.REVIEW -> it.copy(step = AddClusterStep.CONTEXTS, failure = null)
                    else -> AddClusterState()
                }
            }
            AddClusterIntent.StartOver -> mutableState.value = AddClusterState()
        }
    }

    /** What the shell's Back does here: one step back while the flow has one. */
    val consumesBack: Boolean get() = mutableState.value.step != AddClusterStep.SOURCE

    private fun load(intent: AddClusterIntent.Loaded) {
        val text = intent.text
        if (text == null || text.isEmpty) {
            mutableState.update { it.copy(reading = false, clipboardEmpty = intent.fromClipboard, failure = null) }
            return
        }
        mutableState.update { it.copy(reading = true, failure = null, clipboardEmpty = false) }
        viewModelScope.launch {
            when (val read = preview(TalosconfigText(text))) {
                is Outcome.Failure -> mutableState.update { it.copy(reading = false, failure = read.failure) }
                is Outcome.Success -> {
                    val contexts = read.value.contexts
                    val importable = contexts.filter { it.importable }
                    val preselected = importable.firstOrNull { it.name == read.value.currentContext } ?: importable.singleOrNull()
                    mutableState.value = AddClusterState(
                        step = AddClusterStep.CONTEXTS,
                        contexts = contexts,
                        selected = setOfNotNull(preselected?.name),
                    )
                }
            }
        }
    }

    private fun import() {
        val state = mutableState.value
        if (state.importing || !state.canContinue) return
        mutableState.update { it.copy(importing = true, failure = null) }
        viewModelScope.launch {
            when (val result = importClusters(state.chosen)) {
                is Outcome.Failure -> mutableState.update { it.copy(importing = false, failure = result.failure) }
                is Outcome.Success -> {
                    // Drop the keys before leaving: the vault holds them now.
                    mutableState.value = AddClusterState()
                    val only = result.value.singleOrNull()
                    if (only != null) navigator.navigate(Route.Members(only)) else navigator.navigate(Route.Home)
                }
            }
        }
    }
}
