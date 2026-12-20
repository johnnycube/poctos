package io.github.johnnycube.poctos.data.db

import io.github.johnnycube.poctos.domain.model.ClusterId
import io.github.johnnycube.poctos.domain.model.ListSort
import io.github.johnnycube.poctos.domain.model.SortedList
import io.github.johnnycube.poctos.domain.testing.Fixtures
import kotlinx.coroutines.test.runTest
import kotlin.coroutines.EmptyCoroutineContext
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNull

class ListSortStoreTest {
    private val db = TestDatabase(EmptyCoroutineContext)
    private val clusters = SqlClusterRepository(db.database, EmptyCoroutineContext)
    private val store = SqlListSortStore(db.database, EmptyCoroutineContext)
    private val lab = ClusterId("lab")

    @Test
    fun `an order is kept per cluster and replaced by the next one`() = runTest {
        clusters.save(Fixtures.cluster(id = "lab"))
        clusters.save(Fixtures.cluster(id = "garage", name = "garage"))
        store.save(lab, SortedList.MEMBERS, ListSort("HOSTNAME", descending = false))
        store.save(ClusterId("garage"), SortedList.MEMBERS, ListSort("STATUS", descending = true))
        store.save(lab, SortedList.MEMBERS, ListSort("HOSTNAME", descending = true))
        assertEquals(ListSort("HOSTNAME", true), store.find(lab, SortedList.MEMBERS))
        assertEquals(ListSort("STATUS", true), store.find(ClusterId("garage"), SortedList.MEMBERS))
        assertEquals(2, db.rows("list_sort"))
    }

    @Test
    fun `a database written again reads the order back`() = runTest {
        clusters.save(Fixtures.cluster(id = "lab"))
        store.save(lab, SortedList.MEMBERS, ListSort("VERSION", descending = true))
        // A new adapter on the same database: what a restart sees.
        assertEquals(ListSort("VERSION", true), SqlListSortStore(db.database, EmptyCoroutineContext).find(lab, SortedList.MEMBERS))
    }

    @Test
    fun `nothing stored reads as null`() = runTest {
        clusters.save(Fixtures.cluster(id = "lab"))
        assertNull(store.find(lab, SortedList.MEMBERS))
    }

    @Test
    fun `a cluster that is not stored keeps nothing`() = runTest {
        store.save(ClusterId("gone"), SortedList.MEMBERS, ListSort("ROLE", false))
        assertEquals(0, db.rows("list_sort"))
        assertNull(store.find(ClusterId("gone"), SortedList.MEMBERS))
    }

    @Test
    fun `removing the cluster removes its order`() = runTest {
        clusters.save(Fixtures.cluster(id = "lab"))
        store.save(lab, SortedList.MEMBERS, ListSort("ADDRESSES", false))
        clusters.remove(lab)
        assertEquals(0, db.rows("list_sort"))
    }

    @Test
    fun `saving the cluster again keeps its order`() = runTest {
        clusters.save(Fixtures.cluster(id = "lab"))
        store.save(lab, SortedList.MEMBERS, ListSort("ADDRESSES", false))
        clusters.save(Fixtures.cluster(id = "lab", name = "renamed"))
        assertEquals(ListSort("ADDRESSES", false), store.find(lab, SortedList.MEMBERS))
    }

    @Test
    fun `the schema refuses a name that is no column and a direction that is no flag`() = runTest {
        clusters.save(Fixtures.cluster(id = "lab"))
        db.assertRejected("INSERT INTO list_sort VALUES ('lab', 'MEMBERS', 'talos-cp-1', 0)")
        db.assertRejected("INSERT INTO list_sort VALUES ('lab', 'MEMBERS', '', 0)")
        db.assertRejected("INSERT INTO list_sort VALUES ('lab', 'MEMBERS', 'ROLE', 2)")
        db.assertRejected("INSERT INTO list_sort VALUES ('lab', 'MACHINES', 'ROLE', 0)")
        db.assertRejected("INSERT INTO list_sort VALUES ('nobody', 'MEMBERS', 'ROLE', 0)")
    }

    @Test
    fun `a row past the schema's checks reads as nothing stored`() = runTest {
        clusters.save(Fixtures.cluster(id = "lab"))
        db.exec("PRAGMA ignore_check_constraints = ON")
        db.exec("INSERT INTO list_sort VALUES ('lab', 'MEMBERS', 'not a column', 7)")
        assertNull(store.find(lab, SortedList.MEMBERS))
    }
}
