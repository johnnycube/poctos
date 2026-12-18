package io.github.johnnycube.poctos.data.vault

import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import java.io.File
import java.io.IOException
import java.nio.file.FileSystemException
import java.security.SecureRandom
import kotlin.test.assertContentEquals
import kotlin.test.assertEquals
import kotlin.test.assertFailsWith
import kotlin.test.assertFalse

class DatabaseKeyStoreTest {
    @get:Rule
    val folder = TemporaryFolder()

    private val wrapping = SoftwareWrappingKey()
    private val file get() = folder.root.resolve("database.key")

    /** What [DatabaseKeyStore.obtain] said before each replacement. */
    private val replaced = mutableListOf<Boolean>()

    private fun store(bytesOf: (File) -> ByteArray? = AtomicFiles::read) = DatabaseKeyStore(file, wrapping, SecureRandom(), bytesOf)

    private fun obtain(store: DatabaseKeyStore = store()): ByteArray = store.obtain { replaced += it }

    @Test
    fun `the key is created once, stored wrapped and unwrapped on every later start`() {
        val created = obtain()
        assertEquals(32, created.size)
        assertEquals(listOf(false), replaced)
        assertFalse(file.readBytes().toList().windowed(32).any { it == created.toList() }, "key stored in the clear")

        assertContentEquals(created, obtain())
        assertEquals(listOf(false), replaced)
        assertEquals(1, wrapping.created)
    }

    /** One error, then success a moment later: exactly what made the old code replace a key that was not lost. */
    @Test
    fun `an error that passes replaces nothing`() {
        val key = obtain()
        val blob = file.readBytes()
        replaced.clear()

        wrapping.errors += StorageUnavailableException("the service is down")
        assertFailsWith<StorageUnavailableException> { obtain() }
        var reads = 0
        val failingOnce = store { if (reads++ == 0) throw FileSystemException("too many open files") else AtomicFiles.read(it) }
        assertFailsWith<StorageUnavailableException> { obtain(failingOnce) }

        assertEquals(emptyList(), replaced)
        assertContentEquals(blob, file.readBytes())
        assertContentEquals(key, obtain(failingOnce))
        assertEquals(1, wrapping.created)
    }

    @Test
    fun `a path that can never be read replaces nothing`() {
        file.mkdirs()
        assertFailsWith<StorageUnavailableException> { obtain() }
        assertEquals(emptyList(), replaced)
        assertEquals(0, wrapping.created)
    }

    @Test
    fun `a key that is lost for certain is replaced, after the database was told`() {
        val losses = mapOf<String, () -> Unit>(
            "invalidated" to wrapping::invalidate,
            "gone" to wrapping::lose,
            "another key in its place" to { wrapping.createCipher() },
            "an empty blob" to { file.writeBytes(ByteArray(0)) },
            "a cut blob" to { file.writeBytes(file.readBytes().copyOf(30)) },
            "a changed blob" to { file.writeBytes(file.readBytes().also { it[20] = (it[20] + 1).toByte() }) },
        )
        losses.forEach { (what, lose) ->
            val first = obtain()
            replaced.clear()
            lose()
            val blob = file.readBytes()
            val second = store().obtain {
                replaced += it
                assertContentEquals(blob, file.readBytes(), "$what: the old blob is there while the database goes")
            }
            assertEquals(listOf(true), replaced, what)
            assertFalse(first.contentEquals(second), what)
            assertContentEquals(second, obtain(), what)
        }
    }

    @Test
    fun `a database that could not be deleted keeps the old blob, and the next start proves the loss again`() {
        obtain()
        wrapping.lose()
        val blob = file.readBytes()
        val made = wrapping.created
        assertFailsWith<StorageUnavailableException> { store().obtain { throw IOException("not deleted") } }
        assertContentEquals(blob, file.readBytes())
        assertEquals(made, wrapping.created)

        replaced.clear()
        obtain()
        assertEquals(listOf(true), replaced)
    }

    @Test
    fun `deleted it starts anew, without the Keystore too`() {
        obtain()
        wrapping.failingDelete = true
        store().delete()
        assertFalse(file.exists())
        replaced.clear()
        obtain()
        assertEquals(listOf(false), replaced)
    }

    /** The blob that 0.6.0 wrote, built by hand. */
    @Test
    fun `the key of an installed version is read and its file stays as it is`() {
        val key = ByteArray(32) { it.toByte() }
        val cipher = wrapping.createCipher().apply { updateAAD("poctos.database-key/v1".encodeToByteArray()) }
        val blob = byteArrayOf(12) + cipher.iv + cipher.doFinal(key)
        file.writeBytes(blob)
        assertContentEquals(key, obtain())
        assertContentEquals(blob, file.readBytes())
        assertEquals(emptyList(), replaced)
    }
}
