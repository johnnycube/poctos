package io.github.johnnycube.poctos.app.clusters

import android.app.Activity
import android.app.Application
import android.content.Intent
import android.net.Uri
import android.os.Build
import android.os.Bundle
import android.os.Looper
import androidx.activity.ComponentActivity
import androidx.test.core.app.ApplicationProvider
import io.github.johnnycube.poctos.app.lock.LockState
import io.github.johnnycube.poctos.feature.clusters.SourceResult
import kotlinx.coroutines.CoroutineExceptionHandler
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Deferred
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.async
import kotlinx.coroutines.cancel
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.withTimeout
import org.junit.After
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.Robolectric
import org.robolectric.RobolectricTestRunner
import org.robolectric.Shadows.shadowOf
import org.robolectric.annotation.Config
import java.io.InputStream
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertIs
import kotlin.test.assertNotNull
import kotlin.test.assertTrue

/**
 * The file picker is another app: while it is in front, poctos is in the background and may lock (60 s, or at once when
 * the screen goes off). Only the picked document's address waits across the lock; the document is opened after the
 * unlock, once, through [DocumentReader], and handed over only if the app is still unlocked when the read ended. Nothing
 * of it is read while the app is locked, nothing when the caller is gone, and nothing after the process died. The same
 * cases as pock8s's `FilePickTest`, with poctos's own: the bytes the provider was given back are zero afterwards.
 */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [Build.VERSION_CODES.BAKLAVA], application = Application::class)
class FilePickTest {
    private val application = ApplicationProvider.getApplicationContext<Application>()
    private val controller = Robolectric.buildActivity(ComponentActivity::class.java).create()
    private val lock = MutableStateFlow<LockState>(LockState.Unlocked)
    private val file: Uri = Uri.parse("content://documents/talosconfig")
    private val text = "context: lab\ncontexts:\n  lab:\n    key: LS0tLS1CRUdJTiBQUklWQVRFIEtFWS0tLS0t\n"
    private var opens = 0
    private val streams = mutableListOf<RecordingStream>()

    /** What the provider does while it opens the document: the test can lock the app there. */
    private var whileOpening: () -> Unit = {}

    /** What the provider delivers. */
    private var content = text.encodeToByteArray()

    /** What escaped a read into the reader's scope; on a phone that ends the app. */
    private val uncaught = mutableListOf<Throwable>()
    private val reader = DocumentReader(
        context = Dispatchers.IO + CoroutineExceptionHandler { _, failure -> synchronized(uncaught) { uncaught += failure } },
    ) { _: Uri ->
        opens++
        whileOpening()
        RecordingStream(content).also { streams += it } as InputStream
    }
    private val sources = TalosconfigSources(application, lock, reader).also { it.attach(controller.get()) }
    private val scope = CoroutineScope(Dispatchers.Main)

    init {
        controller.start().resume()
    }

    @After
    fun stop() = scope.cancel()

    private fun idle() = shadowOf(Looper.getMainLooper()).idle()

    /** The read hops to its own thread and back to the main thread: run the main looper until [done] or a bound. */
    private fun idleUntil(done: () -> Boolean) {
        repeat(500) {
            idle()
            if (done()) return
            Thread.sleep(10)
        }
    }

    private fun pick(reading: () -> Unit = {}): Deferred<SourceResult> = scope.async { sources.pickFile(reading) }.also { idle() }

    private fun answer(uri: Uri?) {
        val started = assertNotNull(shadowOf(controller.get()).nextStartedActivityForResult, "no picker")
        shadowOf(controller.get()).receiveResult(started.intent, Activity.RESULT_OK, uri?.let { Intent().setData(it) })
        idle()
    }

    @Test
    fun `a file picked while unlocked is read once and handed over`() {
        val result = pick()
        answer(file)
        idleUntil { result.isCompleted }
        assertEquals(text, assertIs<SourceResult.Text>(result.getCompleted()).text.reveal())
        assertEquals(1, opens)
    }

    /** The talosconfig was decoded; every array the provider filled is zero now. */
    @Test
    fun `the buffers the provider filled are zero once the file is decoded`() {
        val result = pick()
        answer(file)
        idleUntil { result.isCompleted }
        assertIs<SourceResult.Text>(result.getCompleted())
        val given = streams.single().given
        assertTrue(given.isNotEmpty())
        given.forEach { array -> assertTrue(array.all { it == 0.toByte() }, "an array of ${array.size} bytes kept the key") }
    }

    /**
     * The very array the read handed over is zero once the decoding is done, here a refusal. A file longer than the limit
     * makes the handed-over array the last one the provider filled, so the stream holds it (the breach the review planted
     * removed the decoder's zeroing, and a shorter file's copy hid it).
     */
    @Test
    fun `the array handed over is zeroed once decoded`() {
        content = ByteArray(MAX_BYTES + 10) { 'a'.code.toByte() }
        val result = pick()
        answer(file)
        idleUntil { result.isCompleted }
        assertEquals(SourceResult.Unreadable, result.getCompleted())
        val given = streams.single().given
        assertTrue(given.any { it.size == MAX_BYTES + 1 }, "the stream does not hold the array handed over")
        given.forEach { array -> assertTrue(array.all { it == 0.toByte() }, "an array of ${array.size} bytes kept the text") }
    }

