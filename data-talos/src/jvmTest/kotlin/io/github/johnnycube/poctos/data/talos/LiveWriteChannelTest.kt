package io.github.johnnycube.poctos.data.talos

import io.github.johnnycube.poctos.domain.model.ActionOutcome
import io.github.johnnycube.poctos.domain.model.ClusterId
import io.github.johnnycube.poctos.domain.model.ClusterMember
import io.github.johnnycube.poctos.domain.model.MachineAction
import io.github.johnnycube.poctos.domain.model.MachineActionKind
import io.github.johnnycube.poctos.domain.model.NotSentReason
import io.github.johnnycube.poctos.domain.model.Outcome
import io.github.johnnycube.poctos.domain.model.TalosCluster
import io.github.johnnycube.poctos.domain.model.TalosFailure
import io.github.johnnycube.poctos.domain.model.TalosRole
import io.github.johnnycube.poctos.domain.model.TalosRoles
import io.github.johnnycube.poctos.domain.model.WriteResult
import io.github.johnnycube.poctos.domain.model.WriteTarget
import io.github.johnnycube.poctos.domain.model.allows
import io.github.johnnycube.poctos.domain.testing.FakeActionLog
import io.github.johnnycube.poctos.domain.testing.FakeCredentialVault
import io.github.johnnycube.poctos.domain.testing.FakeReauth
import io.github.johnnycube.poctos.domain.testing.SequentialIds
import io.github.johnnycube.poctos.domain.usecase.lock.LockApp
import io.github.johnnycube.poctos.domain.usecase.write.PlanMachineWrite
import io.github.johnnycube.poctos.domain.usecase.write.SendMachineWrite
import io.github.johnnycube.poctos.domain.usecase.write.WritePlan
import io.github.johnnycube.poctos.domain.write.Confirmation
import io.github.johnnycube.poctos.domain.write.OpenWriteWindow
import io.github.johnnycube.poctos.domain.write.ReauthPurpose
import io.github.johnnycube.poctos.domain.write.SeenLeaving
import io.github.johnnycube.poctos.domain.write.WriteDecisions
import io.github.johnnycube.poctos.domain.write.WriteFriction
import kotlinx.coroutines.delay
import kotlinx.coroutines.runBlocking
import org.junit.Assume.assumeTrue
import java.io.IOException
import java.net.BindException
import java.net.InetAddress
import java.net.ServerSocket
import java.net.Socket
import java.util.concurrent.CopyOnWriteArrayList
import java.util.concurrent.atomic.AtomicInteger
import kotlin.concurrent.thread
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertIs
import kotlin.test.assertTrue
import kotlin.time.Clock

/**
 * The write channel (M4-5) against a throwaway Talos cluster in docker, step A4: what the channel's check decides about
 * attempts that really leave, through the real gate, gateway and talos-kmp. Like [LiveTalosWritesTest] it runs only when
 * `POCTOS_IT_WRITE_TALOSCONFIG` names a talosconfig of the cluster, and writes only after [LiveCluster] asked
 * [LiveWriteGuard] on the cluster's own answers: every node in docker on Talos 1.12 or newer, where reboot and shutdown
 * end in `FAILED_PRECONDITION` ("not supported in container mode") before anything happens. Every write goes to a worker:
 * the only control plane node of a docker cluster is refused for etcd (Q67) before the channel is reached.
 *
 * A certificate of any role will do. When it does not allow reboot and shutdown (`os:reader`), the cluster is recorded
 * as `os:admin` and Talos answers `PERMISSION_DENIED` instead: either answer shows that the attempt left, which a refusal
 * of the check would have prevented.
 *
 * Some tests put a relay on the loopback in front of the cluster's first endpoint ([Relay]), to give it another address
 * (`[::1]`) or to cut it at a chosen moment. The relay only copies bytes: TLS runs between poctos and apid as before. For
 * `[::1]` apid's certificate must name it, which `talosctl cluster create docker` does not do; one patch adds it, with no
 * reboot. Only on the throwaway docker cluster, never on a real node: the patch stays in the machine config.
 *
 * ```
 * talosctl --talosconfig $D/talosconfig -n 10.57.0.2 patch mc --mode no-reboot --patch '{"machine":{"certSANs":["::1"]}}'
 * POCTOS_IT_WRITE_TALOSCONFIG=$D/operator ./gradlew :data-talos:jvmTest --tests '*LiveWriteChannelTest*' --rerun
 * ```
 */
