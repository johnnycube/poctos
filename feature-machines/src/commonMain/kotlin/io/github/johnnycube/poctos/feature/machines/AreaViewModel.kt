package io.github.johnnycube.poctos.feature.machines

import androidx.compose.runtime.Immutable
import androidx.lifecycle.SavedStateHandle
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import io.github.johnnycube.poctos.domain.model.Disk
import io.github.johnnycube.poctos.domain.model.Mount
import io.github.johnnycube.poctos.domain.model.NetworkDetail
import io.github.johnnycube.poctos.domain.model.Outcome
import io.github.johnnycube.poctos.domain.model.TalosFailure
import io.github.johnnycube.poctos.navigation.MachineArea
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

/** What an area answered: each call with its own outcome, so the network's refused addresses never hide its links. */
@Immutable
sealed interface AreaContent {
    /** The outcomes of its calls, for the rule of "Every 30 s". */
    val parts: List<Outcome<*>>

    data class Disks(val disks: Outcome<List<Disk>>) : AreaContent {
        override val parts: List<Outcome<*>> get() = listOf(disks)
    }

    data class Network(val detail: NetworkDetail) : AreaContent {
        override val parts: List<Outcome<*>> get() = listOf(detail.links, detail.addresses)
    }

    data class Mounts(val mounts: Outcome<List<Mount>>) : AreaContent {
        override val parts: List<Outcome<*>> get() = listOf(mounts)
    }
}

@Immutable
data class AreaState(
    val route: Route.Area,
    val loading: Boolean = true,
    val refreshing: Boolean = false,
    /** The last answer; null until the first one. */
    val content: AreaContent? = null,
    /** The network's session could not be opened at all; the single calls of disks and mounts fail in [content]. */
    val failure: TalosFailure? = null,
    /** "Every 30 s": the area refreshes by itself while it is shown. */
    val autoRefresh: Boolean = false,
) {
    /**
     * Whether "Every 30 s" asks again now: as on the machine screen, not while everything failed with what asking again
     * repeats until something changes ([TalosFailure.repeatsUntilFixed]). A refresh by hand always asks.
     */
    val polls: Boolean
        get() {
            val failures = failure?.let(::listOf) ?: content?.parts?.map { it.failureOrNull() }.orEmpty()
            return autoRefresh && !(failures.isNotEmpty() && failures.all { it?.repeatsUntilFixed == true })
        }

    /** The choice is on, but the area does not ask now: it says so. */
    val autoRefreshPaused: Boolean get() = autoRefresh && !polls
}

sealed interface AreaIntent {
    data object Refresh : AreaIntent

    data object Resolve : AreaIntent

    data class AutoRefresh(val on: Boolean) : AreaIntent
}

/**
 * One area of a machine: its disks, its links and addresses, or its mounts, as `talosctl get` shows them (P3-1 to
 * P3-3). Asked only while the area is open, so the machine screen's own refresh stays at its few calls.
 *
 * Loads again by itself after an unlock or a granted permission, through [MachineUseCases.whileUnlocked], so a lock
 * cancels a load and nothing of it lands after. The auto refresh choice is kept in [savedState], as the machine's.
 */
class AreaViewModel(
    route: Route.Area,
    private val useCases: MachineUseCases,
    private val savedState: SavedStateHandle = SavedStateHandle(),
    scope: CoroutineScope = CoroutineScope(SupervisorJob() + Dispatchers.Main.immediate),
) : ViewModel(scope) {
    private val mutableState = MutableStateFlow(AreaState(route, autoRefresh = savedState.get<Boolean>(AUTO_REFRESH) == true))
    val state: StateFlow<AreaState> = mutableState.asStateFlow()
    private var loadJob: Job? = null

    init {
        viewModelScope.launch { useCases.observeReloads().collect { load() } }
    }

    fun onIntent(intent: AreaIntent) {
        when (intent) {
            AreaIntent.Refresh -> load()
            AreaIntent.Resolve -> viewModelScope.launch { useCases.requestLocalNetworkAccess() }
            is AreaIntent.AutoRefresh -> {
                savedState[AUTO_REFRESH] = intent.on
                mutableState.update { it.copy(autoRefresh = intent.on) }
            }
        }
    }

    private fun load() {
        loadJob?.cancel()
        val route = mutableState.value.route
        loadJob = viewModelScope.launch {
            useCases.whileUnlocked {
                mutableState.update { it.copy(refreshing = it.content != null || it.failure != null) }
                val (content, failure) = when (route.area) {
                    MachineArea.DISKS -> AreaContent.Disks(useCases.loadDisks(route.cluster, route.node)) to null
                    MachineArea.MOUNTS -> AreaContent.Mounts(useCases.loadMounts(route.cluster, route.node)) to null
                    MachineArea.NETWORK -> when (val network = useCases.loadNetwork(route.cluster, route.node)) {
                        is Outcome.Success -> AreaContent.Network(network.value) to null
                        // The last answer stays below the failure, as on the machine screen.
                        is Outcome.Failure -> mutableState.value.content to network.failure
                    }
                }
                mutableState.update { it.copy(loading = false, refreshing = false, content = content, failure = failure) }
            }
        }
    }
}

private const val AUTO_REFRESH = "area.autoRefresh"