    /** The app locked behind the picker. The file waits, unread, and is read after the unlock: not dropped. */
    @Test
    fun `a file picked across a lock is read only after the unlock`() {
        val result = pick()
        lock.value = LockState.Locked()
        answer(file)
        Thread.sleep(200)
        idle()
        assertEquals(0, opens, "the file was opened behind the lock screen")
        assertFalse(result.isCompleted)

        lock.value = LockState.Unlocking
        idle()
        // Long enough for a read the gate let through to reach the provider on its thread.
        Thread.sleep(200)
        idle()
        assertEquals(0, opens, "the prompt is not the unlock")
        assertFalse(result.isCompleted)

        lock.value = LockState.Unlocked
        idleUntil { result.isCompleted }
        assertEquals(text, assertIs<SourceResult.Text>(result.getCompleted()).text.reveal())
        assertEquals(1, opens)
    }

    /**
     * The gate passed, then the app locked while the provider was still delivering (the breach the review planted: a
     * read that finished behind the lock was handed over). Nothing reaches the locked app, and what was read is zero.
     */
    @Test
    fun `a file whose read ends after a lock is not handed over, and its bytes are zeroed`() {
        whileOpening = { lock.value = LockState.Locked() }
        val result = pick()
        answer(file)
        idleUntil { result.isCompleted }
        assertEquals(SourceResult.Dropped, result.getCompleted())
        assertEquals(1, opens)
        // The lock may win before the provider's thread is done: the read is abandoned, and zeroes what it finishes.
        val given = streams.single().given
        idleUntil { synchronized(given) { given.all { array -> array.all { it == 0.toByte() } } } }
        synchronized(given) { given.toList() }.forEach { array ->
            assertTrue(array.all { it == 0.toByte() }, "the read kept the key behind the lock")
        }
    }

    /** "Reading" shows from the moment the document is opened, after the unlock, not while the app is locked. */
    @Test
    fun `the read is announced after the unlock`() {
        var announced = 0
        val result = pick(reading = { announced++ })
        lock.value = LockState.Locked()
        answer(file)
        Thread.sleep(100)
        idle()
        assertEquals(0, announced)
        lock.value = LockState.Unlocked
        idleUntil { result.isCompleted }
        assertEquals(1, announced)
        assertIs<SourceResult.Text>(result.getCompleted())
    }

    /** The import left while the app was locked: its coroutine is cancelled, and nothing is read. */
    @Test
    fun `with the caller gone nothing is read`() {
        val result = pick()
        lock.value = LockState.Locked()
        answer(file)
        result.cancel()
        idle()
        lock.value = LockState.Unlocked
        idle()
        Thread.sleep(200)
        idle()
        assertEquals(0, opens)
    }

    @Test
    fun `a cancelled pick reads nothing`() {
        val result = pick()
        answer(null)
        assertEquals(SourceResult.Nothing, result.getCompleted())
        assertEquals(0, opens)
    }

    /** A provider that throws across Binder is a file that cannot be read, not a crash of the app: nothing escapes. */
    @Test
    fun `a provider that throws gives an unreadable file`() {
        whileOpening = { throw IllegalStateException() }
        val result = pick()
        answer(file)
        idleUntil { result.isCompleted }
        assertEquals(SourceResult.Unreadable, result.getCompleted())
        runBlocking { withTimeout(10_000) { reader.settle() } }
        assertEquals(emptyList(), synchronized(uncaught) { uncaught.toList() }, "escaped the read")
    }

    /**
     * Process death with the picker open: Android hands the pick to a new process, whose new sources wait for nothing.
     * The result is dropped unread, also after the unlock; only the activity's request codes were in its saved state.
     */
    @Test
    fun `a pick that comes back to a new process reads nothing`() {
        pick()
        val started = assertNotNull(shadowOf(controller.get()).nextStartedActivityForResult)
        val saved = Bundle()
        controller.saveInstanceState(saved)

        val restored = Robolectric.buildActivity(ComponentActivity::class.java).create(saved)
        val freshLock = MutableStateFlow<LockState>(LockState.Locked())
        val fresh = TalosconfigSources(application, freshLock, reader)
        fresh.attach(restored.get())
        restored.start().resume()
        restored.get().activityResultRegistry.dispatchResult(started.requestCode, Activity.RESULT_OK, Intent().setData(file))
        idle()
        freshLock.value = LockState.Unlocked
        idle()
        Thread.sleep(200)
        idle()
        assertEquals(0, opens)
    }
}

/** A provider's stream that remembers every array it was asked to fill, to see what the read left behind. */
internal class RecordingStream(private val content: ByteArray, private val chunk: Int = Int.MAX_VALUE) : InputStream() {
    val given = mutableListOf<ByteArray>()
    private var position = 0

    override fun read(): Int = if (position < content.size) content[position++].toInt() and 0xff else -1

    override fun read(b: ByteArray, off: Int, len: Int): Int {
        synchronized(given) { if (given.none { it === b }) given += b }
        if (position >= content.size) return -1
        val count = minOf(len, content.size - position, chunk)
        content.copyInto(b, off, position, position + count)
        position += count
        return count
    }
}
