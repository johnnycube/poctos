package io.github.johnnycube.poctos.domain.usecase.list

import dev.zacsweers.metro.Inject
import io.github.johnnycube.poctos.domain.model.ClusterId
import io.github.johnnycube.poctos.domain.model.ListSort
import io.github.johnnycube.poctos.domain.model.SortedList
import io.github.johnnycube.poctos.domain.port.ListSortStore
import kotlin.coroutines.cancellation.CancellationException

/**
 * The order the user last chose for a [SortedList] of a cluster, or null for the list's default. A store that cannot
 * be read (the database not open, a broken row) is no reason to fail a screen: its default order is always right.
 */
@Inject
class LoadListSort(private val store: ListSortStore) {
    suspend operator fun invoke(cluster: ClusterId, list: SortedList): ListSort? = try {
        store.find(cluster, list)
    } catch (cancelled: CancellationException) {
        throw cancelled
    } catch (_: Exception) {
        null
    }
}

/**
 * Keeps the order the user chose, so the list opens in it after a restart (Q117). Losing it costs a tap, so a store
 * that cannot write is no failure of the sort; the screen keeps the order in its saved state meanwhile.
 */
@Inject
class SaveListSort(private val store: ListSortStore) {
    suspend operator fun invoke(cluster: ClusterId, list: SortedList, sort: ListSort) {
        try {
            store.save(cluster, list, sort)
        } catch (cancelled: CancellationException) {
            throw cancelled
        } catch (_: Exception) {
            // Kept in the screen's saved state; the next choice tries again.
        }
    }
}
