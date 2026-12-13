package io.github.johnnycube.poctos.app.clusters

import android.net.Uri
import android.os.Build
import kotlinx.coroutines.CoroutineExceptionHandler
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.async
import kotlinx.coroutines.awaitCancellation
import kotlinx.coroutines.cancelAndJoin
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.flow
import kotlinx.coroutines.flow.flowOf
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.withTimeout
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import java.io.ByteArrayInputStream
import java.io.IOException
import java.io.InputStream
import java.util.concurrent.CountDownLatch
import java.util.concurrent.TimeUnit
import java.util.concurrent.atomic.AtomicBoolean
import kotlin.test.assertEquals
import kotlin.test.assertIs
import kotlin.test.assertTrue
import kotlin.time.Duration.Companion.milliseconds
import kotlin.time.Duration.Companion.minutes
import kotlin.time.Duration.Companion.seconds

/**
 * The read of a picked document against a provider that never delivers, one that throws, a lock that comes while it
 * delivers, and a caller that leaves. The provider is another app: the import may not wait on it without a bound, keep a
 * read running for a screen that is gone, or leave a copy of what it read in an array it no longer holds.
 */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [Build.VERSION_CODES.BAKLAVA])
class DocumentReaderTest {
    private val uri: Uri = Uri.parse("content://documents/talosconfig")

    /**
     * What escaped a read into the reader's scope. On a phone that scope has no handler and such an exception ends the
     * app; the tests watch it here, and every test that reads through [watched] says it stayed empty.
     */
    private val uncaught = mutableListOf<Throwable>()
    private val watched = Dispatchers.IO + CoroutineExceptionHandler { _, failure -> synchronized(uncaught) { uncaught += failure } }

    private fun assertNothingEscaped() = assertEquals(emptyList(), synchronized(uncaught) { uncaught.toList() }, "escaped a read")

    /** A stream whose read blocks until it is closed, as a pipe from a provider that hangs; it hands out [given] first. */
    private class Hanging(private val given: ByteArray = ByteArray(0)) : InputStream() {
        val closed = CountDownLatch(1)
        val reading = CountDownLatch(1)
        val arrays = mutableListOf<ByteArray>()
        private var handedOut = false

        override fun read(): Int = throw IOException()

        override fun read(b: ByteArray, off: Int, len: Int): Int {
            synchronized(arrays) { arrays += b }
            if (!handedOut && given.isNotEmpty()) {
                handedOut = true
                given.copyInto(b, off)
                return given.size
            }
            reading.countDown()
            closed.await()
            throw IOException()
        }

        override fun close() = closed.countDown()
    }

    @Test
    fun `a provider that never delivers times out, and its stream is closed`() = runBlocking {
        val stream = Hanging()
        val reader = DocumentReader(200.milliseconds) { stream }
        val read = withTimeout(10_000) { reader.read(uri, LIMIT, flowOf(true)) }
        assertEquals(DocumentReader.Read.TimedOut, read)
        assertTrue(stream.closed.await(5, TimeUnit.SECONDS), "the blocked read was not ended")
    }

    /** The import left: its coroutine is cancelled, and the read ends with it, without waiting for the provider. */
    @Test
    fun `a caller that is gone ends the read and zeroes what it had`() = runBlocking {
        val stream = Hanging("key: LS0tLS1CRUdJTiBQUklWQVRF".encodeToByteArray())
        val reader = DocumentReader(10.minutes) { stream }
        val read = async(Dispatchers.Default) { reader.read(uri, LIMIT, flowOf(true)) }
        assertTrue(stream.reading.await(5, TimeUnit.SECONDS), "the read did not start")
        withTimeout(10_000) { read.cancelAndJoin() }
        assertTrue(stream.closed.await(5, TimeUnit.SECONDS), "the blocked read was not ended")
        eventuallyZero(stream.arrays)
    }

