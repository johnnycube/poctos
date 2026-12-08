package io.github.johnnycube.poctos.feature.shell

import androidx.lifecycle.SavedStateHandle
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import io.github.johnnycube.poctos.domain.model.ClusterId
import io.github.johnnycube.poctos.domain.model.TalosCluster
import io.github.johnnycube.poctos.navigation.ClusterRoute
import io.github.johnnycube.poctos.navigation.Navigator
import io.github.johnnycube.poctos.navigation.Route
import io.github.johnnycube.poctos.ui.context.ClusterBadge
import io.github.johnnycube.poctos.ui.context.ContextBarState
import io.github.johnnycube.poctos.ui.context.NodeBadge
import io.github.johnnycube.poctos.ui.context.RailState
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.onEach
import kotlinx.coroutines.flow.onStart
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.launch
import kotlin.time.Clock

/**
 * State of the adaptive shell: the clusters for Home and the rail, the chrome's cluster and machine, and the drill
 * stack. App-scoped, so rotation keeps it; the stack, Home's Manage mode and an open removal question live in the
 * [SavedStateHandle] and survive process death, everything else is re-derived from the use cases.
 */
class ShellViewModel(
    private val savedState: SavedStateHandle,
    private val useCases: ShellUseCases,
    private val clock: Clock,
    scope: CoroutineScope = CoroutineScope(SupervisorJob() + Dispatchers.Main.immediate),
) : ViewModel(scope) {
    private val navigatorImpl = ShellNavigator(savedState)

    /** The navigator features move with, so there is one stack. */
    val navigator: Navigator get() = navigatorImpl

    private val removal = MutableStateFlow(savedState.get<String>(KEY_REMOVAL)?.let(::ClusterId))

    private val managing = MutableStateFlow(savedState.get<Boolean>(KEY_MANAGING) == true)

    // With no cluster left there is nothing to manage, however the rows went: Remove, or a vault reset outside the shell.
    private val clusters = useCases.observeClusters()
        .onEach { if (it.isEmpty()) setManaging(false) }
        .onStart<List<TalosCluster>?> { emit(null) }

    val state: StateFlow<ShellState> = combine(clusters, navigatorImpl.stack, removal, managing) { clusters, stack, removing, manage ->
        val rows = clusters.orEmpty().map(::row)
        val top = stack.top
        val cluster = (top as? ClusterRoute)?.cluster?.let { id -> rows.firstOrNull { it.badge.id == id }?.badge }
        val machine = when (top) {
            is Route.Machine -> top
            is Route.Logs -> top.machine
            else -> null
        }
        val node = machine?.let { NodeBadge(it.node, it.hostname, it.controlPlane) }
        ShellState(
            ready = clusters != null,
            bar = ContextBarState(cluster, node),
            rail = RailState(rows.map { it.badge }),
            clusters = rows,
            stack = stack,
            confirmRemoval = removing?.let { id -> rows.firstOrNull { it.badge.id == id } },
            // The mode belongs to a Home with clusters; the intents that leave Home also end it.
            managing = manage && top == Route.Home && rows.isNotEmpty(),
        )
    }.stateIn(viewModelScope, SharingStarted.Eagerly, ShellState(stack = navigatorImpl.stack.value))

    fun onIntent(intent: ShellIntent) {
        when (intent) {
            ShellIntent.GoHome -> {
                setManaging(false)
                navigatorImpl.navigate(Route.Home)
            }
            ShellIntent.AddCluster -> {
                setManaging(false)
                if (navigatorImpl.stack.value.top != Route.AddCluster) navigatorImpl.drill(Route.AddCluster)
            }
            is ShellIntent.OpenCluster -> {
                setManaging(false)
                navigatorImpl.navigate(Route.Members(intent.id))
            }
            ShellIntent.Back -> back()
            ShellIntent.StartManaging -> setManaging(true)
            ShellIntent.StopManaging -> setManaging(false)
            is ShellIntent.RequestRemoval -> setRemoval(intent.id)
            ShellIntent.CancelRemoval -> setRemoval(null)
            ShellIntent.ConfirmRemoval -> {
                val id = removal.value ?: return
                // Manage stays on for the next removal; the last one ends it with the rows (see clusters).
                setRemoval(null)
                viewModelScope.launch {
                    useCases.removeCluster(id)
                    navigatorImpl.forget(id)
                }
            }
        }
    }

    /**
     * Closes the question, else leaves Manage, else pops one level, else goes Home. Returns false only on Home, where
     * the app may close.
     */
    fun back(): Boolean {
        if (removal.value != null) {
            setRemoval(null)
            return true
        }
        if (state.value.managing) {
            setManaging(false)
            return true
        }
        if (navigatorImpl.back()) return true
        if (navigatorImpl.stack.value.top == Route.Home) return false
        navigatorImpl.navigate(Route.Home)
        return true
    }

    private fun setManaging(on: Boolean) {
        managing.value = on
        savedState[KEY_MANAGING] = on
    }

    private fun setRemoval(id: ClusterId?) {
        removal.value = id
        savedState[KEY_REMOVAL] = id?.value
    }

    private fun row(cluster: TalosCluster): ClusterRow {
        val notAfter = cluster.identity.notAfter
        return ClusterRow(
            badge = badgeOf(cluster),
            endpoints = cluster.endpoints,
            nodes = cluster.nodes,
            certificateNotAfter = notAfter,
            certificateExpired = notAfter != null && clock.now() > notAfter,
        )
    }

    companion object {
        private const val KEY_REMOVAL = "shell.removal"
        private const val KEY_MANAGING = "shell.managing"

        fun badgeOf(cluster: TalosCluster): ClusterBadge =
            ClusterBadge(cluster.id, cluster.name, cluster.identity.roles.advice, cluster.identity.roles.names)
    }
}
