package io.github.johnnycube.poctos.data.demo

import java.net.DatagramSocket
import java.net.InetAddress
import java.net.ServerSocket
import java.net.Socket
import java.net.SocketException
import java.net.UnknownHostException
import java.net.spi.InetAddressResolver
import java.net.spi.InetAddressResolver.LookupPolicy
import java.net.spi.InetAddressResolverProvider
import java.util.concurrent.CopyOnWriteArrayList
import java.util.stream.Stream

/**
 * Takes this process's network away: from [set] on, whoever makes a socket or looks up a name is written down in [touched] and
 * refused. Java lets a process name its socket factories once and has no way back, so a test class with this runs in a process of
 * its own (`forkEvery` in the module's build file).
 */
internal object NetworkTrap {
    val touched: MutableList<String> = CopyOnWriteArrayList()

    @Volatile
    var isSet = false
        private set

    @Suppress("DEPRECATION")
    fun set() {
        if (isSet) return
        Socket.setSocketImplFactory { refuse("socket") }
        ServerSocket.setSocketFactory { refuse("server socket") }
        DatagramSocket.setDatagramSocketImplFactory { refuse("datagram socket") }
        isSet = true
    }

    private fun refuse(what: String): Nothing {
        touched += what
        throw SocketException("refused by the test: $what")
    }
}

/** The process's resolver, found through `META-INF/services`: the platform's own until the trap is set. */
class RecordingResolverProvider : InetAddressResolverProvider() {
    override fun name(): String = "recording"

    override fun get(configuration: Configuration): InetAddressResolver {
        val platform = configuration.builtinResolver()
        return object : InetAddressResolver {
            override fun lookupByName(host: String, policy: LookupPolicy): Stream<InetAddress> {
                if (!NetworkTrap.isSet) return platform.lookupByName(host, policy)
                NetworkTrap.touched += "lookup of $host"
                throw UnknownHostException("refused by the test: $host")
            }

            override fun lookupByAddress(address: ByteArray): String {
                if (!NetworkTrap.isSet) return platform.lookupByAddress(address)
                NetworkTrap.touched += "lookup of an address"
                throw UnknownHostException("refused by the test")
            }
        }
    }
}
