package io.github.johnnycube.poctos.data.talos

import io.github.johnnycube.poctos.data.db.JvmDatabases
import io.github.johnnycube.poctos.data.db.PoctosDatabase
import io.github.johnnycube.poctos.data.db.SqlActionLog
import io.github.johnnycube.poctos.data.db.SqlClusterRepository
import io.github.johnnycube.poctos.data.talos.writes.TalosWriteChannels
import io.github.johnnycube.poctos.domain.model.ActionLogEntry
import io.github.johnnycube.poctos.domain.model.ClusterId
import io.github.johnnycube.poctos.domain.model.ContextCredentials
import io.github.johnnycube.poctos.domain.model.LastWrite
import io.github.johnnycube.poctos.domain.model.MachineAction
import io.github.johnnycube.poctos.domain.model.MachineActionKind
import io.github.johnnycube.poctos.domain.model.Outcome
import io.github.johnnycube.poctos.domain.model.TalosRole
import io.github.johnnycube.poctos.domain.model.TalosRoles
import io.github.johnnycube.poctos.domain.model.VaultSecret
import io.github.johnnycube.poctos.domain.model.WriteResult
import io.github.johnnycube.poctos.domain.model.WriteTarget
import io.github.johnnycube.poctos.domain.port.ClusterSessionFactory
import io.github.johnnycube.poctos.domain.port.IdGenerator
import io.github.johnnycube.poctos.domain.port.MachineApi
import io.github.johnnycube.poctos.domain.port.ManagedClusterSession
import io.github.johnnycube.poctos.domain.session.DefaultClusterSessions
import io.github.johnnycube.poctos.domain.testing.FakeCredentialVault
import io.github.johnnycube.poctos.domain.testing.FakeLocalNetworkAccess
import io.github.johnnycube.poctos.domain.testing.FakeReauth
import io.github.johnnycube.poctos.domain.testing.Fixtures
import io.github.johnnycube.poctos.domain.testing.TestWriteAuthority
import io.github.johnnycube.poctos.domain.usecase.cluster.CheckLocalNetwork
import io.github.johnnycube.poctos.domain.usecase.write.FollowMachineWrite
import io.github.johnnycube.poctos.domain.usecase.write.FollowState
import io.github.johnnycube.poctos.domain.usecase.write.ObserveLastWrite
import io.github.johnnycube.poctos.domain.usecase.write.ObserveWriteHold
import io.github.johnnycube.poctos.domain.usecase.write.PlanMachineWrite
import io.github.johnnycube.poctos.domain.usecase.write.WritePlan
import io.github.johnnycube.poctos.domain.write.Confirmation
import io.github.johnnycube.poctos.domain.write.ConfirmedServer
import io.github.johnnycube.poctos.domain.write.MachineHolds
import io.github.johnnycube.poctos.domain.write.OpenWriteWindow
import io.github.johnnycube.poctos.domain.write.ReauthPurpose
import io.github.johnnycube.poctos.domain.write.SeenLeaving
import io.github.johnnycube.poctos.domain.write.WriteFriction
import io.github.johnnycube.poctos.domain.write.WriteHold
import io.github.johnnycube.taloskmp.client.TalosClient
import io.github.johnnycube.taloskmp.client.TalosClients
import io.github.johnnycube.taloskmp.client.TalosEndpoint
import io.github.johnnycube.taloskmp.client.TalosException
import io.github.johnnycube.taloskmp.client.TalosIdentity
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.async
import kotlinx.coroutines.cancel
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.launch
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.withContext
import kotlinx.coroutines.withTimeout
import java.io.File
import java.util.UUID
import java.util.concurrent.CopyOnWriteArrayList
import java.util.concurrent.atomic.AtomicInteger
import kotlin.test.assertIs
import kotlin.time.Clock
import kotlin.time.Duration.Companion.milliseconds
import kotlin.time.Duration.Companion.seconds
import kotlin.time.TimeSource

/**
 * The two throwaway machines of talos-kmp's `compatibility/talos_vm.py create DIR --worker`, for `LiveVmWriteTest`: poctos's
 * own chain on them, from the write window to the follower, with the app's real gateway, write channel and database. Only
 * [LiveCluster.vmWrite] makes one. Every session's write port is [VmPairWrites], so nothing reaches the write channel that
 * [VmPairGuard] has not allowed on facts read for that write; there is no session without it.
 */