class LiveWriteChannelTest {
    /** A4 item 1: reboot and shutdown pass the check, reach the node once and end as Talos refused them, never retried. */
    @Test
    fun rebootAndShutdownOfAWorkerLeaveOnceAndTalosRefusesThem() = runBlocking<Unit> {
        val live = LiveCluster.write()
        val reauth = FakeReauth()
        val bench = Bench(live, live.sessions(recordedFor(live), reauth), reauth)
        bench.use {
            bench.openWindow()
            for (action in ACTIONS) {
                val ready = bench.ready(bench.worker(), action.kind)
                val result = bench.send(ready)
                val label = "${ready.target.hostname} ${action.kind}"
                println("$label: $result")
                bench.assertTalosAnswered(action.kind, result, label)
                val rows = bench.log.all.filter { it.node == ready.target.node && it.action == action.kind }
                // One attempt, one started row, one outcome: nothing sent a second time.
                assertEquals(listOf(ActionOutcome.STARTED, ActionOutcome.REFUSED), rows.map { it.outcome }, label)
                assertEquals(1, rows.map { it.attempt }.distinct().size, label)
                println("$label: log ${rows.map { "${it.outcome} ${it.detail}" }}")
            }
        }
    }

    /**
     * A4 item 2: the endpoint as the user stored it, with `https://`, a trailing slash, an IPv6 literal with and without
     * brackets: the check reads it as talos-kmp does, admits the attempt, and Talos answers.
     */
    @Test
    fun everySpellingOfTheEndpointIsAdmitted() = runBlocking<Unit> {
        val live = LiveCluster.write()
        val v6 = CopyOnWriteArrayList<Relay>()
        val forms: List<Pair<String, (HostPort) -> String?>> = listOf(
            "https:// and a trailing slash" to { e -> "https://$e/" },
            "a trailing slash" to { e -> "$e/" },
            "https:// without a slash" to { e -> "https://$e" },
            "upper-case IPv4-mapped IPv6 literal" to { e -> "[::FFFF:${e.host}]:${e.port}".takeIf { e.isIpv4 } },
            "IPv6 loopback in brackets" to { e -> "[::1]:${Relay(V6_LOOPBACK, 0, e).also(v6::add).port}" },
            "IPv6 loopback, https:// and a slash" to { e -> "https://[::1]:${Relay(V6_LOOPBACK, 0, e).also(v6::add).port}/" },
            "IPv6 loopback written out in full" to { e -> "[0:0:0:0:0:0:0:1]:${Relay(V6_LOOPBACK, 0, e).also(v6::add).port}" },
            // A bare IPv6 literal has no port: apid's own, 50000, which the relay takes when it is free.
            "bare IPv6 loopback" to { e -> Relay.on(V6_LOOPBACK, APID_PORT, e)?.also(v6::add)?.let { "::1" } },
        )
        try {
            for ((label, form) in forms) {
                var stored: String? = null
                val reauth = FakeReauth()
                val guarded = live.sessions(recordedFor(live), reauth) { endpoints ->
                    stored = form(HostPort.of(endpoints.first()))
                    stored?.let(::listOf) ?: endpoints
                }
                Bench(live, guarded, reauth).use { bench ->
                    if (stored == null) {
                        println("$label: not possible here, skipped")
                        return@use
                    }
                    bench.openWindow()
                    val ready = bench.ready(bench.worker(), MachineActionKind.REBOOT)
                    val result = bench.send(ready)
                    println("$label, stored as $stored: $result")
                    bench.assertTalosAnswered(MachineActionKind.REBOOT, result, "$label ($stored)")
                }
            }
        } finally {
            v6.forEach(Relay::close)
        }
    }

