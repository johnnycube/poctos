package io.github.johnnycube.poctos.data.db

import app.cash.sqldelight.Query
import app.cash.sqldelight.Transacter
import app.cash.sqldelight.db.QueryResult
import app.cash.sqldelight.db.SqlCursor
import app.cash.sqldelight.db.SqlDriver
import app.cash.sqldelight.db.SqlPreparedStatement

/**
 * Opens the real driver on the first statement, not when the app graph is built.
 *
 * On Android opening means unwrapping the SQLCipher key with the Keystore, which must not run on the main thread while
 * the first screen is drawn, and must not run at all before something reads the database. The adapters run every
 * statement on their IO context, so that is where [opener] runs. Query listeners are kept here: registering one is what
 * a flow does on the collector's thread, and it must not open the database.
 */
class LazySqlDriver(private val opener: () -> SqlDriver) : SqlDriver {
    private val lock = DriverLock()
    private val listeners = mutableMapOf<String, MutableSet<Query.Listener>>()
    private var opened: SqlDriver? = null

    private val driver: SqlDriver
        get() = lock.withLock { opened ?: readable(opener()).also { opened = it } }

    /** Opens the real driver now, and throws what a first statement would. A failed one is closed, and the next call tries anew. */
    fun open() {
        driver
    }

    /** Closes the real driver and runs [delete] on what it left. The next statement opens a new one. */
    fun discard(delete: () -> Unit) = lock.withLock {
        val old = opened
        opened = null
        try {
            old?.close()
        } finally {
            delete()
        }
    }

    /**
     * Drivers open their file at the first statement, and a damaged page shows only when it is read. So every row of every
     * table is read once here, and every index, which a table's rows do not need, where a failure has a screen and not behind
     * one that has none. They are small. No `PRAGMA integrity_check`: it tells an error of the storage as a row of text, which
     * would look like damage.
     */
    private fun readable(driver: SqlDriver): SqlDriver = try {
        val tables = driver.rows("SELECT name FROM sqlite_master WHERE type = 'table'") { it.getString(0).orEmpty() }
        tables.forEach { table -> driver.rows("SELECT * FROM \"$table\"") { } }
        val indexes = driver.rows("SELECT tbl_name, name FROM sqlite_master WHERE type = 'index'") { it.getString(0) to it.getString(1) }
        indexes.forEach { (table, index) -> driver.rows("SELECT count(*) FROM \"$table\" INDEXED BY \"$index\"") { } }
        driver
    } catch (e: Throwable) {
        try {
            driver.close()
        } catch (_: Exception) {
            // The reason it did not open is the one to tell.
        }
        throw e
    }

    private fun <T> SqlDriver.rows(sql: String, read: (SqlCursor) -> T): List<T> = executeQuery(
        identifier = null,
        sql = sql,
        mapper = { cursor -> QueryResult.Value(buildList { while (cursor.next().value) add(read(cursor)) }) },
        parameters = 0,
    ).value

    override fun <R> executeQuery(
        identifier: Int?,
        sql: String,
        mapper: (SqlCursor) -> QueryResult<R>,
        parameters: Int,
        binders: (SqlPreparedStatement.() -> Unit)?,
    ): QueryResult<R> = driver.executeQuery(identifier, sql, mapper, parameters, binders)

    override fun execute(
        identifier: Int?,
        sql: String,
        parameters: Int,
        binders: (SqlPreparedStatement.() -> Unit)?,
    ): QueryResult<Long> = driver.execute(identifier, sql, parameters, binders)

    override fun newTransaction(): QueryResult<Transacter.Transaction> = driver.newTransaction()

    override fun currentTransaction(): Transacter.Transaction? = opened?.currentTransaction()

    override fun addListener(vararg queryKeys: String, listener: Query.Listener) {
        lock.withLock { queryKeys.forEach { listeners.getOrPut(it) { linkedSetOf() } += listener } }
    }

    override fun removeListener(vararg queryKeys: String, listener: Query.Listener) {
        lock.withLock { queryKeys.forEach { listeners[it]?.remove(listener) } }
    }

    override fun notifyListeners(vararg queryKeys: String) {
        val toNotify = lock.withLock { queryKeys.flatMapTo(linkedSetOf()) { listeners[it].orEmpty() } }
        toNotify.forEach(Query.Listener::queryResultsChanged)
    }

    override fun close() {
        lock.withLock { opened?.close() }
    }
}

/** A plain mutual exclusion lock for the few non-suspending critical sections of [LazySqlDriver]. */
internal expect class DriverLock() {
    fun <T> withLock(block: () -> T): T
}
