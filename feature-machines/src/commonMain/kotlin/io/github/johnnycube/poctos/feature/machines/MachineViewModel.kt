package io.github.johnnycube.poctos.feature.machines

import androidx.compose.runtime.Immutable
import androidx.lifecycle.SavedStateHandle
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import io.github.johnnycube.poctos.domain.model.LogSource
import io.github.johnnycube.poctos.domain.model.MachineDetail
import io.github.johnnycube.poctos.domain.model.Outcome
import io.github.johnnycube.poctos.domain.model.TalosFailure
import io.github.johnnycube.poctos.navigation.MachineArea
import io.github.johnnycube.poctos.navigation.MachineChild
import io.github.johnnycube.poctos.navigation.Navigator
import io.github.johnnycube.poctos.navigation.Route
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import kotlin.time.ComparableTimeMark
import kotlin.time.TimeSource

@Immutable
data class MachineState(
    val route: Route.Machine,
    val loading: Boolean = true,
    val refreshing: Boolean = false,
    /** How many refreshes ended, with an answer or a failure: which one the screen shows. */
    val answers: Int = 0,
    /** Every part with its own outcome; null until the first answer. */
    val detail: MachineDetail? = null,
    /** The session could not be opened at all (local network, unknown cluster). */
    val failure: TalosFailure? = null,
    /** "Every 30 s": the screen refreshes by itself while it is shown. */
    val autoRefresh: Boolean = false,
    /** When the machine last answered anything, for its age on the screen; null before the first. */
    val answeredAt: ComparableTimeMark? = null,
    /** The log of this machine that is open above it, beside it on a wide window: its row is marked as selected. */
    val openLog: LogSource? = null,
    /** The area of this machine (disks, network, mounts) that is open above it, marked as the open log is. */
    val openArea: MachineArea? = null,
) {
    /**
     * Whether "Every 30 s" asks again now, by the rule of the member list and the areas: it pauses only on what
     * asking again repeats until something changes ([TalosFailure.repeatsUntilFixed]), every endpoint refused for the
     * TLS version, every endpoint's certificate lacking its name, or the node refused the certificate: when the session
     * could not be opened, for that failure, else when every part failed so. Anything less polls on, since a part that
     * answered, or an endpoint out of reach (a node that reboots behind a load balancer that ends TLS), may answer
     * again soon. A refresh by hand always asks.
     */
    val polls: Boolean
        get() = autoRefresh && if (failure != null) !failure.repeatsUntilFixed else detail?.failedUntilFixed() != true

    /** The choice is on, but the screen does not ask now: it says so. */
    val autoRefreshPaused: Boolean get() = autoRefresh && !polls
}

private fun MachineDetail.failedUntilFixed(): Boolean = allFailures()?.all { it.repeatsUntilFixed } == true

/** Why each part failed, when every one did; null as soon as the machine answered one. */
internal fun MachineDetail.allFailures(): List<TalosFailure>? = parts.map { it.failureOrNull() ?: return null }

/** The outcomes of its calls; those of etcd only where it was asked. */
internal val MachineDetail.parts: List<Outcome<*>>
    get() = listOfNotNull(version, status, services, memory, load, etcd?.members, etcd?.status)

sealed interface MachineIntent {
    data object Refresh : MachineIntent

    /** "Every 30 s" asking again: not while the last load still runs ([ScreenLoad]). */
    data object Poll : MachineIntent

    data object Resolve : MachineIntent

    data class AutoRefresh(val on: Boolean) : MachineIntent

    /** Follow a service's log or the kernel log of this machine. */
    data class OpenLog(val source: LogSource) : MachineIntent

    /** Open the disks, the network or the mounts of this machine. */
    data class OpenArea(val area: MachineArea) : MachineIntent
}

/**
 * One machine: version, status, services, memory, load and, on a control plane node, etcd; its disks, network and mounts
 * open on their own. All calls go to this node
 * at once; each part keeps its own answer or failure, so a refused etcd call never hides the services.
 *
 * Loads again by itself after an unlock or a granted permission while the machine is on the stack ([loadOnReloads]).
 *
 * The auto refresh choice is kept in [savedState]: rotation, process death and a lock keep it, as the member list's.
 */
class MachineViewModel(
    route: Route.Machine,
    private val useCases: MachineUseCases,
    private val navigator: Navigator,
    private val savedState: SavedStateHandle = SavedStateHandle(),
    scope: CoroutineScope = CoroutineScope(SupervisorJob() + Dispatchers.Main.immediate),
    /** For the age of the answers: a clock that counts deep sleep, as a phone left in a pocket does not stop the cluster. */
    private val ageSource: TimeSource.WithComparableMarks = TimeSource.Monotonic,
) : ViewModel(scope) {
    private val mutableState = MutableStateFlow(MachineState(route, autoRefresh = savedState.get<Boolean>(AUTO_REFRESH) == true))
    val state: StateFlow<MachineState> = combine(mutableState, navigator.stack) { state, stack ->
        val child = (stack.top as? MachineChild)?.takeIf { it.machine == state.route }
        state.copy(openLog = (child as? Route.Logs)?.source, openArea = (child as? Route.Area)?.area)
    }.stateIn(viewModelScope, SharingStarted.Eagerly, mutableState.value)
    private val loads = ScreenLoad(viewModelScope, ::load)

    init {
        viewModelScope.launch { loadOnReloads(useCases.observeReloads(), navigator.stack, route) { loads.restart() } }
    }

    fun onIntent(intent: MachineIntent) {
        when (intent) {
            MachineIntent.Refresh -> loads.restart()
            MachineIntent.Poll -> loads.poll()
            MachineIntent.Resolve -> viewModelScope.launch { useCases.requestLocalNetworkAccess() }
            is MachineIntent.AutoRefresh -> {
                savedState[AUTO_REFRESH] = intent.on
                mutableState.update { it.copy(autoRefresh = intent.on) }
            }
            is MachineIntent.OpenLog -> open(Route.Logs.of(mutableState.value.route, intent.source))
            is MachineIntent.OpenArea -> open(Route.Area.of(mutableState.value.route, intent.area))
        }
    }

    /**
     * One log or area above the machine at a time: another one replaces the one open, as another member replaces a
     * machine, so Back always returns to the machine.
     */
    private fun open(route: MachineChild) {
        val top = navigator.stack.value.top
        if (top is MachineChild && top.machine == route.machine) navigator.replaceTop(route) else navigator.drill(route)
    }

    /** Within [MachineUseCases.whileUnlocked]: a lock cancels every part, and nothing of it lands after. */
    private suspend fun load() {
        val route = mutableState.value.route
        useCases.whileUnlocked {
            mutableState.update { it.copy(refreshing = it.detail != null) }
            when (val detail = useCases.loadMachine(route.cluster, route.node, route.controlPlane)) {
                is Outcome.Failure -> mutableState.update {
                    it.copy(loading = false, refreshing = false, answers = it.answers + 1, failure = detail.failure)
                }
                is Outcome.Success -> mutableState.update {
                    it.copy(
                        loading = false,
                        refreshing = false,
                        answers = it.answers + 1,
                        failure = null,
                        detail = detail.value,
                        // A machine of which nothing answered shows no answers, so there is no age to tell.
                        answeredAt = if (detail.value.allFailures() == null) ageSource.markNow() else null,
                    )
                }
            }
        }
    }
}

private const val AUTO_REFRESH = "machine.autoRefresh"
