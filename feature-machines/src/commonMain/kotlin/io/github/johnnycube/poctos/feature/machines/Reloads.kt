package io.github.johnnycube.poctos.feature.machines

import io.github.johnnycube.poctos.navigation.DrillStack
import io.github.johnnycube.poctos.navigation.Route
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.map

/**
 * Calls [load] at once, then for each new revision of the sessions (an unlock, a granted permission) while [route] is
 * on the stack. A ViewModel outlives its route, so one whose screen was closed asks the nodes nothing behind the user's
 * back; a revision that came while it was closed loads when the route is opened again. As the log's ViewModel does.
 */
internal suspend fun loadOnReloads(revisions: Flow<Long>, stack: Flow<DrillStack>, route: Route, load: () -> Unit) {
    var loaded: Long? = null
    val open = stack.map { route in it.routes }.distinctUntilChanged()
    combine(revisions, open) { revision, isOpen -> revision to isOpen }.collect { (revision, isOpen) ->
        if (loaded == null || (isOpen && revision != loaded)) {
            loaded = revision
            load()
        }
    }
}
