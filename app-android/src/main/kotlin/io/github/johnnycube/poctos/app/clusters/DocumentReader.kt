package io.github.johnnycube.poctos.app.clusters

import android.content.ContentResolver
import android.net.Uri
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.async
import kotlinx.coroutines.awaitCancellation
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.firstOrNull
import kotlinx.coroutines.job
import kotlinx.coroutines.launch
import kotlinx.coroutines.selects.select
import kotlinx.coroutines.withTimeoutOrNull
import java.io.IOException
import java.io.InputStream
import kotlin.coroutines.CoroutineContext
import kotlin.time.Duration
import kotlin.time.Duration.Companion.seconds

/**
 * The one read of a talosconfig the user picked with the system's document picker: opened read-only through [open]
 * (the content resolver), read once into memory up to one byte past the caller's limit, so the caller can tell a file at
 * the limit from a longer one, and closed. No copy in app storage or a cache file, no persisted URI permission, no log
 * line. pock8s's `DocumentReader`, with what its re-review of S5b asked of both apps.
 *
 * The lock decides three times. The document is opened only once `unlocked` says so, so nothing of a file is read while
 * the app is locked, and a caller that is gone by then (its coroutine cancelled) reads nothing. A lock while the provider
 * delivers ends the read at once ([Read.Locked]), as the timeout and a gone caller do. And the bytes are handed over only
 * if the app is still unlocked when the read ended.
 *
 * Every way out but the handover zeroes what was read: a lock, the timeout, a caller that is gone, a failed read, a
 * close that fails after the read, a provider that throws. The arrays the read grows out of are zeroed as it goes, so the returned array is the only one
 * that holds the text; the caller zeroes it once decoded. The decoded String cannot be zeroed.
 *
 * The provider is another app and may never answer, or throw anything across Binder. The read runs on
 * `Dispatchers.IO`, as pock8s's does, in a scope of its own that the caller does not wait for: when the read ends early
 * the stream is closed, which ends a read blocked on it, and whatever arrives later is zeroed. A provider's
 * `RuntimeException` is caught in the read: it would otherwise escape into that scope, which has no handler, and end
 * the app. A provider that hangs in opening the document holds its IO thread until it answers, never the caller; at
 * most [READS_AT_ONCE] reads run at once, so hanging providers cannot pin more of the threads the app shares, and a read
 * beyond them gets [Read.Busy] at once. Those slots stay held for as long as the provider does not answer, up to the
 * end of the process. It starts no thread of its own: the domain's `WriteGateArchitectureTest` refuses a `Thread` in
 * main code and allows of `java.util.concurrent` only the scanner's `Executors` and `ExecutorService`, not the
 * `ThreadPoolExecutor` a cap that refuses would need.
 *
 * [context] is `Dispatchers.IO`; a test adds an exception handler to it, to see that nothing escapes a read. A job in it
 * is dropped: the reads outlive every caller and belong to no other scope, and a job that replaced the supervisor
 * would be cancelled by one failed read and start no read after it.
 *
 * The app has one reader: the import's `TalosconfigSources`, app-scoped in the graph, is its only caller, so the cap of
 * [READS_AT_ONCE] holds for the app (pock8s built one per picker until its U1 review).
 */
