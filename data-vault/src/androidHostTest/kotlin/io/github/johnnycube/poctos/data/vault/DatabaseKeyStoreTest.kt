package io.github.johnnycube.poctos.data.vault

import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import java.security.SecureRandom
import kotlin.test.assertContentEquals
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertIs
import kotlin.test.assertTrue

class DatabaseKeyStoreTest {
    @get:Rule
    val folder = TemporaryFolder()

    private val wrapping = SoftwareWrappingKey()
    private val file get() = folder.root.resolve("database.key")

    private fun store() = DatabaseKeyStore(file, wrapping, SecureRandom())

    @Test
    fun `the key is created once, stored wrapped and unwrapped on every later start`() {
        val created = assertIs<DatabaseKeyStore.Result.Created>(store().obtain())
        assertEquals(32, created.key.size)
        assertFalse(created.replacedUnreadable)
        assertFalse(file.readBytes().toList().windowed(32).any { it == created.key.toList() }, "key stored in the clear")

        val existing = assertIs<DatabaseKeyStore.Result.Existing>(store().obtain())
        assertContentEquals(created.key, existing.key)
    }

    @Test
    fun `a key that can never be unwrapped again is replaced and reported`() {
        val first = store().obtain().key
        wrapping.invalidate()
        wrapping.delete()
        val second = assertIs<DatabaseKeyStore.Result.Created>(store().obtain())
        assertTrue(second.replacedUnreadable)
        assertFalse(first.contentEquals(second.key))
    }
}
