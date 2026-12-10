package io.github.johnnycube.poctos.domain.usecase.list

import io.github.johnnycube.poctos.domain.model.ClusterId
import io.github.johnnycube.poctos.domain.model.ListSort
import io.github.johnnycube.poctos.domain.model.SortedList
import io.github.johnnycube.poctos.domain.testing.FakeListSortStore
import kotlinx.coroutines.test.runTest
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFailsWith
import kotlin.test.assertFalse
import kotlin.test.assertNull
import kotlin.test.assertTrue

class LoadListSortTest {
    private val lab = ClusterId("lab")

    @Test
    fun theStoredOrderOfThatClustersList() = runTest {
        val store = FakeListSortStore(mapOf((lab to SortedList.MEMBERS) to ListSort("HOSTNAME", descending = true)))
        assertEquals(ListSort("HOSTNAME", descending = true), LoadListSort(store)(lab, SortedList.MEMBERS))
        assertNull(LoadListSort(store)(ClusterId("other"), SortedList.MEMBERS))
    }

    @Test
    fun nothingStoredIsTheDefault() = runTest {
        assertNull(LoadListSort(FakeListSortStore())(lab, SortedList.MEMBERS))
    }

    @Test
    fun aStoreThatCannotBeReadIsTheDefaultNotAFailure() = runTest {
        val store = FakeListSortStore(mapOf((lab to SortedList.MEMBERS) to ListSort("STATUS", false))).apply { failing = true }
        assertNull(LoadListSort(store)(lab, SortedList.MEMBERS))
    }
}

class SaveListSortTest {
    private val lab = ClusterId("lab")

    @Test
    fun theChoiceIsStoredForThatClusterAndList() = runTest {
        val store = FakeListSortStore()
        SaveListSort(store)(lab, SortedList.MEMBERS, ListSort("VERSION", descending = false))
        SaveListSort(store)(lab, SortedList.MEMBERS, ListSort("VERSION", descending = true))
        assertEquals(mapOf((lab to SortedList.MEMBERS) to ListSort("VERSION", true)), store.stored.toMap())
    }

    @Test
    fun aStoreThatCannotWriteDoesNotFailTheSort() = runTest {
        val store = FakeListSortStore().apply { failing = true }
        SaveListSort(store)(lab, SortedList.MEMBERS, ListSort("ROLE", false))
        assertTrue(store.stored.isEmpty())
    }
}

class ListSortTest {
    @Test
    fun onlyTheNamesOfEnumEntriesAreColumns() {
        assertTrue(ListSort.isColumnName("ADDRESSES"))
        assertTrue(ListSort.isColumnName("COLUMN_2"))
        assertFalse(ListSort.isColumnName(""))
        assertFalse(ListSort.isColumnName("hostname"))
        assertFalse(ListSort.isColumnName("_X"))
        assertFalse(ListSort.isColumnName("A".repeat(ListSort.MAX_COLUMN_LENGTH + 1)))
        assertFailsWith<IllegalArgumentException> { ListSort("talos-cp-1", false) }
    }
}
