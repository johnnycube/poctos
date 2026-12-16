package io.github.johnnycube.poctos.data.talos

import io.github.johnnycube.poctos.data.talos.writes.TalosWriteChannels
import io.github.johnnycube.poctos.domain.model.ClusterMember
import io.github.johnnycube.poctos.domain.model.ContextCredentials
import io.github.johnnycube.poctos.domain.model.ContextPreview
import io.github.johnnycube.poctos.domain.model.ImportIssue
import io.github.johnnycube.poctos.domain.model.Outcome
import io.github.johnnycube.poctos.domain.model.SecretValue
import io.github.johnnycube.poctos.domain.model.TalosCluster
import io.github.johnnycube.poctos.domain.model.TalosRole
import io.github.johnnycube.poctos.domain.model.TalosRoles
import io.github.johnnycube.poctos.domain.model.TalosVersion
import io.github.johnnycube.poctos.domain.model.TalosconfigText
import io.github.johnnycube.poctos.domain.model.VaultSecret
import io.github.johnnycube.poctos.domain.port.ClusterSessionFactory
import io.github.johnnycube.poctos.domain.port.MachineApi
import io.github.johnnycube.poctos.domain.port.ManagedClusterSession
import io.github.johnnycube.poctos.domain.session.DefaultClusterSessions
import io.github.johnnycube.poctos.domain.testing.FakeClusterRepository
import io.github.johnnycube.poctos.domain.testing.FakeCredentialVault
import io.github.johnnycube.poctos.domain.testing.FakeLocalNetworkAccess
import io.github.johnnycube.poctos.domain.testing.Fixtures
import io.github.johnnycube.poctos.domain.testing.TestWriteAuthority
import io.github.johnnycube.poctos.domain.usecase.cluster.CheckLocalNetwork
import io.github.johnnycube.poctos.domain.write.ReauthProofVerifier
import kotlinx.coroutines.Dispatchers
import org.junit.Assume.assumeTrue
import java.io.File
import kotlin.test.assertTrue
import kotlin.time.Clock
import kotlin.time.TimeSource

/**
 * The one place a test takes a live cluster from the environment. The owner's rule (Q71, 8 December 2026): "never
 * reboot a real machine. At most docker Talos VMs". `LiveWriteGuardTest` holds every other test source to reading no
 * environment at all, so a live cluster comes from here or from nowhere, and in four ways only:
 *
 * - [read] (`POCTOS_IT_TALOSCONFIG`): any cluster, handed out as a [MachineApi], which has no writes.
 * - [write] (`POCTOS_IT_WRITE_TALOSCONFIG`): sessions with writes only through [Write.sessions], which asks every
 *   member for its `Version` through the very sessions it hands out and asks [LiveWriteGuard]; the test is skipped
 *   unless the guard says yes. The guard's input is what the cluster says, never what a test passes in.
 *
 * - [vm] (`POCTOS_IT_VM`): the reads of the throwaway machine that talos-kmp's `compatibility/talos_vm.py` made and
 *   its `LiveVmWriteTest` really reboots and shuts down, and what that test says it sent. No writes: poctos sends nothing
 *   to it, and [LiveWriteGuard] would refuse it.
 * - [vmWrite] (`POCTOS_IT_VM_WRITE`): poctos's own writes to the worker of the two throwaway machines the same script makes
 *   with `--worker`, where they are carried out. [LiveVmCluster] hands out sessions whose writes [VmPairGuard] judges one by
 *   one; it knows no other machine. The owner's permission for virtual machines a run made itself is of 15 December 2026.
 *
 * None hands out the talosconfig, the client key or anything that would connect to the cluster another way.
 */
internal object LiveCluster {
    private const val READ_VARIABLE = "POCTOS_IT_TALOSCONFIG"
    private const val WRITE_VARIABLE = "POCTOS_IT_WRITE_TALOSCONFIG"
    private const val VM_VARIABLE = "POCTOS_IT_VM"
    private const val VM_WRITE_VARIABLE = "POCTOS_IT_VM_WRITE"