    /**
     * A4 item 3: two endpoints, the first cut right after the check allowed its attempt. While that attempt waits for a
     * handshake that never comes, the app locks or the window closes: the check refuses the second attempt, and nothing
     * reaches the second endpoint. Without a lock the second attempt goes out and Talos answers, the control.
     */
    @Test
    fun aLockWhileTheFirstEndpointCannotBeReachedSendsNothingToTheSecond() = runBlocking<Unit> {
        val live = LiveCluster.write()
        for (stop in listOf(Stop.NONE, Stop.LOCK, Stop.WINDOW_CLOSED, Stop.LOCK_APP)) {
            val relays = CopyOnWriteArrayList<Relay>()
            val reauth = FakeReauth()
            try {
                // Inside the try: the guard may skip the test after the relays are open.
                val guarded = live.sessions(recordedFor(live), reauth) { endpoints ->
                    val target = HostPort.of(endpoints.first())
                    List(2) { Relay(V4_LOOPBACK, 0, target).also(relays::add) }.map { "127.0.0.1:${it.port}" }
                }
                val (first, second) = relays
                Bench(live, guarded, reauth).use { bench ->
                    bench.openWindow()
                    val ready = bench.ready(bench.worker(), MachineActionKind.REBOOT)
                    // Every read so far went to the first endpoint, so the write tries it first.
                    assertEquals(0, second.accepted.get(), "reads reached the second endpoint")
                    first.onHeld = when (stop) {
                        Stop.NONE -> ({})
                        Stop.LOCK -> ({ bench.window.closeAll() })
                        Stop.WINDOW_CLOSED -> ({ bench.window.close(bench.cluster) })
                        Stop.LOCK_APP -> ({ runBlocking { LockApp(guarded.sessions, FakeCredentialVault(), bench.window)() } })
                    }
                    // The started row comes right before the send: the first endpoint goes away then, and its pooled
                    // connection with it, so the write's attempt dials it anew and waits for its handshake.
                    bench.log.onAppend = { row ->
                        if (row.outcome == ActionOutcome.STARTED) {
                            first.cut()
                            delay(CUT_SETTLE_MS)
                        }
                    }
                    val result = bench.send(ready)
                    println("$stop: $result; first endpoint held ${first.held.get()}, second endpoint accepted ${second.accepted.get()}")
                    assertEquals(1, first.held.get(), "$stop: the first attempt did not go to the first endpoint")
                    when (stop) {
                        Stop.NONE -> {
                            bench.assertTalosAnswered(MachineActionKind.REBOOT, result, "$stop")
                            assertEquals(1, second.accepted.get(), "$stop: the second attempt did not go to the second endpoint")
                        }
                        Stop.LOCK, Stop.WINDOW_CLOSED -> {
                            assertEquals(WriteResult.NotSent(NotSentReason.LAPSED), result, "$stop")
                            assertEquals(0, second.accepted.get(), "$stop: the second endpoint was reached")
                            assertEquals(ActionOutcome.NOT_SENT, bench.log.all.last().outcome, "$stop")
                            assertEquals(NotSentReason.LAPSED.name, bench.log.all.last().detail, "$stop")
                        }
                        Stop.LOCK_APP -> {
                            // The lock closes the session under the waiting write: the send ends without knowing, or
                            // with nothing sent; either way the second endpoint saw nothing.
                            assertTrue(
                                result == WriteResult.Unknown(SendMachineWrite.SESSION_CLOSED) || result == WriteResult.NotSent(NotSentReason.SESSION),
                                "$stop: $result",
                            )
                            assertEquals(0, second.accepted.get(), "$stop: the second endpoint was reached")
                        }
                    }
                }
            } finally {
                relays.forEach(Relay::close)
            }
        }
    }

