package io.github.johnnycube.poctos.data.db

import app.cash.sqldelight.db.QueryResult
import app.cash.sqldelight.db.SqlDriver
import kotlin.coroutines.CoroutineContext
import kotlin.test.assertFailsWith

/** One in-memory database per test with every adapter on it, plus raw SQL helpers for checks the ports cannot see. */
class TestDatabase(val context: CoroutineContext) {
    val driver: SqlDriver = JvmDatabases.inMemory()
    val database: PoctosDatabase = PoctosDatabase(driver)

    fun rows(table: String): Long = driver.executeQuery(
        identifier = null,
        sql = "SELECT count(*) FROM $table",
        mapper = { cursor -> QueryResult.Value(if (cursor.next().value) cursor.getLong(0)!! else 0L) },
        parameters = 0,
    ).value

    fun exec(sql: String) {
        driver.execute(null, sql, 0)
    }

    /** Every table of the schema, read from sqlite_master so a new table cannot be forgotten by the removal test. */
    fun tables(): List<String> = driver.executeQuery(
        identifier = null,
        sql = "SELECT name FROM sqlite_master WHERE type = 'table' AND name NOT LIKE 'sqlite_%' ORDER BY name",
        mapper = { cursor ->
            QueryResult.Value(buildList { while (cursor.next().value) add(cursor.getString(0)!!) })
        },
        parameters = 0,
    ).value

    fun pragma(name: String): Long = driver.executeQuery(
        identifier = null,
        sql = "PRAGMA $name",
        mapper = { cursor -> QueryResult.Value(if (cursor.next().value) cursor.getLong(0)!! else -1L) },
        parameters = 0,
    ).value

    fun assertRejected(sql: String) {
        assertFailsWith<Exception>(sql) { exec(sql) }
    }
}