    /** What a read-only live test gets: the context's printable facts and the reads of one session. */
    class Read internal constructor(
        val name: String,
        val roles: TalosRoles,
        val issues: List<ImportIssue>,
        val defaultNode: String?,
        session: ManagedClusterSession,
    ) : AutoCloseable {
        /** The session's reads; not the session, whose writes are kept by no field of this class. */
        val api: MachineApi = object : MachineApi by session {}

        private val closing: () -> Unit = session::close

        override fun close() = closing()
    }

    /** What the live write test gets before the guard: the context's printable facts. */
    class Write internal constructor(
        val name: String,
        val roles: TalosRoles,
        private val endpoints: List<String>,
        private val nodes: List<String>,
        private val credentials: ContextCredentials,
    ) {
        /**
         * The cluster recorded with [recorded] roles and its sessions, asked first: discovery for the members, then
         * each member's `Version` through these sessions, then [LiveWriteGuard]. Skipped, with the sessions closed,
         * unless it says yes. The gateway is built with the window of a write authority of the test's own, on the same
         * repository and redeeming [verifier]'s proofs, as the app's graph builds it with its one window.
         *
         * [recordAs] turns the context's endpoints into the ones the registration stores, for the write channel's live
         * tests (M4-5 step A4): another spelling of the same endpoint, or a relay on the loopback in front of it. The guard
         * still judges what answers at the stored endpoints, through these very sessions, so whatever they name must be
         * Talos in docker or nothing is written.
         */
        suspend fun sessions(
            recorded: TalosRoles,
            verifier: ReauthProofVerifier,
            recordAs: (List<String>) -> List<String> = { it },
        ): Guarded {
            val cluster = Fixtures.cluster(endpoints = recordAs(endpoints), nodes = nodes, roles = recorded).trusting(credentials.caPem)
            val repository = FakeClusterRepository(listOf(cluster))
            val authority = TestWriteAuthority(TimeSource.Monotonic, verifier = verifier, clusters = repository)
            val gateway = TalosSessionFactory(Dispatchers.IO, TalosWriteChannels.forTests(authority.window))
            val factory = ClusterSessionFactory { stored, _ ->
                gateway.create(stored) { Outcome.Success(VaultSecret.TalosIdentity(credentials.certificatePem, credentials.privateKeyPem)) }
            }
            val sessions = DefaultClusterSessions(factory, repository, FakeCredentialVault(), CheckLocalNetwork(FakeLocalNetworkAccess()))
                .apply { resume() }
            val members: List<ClusterMember>
            val versions: Map<String, TalosVersion>
            try {
                val session = (sessions.open(cluster.id) as Outcome.Success).value
                members = (session.members(null) as Outcome.Success).value
                versions = members.map { it.node }.distinct().associateWith { (session.version(it) as Outcome.Success).value }
            } catch (failed: Throwable) {
                sessions.disposeAll()
                throw failed
            }
            val refusal = LiveWriteGuard.refusal(versions)
            if (refusal != null) sessions.disposeAll()
            assumeTrue("no write sent: $refusal", refusal == null)
            return Guarded(cluster, repository, authority, sessions, members)
        }
    }

    /** Sessions [LiveWriteGuard] allowed writes to, with the cluster and the members it judged. */
    class Guarded internal constructor(
        val cluster: TalosCluster,
        val repository: FakeClusterRepository,
        val authority: TestWriteAuthority,
        val sessions: DefaultClusterSessions,
        val members: List<ClusterMember>,
    )

    /** The cluster named by `POCTOS_IT_TALOSCONFIG`; skipped when it is not set. */
    suspend fun read(): Read = read(context(READ_VARIABLE))

