package io.github.johnnycube.poctos.feature.machines

import androidx.compose.runtime.Immutable
import androidx.lifecycle.SavedStateHandle
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import io.github.johnnycube.poctos.domain.model.Disk
import io.github.johnnycube.poctos.domain.model.Mount
import io.github.johnnycube.poctos.domain.model.NetworkAddress
import io.github.johnnycube.poctos.domain.model.NetworkDetail
import io.github.johnnycube.poctos.domain.model.NetworkLink
import io.github.johnnycube.poctos.domain.model.Outcome
import io.github.johnnycube.poctos.domain.model.TalosFailure
import io.github.johnnycube.poctos.domain.model.map
import io.github.johnnycube.poctos.domain.status.HealthState
import io.github.johnnycube.poctos.domain.status.TalosHealth
import io.github.johnnycube.poctos.navigation.DrillStack
import io.github.johnnycube.poctos.navigation.MachineArea
import io.github.johnnycube.poctos.navigation.Route
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import kotlin.time.ComparableTimeMark
import kotlin.time.TimeSource

/**
 * The first [AREA_ITEMS_SHOWN] items of a list, each with a key of its own for the lazy list, and how many more the
 * node listed. Only these are kept: a node with thousands of links (a host of many pods) costs no more memory or time
 * than one with a few hundred, and the rest is one `talosctl get` away.
 */
@Immutable
data class Shown<T>(val items: List<T>, val keys: List<String>, val notShown: Int) {
    companion object {
        fun <T> of(all: List<T>, key: (T) -> String, limit: Int = AREA_ITEMS_SHOWN): Shown<T> {
            val items = all.take(limit)
            return Shown(items, uniqueKeys(items, key), (all.size - limit).coerceAtLeast(0))
        }
    }
}

/**
 * A key per item for a lazy list, which ends the app on one it has twice. A node may list a key twice (one address on two links);
 * the second gets a number, and not one that another item is named by.
 */
internal fun <T> uniqueKeys(items: List<T>, key: (T) -> String): List<String> {
    val taken = HashSet<String>()
    val next = HashMap<String, Int>()
    return items.map { item ->
        val base = key(item)
        var count = next.getOrElse(base) { 0 }
        var unique = if (count == 0) base else "$base#$count"
        while (!taken.add(unique)) unique = "$base#${++count}"
        next[base] = count + 1
        unique
    }
}

/** Enough for any machine read by hand; past it, the area says how many more there are. */
const val AREA_ITEMS_SHOWN = 500

/** A link with its state, worked out once per answer: a down link is a warning only where it matters. */
@Immutable
data class LinkRow(val link: NetworkLink, val state: HealthState)

/** What an area answered: each call with its own outcome, so the network's refused addresses never hide its links. */
@Immutable
sealed interface AreaContent {
    /** The outcomes of its calls, for the rule of "Every 30 s". */
    val parts: List<Outcome<*>>

    data class Disks(val disks: Outcome<Shown<Disk>>) : AreaContent {
        override val parts: List<Outcome<*>> get() = listOf(disks)
    }

    data class Network(val links: Outcome<Shown<LinkRow>>, val addresses: Outcome<Shown<NetworkAddress>>) : AreaContent {
        override val parts: List<Outcome<*>> get() = listOf(links, addresses)

        companion object {
            /** A link carries an address when any address the node listed names it, shown or not. */
            fun of(detail: NetworkDetail): Network {
                val addressed = (detail.addresses as? Outcome.Success)?.value?.mapTo(HashSet()) { it.linkName }.orEmpty()
                return Network(
                    detail.links.map { links ->
                        Shown.of(links.map { LinkRow(it, TalosHealth.of(it, addressed = it.id in addressed)) }, { it.link.id })
                    },
                    detail.addresses.map { addresses -> Shown.of(addresses, { "${it.linkName}/${it.address}" }) },
                )
            }
        }
    }

    data class Mounts(val mounts: Outcome<Shown<Mount>>) : AreaContent {
        override val parts: List<Outcome<*>> get() = listOf(mounts)
    }
}

