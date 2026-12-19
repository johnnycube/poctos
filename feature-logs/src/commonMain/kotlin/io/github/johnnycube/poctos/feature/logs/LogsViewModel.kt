package io.github.johnnycube.poctos.feature.logs

import androidx.lifecycle.SavedStateHandle
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import io.github.johnnycube.poctos.domain.model.LogEntry
import io.github.johnnycube.poctos.domain.model.LogFollow
import io.github.johnnycube.poctos.domain.model.LogLimits
import io.github.johnnycube.poctos.navigation.DrillStack
import io.github.johnnycube.poctos.navigation.Route
import kotlinx.coroutines.CoroutineDispatcher
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.channelFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.filter
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.flatMapLatest
import kotlinx.coroutines.flow.flow
import kotlinx.coroutines.flow.flowOn
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.onStart
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.flow.updateAndGet
import kotlinx.coroutines.launch

/**
 * The log of a service or the kernel log of one machine, as pock8s's log viewer: follow, pause by
 * scrolling back or with Follow, a filter that highlights, wrap, a line in full, and copy.
 *
 * The stream runs only while the screen collects [state]: the ViewModel belongs to the activity and outlives the screen,
 * so after [STOP_TIMEOUT_MILLIS] without a collector (Back, the app in the background) the stream ends, and a rotation
 * does not reconnect. It also runs only as work of the unlocked app (`WhileUnlocked`): a lock cancels it within its
 * call, before the session closes, so the closed client's failure is never shown. Coming back, an unlock, a granted
 * permission and Retry follow again from the buffer it had, with a marker for the gap (`FollowLog`).
 *
 * Saved state holds what the user chose: the filter, follow and wrap. Never lines: a log may hold a secret, and secrets
 * never reach disk. The buffer lives in this ViewModel's memory only, so after process death the follow starts over.
 * The ViewModel outlives its route too, so once the route left [stack] it lets go of the buffer and of the choices, and
 * the state it shares falls back to empty when the stream stops: a log that is closed is not kept.
 */