    /** A lock while the provider delivers ends the read at once, not after the timeout, and zeroes the partial read. */
    @Test
    fun `a lock while the provider delivers ends the read`() = runBlocking {
        val stream = Hanging("key: LS0tLS1CRUdJTiBQUklWQVRF".encodeToByteArray())
        val unlocked = MutableStateFlow(true)
        val reader = DocumentReader(10.minutes) { stream }
        val read = async(Dispatchers.Default) { reader.read(uri, LIMIT, unlocked) }
        assertTrue(stream.reading.await(5, TimeUnit.SECONDS), "the read did not start")
        unlocked.value = false
        assertEquals(DocumentReader.Read.Locked, withTimeout(10_000) { read.await() })
        assertTrue(stream.closed.await(5, TimeUnit.SECONDS), "the blocked read was not ended")
        eventuallyZero(stream.arrays)
    }

    /** The reader tells the caller when it opens the document, after the unlock, so the screen can say that it reads. */
    @Test
    fun `reading is announced after the unlock and before the read`() = runBlocking {
        val unlocked = MutableStateFlow(false)
        val events = mutableListOf<String>()
        val reader = DocumentReader { _ ->
            synchronized(events) { events += "open" }
            ByteArrayInputStream("context: lab\n".encodeToByteArray())
        }
        val announce = { synchronized(events) { events += "reading" } }
        val read = async(Dispatchers.Default) { reader.read(uri, LIMIT, unlocked, reading = { announce() }) }
        delay(200)
        assertEquals(emptyList<String>(), synchronized(events) { events.toList() })
        unlocked.value = true
        assertIs<DocumentReader.Read.Bytes>(withTimeout(10_000) { read.await() })
        assertEquals(listOf("reading", "open"), events)
    }

    /** The lock came after the last byte, before the handover: nothing is handed over, and the bytes are zero. */
    @Test
    fun `a read that ends after a lock hands nothing over and zeroes its bytes`() = runBlocking {
        val unlocked = MutableStateFlow(true)
        val stream = RecordingStream("context: lab\n".encodeToByteArray())
        val reader = DocumentReader { _ ->
            unlocked.value = false
            stream
        }
        assertEquals(DocumentReader.Read.Locked, withTimeout(10_000) { reader.read(uri, LIMIT, unlocked) })
        eventuallyZero(stream.given)
    }

    /**
     * The lock flipped with the last byte, before the read's watcher saw it (the main thread had not run yet): the check
     * at the handover still finds it. The flow tells each collector the value it holds then and nothing later, so only
     * the handover's own look sees the lock (the breach the review planted removed that look).
     */
    @Test
    fun `a lock the watcher has not seen yet still keeps the bytes back`() = runBlocking {
        val current = AtomicBoolean(true)
        val unlocked = flow {
            emit(current.get())
            awaitCancellation()
        }
        // Longer than the limit: the array the read hands back is the last one it filled, so the stream holds it too.
        val stream = RecordingStream(ByteArray(LIMIT + 10) { (it % 251 + 1).toByte() })
        val reader = DocumentReader(context = watched) { _ ->
            current.set(false)
            stream
        }
        assertEquals(DocumentReader.Read.Locked, withTimeout(10_000) { reader.read(uri, LIMIT, unlocked) })
        withTimeout(10_000) { reader.settle() }
        assertTrue(stream.given.any { it.size == LIMIT + 1 }, "the stream does not hold the array that was read")
        stream.given.forEach { array -> assertTrue(array.all { it == 0.toByte() }, "the array the read gave back kept the text") }
        assertNothingEscaped()
    }

