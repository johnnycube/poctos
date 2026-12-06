package io.github.johnnycube.poctos.data.db

import app.cash.sqldelight.db.SqlDriver
import app.cash.sqldelight.driver.jdbc.sqlite.JdbcSqliteDriver
import java.util.Properties

/**
 * Drivers for the JVM: tests today, the desktop shell later. Configured like the Android driver, because the removal
 * guarantees rest on foreign keys, which SQLite leaves off unless every connection turns them on.
 */
object JvmDatabases {
    /** A fresh in-memory database with the current schema. */
    fun inMemory(): SqlDriver = JdbcSqliteDriver(JdbcSqliteDriver.IN_MEMORY, properties()).also { driver ->
        driver.execute(null, "PRAGMA secure_delete = ON", 0)
        PoctosDatabase.Schema.create(driver)
    }

    private fun properties(): Properties = Properties().apply { setProperty("foreign_keys", "true") }
}