class DocumentReader(
    private val timeout: Duration = TIMEOUT,
    context: CoroutineContext = Dispatchers.IO,
    private val open: (Uri) -> InputStream?,
) {
    constructor(resolver: ContentResolver) : this(open = { uri -> resolver.openInputStream(uri) })

    sealed interface Read {
        /** At most the limit plus one byte. The caller zeroes them once decoded. */
        class Bytes(val bytes: ByteArray) : Read {
            override fun toString(): String = "Bytes(${bytes.size})"
        }

        /** Not readable: no provider, no permission, a failed read, or a provider that threw. */
        data object Unreadable : Read

        /** Not started: [READS_AT_ONCE] earlier reads are still held by providers that have not answered. */
        data object Busy : Read

        /** No answer within the timeout. */
        data object TimedOut : Read

        /** The app locked while the document was read: what was read is zeroed and dropped. */
        data object Locked : Read
    }

    /** Outlives a caller that gives up, so the caller never waits for a provider; each read ends by itself. */
    private val reads = CoroutineScope(context.minusKey(Job) + SupervisorJob())
    private val running = Any()
    private var held = 0

    /**
     * Waits until [unlocked] is true, calls [reading] (the caller shows that a read runs), reads, and hands the bytes over
     * if [unlocked] is still true then. [unlocked] must give its current value first, as a state flow does; one that ends
     * without an unlock reads nothing.
     */
    suspend fun read(uri: Uri, limit: Int, unlocked: Flow<Boolean>, reading: () -> Unit = {}): Read {
        unlocked.firstOrNull { it } ?: return Read.Locked
        reading()
        val transfer = Transfer(uri, limit)
        var handedOver = false
        try {
            val read = withTimeoutOrNull(timeout) { untilLocked(transfer, unlocked) } ?: return Read.TimedOut
            if (read !is Read.Bytes) return read
            if (!unlocked.first()) return Read.Locked
            handedOver = true
            return read
        } finally {
            // Every way out but the handover, a cancellation of the caller included: end the read, zero what it holds.
            if (!handedOver) transfer.abandon()
        }
    }

    /** Waits until every read this reader started has ended, the late ones a caller gave up on included. For tests. */
    internal suspend fun settle() {
        reads.coroutineContext.job.children.forEach { it.join() }
    }

    /** The read, or [Read.Locked] as soon as the app locks. */
    private suspend fun untilLocked(transfer: Transfer, unlocked: Flow<Boolean>): Read = coroutineScope {
        val read = async { transfer.start() }
        // A flow that ends without a lock (a test's fixed answer) never locks.
        val locked = async { unlocked.firstOrNull { !it } ?: awaitCancellation() }
        try {
            select {
                read.onAwait { it }
                locked.onAwait { Read.Locked }
            }
        } finally {
            read.cancel()
            locked.cancel()
        }
    }

    /** The state of one read, shared between the reading thread and the caller that may give it up. */
    private inner class Transfer(private val uri: Uri, private val limit: Int) {
        private var stream: InputStream? = null
        private var bytes: ByteArray? = null
        private var abandoned = false

        /** Runs the read in [reads] and waits for it; the caller's cancellation does not wait for the read. */
        suspend fun start(): Read {
            val claimed = synchronized(running) { (held < READS_AT_ONCE).also { if (it) held++ } }
            // Every read allowed is held by a provider that has not answered.
            if (!claimed) return Read.Busy
            val done = CompletableDeferred<Read>()
            reads.launch {
                try {
                    done.complete(run())
                } finally {
                    // An Error on the way: the caller still gets an answer.
                    done.complete(Read.Unreadable)
                    synchronized(running) { held-- }
                }
            }
            return done.await()
        }

        private fun run(): Read = try {
            val opened = open(uri)
            val keep = synchronized(this) {
                stream = opened
                !abandoned
            }
            when {
                opened == null -> Read.Unreadable
                !keep -> Read.Unreadable.also { opened.close() }
                else -> readAndClose(opened).let { read ->
                    synchronized(this) {
                        if (abandoned) {
                            read.fill(0)
                            Read.Unreadable
                        } else {
                            bytes = read
                            Read.Bytes(read)
                        }
                    }
                }
            }
        } catch (_: IOException) {
            Read.Unreadable
        } catch (_: RuntimeException) {
            // A provider's own failure across Binder (SecurityException, IllegalArgument, IllegalState, NullPointer,
            // UnsupportedOperation): no talosconfig, and no crash of the app.
            Read.Unreadable
        }

        /**
         * Reads [opened] and closes it, without `use`: a close that throws after a full read would lose the array it read,
         * unzeroed, so it is zeroed here before the failure goes on (U1 review). A read that fails zeroes its own.
         */
        private fun readAndClose(opened: InputStream): ByteArray {
            val read = try {
                opened.readAtMost(limit + 1)
            } catch (failure: Throwable) {
                closeQuietly(opened)
                throw failure
            }
            try {
                opened.close()
            } catch (failure: Throwable) {
                read.fill(0)
                throw failure
            }
            return read
        }

        fun abandon() {
            val current = synchronized(this) {
                abandoned = true
                bytes?.fill(0)
                bytes = null
                stream
            }
            // Closing is only to end a blocked read.
            current?.let(::closeQuietly)
        }
    }

    private fun closeQuietly(stream: InputStream) {
        try {
            stream.close()
        } catch (_: IOException) {
            // Nothing to do: the read has ended or failed already.
        } catch (_: RuntimeException) {
            // As above, from a provider's stream.
        }
    }

    /**
     * Reads up to [limit] bytes. Every buffer it grows out of is zeroed, and so is the one it holds when the read fails
     * or is closed under it, so only the returned array holds the text.
     */
    private fun InputStream.readAtMost(limit: Int): ByteArray {
        var held = ByteArray(minOf(limit, BUFFER))
        var result: ByteArray? = null
        try {
            var size = 0
            while (size < limit) {
                if (size == held.size) {
                    val larger = held.copyOf(minOf(limit, held.size * 2))
                    held.fill(0)
                    held = larger
                }
                val read = read(held, size, held.size - size)
                if (read < 0) break
                size += read
            }
            result = if (size == held.size) held else held.copyOf(size)
            return result
        } finally {
            if (result !== held) held.fill(0)
        }
    }

    companion object {
        private const val BUFFER = 8 * 1024

        /** Reads that may run at once, each holding an IO thread while it runs; a provider that never answers keeps one. */
        const val READS_AT_ONCE = 2

        /** A provider that has not delivered the document by then is treated as unreadable. */
        val TIMEOUT = 30.seconds
    }
}
