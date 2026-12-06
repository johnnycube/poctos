package io.github.johnnycube.poctos.feature.clusters

import io.github.johnnycube.poctos.navigation.DrillStack
import io.github.johnnycube.poctos.navigation.Navigator
import io.github.johnnycube.poctos.navigation.Route
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow

/** A navigator on a plain stack that remembers every move, for ViewModel tests. */
class RecordingNavigator(start: DrillStack = DrillStack(Route.Home).push(Route.AddCluster)) : Navigator {
    private val mutableStack = MutableStateFlow(start)
    override val stack: StateFlow<DrillStack> = mutableStack
    val moves: MutableList<String> = mutableListOf()

    override fun navigate(route: Route) {
        moves += "navigate $route"
        mutableStack.value = DrillStack(route)
    }

    override fun drill(route: Route) {
        moves += "drill $route"
        mutableStack.value = mutableStack.value.push(route)
    }

    override fun replaceTop(route: Route) {
        moves += "replace $route"
        mutableStack.value = mutableStack.value.replaceTop(route)
    }

    override fun back(): Boolean {
        moves += "back"
        val before = mutableStack.value
        mutableStack.value = before.pop()
        return before.canPop
    }

    override fun reset(root: Route) {
        moves += "reset $root"
        mutableStack.value = DrillStack(root)
    }
}
