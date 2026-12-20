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
import kotlinx.coroutines.CancellationException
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
 * leaves the navigation stack: no private key waits in memory for a screen that is gone.
 *
 * The file picker and the scanner are the platform's ([TalosconfigPickers]), one at a time ([SingleFlight]): a double
 * tap opens one picker. A pick waits across a lock, since the picker is another app behind which poctos may lock: the
 * pickers read the file only after the unlock and drop it when the app locks before the read ends, and what they hand
 * back reaches this state only through [WhileUnlocked], a second gate. A lock while the file is read says so after the
 * unlock ([FileNotice.INTERRUPTED]); leaving the import ends a pick or scan that still runs.
 *
 * An import that the lock cuts short says after the unlock which contexts are clusters now and which are not ([ImportCut]),
 * by name: until the next source, the next lock or the way out.
 *
 * A scanned talosconfig takes exactly the path of a file: the same reader, contexts, role advice and review. What
 * differs is said, never quoted: a scan that gives no talosconfig sets a [ScanNotice], and a scan that does reminds the
 * user to close the QR code.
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
    private val pickers: TalosconfigPickers = TalosconfigPickers.Unavailable,
    scope: CoroutineScope = CoroutineScope(SupervisorJob() + Dispatchers.Main.immediate),
) : ViewModel(scope) {
    private val mutableState = MutableStateFlow(AddClusterState())
    val state: StateFlow<AddClusterState> = mutableState.asStateFlow()
    private var work: Job? = null
    private val sources = SingleFlight()

    /** The import that runs, or that a lock cut off and whose last context is still being stored. */
    private var importRun: ImportRun? = null

    /** The app was unlocked since [AddClusterState.importCut] was set, so it was there to read: the next lock takes it away. */
    private var importCutShown = false

    /** What this ViewModel heard last: the app locked, the import left, or neither. */
    private var gone: Gone? = null

    init {
        val locked = observeVaultState().map { it == VaultState.Locked }
        val onStack = navigator.stack.map { Route.AddCluster in it.routes }
        viewModelScope.launch {
            combine(locked, onStack) { isLocked, isOnStack ->
                when {
                    !isOnStack -> Gone.LEFT
                    isLocked -> Gone.LOCKED
                    else -> null
                }
            }
                .distinctUntilChanged()
                .collect { now ->
                    gone = now
                    when (now) {
                        // A pick still waiting has no screen any more: end it, and the read it would start.
                        Gone.LEFT -> {
                            sources.cancel()
                            startOver()
                        }
                        // A pick waits across a lock: the picker's answer is read after the unlock.
                        Gone.LOCKED -> {
                            val before = mutableState.value
                            // Cut off by this very lock, and said already: the vault can close before this hears of it.
                            val cut = before.importCut.takeUnless { importCutShown }
                            forget()
                            val interruptedRead = if (before.readingFile) FileNotice.INTERRUPTED else null
                            mutableState.update { it.copy(fileNotice = interruptedRead, importCut = it.importCut ?: cut) }
                        }
                        null -> importCutShown = true
                    }
                }
        }
    }

    private enum class Gone { LOCKED, LEFT }

    fun onIntent(intent: AddClusterIntent) {
        when (intent) {
            AddClusterIntent.OpenFile -> open(ImportSource.FILE)
            AddClusterIntent.ScanQr -> open(ImportSource.QR)
            AddClusterIntent.OpenCameraSettings -> viewModelScope.launch {
                if (pickers.openCameraSettings()) onIntent(AddClusterIntent.CameraAllowed)
            }
            is AddClusterIntent.Loaded -> load(intent)
            AddClusterIntent.LoadFailed -> mutableState.update {
                it.copy(reading = false, readingFile = false, scanNotice = null, failure = TalosFailure.InvalidTalosconfig(UNREADABLE))
            }
            AddClusterIntent.LoadTimedOut -> mutableState.update {
                it.copy(reading = false, readingFile = false, failure = null, scanNotice = null, fileNotice = FileNotice.TIMED_OUT)
            }
            AddClusterIntent.LoadBusy -> mutableState.update {
                it.copy(reading = false, readingFile = false, failure = null, scanNotice = null, fileNotice = FileNotice.BUSY)
            }
            is AddClusterIntent.ScanRefused -> mutableState.update {
                it.copy(reading = false, readingFile = false, failure = null, clipboardEmpty = false, scanNotice = intent.notice)
            }
            AddClusterIntent.CameraAllowed -> mutableState.update {
                if (it.scanNotice == ScanNotice.CAMERA_DENIED ||
                    it.scanNotice == ScanNotice.CAMERA_SETTINGS
                ) {
                    it.copy(scanNotice = null)
                } else {
                    it
                }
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
            AddClusterIntent.StartOver -> startOver()
        }
    }

    /** What the shell's Back does here: one step back while the flow has one. */
    val consumesBack: Boolean get() = mutableState.value.step != AddClusterStep.SOURCE

    /**
     * Opens the picker or the scanner, unless one is open already. What it hands back reaches the state only while the
     * app is unlocked; a pick the lock cut off says nothing here, and the lock's [forget] says it after the unlock.
     */
    private fun open(source: ImportSource) {
        if (mutableState.value.reading) return
        sources.start(viewModelScope) {
            mutableState.update { it.copy(fileNotice = null, importCut = null) }
            val result = when (source) {
                ImportSource.FILE -> pickers.pickFile(reading = ::readingFile)
                else -> pickers.scanQr()
            }
            if (result != SourceResult.Dropped) whileUnlocked { received(result, source) }
        }
    }

    /** The provider delivers the picked file, after the unlock: "Reading", and the buttons wait. */
    private fun readingFile() = mutableState.update {
        it.copy(reading = true, readingFile = true, failure = null, clipboardEmpty = false, scanNotice = null, fileNotice = null)
    }

    private fun received(result: SourceResult, source: ImportSource) {
        when (result) {
            is SourceResult.Text -> load(AddClusterIntent.Loaded(result.text, source))
            SourceResult.Nothing -> load(AddClusterIntent.Loaded(null, source))
            SourceResult.Unreadable -> onIntent(AddClusterIntent.LoadFailed)
            SourceResult.TimedOut -> onIntent(AddClusterIntent.LoadTimedOut)
            SourceResult.Busy -> onIntent(AddClusterIntent.LoadBusy)
            is SourceResult.Refused -> onIntent(AddClusterIntent.ScanRefused(result.notice))
            SourceResult.Dropped -> Unit
        }
    }

    private fun load(intent: AddClusterIntent.Loaded) {
        val text = intent.text
        val scan = intent.source == ImportSource.QR
        if (text == null || text.isEmpty) {
            mutableState.update {
                it.copy(
                    reading = false,
                    readingFile = false,
                    clipboardEmpty = intent.source == ImportSource.CLIPBOARD,
                    failure = null,
                    scanNotice = null,
                    importCut = null,
                )
            }
            return
        }
        // The file is in: a lock from now on drops the preview, not a read.
        mutableState.update { it.copy(readingFile = false) }
        work = viewModelScope.launch {
            whileUnlocked {
                mutableState.update { it.copy(reading = true, failure = null, clipboardEmpty = false, scanNotice = null, importCut = null) }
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

    /**
     * Drops the contexts with their keys, and a read or an import still running, so its result cannot bring them back. The
     * context that is being stored is stored whole; the ones after it are not started.
     */
    private fun forget() {
        work?.cancel()
        work = null
        mutableState.value = AddClusterState()
    }

    /** [forget] by the user's will, on the way out or with Start over: an import it ends has nothing to say. */
    private fun startOver() {
        importRun = null
        forget()
    }

    private class ImportRun(val names: List<String>) {
        val stored = mutableListOf<String>()
    }

    private fun import() {
        val state = mutableState.value
        if (state.importing || !state.canContinue) return
        val run = ImportRun(state.chosen.map { it.name })
        importRun = run
        mutableState.update { it.copy(importing = true, failure = null) }
        work = viewModelScope.launch {
            // detekt: the cancellation goes on, once the screen says what was stored.
            @Suppress("SuspendFunSwallowedCancellation")
            val result = try {
                importClusters(state.chosen, onStored = { run.stored += it })
            } catch (e: CancellationException) {
                cutShort(run)
                throw e
            }
            when {
                // The lock's own answer to a context that came after it.
                result is Outcome.Failure && result.failure == TalosFailure.VaultLocked -> cutShort(run)
                result is Outcome.Failure -> mutableState.update { it.copy(importing = false, failure = result.failure) }
                result is Outcome.Success -> {
                    // Drop the keys before leaving: the vault holds them now.
                    mutableState.value = AddClusterState()
                    val only = result.value.singleOrNull()
                    if (only != null) navigator.navigate(Route.Members(only)) else navigator.navigate(Route.Home)
                }
            }
        }
    }

    /**
     * A lock ended [run]. Called once the context it was storing is done, so the names are final; that can be after the
     * lock, whose screen shows nothing of this. Only an import nobody left meanwhile.
     */
    private fun cutShort(run: ImportRun) {
        if (importRun !== run) return
        importRun = null
        // Still importing, so the lock that cut it off was not heard yet; else this can come after the unlock already.
        importCutShown = !mutableState.value.importing && gone == null
        val cut = ImportCut(run.stored.toList(), run.names - run.stored.toSet())
        mutableState.update {
            when {
                it.importing -> AddClusterState(importCut = cut)
                // Back on the first step after the unlock; a talosconfig the user has opened since is not disturbed.
                it.step == AddClusterStep.SOURCE && !it.reading -> it.copy(importCut = cut)
                else -> it
            }
        }
    }
}

private const val UNREADABLE = "the text cannot be read, or it is larger than a talosconfig can be"