@OptIn(ExperimentalCoroutinesApi::class)
class LogsViewModel(
    private val route: Route.Logs,
    private val useCases: LogsUseCases,
    stack: StateFlow<DrillStack>,
    private val savedState: SavedStateHandle = SavedStateHandle(),
    private val limits: LogLimits = LogLimits(),
    computation: CoroutineDispatcher = Dispatchers.Default,
    scope: CoroutineScope = CoroutineScope(SupervisorJob() + Dispatchers.Main.immediate),
) : ViewModel(scope) {
    /** What the user chose and sees. */
    private data class View(
        val filter: String,
        val following: Boolean,
        val wrap: Boolean?,
        /** Newest buffer position when follow paused; later lines count as new. Memory only. */
        val pausedAt: Long? = null,
        val selected: LogRow.Line? = null,
        val copied: Copied? = null,
    )

    private val view = MutableStateFlow(
        View(
            filter = savedState.get<String>(FILTER_KEY).orEmpty(),
            following = savedState.get<Boolean>(FOLLOW_KEY) ?: true,
            wrap = savedState.get<Boolean>(WRAP_KEY),
        ),
    )

    /**
     * The filter as the user typed it last, at once. [state] has it only with the rows it left, and nothing at all when a
     * screen comes back after its stream stopped, as after a lock.
     */
    val typedFilter: String get() = view.value.filter

    /** Where a paused log stands, kept past the screen, which a lock takes away. In memory only; the screen writes it. */
    val place = LogPlace()

    private val attempts = MutableStateFlow(0)

    /** The newest snapshot, which a new follow continues. */
    private val latest = MutableStateFlow<LogFollow?>(null)

    /** Whether the route is on the stack: a closed log follows nothing, even within the grace of [STOP_TIMEOUT_MILLIS]. */
    private val open: Flow<Boolean> = stack.map { route in it.routes }.distinctUntilChanged()

    private val follow: Flow<LogFollow> = combine(useCases.observeReloads(), attempts, open) { _, _, open -> open }
        .flatMapLatest { open ->
            if (!open) {
                // flatMapLatest has cancelled the stream, and its buffer with it: only now is nothing left to write.
                return@flatMapLatest flow {
                    forget()
                    emit(LogFollow())
                }
            }
            channelFlow {
                useCases.whileUnlocked {
                    val follow = useCases.followLog(route.cluster, route.node, route.source, resume = latest.value, limits = limits)
                    follow.collect { snapshot ->
                        latest.value = snapshot
                        val newest = snapshot.entries.lastOrNull()?.seq
                        // Follow restored as paused has no position yet: the first lines it gets are the old ones.
                        if (newest != null) view.update { if (!it.following && it.pausedAt == null) it.copy(pausedAt = newest) else it }
                        send(snapshot)
                    }
                }
            }.onStart { latest.value?.let { emit(it) } }
        }

    val state: StateFlow<LogsState> = combine(follow, view, ::build)
        .flowOn(computation)
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(STOP_TIMEOUT_MILLIS, replayExpirationMillis = 0), initial())

    init {
        // Also when no screen collects: then no stream runs, and the lines kept go at once.
        viewModelScope.launch { open.filter { open -> !open }.collect { forget() } }
    }

    fun onIntent(intent: LogsIntent) {
        when (intent) {
            is LogsIntent.FilterChanged -> updateView { it.copy(filter = intent.text) }
            LogsIntent.Pause -> updateView { view ->
                if (!view.following) view else view.copy(following = false, pausedAt = latest.value?.entries?.lastOrNull()?.seq)
            }
            LogsIntent.Follow -> updateView { it.copy(following = true, pausedAt = null) }
            is LogsIntent.ToggleWrap -> updateView { it.copy(wrap = !intent.wrapping) }
            is LogsIntent.OpenLine -> updateView { it.copy(selected = intent.row) }
            LogsIntent.CloseLine -> updateView { it.copy(selected = null) }
            is LogsIntent.Copied -> {
                val copied = Copied(intent.lines, intent.of, intent.refused)
                updateView { it.copy(copied = copied) }
                if (copied.refused) endAtLock(copied)
            }
            LogsIntent.CopiedSaid -> updateView { it.copy(copied = null) }
            LogsIntent.Retry -> attempts.update { it + 1 }
            LogsIntent.Resolve -> viewModelScope.launch { useCases.requestLocalNetworkAccess() }
        }
    }

    /**
     * Takes the notice of a refused copy away at a lock. The notice of a copy goes by itself then, as the copier says that
     * the copy is gone; a refusal has no copy, and the lock removes the screen that counts the notice's seconds.
     */
    private fun endAtLock(refusal: Copied) {
        viewModelScope.launch {
            useCases.whileUnlocked { view.first { it.copied != refusal } }
            updateView { if (it.copied == refusal) it.copy(copied = null) else it }
        }
    }

    private fun forget() {
        latest.value = null
        place.forget()
        updateView { View(filter = "", following = true, wrap = null) }
    }

    private fun updateView(change: (View) -> View) {
        val next = view.updateAndGet(change)
        savedState[FILTER_KEY] = next.filter
        savedState[FOLLOW_KEY] = next.following
        savedState[WRAP_KEY] = next.wrap
    }

    private fun build(follow: LogFollow, view: View): LogsState {
        val needle = view.filter.trim()
        val pausedAt = if (view.following) null else view.pausedAt
        val rows = ArrayList<LogRow>(follow.entries.size)
        var buffered = 0
        var newLines = 0
        for (entry in follow.entries) {
            when (entry) {
                is LogEntry.Line -> {
                    buffered++
                    if (needle.isNotEmpty() && !entry.line.text.contains(needle, ignoreCase = true)) continue
                    rows += LogRow.Line(entry.seq, entry.line)
                    if (pausedAt != null && entry.seq > pausedAt) newLines++
                }
                // A filter asks for matching lines; the app's notes would only get in the way.
                is LogEntry.Marker -> if (needle.isEmpty()) rows += LogRow.Marker(entry.seq, entry.marker)
            }
        }
        return LogsState(
            route = route,
            phase = follow.phase,
            rows = rows,
            bufferedLines = buffered,
            dropped = follow.dropped,
            maxLines = limits.maxLines,
            filter = view.filter,
            following = view.following,
            newLines = newLines,
            wrap = view.wrap,
            selected = view.selected,
            copied = view.copied,
        )
    }

    private fun initial(): LogsState = build(latest.value ?: LogFollow(), view.value)

    private companion object {
        const val FILTER_KEY = "logs.filter"
        const val FOLLOW_KEY = "logs.follow"
        const val WRAP_KEY = "logs.wrap"

        /** Long enough to survive a rotation without reconnecting, short enough that leaving the screen ends the stream. */
        const val STOP_TIMEOUT_MILLIS = 5_000L
    }
}
