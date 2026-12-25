package io.github.johnnycube.poctos.feature.shell

import androidx.lifecycle.SavedStateHandle
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import io.github.johnnycube.poctos.domain.model.CertificateNotice
import io.github.johnnycube.poctos.domain.model.ClusterId
import io.github.johnnycube.poctos.domain.model.EndpointAddress
import io.github.johnnycube.poctos.domain.model.Outcome
import io.github.johnnycube.poctos.domain.model.TalosCluster
import io.github.johnnycube.poctos.navigation.ClusterRoute
import io.github.johnnycube.poctos.navigation.MachineChild
import io.github.johnnycube.poctos.navigation.Navigator
import io.github.johnnycube.poctos.navigation.Route
import io.github.johnnycube.poctos.ui.context.ClusterBadge
import io.github.johnnycube.poctos.ui.context.ContextBarState
import io.github.johnnycube.poctos.ui.context.NodeBadge
import io.github.johnnycube.poctos.ui.context.RailState
import kotlinx.coroutines.CoroutineDispatcher
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.flowOn
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.onEach
import kotlinx.coroutines.flow.onStart
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.launch
import kotlin.time.Duration

/**
 * State of the adaptive shell: the clusters for Home and the rail, the chrome's cluster and machine, and the drill
 * stack. App-scoped, so rotation keeps it; the stack, Home's Manage mode and an open removal question live in the
 * [SavedStateHandle] and survive process death, everything else is re-derived from the use cases.
 *
 * The certificate notices are worked out on [computation]: reading a CA's date parses its certificate, which is no
 * work for the main thread. Home shows the clusters at once and their certificate line as soon as it is known.
 */
class ShellViewModel(
    private val savedState: SavedStateHandle,
    private val useCases: ShellUseCases,
    computation: CoroutineDispatcher = Dispatchers.Default,
    scope: CoroutineScope = CoroutineScope(SupervisorJob() + Dispatchers.Main.immediate),
) : ViewModel(scope) {
    private val navigatorImpl = ShellNavigator(savedState)

    /** The navigator features move with, so there is one stack. */
    val navigator: Navigator get() = navigatorImpl

    private val removal = MutableStateFlow(savedState.get<String>(KEY_REMOVAL)?.let(::ClusterId))

    private val demoFailed = MutableStateFlow(false)
    private var addingDemo: Job? = null

    private val managing = MutableStateFlow(savedState.get<Boolean>(KEY_MANAGING) == true)

    // With no cluster left there is nothing to manage, however the rows went: Remove, or a vault reset outside the shell.
    private val clusters = useCases.observeClusters()
        .onEach { if (it.isEmpty()) setManaging(false) }
        .onEach(::forgetRemoved)
        .onStart<List<TalosCluster>?> { emit(null) }

    private val notices = useCases.observeClusters()
        .map { clusters -> clusters.associate { it.id to (it to useCases.checkCertificates(it)) } }
        .flowOn(computation)
        .onStart { emit(emptyMap()) }

    /** The certificate notices and the time left in every open write window, both keyed by cluster, and whether the list was lost. */
    private val marks = combine(notices, useCases.observeWriteWindows(), useCases.observeClusterListLoss(), ::Triple)

    val state: StateFlow<ShellState> = combine(
        clusters,
        navigatorImpl.stack,
        removal,
        managing,
        marks,
    ) { clusters, stack, removing, manage, (notices, windows, listLost) ->
        // Only notices worked out for the cluster as it is now: a cluster imported again has another certificate.
        val rows = clusters.orEmpty().map { cluster ->
            row(cluster, notices[cluster.id]?.takeIf { it.first == cluster }?.second, windows[cluster.id])
        }
        val top = stack.top
        val cluster = (top as? ClusterRoute)?.cluster?.let { id -> rows.firstOrNull { it.badge.id == id }?.badge }
        val machine = when (top) {
            is Route.Machine -> top
            is MachineChild -> top.machine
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
            listLost = listLost,
        )
    }.combine(demoFailed) { state, failed -> state.copy(demoFailed = failed) }
        .stateIn(viewModelScope, SharingStarted.Eagerly, ShellState(stack = navigatorImpl.stack.value))

    fun onIntent(intent: ShellIntent) {
        demoFailed.value = false
        when (intent) {
            ShellIntent.TryDemo -> tryDemo()
            ShellIntent.GoHome -> {
                setManaging(false)
                navigatorImpl.navigate(Route.Home)
            }
            ShellIntent.AddCluster -> {
                setManaging(false)
                if (navigatorImpl.stack.value.top != Route.AddCluster) navigatorImpl.drill(Route.AddCluster)
            }
            ShellIntent.OpenSettings -> {
                setManaging(false)
                if (navigatorImpl.stack.value.top != Route.Settings) navigatorImpl.drill(Route.Settings)
            }
            ShellIntent.OpenAbout -> {
                setManaging(false)
                if (navigatorImpl.stack.value.top != Route.About) navigatorImpl.drill(Route.About)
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
            ShellIntent.AcknowledgeListLoss -> viewModelScope.launch { useCases.acknowledgeClusterListLoss() }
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

    /** One at a time: a second tap while the row is stored asks for nothing new. */
    private fun tryDemo() {
        if (addingDemo?.isActive == true) return
        addingDemo = viewModelScope.launch {
            when (val added = useCases.addDemoCluster()) {
                is Outcome.Success -> navigatorImpl.navigate(Route.Members(added.value))
                is Outcome.Failure -> demoFailed.value = true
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

    private var known: Set<ClusterId>? = null

    /**
     * No screen of a cluster that is gone stays open, whoever removed it: Remove here, or **Reset vault** on the lock
     * screen. A cluster that was never in the list is left alone: a new one opens as its import ends, which can be before
     * the list has it. Only the stack restored at the start is checked against the first list.
     */
    private fun forgetRemoved(clusters: List<TalosCluster>) {
        val now = clusters.map { it.id }.toSet()
        val before = known ?: navigatorImpl.stack.value.routes.filterIsInstance<ClusterRoute>().map { it.cluster }.toSet()
        known = now
        (before - now).forEach(navigatorImpl::forget)
    }

    private fun setManaging(on: Boolean) {
        managing.value = on
        savedState[KEY_MANAGING] = on
    }

    private fun setRemoval(id: ClusterId?) {
        removal.value = id
        savedState[KEY_REMOVAL] = id?.value
    }

    private fun row(cluster: TalosCluster, notices: List<CertificateNotice>?, windowLeft: Duration?): ClusterRow = ClusterRow(
        badge = badgeOf(cluster).copy(writeWindowLeft = windowLeft),
        // An endpoint written as a URL goes to its port or 443, not apid's 50000: its address says so.
        endpoints = cluster.endpoints.map { endpoint ->
            EndpointAddress.parse(endpoint)?.takeIf { it.writtenAsUrl }?.toString() ?: endpoint
        },
        nodes = cluster.nodes,
        certificateNotAfter = cluster.identity.notAfter,
        certificateNotices = notices,
    )

    companion object {
        private const val KEY_REMOVAL = "shell.removal"
        private const val KEY_MANAGING = "shell.managing"

        fun badgeOf(cluster: TalosCluster): ClusterBadge =
            ClusterBadge(cluster.id, cluster.name, cluster.identity.roles.advice, cluster.identity.roles.names, demo = cluster.id.isDemo)
    }
}
