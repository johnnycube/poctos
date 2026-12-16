package io.github.johnnycube.poctos.data.db

import app.cash.sqldelight.db.SqlDriver
import app.cash.sqldelight.driver.jdbc.sqlite.JdbcSqliteDriver
import java.io.File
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

    /** The database in [file], made there when it is new, so that a test can end the app and start it again. Not encrypted. */
    fun at(file: File): SqlDriver = JdbcSqliteDriver("jdbc:sqlite:${file.path}", properties(), PoctosDatabase.Schema).also { driver ->
        driver.execute(null, "PRAGMA secure_delete = ON", 0)
    }

    private fun properties(): Properties = Properties().apply { setProperty("foreign_keys", "true") }
}
