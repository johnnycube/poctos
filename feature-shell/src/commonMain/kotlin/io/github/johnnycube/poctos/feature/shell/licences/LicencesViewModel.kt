package io.github.johnnycube.poctos.feature.shell.licences

import androidx.compose.runtime.Immutable
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import io.github.johnnycube.poctos.navigation.Navigator
import io.github.johnnycube.poctos.navigation.Route
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.launch

/** What the licence list shows. */
@Immutable
sealed interface LicencesState {
    data object Loading : LicencesState

    /** The index is not in the APK or is broken. A build check prevents it; the screen still does not crash. */
    data object Unavailable : LicencesState

    /** [selected] is the id of the entry whose text is beside the list (expanded windows), else null. */
    data class Ready(val sections: List<LicenceSection>, val selected: String? = null) : LicencesState
}

sealed interface LicencesIntent {
    /** A row. Beside a text, it replaces that text, so Back still returns to the list. */
    data class Open(val id: String) : LicencesIntent

    /** Reads the index again after it could not be read. */
    data object Retry : LicencesIntent

    data object Back : LicencesIntent
}

/** The list of licences. Reads the index; it holds nothing the user typed or any cluster data. */
class LicencesViewModel(
    private val catalogue: LicenceCatalogue,
    private val navigator: Navigator,
    scope: CoroutineScope = CoroutineScope(SupervisorJob() + Dispatchers.Main.immediate),
) : ViewModel(scope) {
    /** Null while loading, an empty list when the index could not be read. */
    private val loaded = MutableStateFlow<List<LicenceSection>?>(null)
    private val failed = MutableStateFlow(false)

    val state: StateFlow<LicencesState> = combine(loaded, failed, navigator.stack) { sections, failure, stack ->
        when {
            failure -> LicencesState.Unavailable
            sections == null -> LicencesState.Loading
            else -> LicencesState.Ready(sections, (stack.top as? Route.LicenceText)?.entry)
        }
    }.stateIn(viewModelScope, SharingStarted.Eagerly, LicencesState.Loading)

    init {
        load()
    }

    private fun load() {
        failed.value = false
        loaded.value = null
        viewModelScope.launch {
            val entries = catalogue.entries()
            if (entries == null) failed.value = true else loaded.value = LicenceCatalogue.sections(entries)
        }
    }

    fun onIntent(intent: LicencesIntent) {
        when (intent) {
            is LicencesIntent.Open -> {
                val route = Route.LicenceText(intent.id)
                if (navigator.stack.value.top is Route.LicenceText) navigator.replaceTop(route) else navigator.drill(route)
            }
            LicencesIntent.Retry -> load()
            LicencesIntent.Back -> navigator.back()
        }
    }
}

/** What the text screen of one entry shows. */
@Immutable
sealed interface LicenceTextState {
    data object Loading : LicenceTextState

    /** The id is not in the index, for example from a saved stack of another version. */
    data object Unknown : LicenceTextState

    /** The index could not be read. */
    data object Unavailable : LicenceTextState

    data class Ready(val entry: LicenceEntry, val bodies: List<LicenceBody>) : LicenceTextState
}

/** The texts of one entry, read whole from the APK. [entryId] is the id of the route, looked up in the index. */
class LicenceTextViewModel(
    private val entryId: String,
    private val catalogue: LicenceCatalogue,
    private val navigator: Navigator,
    scope: CoroutineScope = CoroutineScope(SupervisorJob() + Dispatchers.Main.immediate),
) : ViewModel(scope) {
    private val mutableState = MutableStateFlow<LicenceTextState>(LicenceTextState.Loading)
    val state: StateFlow<LicenceTextState> = mutableState.asStateFlow()

    init {
        load()
    }

    private fun load() {
        mutableState.value = LicenceTextState.Loading
        viewModelScope.launch {
            val entries = catalogue.entries()
            val entry = entries?.firstOrNull { it.id == entryId }
            mutableState.value = when {
                entries == null -> LicenceTextState.Unavailable
                entry == null -> LicenceTextState.Unknown
                else -> LicenceTextState.Ready(entry, catalogue.bodies(entry))
            }
        }
    }

    fun onRetry() = load()

    fun onBack() {
        navigator.back()
    }
}
