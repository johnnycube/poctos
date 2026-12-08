package io.github.johnnycube.poctos.feature.shell.licences

import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import io.github.johnnycube.poctos.navigation.Navigator
import io.github.johnnycube.poctos.navigation.Route
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch

/**
 * The list of the Licences screen. Which text is open is read from the drill stack, as the shell reads it to put the text
 * beside the list: a rotation, a new process and Back all follow the stack, and the list keeps no selection of its own.
 */
class LicencesViewModel(
    private val catalogue: LicenceCatalogue,
    private val navigator: Navigator,
    scope: CoroutineScope,
) : ViewModel(scope) {
    private val list = MutableStateFlow<LicenceList>(LicenceList.Loading)

    val state: StateFlow<LicencesState> = combine(list, navigator.stack) { list, stack ->
        LicencesState(list, (stack.top as? Route.LicenceText)?.entry)
    }.stateIn(scope, SharingStarted.WhileSubscribed(STOP_TIMEOUT_MILLIS), LicencesState())

    init {
        load()
    }

    fun onIntent(intent: LicencesIntent) {
        when (intent) {
            is LicencesIntent.Open -> open(intent.id)
            LicencesIntent.Back -> if (!navigator.back()) navigator.navigate(Route.Home)
            LicencesIntent.Retry -> load()
        }
    }

    /** A text open beside the list is replaced, so Back leaves the screen in one step per level and not per tap. */
    private fun open(id: String) {
        val top = navigator.stack.value.top
        val route = Route.LicenceText(id)
        if (top == route) return
        if (top is Route.LicenceText) navigator.replaceTop(route) else navigator.drill(route)
    }

    private fun load() {
        list.value = LicenceList.Loading
        viewModelScope.launch {
            list.value = catalogue.entries()?.let { LicenceList.Ready(LicenceCatalogue.sections(it)) } ?: LicenceList.Unavailable
        }
    }

    private companion object {
        const val STOP_TIMEOUT_MILLIS = 5_000L
    }
}

/** The texts of one entry, by the id of the route. Nothing is kept in saved state: the route is, and the texts are read again. */
class LicenceTextViewModel(
    private val id: String,
    private val catalogue: LicenceCatalogue,
    private val navigator: Navigator,
    scope: CoroutineScope,
) : ViewModel(scope) {
    private val mutableState = MutableStateFlow<LicenceTextState>(LicenceTextState.Loading)
    val state: StateFlow<LicenceTextState> = mutableState.asStateFlow()

    init {
        load()
    }

    fun onIntent(intent: LicenceTextIntent) {
        when (intent) {
            LicenceTextIntent.Back -> if (!navigator.back()) navigator.navigate(Route.Licences)
            LicenceTextIntent.Retry -> load()
        }
    }

    private fun load() {
        mutableState.update { LicenceTextState.Loading }
        viewModelScope.launch {
            val entries = catalogue.entries()
            val entry = entries?.firstOrNull { it.id == id }
            mutableState.value = when {
                entries == null -> LicenceTextState.Unavailable
                entry == null -> LicenceTextState.Unknown
                else -> LicenceTextState.Ready(entry, catalogue.bodies(entry))
            }
        }
    }
}
