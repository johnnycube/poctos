package io.github.johnnycube.poctos.feature.machines

import androidx.compose.runtime.Immutable
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import io.github.johnnycube.poctos.domain.model.ClusterId
import io.github.johnnycube.poctos.domain.model.ClusterMember
import io.github.johnnycube.poctos.domain.model.Outcome
import io.github.johnnycube.poctos.domain.model.TalosFailure
import io.github.johnnycube.poctos.domain.status.HealthVerdict
import io.github.johnnycube.poctos.domain.status.TalosHealth
import io.github.johnnycube.poctos.navigation.Navigator
import io.github.johnnycube.poctos.navigation.Route
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch

/** The status of one machine in the list: still asked, answered, or failed on its own. */
@Immutable
sealed interface NodeStatus {
    data object Loading : NodeStatus

    data class Known(val verdict: HealthVerdict) : NodeStatus

    data class Failed(val failure: TalosFailure) : NodeStatus
}

@Immutable
data class MemberRow(val member: ClusterMember, val status: NodeStatus)

@Immutable
data class MembersState(
    /** No answer yet: the skeleton shows. */
    val loading: Boolean = true,
    /** A refresh runs over a list already shown: the list stays and dims. */
    val refreshing: Boolean = false,
    val rows: List<MemberRow> = emptyList(),
    /** The member list itself failed. Each machine's own status failure stays on its row. */
    val failure: TalosFailure? = null,
    /** The machine open beside the list on wide windows. */
    val selectedNode: String? = null,
)

sealed interface MembersIntent {
    data object Refresh : MembersIntent

    data class Open(val member: ClusterMember) : MembersIntent

    /** The failure's own action: local network access. */
    data object Resolve : MembersIntent
}

/**
 * The machines of one cluster. The list comes from the cluster's default node (discovery); then every machine is
 * asked for its own status, all at once, each answer on its own row. A node that does not answer shows its failure on
 * its row and nothing else is held back.
 *
 * Loads again by itself after an unlock or a granted permission (the sessions' revision).
 */
class MembersViewModel(
    val cluster: ClusterId,
    private val useCases: MachineUseCases,
    private val navigator: Navigator,
    scope: CoroutineScope = CoroutineScope(SupervisorJob() + Dispatchers.Main.immediate),
) : ViewModel(scope) {
    private val mutableState = MutableStateFlow(MembersState())
    private var loadJob: Job? = null

    val state: StateFlow<MembersState> = combine(mutableState, navigator.stack) { state, stack ->
        state.copy(selectedNode = (stack.top as? Route.Machine)?.takeIf { it.cluster == cluster }?.node)
    }.stateIn(viewModelScope, SharingStarted.Eagerly, mutableState.value)

    init {
        viewModelScope.launch { useCases.observeReloads().collect { load() } }
    }

    fun onIntent(intent: MembersIntent) {
        when (intent) {
            MembersIntent.Refresh -> load()
            is MembersIntent.Open -> open(intent.member)
            MembersIntent.Resolve -> viewModelScope.launch { useCases.requestLocalNetworkAccess() }
        }
    }

    private fun open(member: ClusterMember) {
        val route = Route.Machine(cluster, member.node, member.hostname, member.machineType.isControlPlane)
        if (navigator.stack.value.top is Route.Machine) navigator.replaceTop(route) else navigator.drill(route)
    }

    private fun load() {
        loadJob?.cancel()
        mutableState.update { it.copy(refreshing = !it.loading && it.rows.isNotEmpty()) }
        loadJob = viewModelScope.launch {
            when (val members = useCases.loadMembers(cluster)) {
                is Outcome.Failure -> mutableState.update {
                    it.copy(loading = false, refreshing = false, failure = members.failure)
                }
                is Outcome.Success -> {
                    // A refresh keeps each machine's last status until its new one arrives, so rows do not flicker.
                    val previous = mutableState.value.rows.associate { it.member.node to it.status }
                    mutableState.update { state ->
                        state.copy(
                            loading = false,
                            failure = null,
                            rows = members.value.map { MemberRow(it, previous[it.node] ?: NodeStatus.Loading) },
                        )
                    }
                    coroutineScope {
                        members.value.forEach { member -> launch { status(member) } }
                    }
                    mutableState.update { it.copy(refreshing = false) }
                }
            }
        }
    }

    private suspend fun status(member: ClusterMember) {
        val status = when (val answer = useCases.loadMachineStatus(cluster, member.node)) {
            is Outcome.Failure -> NodeStatus.Failed(answer.failure)
            is Outcome.Success -> NodeStatus.Known(TalosHealth.of(answer.value))
        }
        mutableState.update { state ->
            state.copy(rows = state.rows.map { if (it.member.node == member.node) it.copy(status = status) else it })
        }
    }
}
