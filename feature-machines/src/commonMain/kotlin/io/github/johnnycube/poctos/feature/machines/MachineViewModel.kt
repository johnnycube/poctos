package io.github.johnnycube.poctos.feature.machines

import androidx.compose.runtime.Immutable
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import io.github.johnnycube.poctos.domain.model.MachineDetail
import io.github.johnnycube.poctos.domain.model.Outcome
import io.github.johnnycube.poctos.domain.model.TalosFailure
import io.github.johnnycube.poctos.navigation.Route
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch

@Immutable
data class MachineState(
    val route: Route.Machine,
    val loading: Boolean = true,
    val refreshing: Boolean = false,
    /** Every part with its own outcome; null until the first answer. */
    val detail: MachineDetail? = null,
    /** The session could not be opened at all (locked, local network, unknown cluster). */
    val failure: TalosFailure? = null,
)

sealed interface MachineIntent {
    data object Refresh : MachineIntent

    data object Resolve : MachineIntent
}

/**
 * One machine: version, status, services, memory, load and, on a control plane node, etcd. All calls go to this node
 * at once; each part keeps its own answer or failure, so a refused etcd call never hides the services.
 */
class MachineViewModel(
    route: Route.Machine,
    private val useCases: MachineUseCases,
    scope: CoroutineScope = CoroutineScope(SupervisorJob() + Dispatchers.Main.immediate),
) : ViewModel(scope) {
    private val mutableState = MutableStateFlow(MachineState(route))
    val state: StateFlow<MachineState> = mutableState.asStateFlow()
    private var loadJob: Job? = null

    init {
        viewModelScope.launch { useCases.observeReloads().collect { load() } }
    }

    fun onIntent(intent: MachineIntent) {
        when (intent) {
            MachineIntent.Refresh -> load()
            MachineIntent.Resolve -> viewModelScope.launch { useCases.requestLocalNetworkAccess() }
        }
    }

    private fun load() {
        loadJob?.cancel()
        val route = mutableState.value.route
        mutableState.update { it.copy(refreshing = it.detail != null) }
        loadJob = viewModelScope.launch {
            when (val detail = useCases.loadMachine(route.cluster, route.node, route.controlPlane)) {
                is Outcome.Failure -> mutableState.update { it.copy(loading = false, refreshing = false, failure = detail.failure) }
                is Outcome.Success -> mutableState.update {
                    it.copy(loading = false, refreshing = false, failure = null, detail = detail.value)
                }
            }
        }
    }
}