    /**
     * A4 item 4: the registration changed after the session opened, as an edit does. The session's client still goes
     * where it went; the user confirmed the edited registration. Another endpoint, port or CA, or one certificate more,
     * sends nothing and says the server changed; the same endpoint and CA written another way send.
     */
    @Test
    fun anEditedEndpointOrAnotherCaSendsNothing() = runBlocking<Unit> {
        val live = LiveCluster.write()
        val reauth = FakeReauth()
        val guarded = live.sessions(recordedFor(live), reauth)
        val original = guarded.cluster
        val endpoint = HostPort.of(original.endpoints.first())
        val controlPlane = guarded.members.first { it.machineType.isControlPlane }
        val otherCa = TestPki.pem(TestPki().ca)
        val edits = listOf(
            Edit("another cluster's address", original.copy(endpoints = listOf("192.0.2.10:50000")), changed = true),
            Edit("the same host on another port", original.copy(endpoints = listOf("${endpoint.host}:${endpoint.port + 1}")), changed = true),
            Edit("another address of the same node", original.copy(endpoints = listOf(controlPlane.node)), changed = endpoint.host != controlPlane.node),
            Edit("another CA", original.trusting(otherCa), changed = true),
            Edit("one more CA certificate", original.copy(caPem = original.caPem + otherCa), changed = true),
            Edit("another CA first, then the confirmed one", original.copy(caPem = otherCa + original.caPem), changed = true),
            Edit("the same endpoint as https://…/", original.copy(endpoints = listOf("https://$endpoint/")), changed = false),
            Edit("the same CA with CRLF line ends", original.copy(caPem = original.caPem.replace("\n", "\r\n")), changed = false),
            Edit("the registration as it was", original, changed = false),
        )
        Bench(live, guarded, reauth).use { bench ->
            bench.openWindow()
            for (edit in edits) {
                guarded.repository.save(edit.cluster)
                val ready = bench.ready(bench.worker(), MachineActionKind.REBOOT)
                val result = bench.send(ready)
                println("${edit.label}: $result")
                if (edit.changed) {
                    assertEquals(WriteResult.NotSent(NotSentReason.SERVER_CHANGED), result, edit.label)
                    val row = bench.log.all.last()
                    assertEquals(ActionOutcome.NOT_SENT, row.outcome, edit.label)
                    assertEquals(NotSentReason.SERVER_CHANGED.name, row.detail, edit.label)
                } else {
                    bench.assertTalosAnswered(MachineActionKind.REBOOT, result, edit.label)
                }
            }
        }
    }

    /**
     * A4 item 5, Q96: a second registration of the same cluster, read-only. It offers no write and sends none; the
     * writable one sends, at the friction Q96 gives. Friction depends on the action alone today, so this cannot yet
     * show a stricter registration winning.
     */
    @Test
    fun aSecondRegistrationOfTheClusterIsNoWeakerWayIn() = runBlocking<Unit> {
        val live = LiveCluster.write()
        val reauth = FakeReauth()
        val guarded = live.sessions(recordedFor(live), reauth)
        val writable = guarded.cluster
        val readOnly = writable.copy(
            id = ClusterId("lab-read-only"),
            name = "lab-read-only",
            identity = writable.identity.copy(roles = TalosRoles(setOf(TalosRole.READER))),
        )
        guarded.repository.save(readOnly)
        val registrations = guarded.repository.all
        Bench(live, guarded, reauth).use { bench ->
            bench.openWindow()
            val worker = bench.worker()
            for (action in ACTIONS) {
                val shown = WriteTarget(worker.node, worker.hostname, controlPlane = true)
                assertIs<WritePlan.NotAllowed>(bench.plan(readOnly.id, shown, action.kind), "read-only ${action.kind}")
                val notSent = bench.sendMachineWrite(readOnly.id, shown, action, confirmationFor(WriteDecisions.friction(action.kind, shown)))
                assertEquals(WriteResult.NotSent(NotSentReason.NOT_ALLOWED), notSent, "read-only ${action.kind}")

                val ready = bench.ready(worker, action.kind)
                val strictest = WriteDecisions.friction(action.kind, ready.target, readOnly, registrations)
                assertEquals(strictest, ready.friction, "writable ${action.kind}")
                assertEquals(WriteDecisions.friction(action.kind, ready.target, writable, registrations), ready.friction)
                if (ready.friction is WriteFriction.TypedHostname) {
                    // Anything weaker is not sent.
                    val held = bench.sendMachineWrite(writable.id, ready.target, action, Confirmation.Held())
                    assertEquals(WriteResult.NotSent(NotSentReason.NOT_CONFIRMED), held, "writable ${action.kind} held")
                }
                val result = bench.send(ready)
                println("two registrations, ${action.kind}: friction ${ready.friction}, read-only $notSent, writable $result")
                bench.assertTalosAnswered(action.kind, result, "writable ${action.kind}")
            }
        }
    }

