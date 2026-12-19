package io.github.johnnycube.poctos.feature.machines

import io.github.johnnycube.poctos.navigation.DrillStack
import io.github.johnnycube.poctos.navigation.Route
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Job
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.launch

/**
 * Calls [load] at once, then for each new revision of the sessions (an unlock, a granted permission) while [route] is
 * on the stack, and again whenever [route] comes back onto the stack. A ViewModel outlives its route, so one whose
 * screen was closed asks the nodes nothing behind the user's back; opened again, it refreshes at once, and its last
 * answer shows with the progress line above it, never as if it were current. As the log's ViewModel does.
 */
internal suspend fun loadOnReloads(revisions: Flow<Long>, stack: Flow<DrillStack>, route: Route, load: () -> Unit) {
    var first = true
    var wasOpen = false
    var loaded: Long? = null
    val open = stack.map { route in it.routes }.distinctUntilChanged()
    combine(revisions, open) { revision, isOpen -> revision to isOpen }.collect { (revision, isOpen) ->
        val reopened = isOpen && !wasOpen && !first
        if (first || reopened || (isOpen && revision != loaded)) {
            loaded = revision
            load()
        }
        first = false
        wasOpen = isOpen
    }
}

/**
 * The one load of a screen, for the member list, a machine and an area alike. [restart] begins anew and drops what still
 * runs: a refresh by hand, an unlock, a route that came back. [poll] is "Every 30 s", and does nothing while a load runs: a
 * load that waits for nodes that do not answer can take longer than that, and a poll that began anew each time would let it
 * never end, so the screen would keep the answer from before the outage.
 */
internal class ScreenLoad(private val scope: CoroutineScope, private val load: suspend () -> Unit) {
    private var job: Job? = null

    fun restart() {
        job?.cancel()
        job = scope.launch { load() }
    }

    fun poll() {
        if (job?.isActive != true) restart()
    }
}
