package io.github.johnnycube.poctos.app.clusters

import android.net.Uri
import android.os.Build
import io.github.johnnycube.poctos.domain.model.SecretValue
import io.github.johnnycube.poctos.domain.testing.FakeClusterSessions
import io.github.johnnycube.poctos.domain.testing.FakeCredentialVault
import io.github.johnnycube.poctos.domain.testing.TestWriteAuthority
import io.github.johnnycube.poctos.domain.usecase.lock.LockApp
import io.github.johnnycube.poctos.domain.usecase.lock.WhileUnlocked
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.launch
import kotlinx.coroutines.test.runCurrent
import kotlinx.coroutines.test.runTest
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import kotlin.test.assertEquals
import kotlin.test.assertTrue

/**
 * The file picker is another app: while it is in front, poctos is in the background and may lock. A file picked then is
 * never opened, so its key is never read into memory behind the lock screen; after the unlock the user picks it again.
 */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [Build.VERSION_CODES.BAKLAVA])
class FilePickTest {
    private val sessions = FakeClusterSessions()
    private val whileUnlocked = WhileUnlocked(sessions)
    private val file = Uri.parse("content://downloads/talosconfig")
    private val text = SourceResult.Text(SecretValue("context: lab"))
    private val reads = mutableListOf<Uri>()
    private val delivered = mutableListOf<SourceResult>()

    private suspend fun read(uri: Uri): SourceResult {
        reads += uri
        return text
    }

    @Test
    fun `a file picked while unlocked is read and delivered`() = runTest {
        readPickedFile({ PickedFile.Document(file) }, ::read, whileUnlocked) { delivered += it }
        assertEquals(listOf(file), reads)
        assertEquals(listOf<SourceResult>(text), delivered)
    }

    @Test
    fun `a file picked after the app locked behind the picker is never opened`() = runTest {
        val picker = CompletableDeferred<PickedFile>()
        launch { readPickedFile({ picker.await() }, ::read, whileUnlocked) { delivered += it } }
        runCurrent()
        LockApp(sessions, FakeCredentialVault(), TestWriteAuthority().window)()
        picker.complete(PickedFile.Document(file))
        runCurrent()
        assertTrue(reads.isEmpty(), "the file was opened")
        assertTrue(delivered.isEmpty())
    }

    @Test
    fun `a pick without a file says so, but not to a locked app`() = runTest {
        readPickedFile({ PickedFile.Without(SourceResult.Nothing) }, ::read, whileUnlocked) { delivered += it }
        assertEquals(listOf<SourceResult>(SourceResult.Nothing), delivered)
        LockApp(sessions, FakeCredentialVault(), TestWriteAuthority().window)()
        readPickedFile({ PickedFile.Without(SourceResult.Unreadable) }, ::read, whileUnlocked) { delivered += it }
        assertEquals(listOf<SourceResult>(SourceResult.Nothing), delivered)
        assertTrue(reads.isEmpty())
    }
}
