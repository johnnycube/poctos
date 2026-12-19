package io.github.johnnycube.poctos.app

import android.os.Bundle
import androidx.lifecycle.HasDefaultViewModelProviderFactory
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleRegistry
import androidx.lifecycle.SAVED_STATE_REGISTRY_OWNER_KEY
import androidx.lifecycle.SavedStateHandle
import androidx.lifecycle.SavedStateViewModelFactory
import androidx.lifecycle.VIEW_MODEL_STORE_OWNER_KEY
import androidx.lifecycle.ViewModel
import androidx.lifecycle.ViewModelProvider
import androidx.lifecycle.ViewModelStore
import androidx.lifecycle.ViewModelStoreOwner
import androidx.lifecycle.enableSavedStateHandles
import androidx.lifecycle.viewModelScope
import androidx.lifecycle.viewmodel.CreationExtras
import androidx.lifecycle.viewmodel.MutableCreationExtras
import androidx.savedstate.SavedStateRegistry
import androidx.savedstate.SavedStateRegistryController
import androidx.savedstate.SavedStateRegistryOwner
import io.github.johnnycube.poctos.domain.model.ClusterId
import io.github.johnnycube.poctos.feature.shell.ShellState
import io.github.johnnycube.poctos.navigation.ClusterRoute
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.launch

/**
 * The ViewModels of every cluster's screens, in one store per cluster, with their saved state. They live as long as the
 * activity, as the app's other ViewModels do, so a screen that was closed keeps its choices and its last answers; a cluster
 * that is gone takes all of its own with it: the list, the machines, their writes, areas and logs, and what of them was saved
 * ([keepOnly]). What holds a machine after a write is no ViewModel (`MachineHolds`) and stays.
 *
 * [shell] says which clusters there are, also behind the lock screen, where **Reset vault** removes them all.
 */
class ClusterScreens(private val savedState: SavedStateHandle, shell: Flow<ShellState>) : ViewModel() {
    private val owners = mutableMapOf<ClusterId, ClusterOwner>()

    init {
        viewModelScope.launch { shell.collect(::keepOnly) }
    }

    /** Where the ViewModels of [cluster]'s screens are made and found again. */
    fun of(cluster: ClusterId): ViewModelStoreOwner = owners.getOrPut(cluster) {
        val key = KEY + cluster.value
        ClusterOwner(savedState.get<Bundle>(key)).also { savedState.setSavedStateProvider(key, it::save) }
    }

    /**
     * Clears the clusters that are neither in the list nor on the stack: a cluster just imported opens before the list has it.
     * Nothing is known before the list was read once.
     */
    fun keepOnly(shell: ShellState) {
        if (!shell.ready) return
        val kept = shell.clusters.map { it.badge.id }.toSet() + shell.stack.routes.filterIsInstance<ClusterRoute>().map { it.cluster }
        (owners.keys - kept).forEach { owners.remove(it)?.clear() }
        val keys = kept.map { KEY + it.value }.toSet()
        savedState.keys().filter { it.startsWith(KEY) && it !in keys }.forEach { key ->
            savedState.clearSavedStateProvider(key)
            savedState.remove<Bundle>(key)
        }
    }

    override fun onCleared() {
        owners.values.forEach(ClusterOwner::clear)
        owners.clear()
    }

    private companion object {
        const val KEY = "cluster:"
    }
}

/** A store of ViewModels with a saved state of its own, which starts as [restored] and is read with [save]. */
internal class ClusterOwner(restored: Bundle?) : ViewModelStoreOwner, SavedStateRegistryOwner, HasDefaultViewModelProviderFactory {
    private val registry = LifecycleRegistry(this)
    private val controller = SavedStateRegistryController.create(this)

    override val viewModelStore = ViewModelStore()
    override val lifecycle: Lifecycle get() = registry
    override val savedStateRegistry: SavedStateRegistry get() = controller.savedStateRegistry
    override val defaultViewModelProviderFactory: ViewModelProvider.Factory = SavedStateViewModelFactory()
    override val defaultViewModelCreationExtras: CreationExtras = MutableCreationExtras().apply {
        set(SAVED_STATE_REGISTRY_OWNER_KEY, this@ClusterOwner)
        set(VIEW_MODEL_STORE_OWNER_KEY, this@ClusterOwner)
    }

    init {
        controller.performAttach()
        enableSavedStateHandles()
        controller.performRestore(restored)
        registry.currentState = Lifecycle.State.CREATED
    }

    fun save(): Bundle = Bundle().also(controller::performSave)

    fun clear() {
        registry.currentState = Lifecycle.State.DESTROYED
        viewModelStore.clear()
    }
}
