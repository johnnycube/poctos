package io.github.johnnycube.poctos.data.talos

import java.io.IOException
import java.io.InputStream
import java.io.OutputStream
import java.net.InetAddress
import java.net.ServerSocket
import java.net.Socket
import java.util.concurrent.CopyOnWriteArrayList
import kotlin.concurrent.thread

/**
 * Copies bytes between this computer's loopback and [target], a port on it, and stops where it is told to: TLS runs end to
 * end between poctos and apid, so it sees and changes nothing.
 */
internal class Relay(private val target: Int) : AutoCloseable {
    enum class Way {
        OPEN,

        /** The machine's answers stay here; requests go on. */
        NO_ANSWERS,

        /** What poctos sends stays here: it left the app and never arrives. */
        NO_REQUESTS,

        /** A network that is gone: a connection is never answered. */
        GONE,

        /** Nobody listens: a new connection is closed at once. */
        CLOSED,
    }

    private val server = ServerSocket(0, 16, InetAddress.getByName("127.0.0.1"))
    private val sockets = CopyOnWriteArrayList<Socket>()

    /** Set to change what happens from the next byte on. */
    @Volatile
    var way: Way = Way.OPEN

    /** Whether bytes were kept back since [way] last changed to one that does. */
    @Volatile
    var kept: Boolean = false
        private set

    val port: Int get() = server.localPort

    init {
        thread(isDaemon = true, name = "relay-$port") {
            while (!server.isClosed) {
                val near = try {
                    server.accept()
                } catch (_: IOException) {
                    break
                }
                serve(near)
            }
        }
    }

    private fun serve(near: Socket) {
        if (way == Way.CLOSED) return near.close()
        sockets += near
        if (way == Way.GONE) return
        val far = try {
            Socket("127.0.0.1", target)
        } catch (_: IOException) {
            return near.close()
        }
        sockets += far
        copy(near.getInputStream(), far.getOutputStream(), Way.NO_REQUESTS, near, far)
        copy(far.getInputStream(), near.getOutputStream(), Way.NO_ANSWERS, near, far)
    }

    private fun copy(from: InputStream, to: OutputStream, keeps: Way, near: Socket, far: Socket) = thread(isDaemon = true) {
        val buffer = ByteArray(1 shl 16)
        try {
            while (true) {
                val n = from.read(buffer)
                if (n < 0) break
                if (way == keeps || way == Way.GONE) {
                    kept = true
                } else {
                    to.write(buffer, 0, n)
                    to.flush()
                }
            }
        } catch (_: IOException) {
            // Either side went away: so does the other.
        } finally {
            near.close()
            far.close()
        }
    }

    /** Ends every connection; new ones follow [next]. */
    fun cut(next: Way = Way.OPEN) {
        way = next
        sockets.forEach(Socket::close)
        sockets.clear()
        kept = false
    }

    override fun close() {
        server.close()
        cut()
    }
}