    private enum class Stop { NONE, LOCK, WINDOW_CLOSED, LOCK_APP }

    private class Edit(val label: String, val cluster: TalosCluster, val changed: Boolean)

    /** One guarded set of sessions with the use cases of the app on them, and a log of its own. */
    private class Bench(private val live: LiveCluster.Write, private val guarded: LiveCluster.Guarded, private val reauth: FakeReauth) {
        val cluster: ClusterId = guarded.cluster.id
        val window = guarded.authority.window
        val log = FakeActionLog()
        private val seen = SeenLeaving()
        val plan = PlanMachineWrite(guarded.repository, guarded.sessions, window, log, seen, Clock.System)
        val sendMachineWrite = guarded.authority.sendMachineWrite(guarded.repository, guarded.sessions, log, seen, Clock.System, SequentialIds())

        suspend fun openWindow() {
            val proof = (reauth.authenticate(ReauthPurpose.OpenWriteWindow(cluster)) as Outcome.Success).value
            assertIs<OpenWriteWindow.Result.Opened>(guarded.authority.openWriteWindow(cluster, proof))
        }

        /** A worker: a write to the only control plane node is refused for etcd before the channel (Q67). */
        fun worker(): ClusterMember {
            val worker = guarded.members.firstOrNull { !it.machineType.isControlPlane }
            assumeTrue("the cluster has no worker", worker != null)
            return checkNotNull(worker)
        }

        suspend fun ready(member: ClusterMember, kind: MachineActionKind): WritePlan.Ready =
            assertIs<WritePlan.Ready>(plan(cluster, WriteTarget(member.node, member.hostname, controlPlane = true), kind), "${member.hostname} $kind")

        suspend fun send(ready: WritePlan.Ready): WriteResult = sendMachineWrite(cluster, ready.target, actionOf(ready.action), confirmationFor(ready.friction))

        /** Talos answered the attempt: it left, the check allowed it. */
        fun assertTalosAnswered(kind: MachineActionKind, result: WriteResult, label: String) {
            val failure = assertIs<WriteResult.Refused>(result, label).failure
            if (live.roles.allows(kind)) {
                val server = assertIs<TalosFailure.Server>(failure, label)
                assertEquals("FAILED_PRECONDITION", server.status, label)
                assertTrue("container mode" in server.message, "$label: ${server.message}")
            } else {
                assertIs<TalosFailure.PermissionDenied>(failure, label)
            }
            assertEquals(ActionOutcome.REFUSED, log.all.last().outcome, label)
        }

        suspend fun use(block: suspend (Bench) -> Unit) {
            try {
                block(this)
            } finally {
                guarded.sessions.disposeAll()
            }
        }
    }

    /** `host:port` of an endpoint as a talosconfig writes it. */
    private data class HostPort(val host: String, val port: Int) {
        val isIpv4: Boolean get() = host.split('.').let { parts -> parts.size == 4 && parts.all { it.toIntOrNull() in 0..255 } }

        override fun toString(): String = if (':' in host) "[$host]:$port" else "$host:$port"

        companion object {
            fun of(endpoint: String): HostPort {
                // A URL without a port is dialled at 443, as talos-kmp 0.4.0 and talosctl dial it.
                val url = endpoint.trim().startsWith("https://")
                val default = if (url) URL_PORT else APID_PORT
                val value = endpoint.trim().removePrefix("https://").trimEnd('/')
                return when {
                    value.startsWith("[") -> HostPort(value.substring(1, value.indexOf(']')), value.substringAfter("]:", "$default").toInt())
                    value.count { it == ':' } == 1 -> HostPort(value.substringBefore(':'), value.substringAfter(':').toInt())
                    else -> HostPort(value, default)
                }
            }
        }
    }