    /** What follows the throwaway machine gets: its reads, with `os:reader`, and the lines of its `writes.log`. */
    class Vm internal constructor(val read: Read, private val log: () -> List<String>) : AutoCloseable by read {
        /** One line for each write talos-kmp's test sent: action, when it left, when it was answered, the outcome. */
        fun writes(): List<String> = log()
    }

    /**
     * The machine of `POCTOS_IT_VM`, the directory `talos_vm.py create` made; skipped when it is not set. Its `reader`
     * must be what the script writes there, see [vmProblem].
     */
    suspend fun vm(): Vm {
        var writes: File? = null
        val context = context(VM_VARIABLE) { directory ->
            writes = directory.resolve("writes.log")
            directory.resolve("reader")
        }
        val problem = vmProblem(context.endpoints, context.nodes, context.roles)
        check(problem == null) { "not the reader of a throwaway machine: $problem" }
        return Vm(read(context)) { writes?.takeIf(File::isFile)?.readLines().orEmpty() }
    }

    /**
     * Why a talosconfig is not the one for reading the throwaway machine; null when it is: one port of this computer's
     * loopback as the only endpoint, the machine's own loopback as the only node, and `os:reader` as the only role.
     */
    internal fun vmProblem(endpoints: List<String>, nodes: List<String>, roles: TalosRoles): String? = when {
        endpoints.singleOrNull()?.let(Regex("""127\.0\.0\.1:\d{1,5}""")::matches) != true -> "the endpoints are $endpoints"
        nodes != listOf("127.0.0.1") -> "the nodes are $nodes"
        roles != TalosRoles(setOf(TalosRole.READER)) -> "the roles are $roles"
        else -> null
    }

    /**
     * The two machines of `POCTOS_IT_VM_WRITE`, the directory `talos_vm.py create DIR --worker` made; skipped when it is not
     * set. Its `operator` must be what the script writes there, see [LiveVmCluster.problem].
     */
    suspend fun vmWrite(): LiveVmCluster {
        var made: File? = null
        val context = context(VM_WRITE_VARIABLE) { directory ->
            made = directory.absoluteFile
            directory.resolve("operator")
        }
        val problem = LiveVmCluster.problem(context.endpoints, context.nodes, context.roles)
        check(problem == null) { "not the operator of two throwaway machines: $problem" }
        return LiveVmCluster(checkNotNull(made), checkNotNull(context.credentials))
    }

    private suspend fun read(context: ContextPreview): Read {
        assertTrue(context.importable, "issues: ${context.issues}")
        val credentials = checkNotNull(context.credentials)
        val cluster = Fixtures.cluster(endpoints = context.endpoints, nodes = context.nodes).copy(caPem = credentials.caPem)
        val session = (
            TalosSessionFactory(Dispatchers.IO, TalosWriteChannels.forTests(TestWriteAuthority().window)).create(cluster) {
                Outcome.Success(VaultSecret.TalosIdentity(credentials.certificatePem, credentials.privateKeyPem))
            } as Outcome.Success
            ).value
        return Read(context.name, context.roles, context.issues, cluster.defaultNode, session)
    }

    /** The cluster named by `POCTOS_IT_WRITE_TALOSCONFIG`, not yet asked; skipped when it is not set. */
    suspend fun write(): Write {
        val context = context(WRITE_VARIABLE)
        return Write(context.name, context.roles, context.endpoints, context.nodes, checkNotNull(context.credentials))
    }

    private suspend fun context(variable: String, talosconfig: (File) -> File = { it }): ContextPreview {
        val path = System.getenv(variable).orEmpty()
        assumeTrue("$variable is not set", path.isNotEmpty())
        val text = TalosconfigText(SecretValue(talosconfig(File(path)).readText()))
        val preview = (TalosconfigImport(Clock.System, Dispatchers.IO).read(text) as Outcome.Success).value
        return preview.contexts.first { it.name == preview.currentContext }
    }
}
