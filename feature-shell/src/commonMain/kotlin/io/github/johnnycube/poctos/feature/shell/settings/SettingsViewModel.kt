package io.github.johnnycube.poctos.feature.shell.settings

import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import io.github.johnnycube.poctos.domain.model.Outcome
import io.github.johnnycube.poctos.domain.model.TalosFailure
import io.github.johnnycube.poctos.domain.usecase.settings.ChangeRowSize
import io.github.johnnycube.poctos.domain.usecase.settings.ObserveAppSettings
import io.github.johnnycube.poctos.navigation.Navigator
import io.github.johnnycube.poctos.navigation.Route
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.launch

/** The use cases of the app's settings, provided by the app graph; the navigator per call. */
class SettingsUseCases(val observeAppSettings: ObserveAppSettings, val changeRowSize: ChangeRowSize) {
    fun viewModel(
        navigator: Navigator,
        scope: CoroutineScope = CoroutineScope(SupervisorJob() + Dispatchers.Main.immediate),
    ): SettingsViewModel = SettingsViewModel(this, navigator, scope)
}

/**
 * The app's settings. The values live in the store, which the rows read too, so the screen keeps no copy: a rotation or a new
 * process shows what was stored. A choice is saved at once and needs no confirmation.
 */
class SettingsViewModel(
    private val useCases: SettingsUseCases,
    private val navigator: Navigator,
    scope: CoroutineScope,
) : ViewModel(scope) {
    private val notSaved = MutableStateFlow<TalosFailure?>(null)
    private val settings = useCases.observeAppSettings()

    val state: StateFlow<SettingsState> = combine(settings, notSaved) { settings, notSaved -> SettingsState(settings.rowSize, notSaved) }
        .stateIn(viewModelScope, SharingStarted.Eagerly, SettingsState(settings.value.rowSize))

    init {
        // The ViewModel outlives the screen; what a tap did not save does not, however the screen was left.
        viewModelScope.launch { navigator.stack.collect { if (it.top != Route.Settings) notSaved.value = null } }
    }

    fun onIntent(intent: SettingsIntent) {
        when (intent) {
            is SettingsIntent.SetRowSize -> viewModelScope.launch {
                notSaved.value = (useCases.changeRowSize(intent.size) as? Outcome.Failure)?.failure
            }
            SettingsIntent.Back -> if (!navigator.back()) navigator.navigate(Route.Home)
        }
    }
}
