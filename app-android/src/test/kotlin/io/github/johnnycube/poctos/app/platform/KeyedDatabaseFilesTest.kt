package io.github.johnnycube.poctos.app.platform

import app.cash.sqldelight.db.SqlDriver
import io.github.johnnycube.poctos.app.EmptySqlDriver
import io.github.johnnycube.poctos.app.SoftwareDatabaseKey
import io.github.johnnycube.poctos.data.vault.DatabaseKeyStore
import io.github.johnnycube.poctos.data.vault.StorageUnavailableException
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import java.io.File
import java.io.IOException
import kotlin.test.assertContentEquals
import kotlin.test.assertEquals
import kotlin.test.assertFailsWith
import kotlin.test.assertFalse
import kotlin.test.assertTrue

/**
 * The order of the files, and what the next start finds when the process ended between any two steps. A database is played
 * by a file that holds the key it was made with; opened with another key it throws, as SQLCipher does.
 */
class KeyedDatabaseFilesTest {
    @get:Rule
    val folder = TemporaryFolder()

    private val wrapping = SoftwareDatabaseKey()
    private val keyFile get() = folder.root.resolve("database.key")
    private val note get() = folder.root.resolve("cluster-list-lost")
    private val databaseFile get() = folder.root.resolve("poctos.db")

    /** The process ends at the named step. */
    private var diesAt: String? = null

    private class Died : Error()

    private fun step(name: String) {
        if (diesAt == name) throw Died()
    }

    private inner class FileDatabase : KeyedDatabase {
        override fun open(key: ByteArray): SqlDriver {
            step("before the database is made")
            if (!databaseFile.exists()) databaseFile.writeBytes(key)
            check(databaseFile.readBytes().contentEquals(key)) { "wrong key" }
            return EmptySqlDriver
        }

        override fun exists(): Boolean = databaseFile.exists()

        override fun delete() {
            step("before the database goes")
            databaseFile.delete()
            step("after the database went")
        }

        override fun mayPass(error: Throwable): Boolean = false
    }

    private fun files() = KeyedDatabaseFiles(
        DatabaseKeyStore(
            keyFile,
            object : io.github.johnnycube.poctos.data.vault.WrappingKey by wrapping {
                override fun createCipher() = wrapping.createCipher().also { step("after the new Keystore key") }

                override fun delete() {
                    step("after the key file went")
                    wrapping.delete()
                }
            },
        ),
        note,
        FileDatabase(),
    )

    private fun opened(): ByteArray {
        files().open()
        return databaseFile.readBytes()
    }

    @Test
    fun `the first start is no loss`() {
        val key = opened()
        assertFalse(files().listLost())
        assertContentEquals(key, opened())
    }

    @Test
    fun `an error that passes touches no file`() {
        val key = opened()
        val blob = keyFile.readBytes()
        wrapping.errors += StorageUnavailableException("no answer")
        val error = assertFailsWith<StorageUnavailableException> { files().open() }
        assertTrue(files().mayPass(error))
        assertTrue(files().mayPass(IOException("disk full")))
        assertContentEquals(blob, keyFile.readBytes())
        assertContentEquals(key, opened())
        assertFalse(files().listLost())
    }

    /** The old code made a new key and left the old database beside it: every later start failed with a wrong key. */
    @Test
    fun `after a proven loss the database goes before the new key comes, wherever the process ends`() {
        val steps =
            listOf("before the database goes", "after the database went", "after the new Keystore key", "before the database is made", null)
        steps.forEach { at ->
            opened()
            files().forgetLoss()
            wrapping.delete()
            diesAt = at
            if (at == null) files().open() else assertFailsWith<Throwable>(at) { files().open() }
            diesAt = null
            val key = opened()
            assertTrue(files().listLost(), "said after $at")
            assertContentEquals(key, opened())
            files().forgetLoss()
            assertFalse(files().listLost())
        }
    }

    /** The key file is gone but the database is there: it cannot be read, and that is a loss to tell. */
    @Test
    fun `a database without a key file is a loss`() {
        opened()
        keyFile.delete()
        opened()
        assertTrue(files().listLost())
    }

    @Test
    fun `after a reset the next start is a first one, wherever it ended`() {
        listOf("before the database goes", "after the database went", "after the key file went", null).forEach { at ->
            val before = opened()
            note.writeBytes(ByteArray(0))
            diesAt = at
            if (at == null) files().delete() else assertFailsWith<Throwable>(at) { files().delete() }
            diesAt = null
            if (at == "before the database goes") {
                assertContentEquals(before, opened(), "nothing went yet")
            } else {
                assertFalse(databaseFile.exists())
                opened()
            }
            files().delete()
            assertEquals(emptyList<File>(), folder.root.listFiles().orEmpty().toList())
            opened()
            assertFalse(files().listLost(), "a reset is no loss")
            files().delete()
        }
    }
}