@Immutable
data class AreaState(
    val route: Route.Area,
    val loading: Boolean = true,
    val refreshing: Boolean = false,
    /** How many refreshes ended, with an answer or a failure: which one the screen shows. */
    val answers: Int = 0,
    /** The last answer; null until the first one. */
    val content: AreaContent? = null,
    /** The network's session could not be opened at all; the single calls of disks and mounts fail in [content]. */
    val failure: TalosFailure? = null,
    /** When the machine last answered, for its age on the screen; null before the first. */
    val answeredAt: ComparableTimeMark? = null,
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

    /** "Every 30 s" asking again: not while the last load still runs ([ScreenLoad]). */
    data object Poll : AreaIntent

    data object Resolve : AreaIntent

    data class AutoRefresh(val on: Boolean) : AreaIntent
}

/**
 * One area of a machine: its disks, its links and addresses, or its mounts, as `talosctl get` shows them.
 * Asked only while the area is open, so the machine screen's own refresh stays at its few calls.
 *
 * Loads again by itself after an unlock or a granted permission while the area is on [stack] ([loadOnReloads]), through
 * [MachineUseCases.whileUnlocked], so a lock cancels a load and nothing of it lands after. It keeps the first
 * [AREA_ITEMS_SHOWN] items of each list only ([Shown]). The auto refresh choice is kept in [savedState], as the
 * machine's.
 */
class AreaViewModel(
    route: Route.Area,
    private val useCases: MachineUseCases,
    stack: Flow<DrillStack>,
    private val savedState: SavedStateHandle = SavedStateHandle(),
    scope: CoroutineScope = CoroutineScope(SupervisorJob() + Dispatchers.Main.immediate),
    /** For the age of the answers: a clock that counts deep sleep, as a phone left in a pocket does not stop the cluster. */
    private val ageSource: TimeSource.WithComparableMarks = TimeSource.Monotonic,
) : ViewModel(scope) {
    private val mutableState = MutableStateFlow(AreaState(route, autoRefresh = savedState.get<Boolean>(AUTO_REFRESH) == true))
    val state: StateFlow<AreaState> = mutableState.asStateFlow()
    private val loads = ScreenLoad(viewModelScope, ::load)

    init {
        viewModelScope.launch { loadOnReloads(useCases.observeReloads(), stack, route) { loads.restart() } }
    }

    fun onIntent(intent: AreaIntent) {
        when (intent) {
            AreaIntent.Refresh -> loads.restart()
            AreaIntent.Poll -> loads.poll()
            AreaIntent.Resolve -> viewModelScope.launch { useCases.requestLocalNetworkAccess() }
            is AreaIntent.AutoRefresh -> {
                savedState[AUTO_REFRESH] = intent.on
                mutableState.update { it.copy(autoRefresh = intent.on) }
            }
        }
    }

    private suspend fun load() {
        val route = mutableState.value.route
        useCases.whileUnlocked {
            mutableState.update { it.copy(refreshing = it.content != null || it.failure != null) }
            val (content, failure) = when (route.area) {
                MachineArea.DISKS ->
                    AreaContent.Disks(useCases.loadDisks(route.cluster, route.node).map { Shown.of(it, Disk::id) }) to null
                MachineArea.MOUNTS ->
                    AreaContent.Mounts(useCases.loadMounts(route.cluster, route.node).map { Shown.of(it, Mount::id) }) to null
                MachineArea.NETWORK -> when (val network = useCases.loadNetwork(route.cluster, route.node)) {
                    is Outcome.Success -> AreaContent.Network.of(network.value) to null
                    // The last answer stays below the failure, as on the machine screen.
                    is Outcome.Failure -> mutableState.value.content to network.failure
                }
            }
            mutableState.update {
                it.copy(
                    loading = false,
                    refreshing = false,
                    answers = it.answers + 1,
                    content = content,
                    failure = failure,
                    answeredAt = when {
                        failure != null -> it.answeredAt
                        content?.parts.orEmpty().any { part -> part is Outcome.Success } -> ageSource.markNow()
                        else -> null
                    },
                )
            }
        }
    }
}

private const val AUTO_REFRESH = "area.autoRefresh"
