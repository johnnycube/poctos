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
 * statement on their IO context, so that is where [open] runs. Query listeners are kept here: registering one is what
 * a flow does on the collector's thread, and it must not open the database.
 */
class LazySqlDriver(private val open: () -> SqlDriver) : SqlDriver {
    private val lock = DriverLock()
    private val listeners = mutableMapOf<String, MutableSet<Query.Listener>>()
    private var opened: SqlDriver? = null

    private val driver: SqlDriver
        get() = lock.withLock { opened ?: open().also { opened = it } }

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