    /**
     * A TCP relay on [bind] to [target], an endpoint of the throwaway cluster: it copies bytes both ways and nothing else,
     * so TLS runs end to end between poctos and apid. [cut] makes it go away as an endpoint that cannot be reached does
     * without a word: its connections close, and a new one is taken but never answered, so the client waits for its TLS
     * handshake until it gives up. [onHeld] runs, on a thread of its own, for each connection taken so.
     */
    private class Relay(bind: InetAddress, port: Int, private val target: HostPort) : AutoCloseable {
        private val server = ServerSocket(port, BACKLOG, bind)
        private val sockets = CopyOnWriteArrayList<Socket>()

        @Volatile
        private var cutOff = false

        @Volatile
        var onHeld: () -> Unit = {}

        /** Connections relayed to the cluster. */
        val accepted = AtomicInteger()

        /** Connections taken after [cut], never answered. */
        val held = AtomicInteger()

        val port: Int get() = server.localPort

        init {
            thread(isDaemon = true, name = "relay-${server.localPort}") { serve() }
        }

        fun cut() {
            cutOff = true
            sockets.forEach { it.closeQuietly() }
        }

        private fun serve() {
            while (!server.isClosed) {
                val client = try {
                    server.accept()
                } catch (_: IOException) {
                    return
                }
                sockets += client
                if (cutOff) {
                    held.incrementAndGet()
                    val then = onHeld
                    thread(isDaemon = true) { then() }
                    continue
                }
                accepted.incrementAndGet()
                val upstream = try {
                    Socket(target.host, target.port)
                } catch (_: IOException) {
                    client.closeQuietly()
                    continue
                }
                sockets += upstream
                pipe(client, upstream)
                pipe(upstream, client)
            }
        }

        private fun pipe(from: Socket, to: Socket) = thread(isDaemon = true) {
            try {
                from.getInputStream().copyTo(to.getOutputStream())
            } catch (_: IOException) {
                // Either side went away: so does the other.
            } finally {
                from.closeQuietly()
                to.closeQuietly()
            }
        }

        override fun close() {
            server.closeQuietly()
            sockets.forEach { it.closeQuietly() }
        }

        companion object {
            const val BACKLOG = 16

            /** A relay on [port] of [bind], or null when the port is taken. */
            fun on(bind: InetAddress, port: Int, target: HostPort): Relay? = try {
                Relay(bind, port, target)
            } catch (_: BindException) {
                null
            }
        }
    }

    private companion object {
        const val APID_PORT = 50000
        const val URL_PORT = 443

        /** How long the started row waits after the cut: the client sees its pooled connection close, then sends. */
        const val CUT_SETTLE_MS = 500L

        val ACTIONS = listOf(MachineAction.Reboot, MachineAction.Shutdown)
        val V4_LOOPBACK: InetAddress = InetAddress.getByName("127.0.0.1")
        val V6_LOOPBACK: InetAddress = InetAddress.getByName("::1")

        /** The certificate's roles when they allow both writes, else `os:admin`, so that Talos refuses by itself. */
        fun recordedFor(live: LiveCluster.Write): TalosRoles =
            if (ACTIONS.all { live.roles.allows(it.kind) }) live.roles else TalosRoles(setOf(TalosRole.ADMIN))

        fun actionOf(kind: MachineActionKind): MachineAction = ACTIONS.first { it.kind == kind }

        fun confirmationFor(friction: WriteFriction): Confirmation = when (friction) {
            WriteFriction.Hold -> Confirmation.Held()
            is WriteFriction.TypedHostname -> Confirmation.Typed(friction.hostname)
        }

        fun AutoCloseable.closeQuietly() {
            try {
                close()
            } catch (_: Exception) {
                // Closing a closed socket: nothing to do.
            }
        }
    }
}
