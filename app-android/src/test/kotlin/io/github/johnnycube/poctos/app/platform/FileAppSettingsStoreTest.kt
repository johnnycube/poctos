package io.github.johnnycube.poctos.app.platform

import io.github.johnnycube.poctos.domain.model.AppSettings
import io.github.johnnycube.poctos.domain.model.Outcome
import io.github.johnnycube.poctos.domain.model.RowSize
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.test.runTest
import org.junit.Test
import java.io.File
import kotlin.io.path.createTempDirectory
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertIs

class FileAppSettingsStoreTest {
    private val dir = createTempDirectory("app-settings").toFile()
    private val file = File(dir, "settings/app.properties")

    private fun store() = FileAppSettingsStore(file, Dispatchers.Unconfined)

    @Test
    fun `a new install has the defaults and writes nothing`() {
        assertEquals(AppSettings(RowSize.COMPACT), store().settings.value)
        assertFalse(file.exists())
    }

    @Test
    fun `every size survives a restart`() = runTest {
        for (size in listOf(RowSize.LARGE, RowSize.COMPACT)) {
            val first = store()
            assertEquals(Outcome.Success(Unit), first.setRowSize(size))
            assertEquals(size, first.settings.value.rowSize, "applied at once")
            // A new process reads the file again.
            assertEquals(size, store().settings.value.rowSize)
        }
    }

    /** As a damaged file, or one of a later version: the size of a row protects nothing. */
    @Test
    fun `a file without a known size reads as compact and takes a new choice`() = runTest {
        file.parentFile!!.mkdirs()
        for (text in listOf("", "rowSize=HUGE\n", "rowSize=\n", "theme=LIGHT\n", "\u0000garbage", "rowSize=\\u12\n")) {
            file.writeText(text)
            val store = store()
            assertEquals(RowSize.COMPACT, store.settings.value.rowSize, text)
            store.setRowSize(RowSize.LARGE)
            assertEquals(RowSize.LARGE, store().settings.value.rowSize, text)
        }
    }

    @Test
    fun `a file that cannot be read is compact`() {
        // A folder in the file's place gives no answer to any user, root included.
        file.mkdirs()
        assertEquals(RowSize.COMPACT, store().settings.value.rowSize)
    }

    @Test
    fun `a write leaves no temporary file`() = runTest {
        store().setRowSize(RowSize.LARGE)
        assertEquals(listOf("app.properties"), file.parentFile!!.list()!!.toList())
    }

    /** A write that fails changes nothing and says so instead of throwing into the screen's scope. */
    @Test
    fun `a write that fails leaves the settings as they were`() = runTest {
        val store = store()
        // A file where the folder should be.
        file.parentFile!!.writeText("")
        assertIs<Outcome.Failure>(store.setRowSize(RowSize.LARGE))
        assertEquals(RowSize.COMPACT, store.settings.value.rowSize, "nothing published")
        assertEquals(RowSize.COMPACT, store().settings.value.rowSize)
    }
}