internal class LiveVmCluster(
    private val directory: File,
    private val credentials: ContextCredentials,
) {
    private val relays = CopyOnWriteArrayList<Relay>()

    /** What the script made, read anew each time: it is gone while a machine is being started again. */
    fun run(): VmPair = VmPair.parse(directory.resolve("run.properties").readText(), directory.path)

    /** A way to the run's port that can be cut; the guard knows no other port of this computer. */
    fun relay(): Relay = Relay(run().port).also { relays += it }

    /** The second machine's own view from outside, see the script. */
    fun workerTimeline(): List<String> = directory.resolve("worker/timeline.log").readLines()

    /** Runs the script's copy in DIR, which knows this run's machines alone. */
    suspend fun script(command: String, vararg more: String): Int = withContext(Dispatchers.IO) {
        ProcessBuilder("python3", "-B", directory.resolve("talos_vm.py").path, command, directory.path, *more).inheritIO().start().waitFor()
    }

    /** Every write that arrives from now on, whoever sends it. */
    fun arrivals(): Arrivals = Arrivals(client(setOf("127.0.0.1:${run().port}"), credentials.caPem))

    private fun client(endpoints: Set<String>, caPem: String): TalosClient = TalosClients.create(
        endpoints.map(TalosEndpoint::parse),
        caPem,
        TalosIdentity.Pem(credentials.certificatePem, credentials.privateKeyPem.reveal()),
    )

    /** What answers where [server] points, over a connection of its own with the CA the ticket was confirmed with. */
    private suspend fun ask(run: VmPair, server: ConfirmedServer): VmPairFacts =
        client(checkNotNull(server.endpoints), checkNotNull(server.caPem)).use { talos ->
            coroutineScope {
                val members = async { answer { talos.clusterMembers(VmPairGuard.CONTROL_PLANE) } }
                val etcd = async { answer { talos.etcdMembers(VmPairGuard.CONTROL_PLANE) } }
                val controlPlane = async { machine(talos, VmPairGuard.CONTROL_PLANE) }
                val worker = async { machine(talos, run.worker.address) }
                VmPairFacts(members.await(), etcd.await(), controlPlane.await(), worker.await())
            }
        }

    private suspend fun machine(talos: TalosClient, node: String) = VmPairFacts.Machine(
        hostname = answer { talos.hostname(node) },
        uuid = answer {
            val spec = talos.resource("hardware", "SystemInformations.hardware.talos.dev", "systeminformation", node).yamlSpec
            Regex("""(?m)^uuid: (\S+)$""").findAll(spec).singleOrNull()?.groupValues?.get(1)
        },
        version = answer { talos.version(node) },
    )

    private suspend fun <T> answer(read: suspend () -> T): T? = try {
        read()
    } catch (_: TalosException) {
        null
    }

    /**
     * One run of the app: its database in [file], everything else in memory and new. [endpoints] is what each registration
     * stores, by its id; one that is stored already stays as it is.
     */
    suspend fun app(file: File, endpoints: Map<String, String>): App = App(file).also { app ->
        for ((id, endpoint) in endpoints) app.register(id, endpoint)
    }

    inner class App internal constructor(file: File) : AutoCloseable {
        private val driver = JvmDatabases.at(file)
        private val database = PoctosDatabase(driver)
        private val repository = SqlClusterRepository(database, Dispatchers.IO)
        private val log = SqlActionLog(database, Dispatchers.IO)
        private val reauth = FakeReauth()
        private val authority = TestWriteAuthority(TimeSource.Monotonic, verifier = reauth, clusters = repository)
        private val holds = MachineHolds(log, Clock.System, TimeSource.Monotonic)
        private val seen = SeenLeaving()

        /** What the guard said to a write it did not let go; a test that sees any of it has failed. */
        val refused = CopyOnWriteArrayList<String>()

        /** Runs when the guard let a write go, right before the write channel gets it. */
        @Volatile
        var onLeaving: () -> Unit = {}

        private val gateway = TalosSessionFactory(Dispatchers.IO, TalosWriteChannels.forTests(authority.window))
        private val sessions = DefaultClusterSessions(
            ClusterSessionFactory { stored, _ ->
                val identity = VaultSecret.TalosIdentity(credentials.certificatePem, credentials.privateKeyPem)
                val made = gateway.create(stored) { Outcome.Success(identity) }
                when (made) {
                    is Outcome.Failure -> made
                    is Outcome.Success -> Outcome.Success(GuardedSession(made.value))
                }
            },
            repository,
            FakeCredentialVault(),
            CheckLocalNetwork(FakeLocalNetworkAccess()),
        )
        private val planWrite = PlanMachineWrite(repository, sessions, authority.window, log, seen, Clock.System)
        private val sendWrite =
            authority.sendMachineWrite(repository, sessions, log, seen, Clock.System, IdGenerator { UUID.randomUUID().toString() }, holds)
        private val followWrite = FollowMachineWrite(sessions, TimeSource.Monotonic, seen, Clock.System, holds)
        private val observeHold = ObserveWriteHold(repository, holds)
        private val observeLast = ObserveLastWrite(repository, log)

        /** The app's session with its write port behind the guard. */
        private inner class GuardedSession(session: ManagedClusterSession) : ManagedClusterSession by session {
            override val writes = VmPairWrites(
                channel = session.writes,
                runFile = ::run,
                doors = { relays.map { it.port }.toSet() },
                process = { pid ->
                    runCatching { File("/proc/$pid/cmdline").readText().split('\u0000').filter { it.isNotEmpty() } }.getOrNull()
                },
                ask = ::ask,
                refused = refused,
                onLeaving = { onLeaving() },
            )
        }

        internal suspend fun register(id: String, endpoint: String) {
            sessions.resume()
            if (repository.find(ClusterId(id)) != null) return
            val roles = TalosRoles(setOf(TalosRole.OPERATOR))
            repository.save(
                Fixtures.cluster(id = id, name = id, endpoints = listOf(endpoint), nodes = listOf(VmPairGuard.CONTROL_PLANE), roles = roles)
                    .trusting(credentials.caPem),
            )
        }

        suspend fun api(id: String): MachineApi {
            val session = (sessions.open(ClusterId(id)) as Outcome.Success).value
            return object : MachineApi by session {}
        }

        suspend fun openWindow(id: String) {
            val cluster = ClusterId(id)
            val proof = (reauth.authenticate(ReauthPurpose.OpenWriteWindow(cluster)) as Outcome.Success).value
            assertIs<OpenWriteWindow.Result.Opened>(authority.openWriteWindow(cluster, proof))
        }

        suspend fun plan(id: String, shown: WriteTarget, kind: MachineActionKind): WritePlan = planWrite(ClusterId(id), shown, kind)

        /** Sends with the hostname typed; [named] is the attempt of an unknown outcome the sheet named. */
        suspend fun send(id: String, target: WriteTarget, action: MachineAction, named: String? = null): WriteResult =
            withContext(ConfirmedMachine(target)) {
                sendWrite(ClusterId(id), target, action, Confirmation.Typed(target.hostname, named))
            }

        /** What the plan asks for is the typed hostname, and the plan names the earlier unknown outcome. */
        suspend fun send(id: String, ready: WritePlan.Ready): WriteResult {
            val friction = ready.friction as WriteFriction.TypedHostname
            check(friction.hostname == ready.target.hostname)
            val action = if (ready.action == MachineActionKind.REBOOT) MachineAction.Reboot else MachineAction.Shutdown
            return send(id, ready.target, action, ready.previousUnknown?.attempt)
        }

        fun start(id: String, node: String, kind: MachineActionKind): FollowState = followWrite.start(ClusterId(id), node, kind)

        /** Takes over the follow of a write another screen or run of the app sent. */
        fun start(hold: WriteHold): FollowState = followWrite.start(hold)

        fun follow(id: String, node: String, from: FollowState): Flow<FollowState> = followWrite(ClusterId(id), node, from)

        suspend fun hold(id: String, shown: WriteTarget): WriteHold? = observeHold(ClusterId(id), shown).first()

        suspend fun last(id: String, shown: WriteTarget): LastWrite? = observeLast(ClusterId(id), shown).first()

        suspend fun rows(): List<ActionLogEntry> = log.all()

        /** As the end of the process: the sessions and what was in memory are gone, the file stays. */
        suspend fun stop() {
            sessions.disposeAll()
            driver.close()
        }

        override fun close() = runBlocking { stop() }
    }

    /**
     * The writes that arrive, by the log of the control plane node's apid, followed over a connection of its own: every call
     * from outside goes through that apid, which no test here reboots.
     */
    class Arrivals internal constructor(private val talos: TalosClient) : AutoCloseable {
        private val scope = CoroutineScope(Dispatchers.IO)
        private val arrived = CopyOnWriteArrayList<Pair<MachineActionKind, String>>()
        private val lines = AtomicInteger()

        init {
            scope.launch {
                talos.logs("apid", VmPairGuard.CONTROL_PLANE, follow = true, tailLines = 0).collect { line ->
                    lines.incrementAndGet()
                    val kind = METHODS.entries.firstOrNull { "[/machine.MachineService/${it.value}]" in line.text }?.key ?: return@collect
                    arrived += kind to Regex("""[;(]node=([^;)]*)""").find(line.text)?.groupValues?.get(1).orEmpty()
                }
            }
        }

        /** Waits until the log has caught up with a call made now, so that what is not in it did not arrive. */
        suspend fun all(): List<Pair<MachineActionKind, String>> {
            withTimeout(20.seconds) {
                repeat(2) {
                    val before = lines.get()
                    while (lines.get() == before) {
                        talos.version(VmPairGuard.CONTROL_PLANE)
                        delay(500.milliseconds)
                    }
                }
            }
            return arrived.toList()
        }

        override fun close() {
            scope.cancel()
            talos.close()
        }
    }

    companion object {
        private val METHODS = mapOf(MachineActionKind.REBOOT to "Reboot", MachineActionKind.SHUTDOWN to "Shutdown")

        /**
         * Why a talosconfig is not the one for writing to the two machines; null when it is: one port of this computer's
         * loopback, the control plane node's own loopback as the only node, and `os:operator` as the only role.
         */
        fun problem(endpoints: List<String>, nodes: List<String>, roles: TalosRoles): String? = when {
            endpoints.singleOrNull()?.let(Regex("""127\.0\.0\.1:\d{1,5}""")::matches) != true -> "the endpoints are $endpoints"
            nodes != listOf(VmPairGuard.CONTROL_PLANE) -> "the nodes are $nodes"
            roles != TalosRoles(setOf(TalosRole.OPERATOR)) -> "the roles are $roles"
            else -> null
        }
    }
}