    /**
     * A provider that ignores the close and delivers after the caller gave up (the timeout here): the read finishes on its
     * own, after it was abandoned, and zeroes what it finished with. The stream holds the very array.
     */
    @Test
    fun `a read that arrives after the caller gave up is zeroed`() = runBlocking {
        val content = ByteArray(LIMIT + 10) { (it % 251 + 1).toByte() }
        val release = CountDownLatch(1)
        val given = mutableListOf<ByteArray>()
        val stubborn = object : InputStream() {
            private var position = 0

            override fun read(): Int = throw IOException()

            override fun read(b: ByteArray, off: Int, len: Int): Int {
                synchronized(given) { if (given.none { it === b }) given += b }
                if (position == 0) release.await()
                if (position >= content.size) return -1
                val count = minOf(len, content.size - position)
                content.copyInto(b, off, position, position + count)
                position += count
                return count
            }

            // As a provider may: the close does not end the read.
            override fun close() = Unit
        }
        val reader = DocumentReader(200.milliseconds, watched) { _ -> stubborn }
        assertEquals(DocumentReader.Read.TimedOut, withTimeout(10_000) { reader.read(uri, LIMIT, flowOf(true)) })
        release.countDown()
        withTimeout(10_000) { reader.settle() }
        val arrays = synchronized(given) { given.toList() }
        assertTrue(arrays.any { it.size == LIMIT + 1 }, "the read did not finish late")
        arrays.forEach { array -> assertTrue(array.all { it == 0.toByte() }, "an array of ${array.size} bytes kept the text") }
        assertNothingEscaped()
    }

    /**
     * A stream whose close throws after a full read: the read is unreadable, and the array it read, the one it would have
     * handed over, is zeroed, not carried away unzeroed with the close's failure (U1 review: `use` did that). The stream
     * holds the very array.
     */
    @Test
    fun `a close that fails after the read zeroes what was read`() = runBlocking {
        val inner = RecordingStream(ByteArray(LIMIT + 10) { (it % 251 + 1).toByte() })
        val stream = object : InputStream() {
            override fun read(): Int = inner.read()

            override fun read(b: ByteArray, off: Int, len: Int): Int = inner.read(b, off, len)

            override fun close() = throw IOException()
        }
        val reader = DocumentReader(context = watched) { _ -> stream }
        assertEquals(DocumentReader.Read.Unreadable, withTimeout(10_000) { reader.read(uri, LIMIT, flowOf(true)) })
        withTimeout(10_000) { reader.settle() }
        val given = synchronized(inner.given) { inner.given.toList() }
        assertTrue(given.any { it.size == LIMIT + 1 }, "the read did not fill the array it hands over")
        given.forEach { array -> assertTrue(array.all { it == 0.toByte() }, "an array of ${array.size} bytes kept the text") }
        assertNothingEscaped()
    }

    /**
     * The reads belong to the reader's own supervisor, whatever job the context it was given holds (U1 review: a job in
     * it replaced the supervisor, so one read that failed with an `Error` cancelled that job, and every later read was
     * never started and timed out).
     */
    @Test
    fun `a job in the given context does not take over the reads`() = runBlocking<Unit> {
        val failures = mutableListOf<Throwable>()
        val context = Dispatchers.IO + Job() + CoroutineExceptionHandler { _, failure -> synchronized(failures) { failures += failure } }
        var first = true
        val reader = DocumentReader(2.seconds, context) { _ ->
            if (first) {
                first = false
                throw OutOfMemoryError()
            }
            ByteArrayInputStream("context: lab\n".encodeToByteArray())
        }
        assertEquals(DocumentReader.Read.Unreadable, withTimeout(10_000) { reader.read(uri, LIMIT, flowOf(true)) })
        withTimeout(10_000) { reader.settle() }
        assertIs<DocumentReader.Read.Bytes>(withTimeout(10_000) { reader.read(uri, LIMIT, flowOf(true)) })
        assertIs<OutOfMemoryError>(synchronized(failures) { failures.single() })
    }

    /**
     * Only the array handed over holds the text: every buffer the read grew out of is zeroed (the breach the review
     * planted removed this zeroing; a stream that records the arrays it was given finds the key in them then).
     */
    @Test
    fun `the arrays the read grows out of are zeroed`() = runBlocking {
        val content = ByteArray(3 * LIMIT / 2) { (it % 251 + 1).toByte() }
        val stream = RecordingStream(content, chunk = 1000)
        val read = assertIs<DocumentReader.Read.Bytes>(DocumentReader { _ -> stream }.read(uri, LIMIT, flowOf(true)))
        assertEquals(content.copyOf(LIMIT + 1).toList(), read.bytes.toList())
        val left = stream.given.filter { it !== read.bytes }
        assertTrue(left.size >= 2, "the read grew no buffer")
        left.forEach { array -> assertTrue(array.all { it == 0.toByte() }, "a buffer of ${array.size} bytes kept the text") }
    }

