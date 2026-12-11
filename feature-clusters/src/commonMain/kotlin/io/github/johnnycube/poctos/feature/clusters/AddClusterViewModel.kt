package io.github.johnnycube.poctos.feature.clusters

import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import io.github.johnnycube.poctos.domain.model.Outcome
import io.github.johnnycube.poctos.domain.model.TalosFailure
import io.github.johnnycube.poctos.domain.model.TalosconfigText
import io.github.johnnycube.poctos.domain.model.VaultState
import io.github.johnnycube.poctos.domain.usecase.cluster.ImportClusters
import io.github.johnnycube.poctos.domain.usecase.cluster.ObserveVaultState
import io.github.johnnycube.poctos.domain.usecase.cluster.PreviewTalosconfig
import io.github.johnnycube.poctos.domain.usecase.lock.WhileUnlocked
import io.github.johnnycube.poctos.navigation.Navigator
import io.github.johnnycube.poctos.navigation.Route
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch

/**
 * The import of a talosconfig. The text is read once and dropped; the preview with the keys stays in memory until the
 * import, never in a SavedStateHandle. The ViewModel outlives its screen (it belongs to the activity, so a rotation or
 * a trip to the file picker keeps the flow), so it forgets the preview by itself when the app locks or the import
 * leaves the navigation stack: no private key waits in memory for a screen that is gone. A talosconfig that arrives
 * while the app is locked (the file picker can answer behind the lock) is read only through [WhileUnlocked], so it is
 * dropped; a lock also cancels a read that is still running.
 *
 * A scanned talosconfig takes exactly the path of a file: the same reader, contexts, role advice and review. The scanner
 * hands its text over only while the app is unlocked, as the file picker does, and this read runs in [WhileUnlocked]
 * too. What differs is said, never quoted: a scan that gives no talosconfig sets a [ScanNotice], and a scan that does
 * reminds the user to close the QR code.
 *
 * One context is preselected: the talosconfig's current context when it can be imported, else the only importable
 * one. A single imported cluster opens straight to its machines; several go to Home.
 */
class AddClusterViewModel(
    private val preview: PreviewTalosconfig,
    private val importClusters: ImportClusters,
    observeVaultState: ObserveVaultState,
    private val whileUnlocked: WhileUnlocked,
    private val navigator: Navigator,
    scope: CoroutineScope = CoroutineScope(SupervisorJob() + Dispatchers.Main.immediate),
) : ViewModel(scope) {
    private val mutableState = MutableStateFlow(AddClusterState())
    val state: StateFlow<AddClusterState> = mutableState.asStateFlow()
    private var work: Job? = null

    init {
        val locked = observeVaultState().map { it == VaultState.Locked }
        val onStack = navigator.stack.map { Route.AddCluster in it.routes }
        viewModelScope.launch {
            combine(locked, onStack) { isLocked, isOnStack -> isLocked || !isOnStack }
                .distinctUntilChanged()
                .collect { gone -> if (gone) forget() }
        }
    }

    fun onIntent(intent: AddClusterIntent) {
        when (intent) {
            is AddClusterIntent.Loaded -> load(intent)
            AddClusterIntent.LoadFailed -> mutableState.update {
                it.copy(reading = false, scanNotice = null, failure = TalosFailure.InvalidTalosconfig(UNREADABLE))
            }
            is AddClusterIntent.ScanRefused -> mutableState.update {
                it.copy(reading = false, failure = null, clipboardEmpty = false, scanNotice = intent.notice)
            }
            AddClusterIntent.CameraAllowed -> mutableState.update {
                if (it.scanNotice == ScanNotice.CAMERA_DENIED || it.scanNotice == ScanNotice.CAMERA_SETTINGS) it.copy(scanNotice = null) else it
            }
            is AddClusterIntent.Toggle -> mutableState.update { state ->
                val context = state.contexts.firstOrNull { it.name == intent.context }
                if (context == null || !context.importable) {
                    state
                } else {
                    state.copy(
                        selected = if (intent.context in state.selected) {
                            state.selected - intent.context
                        } else {
                            state.selected + intent.context
                        },
                    )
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
            AddClusterIntent.StartOver -> forget()
        }
    }

    /** What the shell's Back does here: one step back while the flow has one. */
    val consumesBack: Boolean get() = mutableState.value.step != AddClusterStep.SOURCE

    private fun load(intent: AddClusterIntent.Loaded) {
        val text = intent.text
        val scan = intent.source == ImportSource.QR
        if (text == null || text.isEmpty) {
            mutableState.update {
                it.copy(reading = false, clipboardEmpty = intent.source == ImportSource.CLIPBOARD, failure = null, scanNotice = null)
            }
            return
        }
        work = viewModelScope.launch {
            whileUnlocked {
                mutableState.update { it.copy(reading = true, failure = null, clipboardEmpty = false, scanNotice = null) }
                when (val read = preview(TalosconfigText(text))) {
                    // The reader's message may quote the text; a QR code that is no talosconfig gets its own reason instead.
                    is Outcome.Failure -> mutableState.update {
                        if (scan && read.failure is TalosFailure.InvalidTalosconfig) {
                            it.copy(reading = false, scanNotice = ScanNotice.NOT_A_TALOSCONFIG)
                        } else {
                            it.copy(reading = false, failure = read.failure)
                        }
                    }
                    is Outcome.Success -> {
                        val contexts = read.value.contexts
                        val importable = contexts.filter { it.importable }
                        val preselected = importable.firstOrNull { it.name == read.value.currentContext } ?: importable.singleOrNull()
                        mutableState.value = AddClusterState(
                            step = AddClusterStep.CONTEXTS,
                            contexts = contexts,
                            selected = setOfNotNull(preselected?.name),
                            scanned = scan,
                        )
                    }
                }
            }
        }
    }

    /** Drops the contexts with their keys, and a read still running, so its result cannot bring them back. */
    private fun forget() {
        work?.cancel()
        work = null
        mutableState.value = AddClusterState()
    }

    private fun import() {
        val state = mutableState.value
        if (state.importing || !state.canContinue) return
        mutableState.update { it.copy(importing = true, failure = null) }
        work = viewModelScope.launch {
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

private const val UNREADABLE = "the text cannot be read, or it is larger than a talosconfig can be"
