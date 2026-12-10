package io.github.johnnycube.poctos.data.db

import io.github.johnnycube.poctos.domain.model.ClusterId
import io.github.johnnycube.poctos.domain.model.ListSort
import io.github.johnnycube.poctos.domain.model.SortedList
import io.github.johnnycube.poctos.domain.port.ListSortStore
import kotlinx.coroutines.withContext
import kotlin.coroutines.CoroutineContext

/** [ListSortStore] on the `list_sort` table, inside the encrypted database; its rows go with their cluster. */
class SqlListSortStore(
    database: PoctosDatabase,
    private val context: CoroutineContext,
) : ListSortStore {
    private val queries = database.listSortQueries

    override suspend fun find(cluster: ClusterId, list: SortedList): ListSort? = withContext(context) {
        val row = queries.selectSort(cluster.value, list.name).executeAsOneOrNull() ?: return@withContext null
        // The schema's CHECK keeps the name readable; a row written past it is read as nothing stored.
        row.sort_column.takeIf(ListSort::isColumnName)?.let { ListSort(it, row.descending == 1L) }
    }

    override suspend fun save(cluster: ClusterId, list: SortedList, sort: ListSort): Unit = withContext(context) {
        queries.upsertSort(
            cluster_id = cluster.value,
            list = list.name,
            sort_column = sort.column,
            descending = if (sort.descending) 1L else 0L,
        )
    }
}
