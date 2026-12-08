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
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.launch

/** What the licence list shows. */
@Immutable
sealed interface LicencesState {
    data object Loading : LicencesState

    /** The index is not in the APK or is broken. A build check prevents it; the screen still does not crash. */
    data object Unavailable : LicencesState

    data class Ready(val sections: List<LicenceSection>) : LicencesState
}

sealed interface LicencesIntent {
    data class Open(val id: String) : LicencesIntent

    data object Back : LicencesIntent
}

/** The list of licences. Reads the index once; it holds nothing the user typed or any cluster data. */
class LicencesViewModel(
    private val catalogue: LicenceCatalogue,
    private val navigator: Navigator,
    scope: CoroutineScope = CoroutineScope(SupervisorJob() + Dispatchers.Main.immediate),
) : ViewModel(scope) {
    private val mutableState = MutableStateFlow<LicencesState>(LicencesState.Loading)
    val state: StateFlow<LicencesState> = mutableState.asStateFlow()

    init {
        viewModelScope.launch {
            mutableState.value = catalogue.entries()?.let { LicencesState.Ready(LicenceCatalogue.sections(it)) } ?: LicencesState.Unavailable
        }
    }

    fun onIntent(intent: LicencesIntent) {
        when (intent) {
            is LicencesIntent.Open -> navigator.drill(Route.LicenceText(intent.id))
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
        viewModelScope.launch {
            val entry = catalogue.entries()?.firstOrNull { it.id == entryId }
            mutableState.value = if (entry == null) LicenceTextState.Unknown else LicenceTextState.Ready(entry, catalogue.bodies(entry))
        }
    }

    fun onBack() {
        navigator.back()
    }
}