    /**
     * A provider's RuntimeException across Binder is an unreadable file, not a crash; in opening and in reading. Caught in
     * the read, not only answered: an exception that escaped into the reader's scope would end the app (the breach the
     * review planted removed the catch, and the answer stayed the same).
     */
    @Test
    fun `a provider that throws is unreadable`() = runBlocking {
        listOf<() -> RuntimeException>(
            { IllegalArgumentException() },
            { IllegalStateException() },
            { NullPointerException() },
            { UnsupportedOperationException() },
            { SecurityException() },
        ).forEach { failure ->
            val opening = DocumentReader(context = watched) { _ -> throw failure() }
            assertEquals(DocumentReader.Read.Unreadable, opening.read(uri, LIMIT, flowOf(true)))
            val throwing = object : InputStream() {
                override fun read(): Int = throw failure()
            }
            val reading = DocumentReader(context = watched) { _ -> throwing }
            assertEquals(DocumentReader.Read.Unreadable, reading.read(uri, LIMIT, flowOf(true)))
            withTimeout(10_000) {
                opening.settle()
                reading.settle()
            }
        }
        assertEquals(DocumentReader.Read.Unreadable, DocumentReader { _ -> null }.read(uri, LIMIT, flowOf(true)))
        assertNothingEscaped()
    }

    /**
     * A provider that hangs in opening holds its IO thread until it answers; no more than [DocumentReader.READS_AT_ONCE]
     * reads can, so a read beyond them is busy at once (its own answer, not "unreadable"), and the caller never waits.
     */
    @Test
    fun `providers that hang hold no more than the reads allowed at once`() = runBlocking {
        val release = CountDownLatch(1)
        val opened = CountDownLatch(DocumentReader.READS_AT_ONCE)
        val reader = DocumentReader(100.milliseconds) { _ ->
            opened.countDown()
            release.await()
            null
        }
        try {
            repeat(DocumentReader.READS_AT_ONCE) {
                assertEquals(DocumentReader.Read.TimedOut, withTimeout(10_000) { reader.read(uri, LIMIT, flowOf(true)) })
            }
            assertTrue(opened.await(5, TimeUnit.SECONDS))
            assertEquals(DocumentReader.Read.Busy, withTimeout(10_000) { reader.read(uri, LIMIT, flowOf(true)) })
        } finally {
            release.countDown()
        }
    }

    @Test
    fun `it reads one byte past the limit, across buffers`() = runBlocking {
        val bytes = ByteArray(3 * LIMIT) { (it % 251).toByte() }
        val read = assertIs<DocumentReader.Read.Bytes>(DocumentReader { _ -> ByteArrayInputStream(bytes) }.read(uri, LIMIT, flowOf(true)))
        assertEquals(bytes.copyOf(LIMIT + 1).toList(), read.bytes.toList())
        val shortReader = DocumentReader { _ -> ByteArrayInputStream(bytes, 0, 10) }
        val short = assertIs<DocumentReader.Read.Bytes>(shortReader.read(uri, LIMIT, flowOf(true)))
        assertEquals(bytes.copyOf(10).toList(), short.bytes.toList())
    }

    /** The reading thread may still finish after the caller got its answer; it zeroes what it finishes. */
    private fun eventuallyZero(arrays: MutableList<ByteArray>) {
        repeat(500) {
            if (synchronized(arrays) { arrays.all { array -> array.all { it == 0.toByte() } } }) return
            Thread.sleep(10)
        }
        synchronized(arrays) { arrays.toList() }.forEach { array -> assertTrue(array.all { it == 0.toByte() }, "an array kept the text") }
    }

    private companion object {
        /** Larger than one buffer, so the read grows its array. */
        const val LIMIT = 20_000
    }
}
