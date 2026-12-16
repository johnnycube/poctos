package io.github.johnnycube.poctos.data.db

import app.cash.sqldelight.db.QueryResult
import app.cash.sqldelight.db.SqlDriver
import java.io.File
import kotlin.test.Test
import kotlin.test.assertEquals

/** A database in a file is the same one after the app ended and started again. */
class JvmDatabasesTest {
    private fun SqlDriver.number(sql: String): Long? =
        executeQuery(null, sql, { cursor -> QueryResult.Value(if (cursor.next().value) cursor.getLong(0) else null) }, 0).value

    @Test
    fun aDatabaseInAFileIsOpenedAgainWithWhatItHeld() {
        val file = File.createTempFile("poctos", ".db").also { it.delete() }
        try {
            val first = JvmDatabases.at(file)
            assertEquals(0, first.number("SELECT count(*) FROM cluster"), "the schema is there")
            first.execute(null, "CREATE TABLE kept (x INTEGER)", 0)
            first.execute(null, "INSERT INTO kept VALUES (7)", 0)
            first.close()
            val second = JvmDatabases.at(file)
            assertEquals(7, second.number("SELECT x FROM kept"))
            assertEquals(PoctosDatabase.Schema.version, second.number("PRAGMA user_version"))
            second.close()
        } finally {
            file.delete()
        }
    }
}
